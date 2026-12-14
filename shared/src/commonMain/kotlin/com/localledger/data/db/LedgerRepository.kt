package com.localledger.data.db

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import com.localledger.domain.engine.DedupEngine
import com.localledger.domain.engine.MatchAttribution
import com.localledger.domain.engine.MemoryLearner
import com.localledger.domain.engine.MerchantNormalizer
import com.localledger.domain.engine.SmartFillEngine
import com.localledger.domain.engine.SmartFillInput
import com.localledger.domain.model.Account
import com.localledger.domain.model.AccountType
import com.localledger.domain.model.BatchStatus
import com.localledger.domain.model.Category
import com.localledger.domain.model.ImportBatch
import com.localledger.domain.model.Rule
import com.localledger.domain.model.RuleMatchField
import com.localledger.domain.model.RuleMatchType
import com.localledger.domain.model.Transaction
import com.localledger.domain.model.TxType

object DefaultSeedData {
    fun defaultAccounts(nowEpochMs: Long): List<Account> = listOf(
        Account(
            id = "acc_wechat",
            name = "微信零钱",
            accountType = AccountType.WECHAT,
            isDefault = true,
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs
        ),
        Account(
            id = "acc_alipay",
            name = "支付宝",
            accountType = AccountType.ALIPAY,
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs
        ),
        Account(
            id = "acc_cmb_credit",
            name = "招行信用卡",
            accountType = AccountType.CREDIT_CARD,
            billingDay = 5,
            dueDay = 23,
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs
        ),
        Account(
            id = "acc_salary_debit",
            name = "工资储蓄卡",
            accountType = AccountType.DEBIT_CARD,
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs
        ),
        Account(
            id = "acc_transit",
            name = "惠州通交通卡",
            accountType = AccountType.TRANSIT,
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs
        )
    )

    fun defaultCategories(): List<Category> = listOf(
        Category(id = "cat_food", name = "餐饮", icon = "🍜", colorHex = "#2EAE67", txType = TxType.EXPENSE, sortOrder = 1, isSystem = true),
        Category(id = "cat_transport", name = "交通", icon = "🚇", colorHex = "#3B82F6", txType = TxType.EXPENSE, sortOrder = 2, isSystem = true),
        Category(id = "cat_shopping", name = "购物", icon = "🛍️", colorHex = "#F59E0B", txType = TxType.EXPENSE, sortOrder = 3, isSystem = true),
        Category(id = "cat_bills", name = "生活缴费", icon = "⚡", colorHex = "#8B5CF6", txType = TxType.EXPENSE, sortOrder = 4, isSystem = true),
        Category(id = "cat_service", name = "服务", icon = "🧾", colorHex = "#06B6D4", txType = TxType.EXPENSE, sortOrder = 5, isSystem = true),
        Category(id = "cat_fun", name = "娱乐", icon = "🎮", colorHex = "#EC4899", txType = TxType.EXPENSE, sortOrder = 6, isSystem = true),
        Category(id = "cat_transfer", name = "转账", icon = "🔁", colorHex = "#64748B", txType = TxType.EXPENSE, sortOrder = 7, isSystem = true),
        Category(id = "cat_other_exp", name = "其他", icon = "📦", colorHex = "#94A3B8", txType = TxType.EXPENSE, sortOrder = 8, isSystem = true),
        Category(id = "cat_salary", name = "工资", icon = "💰", colorHex = "#10B981", txType = TxType.INCOME, sortOrder = 9, isSystem = true),
        Category(id = "cat_side", name = "兼职", icon = "💼", colorHex = "#14B8A6", txType = TxType.INCOME, sortOrder = 10, isSystem = true),
        Category(id = "cat_redpacket", name = "红包转账", icon = "🧧", colorHex = "#EF4444", txType = TxType.INCOME, sortOrder = 11, isSystem = true),
        Category(id = "cat_other_inc", name = "其他入账", icon = "✨", colorHex = "#64748B", txType = TxType.INCOME, sortOrder = 12, isSystem = true)
    )

