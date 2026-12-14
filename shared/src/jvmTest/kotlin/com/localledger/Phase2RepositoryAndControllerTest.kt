package com.localledger

import com.localledger.data.backup.MigrationCodec
import com.localledger.data.db.DatabaseFactory
import com.localledger.data.db.LedgerRepository
import com.localledger.domain.model.Account
import com.localledger.domain.model.AccountType
import com.localledger.domain.model.Rule
import com.localledger.domain.model.RuleMatchField
import com.localledger.domain.model.RuleMatchType
import com.localledger.domain.model.Transaction
import com.localledger.domain.model.TxSource
import com.localledger.domain.model.TxType
import com.localledger.platform.IncomingImportPayload
import com.localledger.platform.PlatformBridge
import com.localledger.ui.state.LedgerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private class FakePlatformBridge : PlatformBridge {
    override val supportsVoiceInput: Boolean = true
    override val supportsBiometric: Boolean = true
    override val incomingImport: StateFlow<IncomingImportPayload?> = MutableStateFlow(null)
    var exportedFileName: String? = null
    var exportedContent: String? = null
    var appLock: Boolean = false
    var hideDefault: Boolean = false
    var silentVoice: Boolean = false

    override fun startVoiceRecognition(
        onPartialResult: (String) -> Unit,
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        onFinalResult("早饭豆浆8块，然后坐地铁3块")
    }

    override fun stopVoiceRecognition() = Unit

    override fun exportFile(
        suggestedFileName: String,
        mimeType: String,
        content: String,
        onResult: (Result<String>) -> Unit
    ) {
        exportedFileName = suggestedFileName
        exportedContent = content
        onResult(Result.success(suggestedFileName))
    }

    override fun importFile(mimeTypes: List<String>, onResult: (Result<Pair<String, String>>) -> Unit) {
        onResult(Result.failure(UnsupportedOperationException("Not mocked")))
    }

    override fun isAppLockEnabled(): Boolean = appLock
    override fun setAppLockEnabled(enabled: Boolean) { appLock = enabled }
    override fun authenticateBiometric(title: String, subtitle: String, onSuccess: () -> Unit, onError: (String) -> Unit) = onSuccess()
    override fun isAmountHiddenDefault(): Boolean = hideDefault
    override fun setAmountHiddenDefault(hidden: Boolean) { hideDefault = hidden }
    override fun isSilentVoiceSaveEnabled(): Boolean = silentVoice
    override fun setSilentVoiceSaveEnabled(enabled: Boolean) { silentVoice = enabled }
    override fun copyToClipboard(label: String, text: String) = Unit
    override fun readClipboardText(): String? = null
    override fun consumeIncomingImport() = Unit
}

class Phase2RepositoryAndControllerTest {

