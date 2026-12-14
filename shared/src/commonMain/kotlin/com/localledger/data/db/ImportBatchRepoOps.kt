package com.localledger.data.db

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import com.localledger.domain.engine.DedupCandidate
import com.localledger.domain.engine.DedupEngine
import com.localledger.domain.engine.DedupResult
import com.localledger.domain.engine.MatchAttribution
import com.localledger.domain.engine.SmartFillEngine
import com.localledger.domain.engine.SmartFillInput
import com.localledger.domain.model.Account
import com.localledger.domain.model.AccountType
import com.localledger.domain.model.BatchStatus
import com.localledger.domain.model.ImportBatch
import com.localledger.domain.model.Transaction
import com.localledger.domain.model.TxSource
import com.localledger.domain.model.TxType
import com.localledger.domain.protocol.CsvImporter
import com.localledger.domain.util.MoneyCents
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.TimeZone
import kotlin.random.Random

internal class ImportBatchRepoOps(
    private val db: AppDatabase,
    private val txOps: TransactionRepoOps
) {
    private val accountDao = db.accountDao()
    private val categoryDao = db.categoryDao()
    private val importBatchDao = db.importBatchDao()
    private val txDao = db.transactionDao()
    private val ruleDao = db.ruleDao()
    private val memoryDao = db.memoryDao()

    suspend fun getImportBatch(batchId: String): ImportBatch? =
        importBatchDao.getById(batchId)?.toDomain()

    fun observeImportBatches(): Flow<List<ImportBatch>> =
        importBatchDao.observeAll().map { list -> list.map { it.toDomain() } }

    suspend fun commitImportBatch(
        batch: ImportBatch,
        transactions: List<Transaction>,
        learnMemory: Boolean = true
    ): ImportBatch {
        val preparedTxs = transactions.map { tx ->
            txOps.normalizeAndHash(tx.copy(importBatchId = batch.id)).also { txOps.validateTransaction(it) }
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
                        txOps.accumulateDeltas(netDeltas, tx, sign = +1)
                    }
                    txOps.applyDeltas(netDeltas, batch.createdAtEpochMs)

                    if (learnMemory) {
                        for (tx in preparedTxs) {
                            txOps.learnMemoriesForTx(tx, batch.createdAtEpochMs)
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
                        txOps.accumulateDeltas(inverseDeltas, tx, sign = -1)
                    }
                    txOps.applyDeltas(inverseDeltas, nowEpochMs)
                    txDao.softDeleteByBatchId(batchId, nowEpochMs)
                }
                importBatchDao.updateStatus(batchId, BatchStatus.ROLLED_BACK.wire)
                activeTxs.size
            }
        }
    }

    suspend fun exportCsvText(): String {
        val txs = txDao.getAllActive().map { it.toDomain() }
        val catNames = categoryDao.getAll().associate { it.id to it.name }
        val accNames = accountDao.getAll().associate { it.id to it.name }
        val sb = StringBuilder("\uFEFF")
        sb.appendLine("日期,时间,类型,金额(元),分类,账户,转入账户,商户,备注,计入统计,来源")
        for (tx in txs) {
            val typeName = when (tx.txType) {
                TxType.EXPENSE -> "支出"
                TxType.INCOME -> "收入"
                TxType.TRANSFER -> "内部转账"
            }
            val row = listOf(
                tx.occurredDate,
                tx.occurredTime,
                typeName,
                MoneyCents.formatYuan(tx.amountCents),
                tx.categoryId?.let { catNames[it] } ?: "",
                accNames[tx.accountId] ?: tx.accountId,
                tx.toAccountId?.let { accNames[it] } ?: "",
                tx.merchantRaw,
                tx.note,
                if (tx.includeInStats) "是" else "否",
                tx.source.wire
            ).joinToString(",") { escapeCsvField(it) }
            sb.appendLine(row)
        }
        return sb.toString()
    }

    suspend fun importCsvContent(
        csvText: String,
        nowEpochMs: Long,
        timeZone: TimeZone = TimeZone.currentSystemDefault()
    ): CsvImportSummary {
        val parsed = CsvImporter.parse(csvText, timeZone)
        if (parsed.items.isEmpty()) {
            return CsvImportSummary(
                source = parsed.source,
                total = 0,
                imported = 0,
                duplicates = 0,
                skipped = parsed.skippedInvalidRows,
                batchId = null
            )
        }

        val accounts = accountDao.getAll().map { it.toDomain() }
        val activeAccounts = accounts.filter { !it.archived }
        val defaultAccId = activeAccounts.firstOrNull { it.isDefault }?.id ?: activeAccounts.first().id
        val rules = ruleDao.getAllOrdered().map { it.toDomain() }
        val memories = memoryDao.getAll().map { it.toDomain() }
        val existingHashes = txDao.getAllActive().map { it.dedupHash }.toMutableSet()

        val batchId = "batch_csv_${nowEpochMs}_${Random.nextInt(1000, 9999)}"
        val toInsert = mutableListOf<Transaction>()
        var duplicateCount = 0

        for ((idx, item) in parsed.items.withIndex()) {
            val hour = item.occurredTime.substringBefore(':').toIntOrNull()
            val fill = SmartFillEngine.evaluate(
                input = SmartFillInput(
                    merchantRaw = item.merchantRaw,
                    note = item.note,
                    amountCents = item.amountCents,
                    txTypeHint = item.txType,
                    occurredHour = hour,
                    entrySource = item.source
                ),
                rules = rules,
                memories = memories,
                defaultAccountId = defaultAccId
            )

            val matchedHintAccountId = matchAccountByHint(item.paymentChannelHint, activeAccounts)
            val resolvedAccountId = when (fill.accountAttribution) {
                is MatchAttribution.Rule,
                is MatchAttribution.PinnedMemory -> fill.accountId ?: matchedHintAccountId ?: defaultAccId
                else -> matchedHintAccountId ?: fill.accountId ?: defaultAccId
            }

            val rawId = "tx_csv_${nowEpochMs}_${idx}_${Random.nextInt(100, 999)}"
            val candidate = txOps.normalizeAndHash(
                Transaction(
                    id = rawId,
                    occurredAtEpochMs = item.occurredAtEpochMs,
                    occurredDate = item.occurredDate,
                    occurredMonth = item.occurredDate.take(7),
                    occurredTime = item.occurredTime,
                    txType = item.txType,
                    amountCents = item.amountCents,
                    accountId = resolvedAccountId,
                    categoryId = fill.categoryId,
                    merchantRaw = item.merchantRaw,
                    merchantNorm = item.merchantNorm,
                    note = fill.suggestedNote ?: item.note,
                    includeInStats = item.includeInStats && fill.includeInStats,
                    source = item.source,
                    importBatchId = batchId,
                    matchedBy = fill.primaryAttribution.toWire(),
                    dedupHash = "",
                    createdAtEpochMs = nowEpochMs,
                    updatedAtEpochMs = nowEpochMs
                )
            )

            if (candidate.dedupHash in existingHashes) {
                duplicateCount++
                continue
            }

            val windowCandidates = txDao.findFuzzyCandidates(
                txType = candidate.txType.wire,
                amountCents = candidate.amountCents,
                startEpochMs = candidate.occurredAtEpochMs - DedupEngine.FUZZY_WINDOW_MS,
                endEpochMs = candidate.occurredAtEpochMs + DedupEngine.FUZZY_WINDOW_MS
            ).map { it.toDomain() }

            val dedup = DedupEngine.checkDuplicate(
                candidate = DedupCandidate(
                    occurredAtEpochMs = candidate.occurredAtEpochMs,
                    occurredDate = candidate.occurredDate,
                    occurredTime = candidate.occurredTime,
                    txType = candidate.txType,
                    amountCents = candidate.amountCents,
                    merchantNorm = candidate.merchantNorm
                ),
                exactMatchTxId = null,
                fuzzyWindowTransactions = windowCandidates
            )
            if (dedup !is DedupResult.Unique) {
                duplicateCount++
                continue
            }

            existingHashes += candidate.dedupHash
            toInsert += candidate
        }

        if (toInsert.isNotEmpty()) {
            commitImportBatch(
                batch = ImportBatch(
                    id = batchId,
                    sourceType = parsed.source.wire,
                    agentName = if (parsed.source == TxSource.ALIPAY_CSV) "支付宝CSV" else "微信支付CSV",
                    totalCount = parsed.items.size,
                    importedCount = toInsert.size,
                    duplicateCount = duplicateCount,
                    skippedCount = parsed.skippedInvalidRows,
                    status = BatchStatus.COMMITTED,
                    createdAtEpochMs = nowEpochMs
                ),
                transactions = toInsert,
                learnMemory = true
            )
        }

        return CsvImportSummary(
            source = parsed.source,
            total = parsed.items.size,
            imported = toInsert.size,
            duplicates = duplicateCount,
            skipped = parsed.skippedInvalidRows,
            batchId = batchId.takeIf { toInsert.isNotEmpty() }
        )
    }

    internal fun matchAccountByHint(hint: String?, accounts: List<Account>): String? {
        if (hint.isNullOrBlank()) return null
        val normalized = hint.trim()
        accounts.firstOrNull { normalized.contains(it.name, ignoreCase = true) || it.name.contains(normalized, ignoreCase = true) }
            ?.let { return it.id }
        return when {
            normalized.contains("信用卡") || normalized.contains("招行") ->
                accounts.firstOrNull { it.accountType == AccountType.CREDIT_CARD }?.id
            normalized.contains("花呗") || normalized.contains("支付宝") || normalized.contains("余额宝") ->
                accounts.firstOrNull { it.accountType == AccountType.ALIPAY }?.id
            normalized.contains("零钱") || normalized.contains("微信") ->
                accounts.firstOrNull { it.accountType == AccountType.WECHAT }?.id
            normalized.contains("储蓄") || normalized.contains("借记") ->
                accounts.firstOrNull { it.accountType == AccountType.DEBIT_CARD }?.id
            else -> null
        }
    }

    private fun escapeCsvField(value: String): String {
        val safe = value.replace("\r", " ").replace("\n", " ")
        return if (safe.contains(',') || safe.contains('"')) {
            "\"${safe.replace("\"", "\"\"")}\""
        } else {
            safe
        }
    }
}
