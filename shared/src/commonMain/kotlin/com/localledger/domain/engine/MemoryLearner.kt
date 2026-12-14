package com.localledger.domain.engine

import com.localledger.domain.model.AmountBucket
import com.localledger.domain.model.MemoryProfile
import com.localledger.domain.model.MemoryScope
import com.localledger.domain.model.TimeSlot
import com.localledger.domain.model.Transaction
import com.localledger.domain.model.TxType
import kotlin.math.exp
import kotlin.math.ln

object MemoryLearner {
    // 30-day half-life: ln(2) / 30 ≈ 0.0231049
    const val LAMBDA_PER_DAY: Double = 0.6931471805599453 / 30.0
    private const val MILLIS_PER_DAY: Double = 86_400_000.0
    const val MIN_DYNAMIC_HIT_COUNT: Int = 2
    const val MIN_DYNAMIC_DECAY_SCORE: Double = 1.5

    fun decayedScore(oldScore: Double, deltaEpochMs: Long): Double {
        val deltaDays = if (deltaEpochMs > 0L) deltaEpochMs.toDouble() / MILLIS_PER_DAY else 0.0
        return oldScore * exp(-LAMBDA_PER_DAY * deltaDays) + 1.0
    }

    fun isEligibleDynamicMemory(profile: MemoryProfile): Boolean =
        profile.isPinned ||
            profile.hitCount >= MIN_DYNAMIC_HIT_COUNT ||
            profile.decayScore >= MIN_DYNAMIC_DECAY_SCORE

    /**
     * Computes updated/inserted MemoryProfile records for a saved non-transfer transaction.
     * - Pinned profiles preserve all preferred fields and only bump hitCount/lastUsedEpochMs.
     * - Dynamic profiles update decayScore using 30-day half-life exponential decay.
     */
    fun computeUpdatedProfiles(
        existingProfiles: List<MemoryProfile>,
        tx: Transaction,
        nowEpochMs: Long
    ): List<MemoryProfile> {
        if (tx.txType == TxType.TRANSFER) return emptyList()

        val merchantNorm = tx.merchantNorm.ifBlank { MerchantNormalizer.normalize(tx.merchantRaw) }
        val hour = extractHour(tx.occurredTime)
        val amountBucket = AmountBucket.fromCents(tx.amountCents)
        val timeSlot = TimeSlot.fromHour(hour)

        val updates = mutableListOf<MemoryProfile>()

        if (merchantNorm.isNotEmpty()) {
            updates += upsertOne(
                existing = existingProfiles.firstOrNull {
                    it.memoryScope == MemoryScope.MERCHANT &&
                        it.matchKey == merchantNorm &&
                        it.amountBucket == AmountBucket.ANY &&
                        it.timeSlot == TimeSlot.ANY
                },
                scope = MemoryScope.MERCHANT,
                matchKey = merchantNorm,
                amountBucket = AmountBucket.ANY,
                timeSlot = TimeSlot.ANY,
                tx = tx,
                nowEpochMs = nowEpochMs
            )

            updates += upsertOne(
                existing = existingProfiles.firstOrNull {
                    it.memoryScope == MemoryScope.MERCHANT_CONTEXT &&
                        it.matchKey == merchantNorm &&
                        it.amountBucket == amountBucket &&
                        it.timeSlot == timeSlot
                },
                scope = MemoryScope.MERCHANT_CONTEXT,
                matchKey = merchantNorm,
                amountBucket = amountBucket,
                timeSlot = timeSlot,
                tx = tx,
                nowEpochMs = nowEpochMs
            )
        }

        val sourceKey = "source:${tx.source.wire}"
        updates += upsertSourceDefault(
            existing = existingProfiles.firstOrNull {
                it.memoryScope == MemoryScope.SOURCE_DEFAULT &&
                    it.matchKey == sourceKey &&
                    it.amountBucket == AmountBucket.ANY &&
                    it.timeSlot == TimeSlot.ANY
            },
            matchKey = sourceKey,
            tx = tx,
            nowEpochMs = nowEpochMs
        )

        return updates
    }

    private fun upsertOne(
        existing: MemoryProfile?,
        scope: MemoryScope,
        matchKey: String,
        amountBucket: AmountBucket,
        timeSlot: TimeSlot,
        tx: Transaction,
        nowEpochMs: Long
    ): MemoryProfile {
        if (existing == null) {
            return MemoryProfile(
                id = "mem_${scope.wire}_${matchKey}_${amountBucket.wire}_${timeSlot.wire}",
                memoryScope = scope,
                matchKey = matchKey,
                amountBucket = amountBucket,
                timeSlot = timeSlot,
                preferredAccountId = tx.accountId,
                preferredCategoryId = tx.categoryId,
                preferredTxType = tx.txType,
                preferredIncludeInStats = tx.includeInStats,
                preferredNote = tx.note.takeIf { it.isNotBlank() },
                hitCount = 1,
                decayScore = 1.0,
                isPinned = false,
                lastUsedEpochMs = nowEpochMs
            )
        }

        if (existing.isPinned) {
            return existing.copy(
                hitCount = existing.hitCount + 1,
                lastUsedEpochMs = nowEpochMs
            )
        }

        val newScore = decayedScore(existing.decayScore, nowEpochMs - existing.lastUsedEpochMs)
        val sameConfig = existing.preferredAccountId == tx.accountId &&
            existing.preferredCategoryId == tx.categoryId &&
            existing.preferredTxType == tx.txType

        // If user intentionally changed preference, let the latest choice take over once repeated or if score is modest.
        val nextAccount = tx.accountId
        val nextCategory = tx.categoryId ?: existing.preferredCategoryId
        val nextScore = if (sameConfig) newScore else maxOf(1.0, newScore * 0.6 + 1.0)

        return existing.copy(
            preferredAccountId = nextAccount,
            preferredCategoryId = nextCategory,
            preferredTxType = tx.txType,
            preferredIncludeInStats = tx.includeInStats,
            preferredNote = tx.note.takeIf { it.isNotBlank() } ?: existing.preferredNote,
            hitCount = existing.hitCount + 1,
            decayScore = nextScore,
            lastUsedEpochMs = nowEpochMs
        )
    }

    private fun upsertSourceDefault(
        existing: MemoryProfile?,
        matchKey: String,
        tx: Transaction,
        nowEpochMs: Long
    ): MemoryProfile {
        if (existing == null) {
            return MemoryProfile(
                id = "mem_src_${tx.source.wire}",
                memoryScope = MemoryScope.SOURCE_DEFAULT,
                matchKey = matchKey,
                amountBucket = AmountBucket.ANY,
                timeSlot = TimeSlot.ANY,
                preferredAccountId = tx.accountId,
                preferredCategoryId = null,
                preferredTxType = null,
                preferredIncludeInStats = null,
                preferredNote = null,
                hitCount = 1,
                decayScore = 1.0,
                isPinned = false,
                lastUsedEpochMs = nowEpochMs
            )
        }
        if (existing.isPinned) {
            return existing.copy(hitCount = existing.hitCount + 1, lastUsedEpochMs = nowEpochMs)
        }
        val newScore = decayedScore(existing.decayScore, nowEpochMs - existing.lastUsedEpochMs)
        return existing.copy(
            preferredAccountId = tx.accountId,
            hitCount = existing.hitCount + 1,
            decayScore = newScore,
            lastUsedEpochMs = nowEpochMs
        )
    }

    private fun extractHour(occurredTime: String): Int? =
        occurredTime.substringBefore(':', missingDelimiterValue = "").toIntOrNull()?.takeIf { it in 0..23 }
}
