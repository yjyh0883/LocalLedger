package com.localledger.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts WHERE archived = 0 ORDER BY is_default DESC, created_at_epoch_ms ASC")
    fun observeActive(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY is_default DESC, created_at_epoch_ms ASC")
    suspend fun getAll(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): AccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(account: AccountEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(accounts: List<AccountEntity>)

    @Query(
        "UPDATE accounts SET current_balance_cents = current_balance_cents + :deltaCents, " +
            "updated_at_epoch_ms = :updatedAtEpochMs WHERE id = :accountId"
    )
    suspend fun adjustBalance(accountId: String, deltaCents: Long, updatedAtEpochMs: Long): Int

    @Query("SELECT COUNT(*) FROM accounts")
    suspend fun countAll(): Int
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY sort_order ASC, name ASC")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY sort_order ASC, name ASC")
    suspend fun getAll(): List<CategoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(category: CategoryEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(categories: List<CategoryEntity>)

    @Query("SELECT COUNT(*) FROM categories")
    suspend fun countAll(): Int
}

@Dao
interface ImportBatchDao {
    @Query("SELECT * FROM import_batches ORDER BY created_at_epoch_ms DESC")
    fun observeAll(): Flow<List<ImportBatchEntity>>

    @Query("SELECT * FROM import_batches WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ImportBatchEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(batch: ImportBatchEntity)

    @Query("UPDATE import_batches SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: String, status: String)
}

@Dao
interface TransactionDao {
    @Query(
        "SELECT * FROM transactions WHERE occurred_month = :month AND deleted_at_epoch_ms IS NULL " +
            "ORDER BY occurred_at_epoch_ms DESC"
    )
    fun observeByMonth(month: String): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE deleted_at_epoch_ms IS NULL ORDER BY occurred_at_epoch_ms DESC")
    suspend fun getAllActive(): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE import_batch_id = :batchId AND deleted_at_epoch_ms IS NULL")
    suspend fun getActiveByBatchId(batchId: String): List<TransactionEntity>

    @Query("SELECT id FROM transactions WHERE dedup_hash = :dedupHash AND deleted_at_epoch_ms IS NULL LIMIT 1")
    suspend fun findActiveIdByDedupHash(dedupHash: String): String?

    @Query(
        "SELECT * FROM transactions WHERE tx_type = :txType AND amount_cents = :amountCents " +
            "AND occurred_at_epoch_ms BETWEEN :startEpochMs AND :endEpochMs AND deleted_at_epoch_ms IS NULL"
    )
    suspend fun findFuzzyCandidates(
        txType: String,
        amountCents: Long,
        startEpochMs: Long,
        endEpochMs: Long
    ): List<TransactionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(tx: TransactionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(txs: List<TransactionEntity>)

    @Update
    suspend fun update(tx: TransactionEntity)

    @Query(
        "UPDATE transactions SET deleted_at_epoch_ms = :deletedAtEpochMs, updated_at_epoch_ms = :deletedAtEpochMs " +
            "WHERE id = :id AND deleted_at_epoch_ms IS NULL"
    )
    suspend fun softDeleteById(id: String, deletedAtEpochMs: Long): Int

    @Query(
        "UPDATE transactions SET deleted_at_epoch_ms = :deletedAtEpochMs, updated_at_epoch_ms = :deletedAtEpochMs " +
            "WHERE import_batch_id = :batchId AND deleted_at_epoch_ms IS NULL"
    )
    suspend fun softDeleteByBatchId(batchId: String, deletedAtEpochMs: Long): Int
}

@Dao
interface RuleDao {
    @Query("SELECT * FROM rules ORDER BY priority ASC")
    fun observeAll(): Flow<List<RuleEntity>>

    @Query("SELECT * FROM rules ORDER BY priority ASC")
    suspend fun getAllOrdered(): List<RuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: RuleEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(rules: List<RuleEntity>)

    @Query("DELETE FROM rules WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT COUNT(*) FROM rules")
    suspend fun countAll(): Int
}

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memory_profiles ORDER BY is_pinned DESC, decay_score DESC")
    fun observeAll(): Flow<List<MemoryProfileEntity>>

    @Query("SELECT * FROM memory_profiles ORDER BY is_pinned DESC, decay_score DESC")
    suspend fun getAll(): List<MemoryProfileEntity>

    @Query("SELECT * FROM memory_profiles WHERE match_key IN (:matchKeys)")
    suspend fun getByMatchKeys(matchKeys: List<String>): List<MemoryProfileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(profiles: List<MemoryProfileEntity>)

    @Query("UPDATE memory_profiles SET is_pinned = :isPinned WHERE id = :id")
    suspend fun setPinned(id: String, isPinned: Int)

    @Query("DELETE FROM memory_profiles WHERE id = :id")
    suspend fun deleteById(id: String)
}
