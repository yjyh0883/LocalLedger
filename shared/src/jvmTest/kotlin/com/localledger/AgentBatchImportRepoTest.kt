package com.localledger

import com.localledger.data.db.AppDatabase
import com.localledger.data.db.DatabaseFactory
import com.localledger.data.db.LedgerRepository
import com.localledger.domain.model.BatchStatus
import com.localledger.domain.model.Transaction
import com.localledger.domain.model.TxSource
import com.localledger.domain.model.TxType
import com.localledger.domain.protocol.ConfidenceLevel
import com.localledger.domain.protocol.ReviewDedupKind
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.TimeSource

class AgentBatchImportRepoTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: LedgerRepository
    private val utc = TimeZone.UTC
    private val nowMs = 1_765_710_000_000L

    @BeforeTest
    fun setup() = runTest {
        db = DatabaseFactory().buildInMemory()
        repo = LedgerRepository(db)
        repo.seedDefaultsIfEmpty(nowMs)
    }

    @AfterTest
    fun tearDown() {
        db.close()
    }

    @Test
    fun prepareReviewResolvesHintsPinsLowConfidenceAndFlagsDbAndIntraBatchDuplicates() = runTest {
        val exactEpoch = LocalDateTime(2026, 12, 14, 10, 0, 0).toInstant(utc).toEpochMilliseconds()
        val fuzzyEpoch = LocalDateTime(2026, 12, 14, 11, 0, 0).toInstant(utc).toEpochMilliseconds()
        repo.createTransaction(seedTx("tx_existing_exact", exactEpoch, "2026-12-14", "10:00", 1_300L, "麦当劳"), learnMemory = false)
        repo.createTransaction(seedTx("tx_existing_fuzzy", fuzzyEpoch, "2026-12-14", "11:00", 1_900L, "瑞幸咖啡（科技园店）"), learnMemory = false)

        val payload = """
            {
              "schema_version": "1.0",
              "agent_name": "VisionTester",
              "items": [
                {"occurred_at":"2026-12-14T14:00:00Z","tx_type":"expense","amount":"45.00","merchant":"万达影城","payment_channel_hint":"招行信用卡","category_hint":"娱乐","confidence":0.95},
                {"occurred_at":"2026-12-14T12:15:00Z","tx_type":"expense","amount":"22.00","merchant":"美团外卖","category_hint":"购物","confidence":0.90},
                {"occurred_at":"12-14 08:30","tx_type":"expense","amount":"12.50","merchant":"楼下早餐","confidence":0.65},
                {"occurred_at":"2026-12-14T10:00:00Z","tx_type":"expense","amount":"13.00","merchant":"麦当劳","confidence":0.92},
                {"occurred_at":"2026-12-14T11:02:00Z","tx_type":"expense","amount":"19.00","merchant":"瑞幸咖啡","confidence":0.91},
                {"occurred_at":"2026-12-14T15:30:00Z","tx_type":"expense","amount":"35.00","merchant":"星巴克","confidence":0.94},
                {"occurred_at":"2026-12-14T15:30:00Z","tx_type":"expense","amount":"35.00","merchant":"星巴克","confidence":0.94},
                {"occurred_at":"2026-12-14T16:00:00Z","tx_type":"expense","amount":"-3.00","merchant":"异常"}
              ]
            }
        """.trimIndent()

        val session = repo.prepareAgentJsonReview(payload, fallbackYear = 2026, nowEpochMs = nowMs, timeZone = utc)
        assertTrue(session.isEnvelopeValid)
        assertEquals(1, session.parseErrors.size)
        assertEquals(7, session.items.size)
        assertEquals(3, session.duplicateCount)
        assertEquals(4, session.selectedCount)

        // Low-confidence missing-year item must be pinned first
        val first = session.items.first()
        assertEquals("楼下早餐", first.merchantRaw)
        assertEquals(ConfidenceLevel.LOW, first.confidenceLevel)
        assertTrue(first.yearInferred)
        assertTrue(first.selected)

        val wanda = session.items.first { it.merchantRaw == "万达影城" }
        assertEquals("cat_fun", wanda.categoryId)
        assertEquals("acc_cmb_credit", wanda.accountId)
        assertEquals(ConfidenceLevel.HIGH, wanda.confidenceLevel)

        val meituan = session.items.first { it.merchantRaw == "美团外卖" }
        assertEquals("cat_food", meituan.categoryId)

        val exactDup = session.items.first { it.merchantRaw == "麦当劳" }
        assertEquals(ReviewDedupKind.EXACT_DB, exactDup.dedupKind)
        assertFalse(exactDup.selected)
        assertEquals("tx_existing_exact", exactDup.duplicateOfTx?.id)

        val fuzzyDup = session.items.first { it.merchantRaw == "瑞幸咖啡" }
        assertEquals(ReviewDedupKind.FUZZY_DB, fuzzyDup.dedupKind)
        assertFalse(fuzzyDup.selected)
        assertEquals("tx_existing_fuzzy", fuzzyDup.duplicateOfTx?.id)

        val starbucks = session.items.filter { it.merchantRaw == "星巴克" }
        assertEquals(ReviewDedupKind.NONE, starbucks[0].dedupKind)
        assertTrue(starbucks[0].selected)
        assertEquals(ReviewDedupKind.INTRA_BATCH_EXACT, starbucks[1].dedupKind)
        assertFalse(starbucks[1].selected)
        assertEquals(starbucks[0].reviewId, starbucks[1].duplicateOfReviewId)
    }

    @Test
    fun bulkEditCommitAndRollbackRestoresAllAccountBalances() = runTest {
        val payload = """
            {
              "schema_version": "1.0",
              "agent_name": "EditorAgent",
              "items": [
                {"occurred_at":"2026-12-14T09:00:00Z","tx_type":"expense","amount":"10.00","merchant":"商户A"},
                {"occurred_at":"2026-12-14T10:00:00Z","tx_type":"expense","amount":"20.00","merchant":"商户B"},
                {"occurred_at":"2026-12-14T11:00:00Z","tx_type":"expense","amount":"30.00","merchant":"商户C"}
              ]
            }
        """.trimIndent()

        var session = repo.prepareAgentJsonReview(payload, fallbackYear = 2026, nowEpochMs = nowMs, timeZone = utc)
        session = session.bulkUpdateSelected(accountId = "acc_alipay", categoryId = "cat_shopping")
        val targetId = session.items.first { it.originalIndex == 0 }.reviewId
        session = session.updateItem(targetId) {
            it.copy(occurredDate = "2026-12-15", occurredTime = "09:30", amountCents = 1_500L)
        }

        val summary = repo.commitAgentReviewSession(session, nowMs + 1_000L, utc, learnMemory = false)
        assertEquals(3, summary.importedCount)
        val batchId = assertNotNull(summary.batchId)
        assertEquals(-6_500L, repo.getAccount("acc_alipay")!!.currentBalanceCents)
        assertEquals(BatchStatus.COMMITTED, repo.getImportBatch(batchId)?.status)
        val editedTx = repo.getAllActiveTransactions().first { it.merchantRaw == "商户A" }
        assertEquals("2026-12-15", editedTx.occurredDate)
        assertEquals(LocalDateTime(2026, 12, 15, 9, 30, 0).toInstant(utc).toEpochMilliseconds(), editedTx.occurredAtEpochMs)

        val rolledBack = repo.rollbackImportBatch(batchId, nowMs + 2_000L)
        assertEquals(3, rolledBack)
        assertEquals(0L, repo.getAccount("acc_alipay")!!.currentBalanceCents)
        assertTrue(repo.getAllActiveTransactions().isEmpty())
        assertEquals(BatchStatus.ROLLED_BACK, repo.getImportBatch(batchId)?.status)
    }

    @Test
    fun hundredItemsWithTwentyDuplicatesMeetsPrdRecallAndLatency() = runTest {
        val baseEpoch = LocalDateTime(2026, 12, 14, 8, 0, 0).toInstant(utc).toEpochMilliseconds()
        var seededBalance = 0L
        for (i in 0 until 20) {
            val epoch = baseEpoch + i * 600_000L
            val dt = Instant.fromEpochMilliseconds(epoch).toString()
            val cents = 1_000L + i * 100L
            seededBalance -= cents
            repo.createTransaction(
                seedTx("tx_seed_$i", epoch, dt.substring(0, 10), dt.substring(11, 16), cents, "测试店$i"),
                learnMemory = false
            )
        }

        val uniqueTotalCents = (0 until 80).sumOf { (100L + it) * 100L }
        val itemsJson = buildList {
            for (i in 0 until 80) {
                val hh = (i / 60).toString().padStart(2, '0')
                val mm = (i % 60).toString().padStart(2, '0')
                add("""{"occurred_at":"2026-12-15T$hh:$mm:00Z","tx_type":"expense","amount":"${100 + i}.00","merchant":"新消费$i"}""")
            }
            for (i in 0 until 10) {
                val dt = Instant.fromEpochMilliseconds(baseEpoch + i * 600_000L).toString()
                add("""{"occurred_at":"$dt","tx_type":"expense","amount":"${10 + i}.00","merchant":"测试店$i"}""")
            }
            for (i in 10 until 20) {
                val dt = Instant.fromEpochMilliseconds(baseEpoch + i * 600_000L + 90_000L).toString()
                add("""{"occurred_at":"$dt","tx_type":"expense","amount":"${10 + i}.00","merchant":"测试店$i（高新店）"}""")
            }
        }.joinToString(",")
        val payload = """{"schema_version":"1.0","agent_name":"PerfAgent","items":[$itemsJson]}"""

        val mark = TimeSource.Monotonic.markNow()
        val session = repo.prepareAgentJsonReview(payload, fallbackYear = 2026, nowEpochMs = nowMs, timeZone = utc)
        val elapsedMs = mark.elapsedNow().inWholeMilliseconds

        assertEquals(20, session.duplicateCount)
        assertEquals(80, session.selectedCount)
        assertTrue(elapsedMs < 500L, "Expected < 500ms per PRD, took ${elapsedMs}ms")

        val summary = repo.commitAgentReviewSession(session, nowMs + 5_000L, utc, learnMemory = false)
        assertEquals(80, summary.importedCount)
        assertEquals(seededBalance - uniqueTotalCents, repo.getAccount("acc_wechat")!!.currentBalanceCents)

        repo.rollbackImportBatch(summary.batchId!!, nowMs + 6_000L)
        assertEquals(seededBalance, repo.getAccount("acc_wechat")!!.currentBalanceCents)
    }

    private fun seedTx(id: String, epochMs: Long, date: String, time: String, cents: Long, merchant: String) =
        Transaction(
            id = id, occurredAtEpochMs = epochMs, occurredDate = date, occurredMonth = date.take(7),
            occurredTime = time, txType = TxType.EXPENSE, amountCents = cents, accountId = "acc_wechat",
            categoryId = "cat_food", merchantRaw = merchant, source = TxSource.MANUAL,
            createdAtEpochMs = nowMs, updatedAtEpochMs = nowMs
        )
}