    @Test
    fun accountCrudAndSingleDefaultInvariant() = runBlocking {
        val db = DatabaseFactory().buildInMemory()
        val repo = LedgerRepository(db)
        try {
            val now = 1_797_200_000_000L
            repo.seedDefaultsIfEmpty(now)

            val newAcc = Account(
                id = "acc_cash_new",
                name = "日常钱包",
                accountType = AccountType.CASH,
                initialBalanceCents = 50_000L,
                isDefault = true,
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
            repo.upsertAccount(newAcc)

            val all = repo.getAllAccounts()
            val defaults = all.filter { it.isDefault }
            assertEquals(1, defaults.size)
            assertEquals("acc_cash_new", defaults.first().id)
            assertEquals(50_000L, defaults.first().currentBalanceCents)

            // Archiving the default account promotes another active account as default
            repo.setAccountArchived("acc_cash_new", archived = true, nowEpochMs = now + 1000L)
            val afterArchive = repo.getAllAccounts()
            val archivedAcc = afterArchive.first { it.id == "acc_cash_new" }
            assertTrue(archivedAcc.archived)
            assertFalse(archivedAcc.isDefault)
            assertEquals(1, afterArchive.count { !it.archived && it.isDefault })
        } finally {
            db.close()
        }
    }

    @Test
    fun ruleCrudPrioritySwapAndMemoryPin() = runBlocking {
        val db = DatabaseFactory().buildInMemory()
        val repo = LedgerRepository(db)
        try {
            val now = 1_797_200_000_000L
            repo.seedDefaultsIfEmpty(now)

            val r1 = Rule(
                id = "rule_custom_1",
                name = "自定义1",
                priority = 10,
                matchField = RuleMatchField.ANY,
                matchType = RuleMatchType.CONTAINS,
                pattern = "星巴克",
                targetCategoryId = "cat_food"
            )
            val r2 = Rule(
                id = "rule_custom_2",
                name = "自定义2",
                priority = 11,
                matchField = RuleMatchField.ANY,
                matchType = RuleMatchType.CONTAINS,
                pattern = "滴滴",
                targetCategoryId = "cat_transport"
            )
            repo.upsertRule(r1)
            repo.upsertRule(r2)
            repo.swapRulePriority(r1, r2)

            val rules = db.ruleDao().getAllOrdered()
            val swapped1 = rules.first { it.id == "rule_custom_1" }
            val swapped2 = rules.first { it.id == "rule_custom_2" }
            assertEquals(11, swapped1.priority)
            assertEquals(10, swapped2.priority)

            // Create 2 transactions so memory is learned, then pin & delete it
            repeat(2) { idx ->
                repo.createTransaction(
                    Transaction(
                        id = "tx_mem_$idx",
                        occurredAtEpochMs = now + idx * 60_000L,
                        occurredDate = "2026-12-14",
                        occurredMonth = "2026-12",
                        occurredTime = "09:1$idx",
                        txType = TxType.EXPENSE,
                        amountCents = 1500L,
                        accountId = "acc_alipay",
                        categoryId = "cat_food",
                        merchantRaw = "瑞幸咖啡",
                        createdAtEpochMs = now,
                        updatedAtEpochMs = now
                    )
                )
            }
            val memories = db.memoryDao().getAll()
            val luckinMem = memories.first { it.matchKey == "瑞幸咖啡" }
            repo.setMemoryPinned(luckinMem.id, true)
            assertTrue(db.memoryDao().getAll().first { it.id == luckinMem.id }.isPinned == 1)

            repo.deleteMemory(luckinMem.id)
            assertTrue(db.memoryDao().getAll().none { it.id == luckinMem.id })
        } finally {
            db.close()
        }
    }

    @Test
    fun backupExportRestoreAndLegacyV1Migration() = runBlocking {
        val db = DatabaseFactory().buildInMemory()
        val repo = LedgerRepository(db)
        try {
            val now = 1_797_200_000_000L
            repo.seedDefaultsIfEmpty(now)

            // Legacy v1.0 JSON matching localledger.html format
            val v1Json = """
                {
                  "app": "简账 · LocalLedger",
                  "version": "1.0",
                  "exportedAt": "2026-12-14T08:00:00Z",
                  "categories": [
                    {"id":"cat_food","name":"餐饮","icon":"🍜","color":"#2EAE67","type":"expense"},
                    {"id":"cat_salary","name":"工资","icon":"💰","color":"#10B981","type":"income"}
                  ],
                  "rules": [],
                  "transactions": [
                    {"id":"v1_1","date":"2026-12-14","time":"12:00","type":"expense","categoryId":"cat_food","amount":26.5,"merchant":"美团外卖","note":"午饭","source":"manual","includeInStats":true},
                    {"id":"v1_2","date":"2026-12-14","time":"10:00","type":"income","categoryId":"cat_salary","amount":500.0,"merchant":"兼职","note":"","source":"alipay_csv","includeInStats":true}
                  ]
                }
            """.trimIndent()

            val upgraded = MigrationCodec.decodeJsonAuto(v1Json)
            val mergeRes = repo.restoreBackupSnapshot(upgraded, replaceExisting = false, nowEpochMs = now)
            assertEquals(2, mergeRes.importedTransactions)
            assertEquals(-2650L, repo.getAccount("acc_wechat")?.currentBalanceCents)
            assertEquals(50_000L, repo.getAccount("acc_alipay")?.currentBalanceCents)

            // Export encrypted .lledger.enc, wipe DB via replaceExisting, and restore
            val snapshot = repo.exportBackupSnapshot(now)
            val encrypted = MigrationCodec.encodeEncrypted(snapshot, "SecretPass123!")
            val decoded = MigrationCodec.decodeEncrypted(encrypted, "SecretPass123!")
            val replaceRes = repo.restoreBackupSnapshot(decoded, replaceExisting = true, nowEpochMs = now + 5000L)
            assertTrue(replaceRes.replacedAll)
            assertEquals(2, replaceRes.importedTransactions)
            assertEquals(-2650L, repo.getAccount("acc_wechat")?.currentBalanceCents)
            assertEquals(50_000L, repo.getAccount("acc_alipay")?.currentBalanceCents)
        } finally {
            db.close()
        }
    }

    @Test
    fun csvImportWithDedupAndBatchRollback() = runBlocking {
        val db = DatabaseFactory().buildInMemory()
        val repo = LedgerRepository(db)
        try {
            val now = 1_797_200_000_000L
            repo.seedDefaultsIfEmpty(now)

            val wechatCsv = buildString {
                repeat(15) { appendLine("微信支付账单明细注释第${it + 1}行") }
                appendLine("----------------------微信支付账单明细列表--------------------")
                appendLine("交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注")
                appendLine("2026-12-14 11:31:00,商户消费,美团平台商户,午饭外卖,支出,¥13.00,零钱,支付成功,1001,2001,/")
                appendLine("2026-12-14 07:48:00,商户消费,惠州市惠州通智能卡有限公司,乘车,支出,¥2.00,零钱,支付成功,1002,2002,/")
            }

            val first = repo.importCsvContent(wechatCsv, now, TimeZone.of("Asia/Shanghai"))
            assertEquals(2, first.imported)
            assertEquals(0, first.duplicates)
            assertNotNull(first.batchId)
            // First tx goes to default wechat (-1300), second hits rule_transit -> acc_transit (-200)
            assertEquals(-1300L, repo.getAccount("acc_wechat")?.currentBalanceCents)
            assertEquals(-200L, repo.getAccount("acc_transit")?.currentBalanceCents)

            // Re-importing same CSV adds 0 duplicates
            val second = repo.importCsvContent(wechatCsv, now + 10_000L, TimeZone.of("Asia/Shanghai"))
            assertEquals(0, second.imported)
            assertEquals(2, second.duplicates)

            // Rollback batch restores exact balances
            val rolledBack = repo.rollbackImportBatch(first.batchId!!, now + 20_000L)
            assertEquals(2, rolledBack)
            assertEquals(0L, repo.getAccount("acc_wechat")?.currentBalanceCents)
            assertEquals(0L, repo.getAccount("acc_transit")?.currentBalanceCents)
            assertTrue(repo.getAllActiveTransactions().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun controllerEndToEndVoiceStatsAndUndoDeleteFlow() = runBlocking {
        val db = DatabaseFactory().buildInMemory()
        val repo = LedgerRepository(db)
        val bridge = FakePlatformBridge()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val tz = TimeZone.of("Asia/Shanghai")
        val fixedNow = Instant.parse("2026-12-14T04:00:00Z") // 12:00 CST

        val controller = LedgerController(
            repository = repo,
            bridge = bridge,
            scope = scope,
            timeZone = tz,
            nowProvider = { fixedNow }
        )

        try {
            // Wait for initialization & seeding
            waitUntil { controller.uiState.value.isInitialized && controller.uiState.value.activeAccounts.isNotEmpty() }
            assertEquals("2026-12", controller.uiState.value.selectedMonth)

            // Multi-bill voice parsing & commit
            controller.startVoiceListening()
            waitUntil { controller.uiState.value.voiceDrafts.size == 2 }
            controller.commitVoiceDrafts()
            waitUntil { controller.uiState.value.monthTransactions.size == 2 }

            // Also add an excluded large transfer
            controller.saveTransaction(
                existing = null,
                txType = TxType.TRANSFER,
                amountCents = 100_000L,
                accountId = "acc_salary_debit",
                toAccountId = "acc_wechat",
                categoryId = null,
                occurredDate = "2026-12-14",
                occurredTime = "13:00",
                merchant = "零钱充值",
                note = "内部流转",
                includeInStats = false
            )
            waitUntil { controller.uiState.value.monthTransactions.size == 3 }

            val stateAfter = controller.uiState.value
            // Real expense excludes the 1000.00 transfer -> 8.00 + 3.00 = 11.00 (1100 cents)
            assertEquals(1100L, stateAfter.monthExpenseCents)
            assertEquals(100_000L, stateAfter.excludedTransferCents)

            // Analytics category percentages sum to ~100%
            val totalPct = stateAfter.categoryStats.sumOf { it.percentage.toDouble() }
            assertTrue(abs(totalPct - 100.0) < 0.5)

            // Export plain JSON through bridge
            controller.exportPlainJson()
            waitUntil { bridge.exportedContent != null }
            assertTrue(bridge.exportedFileName!!.endsWith(".lledger.json"))
            assertTrue(bridge.exportedContent!!.contains("早饭豆浆"))

            // Soft-delete one transaction and undo it
            val txToDelete = stateAfter.monthTransactions.first { it.amountCents == 800L }
            controller.deleteTransactionWithUndo(txToDelete)
            waitUntil { controller.uiState.value.monthExpenseCents == 300L }
            val undoAction = controller.uiState.value.toast?.onAction
            assertNotNull(undoAction)
            undoAction.invoke()
            waitUntil { controller.uiState.value.monthExpenseCents == 1100L }
        } finally {
            scope.cancel()
            db.close()
        }
    }

    private suspend fun waitUntil(timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) {
                error("Timed out waiting for condition after ${timeoutMs}ms")
            }
            delay(20L)
        }
    }
}
