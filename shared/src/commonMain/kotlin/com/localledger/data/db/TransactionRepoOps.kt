package com.localledger.data.db

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import com.localledger.domain.engine.DedupCandidate
import com.localledger.domain.engine.DedupEngine
import com.localledger.domain.engine.DedupResult
import com.localledger.domain.engine.MemoryLearner
import com.localledger.domain.engine.MerchantNormalizer
import com.localledger.domain.model.Transaction
import com.localledger.domain.model.TxType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal class TransactionRepoOps(private val db: AppDatabase) {
    private val accountDao = db.accountDao()
    private val txDao = db.transactionDao()
    private val memoryDao = db.memoryDao()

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

    suspend fun getAllActiveTransactions(): List<Transaction> =
        txDao.getAllActive().map { it.toDomain() }

    fun observeTransactionsByMonth(month: String): Flow<List<Transaction>> =
        txDao.observeByMonth(month).map { list -> list.map { it.toDomain() } }

    fun observeDistinctMonths(): Flow<List<String>> = txDao.observeDistinctMonths()

    suspend fun checkDuplicate(tx: Transaction): DedupResult {
        val prepared = normalizeAndHash(tx)
        val exactMatchId = txDao.findActiveIdByDedupHash(prepared.dedupHash)
        if (exactMatchId != null) return DedupResult.ExactDuplicate(exactMatchId)

        val candidates = txDao.findFuzzyCandidates(
            txType = prepared.txType.wire,
            amountCents = prepared.amountCents,
            startEpochMs = prepared.occurredAtEpochMs - DedupEngine.FUZZY_WINDOW_MS,
            endEpochMs = prepared.occurredAtEpochMs + DedupEngine.FUZZY_WINDOW_MS
        ).map { it.toDomain() }
        return DedupEngine.checkDuplicate(
            candidate = DedupCandidate(
                occurredAtEpochMs = prepared.occurredAtEpochMs,
                occurredDate = prepared.occurredDate,
                occurredTime = prepared.occurredTime,
                txType = prepared.txType,
                amountCents = prepared.amountCents,
                merchantNorm = prepared.merchantNorm
            ),
            exactMatchTxId = null,
            fuzzyWindowTransactions = candidates
        )
    }

    internal suspend fun learnMemoriesForTx(tx: Transaction, nowEpochMs: Long) {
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

    internal suspend fun applyDeltas(deltas: Map<String, Long>, updatedAtEpochMs: Long) {
        for ((accountId, delta) in deltas) {
            if (delta != 0L) {
                val updatedRows = accountDao.adjustBalance(accountId, delta, updatedAtEpochMs)
                require(updatedRows == 1) { "Account '$accountId' not found when adjusting balance" }
            }
        }
    }

    internal fun computeBalanceDeltas(tx: Transaction, sign: Int): Map<String, Long> {
        val deltas = mutableMapOf<String, Long>()
        accumulateDeltas(deltas, tx, sign)
        return deltas
    }

    internal fun accumulateDeltas(deltas: MutableMap<String, Long>, tx: Transaction, sign: Int) {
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

    internal fun normalizeAndHash(tx: Transaction): Transaction {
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

    internal fun validateTransaction(tx: Transaction) {
        require(tx.amountCents > 0L) { "Transaction amountCents must be positive, was ${tx.amountCents}" }
        if (tx.txType == TxType.TRANSFER) {
            require(!tx.toAccountId.isNullOrBlank()) { "Transfer must specify toAccountId" }
            require(tx.toAccountId != tx.accountId) { "Transfer source and destination account must differ" }
        }
    }
}
