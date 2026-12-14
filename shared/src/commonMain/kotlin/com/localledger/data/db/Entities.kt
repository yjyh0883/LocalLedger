package com.localledger.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "account_type") val accountType: String,
    val currency: String = "CNY",
    @ColumnInfo(name = "initial_balance_cents") val initialBalanceCents: Long = 0L,
    @ColumnInfo(name = "current_balance_cents") val currentBalanceCents: Long = 0L,
    @ColumnInfo(name = "billing_day") val billingDay: Int? = null,
    @ColumnInfo(name = "due_day") val dueDay: Int? = null,
    @ColumnInfo(name = "is_default") val isDefault: Int = 0,
    @ColumnInfo(name = "include_in_net_worth") val includeInNetWorth: Int = 1,
    val archived: Int = 0,
    @ColumnInfo(name = "created_at_epoch_ms") val createdAtEpochMs: Long,
    @ColumnInfo(name = "updated_at_epoch_ms") val updatedAtEpochMs: Long
)

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "parent_id") val parentId: String? = null,
    val name: String,
    val icon: String,
    @ColumnInfo(name = "color_hex") val colorHex: String,
    @ColumnInfo(name = "tx_type") val txType: String,
    @ColumnInfo(name = "sort_order") val sortOrder: Int = 0,
    @ColumnInfo(name = "is_system") val isSystem: Int = 0
)

@Entity(tableName = "import_batches")
data class ImportBatchEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "source_type") val sourceType: String,
    @ColumnInfo(name = "agent_name") val agentName: String? = null,
    @ColumnInfo(name = "total_count") val totalCount: Int,
    @ColumnInfo(name = "imported_count") val importedCount: Int,
    @ColumnInfo(name = "duplicate_count") val duplicateCount: Int = 0,
    @ColumnInfo(name = "skipped_count") val skippedCount: Int = 0,
    val status: String = "committed",
    @ColumnInfo(name = "created_at_epoch_ms") val createdAtEpochMs: Long
)

@Entity(
    tableName = "transactions",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["to_account_id"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["category_id"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = ImportBatchEntity::class,
            parentColumns = ["id"],
            childColumns = ["import_batch_id"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(
            name = "idx_tx_month_deleted",
            value = ["occurred_month", "deleted_at_epoch_ms", "occurred_at_epoch_ms"]
        ),
        Index(name = "idx_tx_dedup_hash", value = ["dedup_hash", "deleted_at_epoch_ms"]),
        Index(name = "idx_tx_fuzzy_window", value = ["tx_type", "amount_cents", "occurred_at_epoch_ms"]),
        Index(name = "idx_tx_batch", value = ["import_batch_id"]),
        Index(name = "idx_tx_account", value = ["account_id", "deleted_at_epoch_ms"]),
        Index(name = "idx_tx_to_account", value = ["to_account_id"]),
        Index(name = "idx_tx_category", value = ["category_id"])
    ]
)
data class TransactionEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "occurred_at_epoch_ms") val occurredAtEpochMs: Long,
    @ColumnInfo(name = "occurred_date") val occurredDate: String,
    @ColumnInfo(name = "occurred_month") val occurredMonth: String,
    @ColumnInfo(name = "occurred_time") val occurredTime: String,
    @ColumnInfo(name = "tx_type") val txType: String,
    @ColumnInfo(name = "amount_cents") val amountCents: Long,
    val currency: String = "CNY",
    @ColumnInfo(name = "account_id") val accountId: String,
    @ColumnInfo(name = "to_account_id") val toAccountId: String? = null,
    @ColumnInfo(name = "category_id") val categoryId: String? = null,
    @ColumnInfo(name = "merchant_raw") val merchantRaw: String = "",
    @ColumnInfo(name = "merchant_norm") val merchantNorm: String = "",
    val note: String = "",
    @ColumnInfo(name = "include_in_stats") val includeInStats: Int = 1,
    val source: String,
    @ColumnInfo(name = "import_batch_id") val importBatchId: String? = null,
    @ColumnInfo(name = "matched_by") val matchedBy: String = "manual",
    @ColumnInfo(name = "confidence_score") val confidenceScore: Double? = null,
    @ColumnInfo(name = "dedup_hash") val dedupHash: String,
    @ColumnInfo(name = "raw_payload") val rawPayload: String? = null,
    @ColumnInfo(name = "deleted_at_epoch_ms") val deletedAtEpochMs: Long? = null,
    @ColumnInfo(name = "created_at_epoch_ms") val createdAtEpochMs: Long,
    @ColumnInfo(name = "updated_at_epoch_ms") val updatedAtEpochMs: Long
)

@Entity(tableName = "rules")
data class RuleEntity(
    @PrimaryKey val id: String,
    val name: String,
    val priority: Int,
    val enabled: Int = 1,
    @ColumnInfo(name = "match_field") val matchField: String = "any",
    @ColumnInfo(name = "match_type") val matchType: String = "contains",
    val pattern: String,
    @ColumnInfo(name = "min_amount_cents") val minAmountCents: Long? = null,
    @ColumnInfo(name = "max_amount_cents") val maxAmountCents: Long? = null,
    @ColumnInfo(name = "time_slot") val timeSlot: String? = null,
    @ColumnInfo(name = "target_category_id") val targetCategoryId: String? = null,
    @ColumnInfo(name = "target_account_id") val targetAccountId: String? = null,
    @ColumnInfo(name = "set_include_in_stats") val setIncludeInStats: Int = 1,
    @ColumnInfo(name = "custom_note") val customNote: String = ""
)

@Entity(
    tableName = "memory_profiles",
    indices = [
        Index(
            name = "uq_memory_profile",
            value = ["memory_scope", "match_key", "amount_bucket", "time_slot"],
            unique = true
        ),
        Index(
            name = "idx_memory_key",
            value = ["match_key", "is_pinned", "decay_score"]
        )
    ]
)
data class MemoryProfileEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "memory_scope") val memoryScope: String,
    @ColumnInfo(name = "match_key") val matchKey: String,
    @ColumnInfo(name = "amount_bucket") val amountBucket: String = "any",
    @ColumnInfo(name = "time_slot") val timeSlot: String = "any",
    @ColumnInfo(name = "preferred_account_id") val preferredAccountId: String? = null,
    @ColumnInfo(name = "preferred_category_id") val preferredCategoryId: String? = null,
    @ColumnInfo(name = "preferred_tx_type") val preferredTxType: String? = null,
    @ColumnInfo(name = "preferred_include_in_stats") val preferredIncludeInStats: Int? = null,
    @ColumnInfo(name = "preferred_note") val preferredNote: String? = null,
    @ColumnInfo(name = "hit_count") val hitCount: Int = 1,
    @ColumnInfo(name = "decay_score") val decayScore: Double = 1.0,
    @ColumnInfo(name = "is_pinned") val isPinned: Int = 0,
    @ColumnInfo(name = "last_used_epoch_ms") val lastUsedEpochMs: Long
)
