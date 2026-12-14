package com.localledger.domain.engine

import com.localledger.domain.model.Transaction
import com.localledger.domain.model.TxType
import com.localledger.domain.util.Sha256
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

sealed interface DedupResult {
    data object Unique : DedupResult
    data class ExactDuplicate(val existingTxId: String) : DedupResult
    data class FuzzyDuplicate(val existingTxId: String, val similarity: Double) : DedupResult
}

data class DedupCandidate(
    val occurredAtEpochMs: Long,
    val occurredDate: String,
    val occurredTime: String,
    val txType: TxType,
    val amountCents: Long,
    val merchantNorm: String
)

object DedupEngine {
    const val FUZZY_WINDOW_MS: Long = 180_000L // ±3 minutes
    const val FUZZY_SIMILARITY_THRESHOLD: Double = 0.60

    fun computeExactHash(
        occurredDate: String,
        occurredTime: String,
        txType: TxType,
        amountCents: Long,
        merchantNorm: String
    ): String {
        val raw = "${occurredDate.trim()}|${occurredTime.trim()}|${txType.wire}|$amountCents|${merchantNorm.trim()}"
        return Sha256.sha256Hex(raw)
    }

    fun merchantSimilarity(aNorm: String, bNorm: String): Double {
        val a = aNorm.trim().lowercase()
        val b = bNorm.trim().lowercase()
        if (a.isEmpty() && b.isEmpty()) return 1.0
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        if (a.contains(b) || b.contains(a)) return 0.90
        val dist = levenshteinDistance(a, b)
        return 1.0 - dist.toDouble() / max(a.length, b.length).toDouble()
    }

    fun checkDuplicate(
        candidate: DedupCandidate,
        exactMatchTxId: String?,
        fuzzyWindowTransactions: List<Transaction>
    ): DedupResult {
        if (exactMatchTxId != null) {
            return DedupResult.ExactDuplicate(exactMatchTxId)
        }

        val bestMatch = fuzzyWindowTransactions
            .asSequence()
            .filter { it.deletedAtEpochMs == null }
            .filter { it.txType == candidate.txType && it.amountCents == candidate.amountCents }
            .filter { abs(it.occurredAtEpochMs - candidate.occurredAtEpochMs) <= FUZZY_WINDOW_MS }
            .map { tx ->
                val targetNorm = tx.merchantNorm.ifBlank { MerchantNormalizer.normalize(tx.merchantRaw) }
                tx.id to merchantSimilarity(candidate.merchantNorm, targetNorm)
            }
            .filter { (_, sim) -> sim >= FUZZY_SIMILARITY_THRESHOLD }
            .maxByOrNull { (_, sim) -> sim }

        return if (bestMatch != null) {
            DedupResult.FuzzyDuplicate(bestMatch.first, bestMatch.second)
        } else {
            DedupResult.Unique
        }
    }

    private fun levenshteinDistance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length

        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)

        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(
                    min(curr[j - 1] + 1, prev[j] + 1),
                    prev[j - 1] + cost
                )
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }
}
