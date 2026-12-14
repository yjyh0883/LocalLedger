package com.localledger

import com.localledger.data.db.DatabaseFactory
import com.localledger.data.db.LedgerRepository
import com.localledger.domain.protocol.AgentDeepLinkParser
import com.localledger.platform.IncomingImagePayload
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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class TestAgentBridge(
    var appLock: Boolean = false
) : PlatformBridge {
    override val supportsVoiceInput: Boolean = false
    override val supportsBiometric: Boolean = true
    val incomingFlow = MutableStateFlow<IncomingImportPayload?>(null)
    override val incomingImport: StateFlow<IncomingImportPayload?> = incomingFlow
    var clipboard: String? = null
    var copiedText: String? = null
    var consumedCount: Int = 0

    override fun startVoiceRecognition(
        onPartialResult: (String) -> Unit,
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit
    ) = Unit

    override fun stopVoiceRecognition() = Unit
    override fun exportFile(suggestedFileName: String, mimeType: String, content: String, onResult: (Result<String>) -> Unit) = Unit
    override fun importFile(mimeTypes: List<String>, onResult: (Result<Pair<String, String>>) -> Unit) = Unit
    override fun isAppLockEnabled(): Boolean = appLock
    override fun setAppLockEnabled(enabled: Boolean) { appLock = enabled }
    override fun authenticateBiometric(title: String, subtitle: String, onSuccess: () -> Unit, onError: (String) -> Unit) = onSuccess()
    override fun isAmountHiddenDefault(): Boolean = false
    override fun setAmountHiddenDefault(hidden: Boolean) = Unit
    override fun isSilentVoiceSaveEnabled(): Boolean = false
    override fun setSilentVoiceSaveEnabled(enabled: Boolean) = Unit
    override fun copyToClipboard(label: String, text: String) { copiedText = text }
    override fun readClipboardText(): String? = clipboard
    override fun consumeIncomingImport() {
        consumedCount++
        incomingFlow.value = null
    }
}

private suspend fun awaitUntil(timeoutMs: Long = 3000L, predicate: suspend () -> Boolean) {
    val start = System.currentTimeMillis()
    while (!predicate()) {
        if (System.currentTimeMillis() - start > timeoutMs) {
            error("Condition not satisfied within ${timeoutMs}ms")
        }
        delay(20)
    }
}

private fun sampleAgentJson(date1: String = "2026-12-10", date2: String = "2026-12-11"): String = """
{"schema_version":"1.0","agent_name":"TestAgent","items":[
{"occurred_at":"$date1 12:15","tx_type":"expense","amount":"25.00","merchant":"瑞幸咖啡","note":"拿铁","confidence":0.95},
{"occurred_at":"$date2 08:30","tx_type":"expense","amount":"6.00","merchant":"地铁","note":"通勤","confidence":0.92}
]}
""".trimIndent()

class AgentImportControllerTest {