    fun defaultRules(): List<Rule> = listOf(
        Rule(
            id = "rule_meituan",
            name = "美团外卖餐饮识别",
            priority = 1,
            matchField = RuleMatchField.ANY,
            matchType = RuleMatchType.CONTAINS,
            pattern = "美团",
            maxAmountCents = 6_000L,
            targetCategoryId = "cat_food",
            setIncludeInStats = true
        ),
        Rule(
            id = "rule_transit",
            name = "公交地铁卡识别",
            priority = 2,
            matchField = RuleMatchField.ANY,
            matchType = RuleMatchType.REGEX,
            pattern = "惠州通|地铁|公交|滴滴|高德打车",
            targetCategoryId = "cat_transport",
            targetAccountId = "acc_transit",
            setIncludeInStats = true
        ),
        Rule(
            id = "rule_ecommerce",
            name = "电商购物识别",
            priority = 3,
            matchField = RuleMatchField.ANY,
            matchType = RuleMatchType.REGEX,
            pattern = "唯品会|淘宝|京东|拼多多|天猫",
            targetCategoryId = "cat_shopping",
            setIncludeInStats = true
        ),
        Rule(
            id = "rule_big_transfer",
            name = "大额转账不计入消费",
            priority = 4,
            matchField = RuleMatchField.ANY,
            matchType = RuleMatchType.REGEX,
            pattern = "转账|红包|还款|信用卡",
            minAmountCents = 20_000L,
            targetCategoryId = "cat_transfer",
            setIncludeInStats = false,
            customNote = "内部/大额资金流转"
        )
    )
}

/**
 * ACID transactional repository coordinating Room 6-table persistence,
 * account balance consistency, import batch rollback, and memory learning.
 */
class LedgerRepository(private val db: AppDatabase) {
    private val accountDao = db.accountDao()
    private val categoryDao = db.categoryDao()
    private val importBatchDao = db.importBatchDao()
    private val txDao = db.transactionDao()
    private val ruleDao = db.ruleDao()
    private val memoryDao = db.memoryDao()

