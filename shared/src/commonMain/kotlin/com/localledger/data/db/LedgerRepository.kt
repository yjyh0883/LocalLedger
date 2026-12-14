package com.localledger.data.db

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import com.localledger.data.backup.LedgerBackupSnapshot
import com.localledger.domain.engine.DedupResult
import com.localledger.domain.engine.SmartFillInput
import com.localledger.domain.engine.SmartFillResult
import com.localledger.domain.model.Account
import com.localledger.domain.model.Category
import com.localledger.domain.model.ImportBatch
import com.localledger.domain.model.MemoryProfile
import com.localledger.domain.model.Rule
import com.localledger.domain.model.Transaction
import com.localledger.domain.model.TxSource
import com.localledger.domain.protocol.AgentCommitSummary
import com.localledger.domain.protocol.AgentItemError
import com.localledger.domain.protocol.AgentReviewSession
import com.localledger.domain.protocol.ValidatedAgentItem
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.TimeZone

data class CsvImportSummary(
    val source: TxSource,
    val total: Int,
    val imported: Int,
    val duplicates: Int,
    val skipped: Int,
    val batchId: String?
)

data class BackupRestoreSummary(
    val accountsCount: Int,
    val categoriesCount: Int,
    val rulesCount: Int,
    val importedTransactions: Int,
    val skippedDuplicates: Int,
    val replacedAll: Boolean
)

/**
 * ACID transactional repository coordinating Room 6-table persistence,
 * account balance consistency, import batch rollback, and memory learning.
 */
class LedgerRepository(private val db: AppDatabase) {
    private val accountDao = db.accountDao()
    private val categoryDao = db.categoryDao()
    private val ruleDao = db.ruleDao()

    private val txOps = TransactionRepoOps(db)
    private val accountOps = AccountRepoOps(db)
    private val ruleMemoryOps = RuleMemoryRepoOps(db)
    private val importBatchOps = ImportBatchRepoOps(db, txOps)
    private val agentImportOps = AgentImportRepoOps(db, txOps, importBatchOps)
    private val backupOps = BackupRepoOps(db, txOps)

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

    suspend fun createTransaction(tx: Transaction, learnMemory: Boolean = true): Transaction =
        txOps.createTransaction(tx, learnMemory)

    suspend fun updateTransaction(updated: Transaction, learnMemory: Boolean = true): Transaction =
        txOps.updateTransaction(updated, learnMemory)

    suspend fun softDeleteTransaction(txId: String, nowEpochMs: Long): Boolean =
        txOps.softDeleteTransaction(txId, nowEpochMs)

    suspend fun commitImportBatch(
        batch: ImportBatch,
        transactions: List<Transaction>,
        learnMemory: Boolean = true
    ): ImportBatch = importBatchOps.commitImportBatch(batch, transactions, learnMemory)

    suspend fun rollbackImportBatch(batchId: String, nowEpochMs: Long): Int =
        importBatchOps.rollbackImportBatch(batchId, nowEpochMs)

    suspend fun reapplyAllRules(nowEpochMs: Long): Int =
        ruleMemoryOps.reapplyAllRules(nowEpochMs)

    suspend fun getAccount(accountId: String): Account? = accountOps.getAccount(accountId)

    suspend fun getAllAccounts(): List<Account> = accountOps.getAllAccounts()

    suspend fun getAllActiveTransactions(): List<Transaction> = txOps.getAllActiveTransactions()

    suspend fun getImportBatch(batchId: String): ImportBatch? =
        importBatchOps.getImportBatch(batchId)

    fun observeActiveAccounts(): Flow<List<Account>> = accountOps.observeActiveAccounts()

    fun observeAllAccounts(): Flow<List<Account>> = accountOps.observeAllAccounts()

    fun observeCategories(): Flow<List<Category>> = accountOps.observeCategories()

    fun observeRules(): Flow<List<Rule>> = ruleMemoryOps.observeRules()

