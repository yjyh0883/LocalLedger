package com.localledger

import com.localledger.domain.engine.DedupCandidate
import com.localledger.domain.engine.DedupEngine
import com.localledger.domain.engine.DedupResult
import com.localledger.domain.model.Transaction
import com.localledger.domain.model.TxType
import com.localledger.domain.util.Sha256
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class DedupEngineTest {

    @Test
    fun sha256MatchesStandardTestVectors() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            Sha256.sha256Hex("abc")
        )
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            Sha256.sha256Hex("")
        )
    }

    @Test
    fun fuzzyTimeWindowBoundary179sVs181s() {
        val baseMs = 1_765_683_060_000L
        val existing = Transaction(
            id = "tx_existing",
            occurredAtEpochMs = baseMs,
            occurredDate = "2026-12-14",
            occurredMonth = "2026-12",
            occurredTime = "11:31",
            txType = TxType.EXPENSE,
            amountCents = 1_500L,
            accountId = "acc_wechat",
            merchantRaw = "瑞幸咖啡",
            merchantNorm = "瑞幸咖啡"
        )

        val within179s = DedupCandidate(
            occurredAtEpochMs = baseMs + 179_000L,
            occurredDate = "2026-12-14",
            occurredTime = "11:34",
            txType = TxType.EXPENSE,
            amountCents = 1_500L,
            merchantNorm = "瑞幸咖啡(科技园)"
        )
        val fuzzyHit = DedupEngine.checkDuplicate(within179s, null, listOf(existing))
        assertIs<DedupResult.FuzzyDuplicate>(fuzzyHit)
        assertEquals("tx_existing", fuzzyHit.existingTxId)

        val outside181s = within179s.copy(occurredAtEpochMs = baseMs + 181_000L)
        val miss = DedupEngine.checkDuplicate(outside181s, null, listOf(existing))
        assertIs<DedupResult.Unique>(miss)
    }

    @Test
    fun differentMerchantsSameAmountAndTimeAreNotFalsePositives() {
        val baseMs = 1_765_683_060_000L
        val existing = Transaction(
            id = "tx_1",
            occurredAtEpochMs = baseMs,
            occurredDate = "2026-12-14",
            occurredMonth = "2026-12",
            occurredTime = "12:00",
            txType = TxType.EXPENSE,
            amountCents = 2_000L,
            accountId = "acc_wechat",
            merchantRaw = "美团外卖",
            merchantNorm = "美团外卖"
        )
        val candidate = DedupCandidate(
            occurredAtEpochMs = baseMs + 30_000L,
            occurredDate = "2026-12-14",
            occurredTime = "12:00",
            txType = TxType.EXPENSE,
            amountCents = 2_000L,
            merchantNorm = "顺丰快递"
        )
        val result = DedupEngine.checkDuplicate(candidate, null, listOf(existing))
        assertIs<DedupResult.Unique>(result)
    }

    @Test
    fun exactHashTakesPrecedence() {
        val candidate = DedupCandidate(
            occurredAtEpochMs = 1_000L,
            occurredDate = "2026-12-14",
            occurredTime = "08:00",
            txType = TxType.EXPENSE,
            amountCents = 400L,
            merchantNorm = "天天好粥到"
        )
        val result = DedupEngine.checkDuplicate(candidate, exactMatchTxId = "tx_exact", emptyList())
        assertIs<DedupResult.ExactDuplicate>(result)
        assertEquals("tx_exact", result.existingTxId)
    }
}
