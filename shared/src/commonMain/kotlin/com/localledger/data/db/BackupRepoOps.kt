package com.localledger.data.db

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import com.localledger.data.backup.LedgerBackupSnapshot
import com.localledger.data.backup.MigrationCodec.toBackup
import com.localledger.data.backup.MigrationCodec.toDomain
import com.localledger.domain.model.Account
import com.localledger.domain.model.BatchStatus
import com.localledger.domain.model.Category
import com.localledger.domain.model.ImportBatch
import com.localledger.domain.model.MemoryProfile
import com.localledger.domain.model.Rule
import com.localledger.domain.model.Transaction
import kotlin.random.Random

internal class BackupRepoOps(
    private val db: AppDatabase,
    private val txOps: TransactionRepoOps
) {
    private val accountDao = db.accountDao()
    private val categoryDao = db.categoryDao()
    private val importBatchDao = db.importBatchDao()
    private val txDao = db.transactionDao()
    private val ruleDao = db.ruleDao()
    private val memoryDao = db.memoryDao()

    suspend fun exportBackupSnapshot(nowEpochMs: Long): LedgerBackupSnapshot {
        val accounts = accountDao.getAll().map { it.toDomain().toBackup() }
        val categories = categoryDao.getAll().map { it.toDomain().toBackup() }
        val rules = ruleDao.getAllOrdered().map { it.toDomain().toBackup() }
        val memories = memoryDao.getAll().map { it.toDomain().toBackup() }
        val batches = importBatchDao.getAll().map { it.toDomain().toBackup() }
        val txs = txDao.getAllActive().map { it.toDomain().toBackup() }
        return LedgerBackupSnapshot(
            formatVersion = 2,
            exportedAtEpochMs = nowEpochMs,
            accounts = accounts,
            categories = categories,
            rules = rules,
            memoryProfiles = memories,
            importBatches = batches,
            transactions = txs
        )
    }

    suspend fun restoreBackupSnapshot(
        snapshot: LedgerBackupSnapshot,
        replaceExisting: Boolean,
        nowEpochMs: Long
    ): BackupRestoreSummary {
        return db.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val restoredAccounts = snapshot.accounts.map { it.toDomain() }
                    .ifEmpty { DefaultSeedData.defaultAccounts(nowEpochMs) }
                val restoredCategories = snapshot.categories.map { it.toDomain() }
                val restoredRules = snapshot.rules.map { it.toDomain() }
                val restoredMemories = snapshot.memoryProfiles.map { it.toDomain() }
                val restoredBatches = snapshot.importBatches.map { it.toDomain() }
                val restoredTxs = snapshot.transactions.map { txOps.normalizeAndHash(it.toDomain()) }
                    .filter { it.deletedAtEpochMs == null && it.amountCents > 0L }

                if (replaceExisting) {
                    replaceAllFromSnapshot(
                        restoredAccounts = restoredAccounts,
                        restoredCategories = restoredCategories,
                        restoredRules = restoredRules,
                        restoredMemories = restoredMemories,
                        restoredBatches = restoredBatches,
                        restoredTxs = restoredTxs
                    )
                } else {
                    mergeFromSnapshot(
                        restoredAccounts = restoredAccounts,
                        restoredCategories = restoredCategories,
                        restoredRules = restoredRules,
                        restoredMemories = restoredMemories,
                        restoredTxs = restoredTxs,
                        nowEpochMs = nowEpochMs
                    )
                }
            }
        }
    }

    private suspend fun replaceAllFromSnapshot(
        restoredAccounts: List<Account>,
        restoredCategories: List<Category>,
        restoredRules: List<Rule>,
        restoredMemories: List<MemoryProfile>,
        restoredBatches: List<ImportBatch>,
        restoredTxs: List<Transaction>
    ): BackupRestoreSummary {
        txDao.deleteAll()
        importBatchDao.deleteAll()
        memoryDao.deleteAll()
        ruleDao.deleteAll()
        categoryDao.deleteAll()
        accountDao.deleteAll()

        val validCatIds = restoredCategories.map { it.id }.toMutableSet()
        val accountsToInsert = if (
            restoredTxs.isNotEmpty() &&
            restoredAccounts.all { it.currentBalanceCents == 0L && it.initialBalanceCents == 0L }
        ) {
            // V1 upgrade snapshots start with 0 balances; recompute from imported transactions.
            val netDeltas = mutableMapOf<String, Long>()
            val knownAccountIds = restoredAccounts.map { it.id }.toSet()
            val fallbackId = restoredAccounts.firstOrNull { it.isDefault }?.id ?: restoredAccounts.first().id
            for (tx in restoredTxs) {
                val fixedTx = if (tx.accountId in knownAccountIds) tx else tx.copy(accountId = fallbackId)
                txOps.accumulateDeltas(netDeltas, fixedTx, sign = +1)
            }
            restoredAccounts.map { acc ->
                acc.copy(currentBalanceCents = acc.initialBalanceCents + (netDeltas[acc.id] ?: 0L))
            }
        } else {
            restoredAccounts
        }
        return finishReplaceAll(accountsToInsert, restoredCategories, restoredRules, restoredMemories, restoredBatches, restoredTxs, validCatIds)
    }

    private suspend fun finishReplaceAll(
        accountsToInsert: List<Account>,
        restoredCategories: List<Category>,
        restoredRules: List<Rule>,
        restoredMemories: List<MemoryProfile>,
        restoredBatches: List<ImportBatch>,
        restoredTxs: List<Transaction>,
        validCatIds: MutableSet<String>
    ): BackupRestoreSummary {
        accountDao.insertAllIgnore(accountsToInsert.map { it.toEntity() })
        if (restoredCategories.isNotEmpty()) {
            categoryDao.insertAllIgnore(restoredCategories.map { it.toEntity() })
        } else {
            val defaults = DefaultSeedData.defaultCategories()
            categoryDao.insertAllIgnore(defaults.map { it.toEntity() })
            validCatIds += defaults.map { it.id }
        }
        ruleDao.insertAllIgnore(restoredRules.map { it.toEntity() })
        if (restoredMemories.isNotEmpty()) {
            memoryDao.upsertAll(restoredMemories.map { it.toEntity() })
        }
        if (restoredBatches.isNotEmpty()) {
            importBatchDao.insertAllIgnore(restoredBatches.map { it.toEntity() })
        }

        val accountIds = accountsToInsert.map { it.id }.toSet()
        val fallbackAccId = accountsToInsert.firstOrNull { it.isDefault }?.id ?: accountsToInsert.first().id
        val batchIds = restoredBatches.map { it.id }.toSet()
        val txsToInsert = restoredTxs.map { tx ->
            tx.copy(
                accountId = if (tx.accountId in accountIds) tx.accountId else fallbackAccId,
                toAccountId = tx.toAccountId?.takeIf { it in accountIds },
                categoryId = tx.categoryId?.takeIf { it in validCatIds },
                importBatchId = tx.importBatchId?.takeIf { it in batchIds }
            )
        }
        if (txsToInsert.isNotEmpty()) {
            txDao.insertAll(txsToInsert.map { it.toEntity() })
        }

        return BackupRestoreSummary(
            accountsCount = accountsToInsert.size,
            categoriesCount = validCatIds.size,
            rulesCount = restoredRules.size,
            importedTransactions = txsToInsert.size,
            skippedDuplicates = 0,
            replacedAll = true
        )
    }

    private suspend fun mergeFromSnapshot(
        restoredAccounts: List<Account>,
        restoredCategories: List<Category>,
        restoredRules: List<Rule>,
        restoredMemories: List<MemoryProfile>,
        restoredTxs: List<Transaction>,
        nowEpochMs: Long
    ): BackupRestoreSummary {
        if (accountDao.countAll() == 0) {
            accountDao.insertAllIgnore(restoredAccounts.map { it.toEntity() })
        }
        if (restoredCategories.isNotEmpty()) {
            categoryDao.insertAllIgnore(restoredCategories.map { it.toEntity() })
        } else if (categoryDao.countAll() == 0) {
            categoryDao.insertAllIgnore(DefaultSeedData.defaultCategories().map { it.toEntity() })
        }
        if (restoredRules.isNotEmpty()) {
            ruleDao.insertAllIgnore(restoredRules.map { it.toEntity() })
        }
        if (restoredMemories.isNotEmpty()) {
            memoryDao.upsertAll(restoredMemories.map { it.toEntity() })
        }

        val existingAccounts = accountDao.getAll()
        val accountIds = existingAccounts.map { it.id }.toSet()
        val defaultAccId = existingAccounts.firstOrNull { it.archived == 0 && it.isDefault == 1 }?.id
            ?: existingAccounts.first().id
        val validCatIds = categoryDao.getAll().map { it.id }.toSet()

        val existingActive = txDao.getAllActive()
        val existingIds = existingActive.map { it.id }.toSet()
        val existingHashes = existingActive.map { it.dedupHash }.toMutableSet()

        val batchId = "batch_restore_${nowEpochMs}_${Random.nextInt(1000, 9999)}"
        val newTxs = mutableListOf<Transaction>()
        var skippedDup = 0
        for (tx in restoredTxs) {
            if (tx.id in existingIds || tx.dedupHash in existingHashes) {
                skippedDup++
                continue
            }
            existingHashes += tx.dedupHash
            newTxs += tx.copy(
                accountId = if (tx.accountId in accountIds) tx.accountId else defaultAccId,
                toAccountId = tx.toAccountId?.takeIf { it in accountIds },
                categoryId = tx.categoryId?.takeIf { it in validCatIds },
                importBatchId = batchId
            )
        }

        if (newTxs.isNotEmpty()) {
            val batch = ImportBatch(
                id = batchId,
                sourceType = "v1_json",
                agentName = "BackupMerge",
                totalCount = restoredTxs.size,
                importedCount = newTxs.size,
                duplicateCount = skippedDup,
                skippedCount = 0,
                status = BatchStatus.COMMITTED,
                createdAtEpochMs = nowEpochMs
            )
            importBatchDao.insert(batch.toEntity())
            txDao.insertAll(newTxs.map { it.toEntity() })
            val deltas = mutableMapOf<String, Long>()
            for (tx in newTxs) txOps.accumulateDeltas(deltas, tx, sign = +1)
            txOps.applyDeltas(deltas, nowEpochMs)
        }

        return BackupRestoreSummary(
            accountsCount = existingAccounts.size,
            categoriesCount = validCatIds.size,
            rulesCount = restoredRules.size,
            importedTransactions = newTxs.size,
            skippedDuplicates = skippedDup,
            replacedAll = false
        )
    }
}