    fun observeMemories(): Flow<List<MemoryProfile>> = ruleMemoryOps.observeMemories()

    fun observeImportBatches(): Flow<List<ImportBatch>> = importBatchOps.observeImportBatches()

    fun observeTransactionsByMonth(month: String): Flow<List<Transaction>> =
        txOps.observeTransactionsByMonth(month)

    fun observeDistinctMonths(): Flow<List<String>> = txOps.observeDistinctMonths()

    suspend fun upsertAccount(account: Account) = accountOps.upsertAccount(account)

    suspend fun setAccountArchived(accountId: String, archived: Boolean, nowEpochMs: Long) =
        accountOps.setAccountArchived(accountId, archived, nowEpochMs)

    suspend fun upsertCategory(category: Category) = accountOps.upsertCategory(category)

    suspend fun upsertRule(rule: Rule) = ruleMemoryOps.upsertRule(rule)

    suspend fun deleteRule(ruleId: String) = ruleMemoryOps.deleteRule(ruleId)

    suspend fun setRuleEnabled(ruleId: String, enabled: Boolean) =
        ruleMemoryOps.setRuleEnabled(ruleId, enabled)

    suspend fun swapRulePriority(ruleA: Rule, ruleB: Rule) =
        ruleMemoryOps.swapRulePriority(ruleA, ruleB)

    suspend fun setMemoryPinned(memoryId: String, pinned: Boolean) =
        ruleMemoryOps.setMemoryPinned(memoryId, pinned)

    suspend fun deleteMemory(memoryId: String) = ruleMemoryOps.deleteMemory(memoryId)

    suspend fun evaluateSmartFill(input: SmartFillInput): SmartFillResult =
        ruleMemoryOps.evaluateSmartFill(input)

    suspend fun checkDuplicate(tx: Transaction): DedupResult = txOps.checkDuplicate(tx)

    suspend fun exportBackupSnapshot(nowEpochMs: Long): LedgerBackupSnapshot =
        backupOps.exportBackupSnapshot(nowEpochMs)

    suspend fun restoreBackupSnapshot(
        snapshot: LedgerBackupSnapshot,
        replaceExisting: Boolean,
        nowEpochMs: Long
    ): BackupRestoreSummary = backupOps.restoreBackupSnapshot(snapshot, replaceExisting, nowEpochMs)

    suspend fun importCsvContent(
        csvText: String,
        nowEpochMs: Long,
        timeZone: TimeZone = TimeZone.currentSystemDefault()
    ): CsvImportSummary = importBatchOps.importCsvContent(csvText, nowEpochMs, timeZone)

    suspend fun exportCsvText(): String = importBatchOps.exportCsvText()

    suspend fun prepareAgentJsonReview(
        rawJson: String,
        fallbackYear: Int,
        nowEpochMs: Long,
        timeZone: TimeZone = TimeZone.currentSystemDefault(),
        source: TxSource = TxSource.AGENT_JSON
    ): AgentReviewSession = agentImportOps.prepareAgentJsonReview(
        rawJson, fallbackYear, nowEpochMs, timeZone, source
    )

    suspend fun prepareValidatedItemsReview(
        items: List<ValidatedAgentItem>,
        agentName: String,
        externalBatchId: String? = null,
        parseErrors: List<AgentItemError> = emptyList(),
        source: TxSource = TxSource.AGENT_JSON,
        nowEpochMs: Long
    ): AgentReviewSession = agentImportOps.prepareValidatedItemsReview(
        items, agentName, externalBatchId, parseErrors, source, nowEpochMs
    )

    suspend fun commitAgentReviewSession(
        session: AgentReviewSession,
        nowEpochMs: Long,
        timeZone: TimeZone = TimeZone.currentSystemDefault(),
        learnMemory: Boolean = true
    ): AgentCommitSummary = agentImportOps.commitAgentReviewSession(
        session, nowEpochMs, timeZone, learnMemory
    )
}