    suspend fun seedDefaultsIfEmpty(nowEpochMs: Long) {
        db.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                if (accountDao.countAll() == 0) {
                    accountDao.insertAllIgnore(DefaultSeedData.defaultAccounts(nowEpochMs).map { it.toEntity() })
                }
                if (categoryDao.countAll() == 0) {
                    categoryDao.insertAllIgnore(DefaultSeedData.defaultCategories().map { it.toEntity() })
                }
                if (ruleDao.countAll() == 0) {
                    ruleDao.insertAllIgnore(DefaultSeedData.defaultRules().map { it.toEntity() })
                }
            }
        }
    }

    suspend fun createTransaction(tx: Transaction, learnMemory: Boolean = true): Transaction {
        val prepared = normalizeAndHash(tx)
        validateTransaction(prepared)

        db.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                txDao.insert(prepared.toEntity())
                applyDeltas(computeBalanceDeltas(prepared, sign = +1), prepared.updatedAtEpochMs)
                if (learnMemory) {
                    learnMemoriesForTx(prepared, prepared.updatedAtEpochMs)
                }
            }
        }
        return prepared
    }

    suspend fun updateTransaction(updated: Transaction, learnMemory: Boolean = true): Transaction {
        val prepared = normalizeAndHash(updated)
        validateTransaction(prepared)

        db.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val existing = txDao.getById(prepared.id)?.toDomain()
                    ?: error("Transaction '${prepared.id}' does not exist")
                require(existing.deletedAtEpochMs == null) {
                    "Cannot update soft-deleted transaction '${prepared.id}'"
                }

                val deltas = mutableMapOf<String, Long>()
                accumulateDeltas(deltas, existing, sign = -1)
                accumulateDeltas(deltas, prepared, sign = +1)

                txDao.update(prepared.toEntity())
                applyDeltas(deltas, prepared.updatedAtEpochMs)

                if (learnMemory) {
                    learnMemoriesForTx(prepared, prepared.updatedAtEpochMs)
                }
            }
        }
        return prepared
    }

    suspend fun softDeleteTransaction(txId: String, nowEpochMs: Long): Boolean {
        return db.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val existing = txDao.getById(txId)?.toDomain() ?: return@immediateTransaction false
                if (existing.deletedAtEpochMs != null) return@immediateTransaction false

                val affected = txDao.softDeleteById(txId, nowEpochMs)
                if (affected == 0) return@immediateTransaction false

                applyDeltas(computeBalanceDeltas(existing, sign = -1), nowEpochMs)
                true
            }
        }
    }

    suspend fun commitImportBatch(
        batch: ImportBatch,
        transactions: List<Transaction>,
        learnMemory: Boolean = true
    ): ImportBatch {
        val preparedTxs = transactions.map { tx ->
            normalizeAndHash(tx.copy(importBatchId = batch.id)).also { validateTransaction(it) }
        }
        val committedBatch = batch.copy(
            importedCount = preparedTxs.size,
            status = BatchStatus.COMMITTED
        )

        db.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                importBatchDao.insert(committedBatch.toEntity())
                if (preparedTxs.isNotEmpty()) {
                    txDao.insertAll(preparedTxs.map { it.toEntity() })
                    val netDeltas = mutableMapOf<String, Long>()
                    for (tx in preparedTxs) {
                        accumulateDeltas(netDeltas, tx, sign = +1)
                    }
                    applyDeltas(netDeltas, batch.createdAtEpochMs)

                    if (learnMemory) {
                        for (tx in preparedTxs) {
                            learnMemoriesForTx(tx, batch.createdAtEpochMs)
                        }
                    }
                }
            }
        }
        return committedBatch
    }

    suspend fun rollbackImportBatch(batchId: String, nowEpochMs: Long): Int {
        return db.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val batch = importBatchDao.getById(batchId) ?: return@immediateTransaction 0
                if (batch.status == BatchStatus.ROLLED_BACK.wire) return@immediateTransaction 0

                val activeTxs = txDao.getActiveByBatchId(batchId).map { it.toDomain() }
                if (activeTxs.isNotEmpty()) {
                    val inverseDeltas = mutableMapOf<String, Long>()
                    for (tx in activeTxs) {
                        accumulateDeltas(inverseDeltas, tx, sign = -1)
                    }
                    applyDeltas(inverseDeltas, nowEpochMs)
                    txDao.softDeleteByBatchId(batchId, nowEpochMs)
                }
                importBatchDao.updateStatus(batchId, BatchStatus.ROLLED_BACK.wire)
                activeTxs.size
            }
        }
    }

    suspend fun reapplyAllRules(nowEpochMs: Long): Int {
        return db.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val rules = ruleDao.getAllOrdered().map { it.toDomain() }
                val memories = memoryDao.getAll().map { it.toDomain() }
                val defaultAccId = accountDao.getAll().firstOrNull { it.isDefault == 1 }?.id
                val activeTxs = txDao.getAllActive().map { it.toDomain() }

                var updatedCount = 0
                for (tx in activeTxs) {
                    if (tx.txType == TxType.TRANSFER) continue
                    val hour = tx.occurredTime.substringBefore(':').toIntOrNull()
                    val eval = SmartFillEngine.evaluate(
                        input = SmartFillInput(
                            merchantRaw = tx.merchantRaw,
                            note = tx.note,
                            amountCents = tx.amountCents,
                            txTypeHint = tx.txType,
                            occurredHour = hour,
                            entrySource = tx.source
                        ),
                        rules = rules,
                        memories = memories,
                        defaultAccountId = defaultAccId
                    )
                    if (eval.primaryAttribution is MatchAttribution.Rule) {
                        val newCat = eval.categoryId ?: tx.categoryId
                        val newStats = eval.includeInStats
                        val newAttr = eval.primaryAttribution.toWire()
                        if (newCat != tx.categoryId || newStats != tx.includeInStats || newAttr != tx.matchedBy) {
                            txDao.update(
                                tx.copy(
                                    categoryId = newCat,
                                    includeInStats = newStats,
                                    matchedBy = newAttr,
                                    updatedAtEpochMs = nowEpochMs
                                ).toEntity()
                            )
                            updatedCount++
                        }
                    }
                }
                updatedCount
            }
        }
    }

    suspend fun getAccount(accountId: String): Account? = accountDao.getById(accountId)?.toDomain()
    suspend fun getAllAccounts(): List<Account> = accountDao.getAll().map { it.toDomain() }
    suspend fun getAllActiveTransactions(): List<Transaction> = txDao.getAllActive().map { it.toDomain() }
    suspend fun getImportBatch(batchId: String): ImportBatch? = importBatchDao.getById(batchId)?.toDomain()

    private suspend fun learnMemoriesForTx(tx: Transaction, nowEpochMs: Long) {
        if (tx.txType == TxType.TRANSFER) return
        val keys = buildList {
            if (tx.merchantNorm.isNotEmpty()) add(tx.merchantNorm)
            add("source:${tx.source.wire}")
        }
        val existing = memoryDao.getByMatchKeys(keys).map { it.toDomain() }
        val updated = MemoryLearner.computeUpdatedProfiles(existing, tx, nowEpochMs)
        if (updated.isNotEmpty()) {
            memoryDao.upsertAll(updated.map { it.toEntity() })
        }
    }

    private suspend fun applyDeltas(deltas: Map<String, Long>, updatedAtEpochMs: Long) {
        for ((accountId, delta) in deltas) {
            if (delta != 0L) {
                val updatedRows = accountDao.adjustBalance(accountId, delta, updatedAtEpochMs)
                require(updatedRows == 1) { "Account '$accountId' not found when adjusting balance" }
            }
        }
    }

    private fun computeBalanceDeltas(tx: Transaction, sign: Int): Map<String, Long> {
        val deltas = mutableMapOf<String, Long>()
        accumulateDeltas(deltas, tx, sign)
        return deltas
    }

    private fun accumulateDeltas(deltas: MutableMap<String, Long>, tx: Transaction, sign: Int) {
        val signedAmt = tx.amountCents * sign.toLong()
        when (tx.txType) {
            TxType.EXPENSE -> {
                deltas[tx.accountId] = (deltas[tx.accountId] ?: 0L) - signedAmt
            }
            TxType.INCOME -> {
                deltas[tx.accountId] = (deltas[tx.accountId] ?: 0L) + signedAmt
            }
            TxType.TRANSFER -> {
                val targetId = requireNotNull(tx.toAccountId) { "Transfer transaction missing toAccountId" }
                deltas[tx.accountId] = (deltas[tx.accountId] ?: 0L) - signedAmt
                deltas[targetId] = (deltas[targetId] ?: 0L) + signedAmt
            }
        }
    }

    private fun normalizeAndHash(tx: Transaction): Transaction {
        val norm = tx.merchantNorm.ifBlank { MerchantNormalizer.normalize(tx.merchantRaw) }
        val month = if (tx.occurredMonth.isNotBlank()) tx.occurredMonth else tx.occurredDate.take(7)
        val hash = tx.dedupHash.ifBlank {
            DedupEngine.computeExactHash(
                occurredDate = tx.occurredDate,
                occurredTime = tx.occurredTime,
                txType = tx.txType,
                amountCents = tx.amountCents,
                merchantNorm = norm
            )
        }
        return tx.copy(merchantNorm = norm, occurredMonth = month, dedupHash = hash)
    }

    private fun validateTransaction(tx: Transaction) {
        require(tx.amountCents > 0L) { "Transaction amountCents must be positive, was ${tx.amountCents}" }
        if (tx.txType == TxType.TRANSFER) {
            require(!tx.toAccountId.isNullOrBlank()) { "Transfer must specify toAccountId" }
            require(tx.toAccountId != tx.accountId) { "Transfer source and destination account must differ" }
        }
    }
}