    @Test
    fun deepLinkRequiresValidOneTimeTokenAndNeverAutoCommits() = runBlocking {
        val db = DatabaseFactory().buildInMemory()
        val repo = LedgerRepository(db)
        val bridge = TestAgentBridge()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        var nowMs = 1_797_200_000_000L
        val controller = LedgerController(
            repository = repo,
            bridge = bridge,
            scope = scope,
            timeZone = TimeZone.of("Asia/Shanghai"),
            nowProvider = { Instant.fromEpochMilliseconds(nowMs) }
        )
        try {
            awaitUntil { controller.uiState.value.isInitialized }
            val json = sampleAgentJson()

            bridge.incomingFlow.value = IncomingImportPayload.DeepLink(1L, "localledger://import?payload={}", nowMs)
            awaitUntil { controller.uiState.value.toast?.text?.contains("Token") == true }
            assertNull(controller.uiState.value.agentReviewSession)
            assertEquals(0, repo.getAllActiveTransactions().size)

            val issued = controller.agentImport.issueToken(copyToClipboard = true)
            assertEquals(issued.token, bridge.copiedText)
            awaitUntil { controller.uiState.value.activeAgentToken != null }

            val uri = AgentDeepLinkParser.buildDeepLink(issued.token, json, useBase64Url = true, agentName = "SysBot")
            bridge.incomingFlow.value = IncomingImportPayload.DeepLink(2L, uri, nowMs)
            awaitUntil { controller.uiState.value.agentReviewSession != null }
            assertNull(controller.uiState.value.activeAgentToken)
            assertEquals(2, controller.uiState.value.agentReviewSession?.items?.size)
            assertEquals(0, repo.getAllActiveTransactions().size)

            bridge.incomingFlow.value = IncomingImportPayload.DeepLink(3L, uri, nowMs)
            awaitUntil { controller.uiState.value.toast?.text?.contains("防重放") == true }

            val expiringToken = controller.agentImport.issueToken(copyToClipboard = false, ttlMs = 1_000L)
            nowMs += 60_000L
            val expiredUri = AgentDeepLinkParser.buildDeepLink(expiringToken.token, json)
            bridge.incomingFlow.value = IncomingImportPayload.DeepLink(4L, expiredUri, nowMs)
            awaitUntil { controller.uiState.value.toast?.text?.contains("已过期") == true }
        } finally {
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun biometricLockDefersIncomingDeepLinkUntilUnlocked() = runBlocking {
        val db = DatabaseFactory().buildInMemory()
        val repo = LedgerRepository(db)
        val bridge = TestAgentBridge(appLock = true)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val nowMs = 1_797_200_000_000L
        val controller = LedgerController(
            repository = repo,
            bridge = bridge,
            scope = scope,
            timeZone = TimeZone.of("Asia/Shanghai"),
            nowProvider = { Instant.fromEpochMilliseconds(nowMs) }
        )
        try {
            awaitUntil { controller.uiState.value.isInitialized }
            assertTrue(controller.uiState.value.isLocked)

            val token = controller.agentImport.issueToken(copyToClipboard = false)
            val uri = AgentDeepLinkParser.buildDeepLink(token.token, sampleAgentJson())
            bridge.incomingFlow.value = IncomingImportPayload.DeepLink(10L, uri, nowMs)
            delay(150)
            assertEquals(0, bridge.consumedCount)
            assertNull(controller.uiState.value.agentReviewSession)

            controller.requestBiometricUnlock()
            awaitUntil { !controller.uiState.value.isLocked && controller.uiState.value.agentReviewSession != null }
            assertEquals(1, bridge.consumedCount)
            assertFalse(controller.uiState.value.isLocked)
        } finally {
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun clipboardSniffAndBatchReviewEditCommitAndRollback() = runBlocking {
        val db = DatabaseFactory().buildInMemory()
        val repo = LedgerRepository(db)
        val bridge = TestAgentBridge()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val nowMs = 1_797_200_000_000L
        val controller = LedgerController(
            repository = repo,
            bridge = bridge,
            scope = scope,
            timeZone = TimeZone.of("Asia/Shanghai"),
            nowProvider = { Instant.fromEpochMilliseconds(nowMs) }
        )
        try {
            awaitUntil { controller.uiState.value.isInitialized }

            bridge.clipboard = ""
            controller.agentImport.sniffClipboard()
            awaitUntil { controller.uiState.value.toast?.text?.contains("剪贴板为空") == true }
            assertNull(controller.uiState.value.clipboardSniffResult)

            bridge.clipboard = "普通文本"
            controller.agentImport.sniffClipboard()
            awaitUntil { controller.uiState.value.toast?.text?.contains("未检测") == true }
            assertNull(controller.uiState.value.clipboardSniffResult)

            val wrapped = "识别结果如下：\n```json\n${sampleAgentJson("2026-11-10", "2026-11-11")}\n```"
            bridge.clipboard = wrapped
            controller.agentImport.sniffClipboard()
            awaitUntil { controller.uiState.value.clipboardSniffResult != null }
            assertEquals(2, controller.uiState.value.clipboardSniffResult?.itemCount)

            controller.agentImport.importFromClipboardSniff()
            awaitUntil { controller.uiState.value.agentReviewSession != null }
            assertNull(controller.uiState.value.clipboardSniffResult)

            val session = controller.uiState.value.agentReviewSession!!
            val firstId = session.items[0].reviewId
            val secondId = session.items[1].reviewId
            controller.agentImport.updateItem(firstId) { it.copy(merchantRaw = "瑞幸咖啡（修改）") }
            controller.agentImport.bulkUpdateSelected(accountId = "acc_alipay")
            controller.agentImport.toggleItem(secondId)
            controller.agentImport.commitReview()

            awaitUntil { controller.uiState.value.agentReviewSession == null && controller.uiState.value.toast?.actionLabel == "整批撤销" }
            val activeTxs = repo.getAllActiveTransactions()
            assertEquals(1, activeTxs.size)
            assertEquals("瑞幸咖啡（修改）", activeTxs.first().merchantRaw)
            assertEquals("acc_alipay", activeTxs.first().accountId)
            assertEquals(-2500L, repo.getAccount("acc_alipay")?.currentBalanceCents)
            awaitUntil { controller.uiState.value.importBatches.size == 1 }
            assertEquals("2026-11", controller.uiState.value.selectedMonth)

            controller.uiState.value.toast?.onAction?.invoke()
            awaitUntil { repo.getAllActiveTransactions().isEmpty() }
            assertEquals(0L, repo.getAccount("acc_alipay")?.currentBalanceCents)
        } finally {
            scope.cancel()
            db.close()
        }
    }

    @Test
    fun sharedTextSharedImagesAndRejectedShareHandling() = runBlocking {
        val db = DatabaseFactory().buildInMemory()
        val repo = LedgerRepository(db)
        val bridge = TestAgentBridge()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val nowMs = 1_797_200_000_000L
        val controller = LedgerController(
            repository = repo,
            bridge = bridge,
            scope = scope,
            timeZone = TimeZone.of("Asia/Shanghai"),
            nowProvider = { Instant.fromEpochMilliseconds(nowMs) }
        )
        try {
            awaitUntil { controller.uiState.value.isInitialized }

            bridge.incomingFlow.value = IncomingImportPayload.SharedText(
                eventId = 20L,
                text = "```json\n${sampleAgentJson()}\n```",
                mimeType = "text/plain",
                receivedAtEpochMs = nowMs
            )
            awaitUntil { controller.uiState.value.agentReviewSession != null }
            assertEquals(2, controller.uiState.value.agentReviewSession?.items?.size)
            controller.agentImport.dismissReview()
            awaitUntil { controller.uiState.value.agentReviewSession == null }

            val imgs = listOf(
                IncomingImagePayload("bill_1.png", "image/png", byteArrayOf(1, 2, 3)),
                IncomingImagePayload("bill_2.png", "image/png", byteArrayOf(4, 5, 6))
            )
            bridge.incomingFlow.value = IncomingImportPayload.SharedImages(21L, imgs, nowMs)
            awaitUntil { controller.uiState.value.pendingSharedImageNames.size == 2 }
            assertEquals(2, controller.agentImport.pendingSharedImagesSnapshot().size)

            controller.agentImport.clearPendingSharedImages()
            awaitUntil { controller.uiState.value.pendingSharedImageNames.isEmpty() }
            assertTrue(controller.agentImport.pendingSharedImagesSnapshot().isEmpty())

            bridge.incomingFlow.value = IncomingImportPayload.RejectedShare(22L, "分享文本超出 2MB 上限", nowMs)
            awaitUntil { controller.uiState.value.toast?.text == "分享文本超出 2MB 上限" }
        } finally {
            scope.cancel()
            db.close()
        }
    }
}
