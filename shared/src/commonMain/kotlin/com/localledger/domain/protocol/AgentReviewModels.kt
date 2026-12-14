package com.localledger.domain.protocol

import com.localledger.domain.engine.MatchAttribution
import com.localledger.domain.model.Transaction
import com.localledger.domain.model.TxSource
import com.localledger.domain.model.TxType

enum class ConfidenceLevel(val label: String) {
    HIGH("高"),
    MEDIUM("中"),
    LOW("低")
}

enum class ReviewDedupKind {
    NONE,
    EXACT_DB,
    FUZZY_DB,
    INTRA_BATCH_EXACT,
    INTRA_BATCH_FUZZY
}

/**
 * Single parsed & pre-filled import candidate ready for user review before ACID persistence.
 */
data class ReviewableImportItem(
    val reviewId: String,
    val originalIndex: Int,
    val selected: Boolean,
    val occurredAtEpochMs: Long,
    val occurredDate: String,
    val occurredTime: String,
    val dateTimeEdited: Boolean = false,
    val txType: TxType,
    val amountCents: Long,
    val currency: String = "CNY",
    val accountId: String,
    val toAccountId: String? = null,
    val categoryId: String?,
    val merchantRaw: String,
    val merchantNorm: String,
    val note: String,
    val includeInStats: Boolean,
    val matchedBy: String,
    val attribution: MatchAttribution,
    val confidence: Double,
    val confidenceLevel: ConfidenceLevel,
    val yearInferred: Boolean,
    val attentionReason: String? = null,
    val dedupKind: ReviewDedupKind = ReviewDedupKind.NONE,
    val duplicateOfTx: Transaction? = null,
    val duplicateOfReviewId: String? = null,
    val fuzzySimilarity: Double? = null,
    val sourceRef: String? = null
) {
    val isDuplicate: Boolean get() = dedupKind != ReviewDedupKind.NONE
    val isLowConfidence: Boolean get() = confidenceLevel == ConfidenceLevel.LOW
}

/**
 * Immutable batch review session holding pre-filled candidates, dedup flags, and parse errors.
 */
data class AgentReviewSession(
    val draftBatchId: String,
    val source: TxSource,
    val agentName: String,
    val externalBatchId: String? = null,
    val items: List<ReviewableImportItem>,
    val parseErrors: List<AgentItemError> = emptyList(),
    val envelopeError: String? = null,
    val createdAtEpochMs: Long
) {
    val isEnvelopeValid: Boolean get() = envelopeError == null
    val selectedCount: Int get() = items.count { it.selected }
    val duplicateCount: Int get() = items.count { it.isDuplicate }
    val lowConfidenceCount: Int get() = items.count { it.isLowConfidence && !it.isDuplicate }

    fun toggleSelection(reviewId: String): AgentReviewSession =
        copy(items = items.map { if (it.reviewId == reviewId) it.copy(selected = !it.selected) else it })

    fun selectAllUnique(): AgentReviewSession =
        copy(items = items.map { it.copy(selected = !it.isDuplicate) })

    fun deselectAll(): AgentReviewSession =
        copy(items = items.map { it.copy(selected = false) })

    fun updateItem(
        reviewId: String,
        transform: (ReviewableImportItem) -> ReviewableImportItem
    ): AgentReviewSession = copy(
        items = items.map { item ->
            if (item.reviewId != reviewId) {
                item
            } else {
                val next = transform(item)
                val dtChanged = next.occurredDate != item.occurredDate || next.occurredTime != item.occurredTime
                next.copy(dateTimeEdited = item.dateTimeEdited || dtChanged)
            }
        }
    )

    fun bulkUpdateSelected(
        accountId: String? = null,
        categoryId: String? = null,
        includeInStats: Boolean? = null
    ): AgentReviewSession = copy(
        items = items.map { item ->
            if (!item.selected) {
                item
            } else {
                val nextAccountId = accountId ?: item.accountId
                val nextToAccountId = if (
                    accountId != null &&
                    item.txType == TxType.TRANSFER &&
                    item.toAccountId == accountId
                ) {
                    null
                } else {
                    item.toAccountId
                }
                val nextCategoryId = if (categoryId != null && item.txType != TxType.TRANSFER) {
                    categoryId
                } else {
                    item.categoryId
                }
                item.copy(
                    accountId = nextAccountId,
                    toAccountId = nextToAccountId,
                    categoryId = nextCategoryId,
                    includeInStats = includeInStats ?: item.includeInStats
                )
            }
        }
    )
}

data class AgentCommitSummary(
    val batchId: String?,
    val agentName: String,
    val source: TxSource,
    val totalCount: Int,
    val importedCount: Int,
    val duplicateCount: Int,
    val skippedCount: Int
)
