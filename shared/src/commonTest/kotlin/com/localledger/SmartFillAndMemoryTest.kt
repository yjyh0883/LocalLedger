package com.localledger

import com.localledger.domain.engine.MatchAttribution
import com.localledger.domain.engine.MemoryLearner
import com.localledger.domain.engine.MerchantNormalizer
import com.localledger.domain.engine.SmartFillEngine
import com.localledger.domain.engine.SmartFillInput
import com.localledger.domain.model.AmountBucket
import com.localledger.domain.model.MemoryProfile
import com.localledger.domain.model.MemoryScope
import com.localledger.domain.model.Rule
import com.localledger.domain.model.RuleMatchField
import com.localledger.domain.model.RuleMatchType
import com.localledger.domain.model.TimeSlot
import com.localledger.domain.model.Transaction
import com.localledger.domain.model.TxSource
import com.localledger.domain.model.TxType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SmartFillAndMemoryTest {

    @Test
    fun merchantNormalizerStripsPlatformPrefixAndBranchSuffix() {
        assertEquals("瑞幸咖啡", MerchantNormalizer.normalize("瑞幸咖啡（科技园店）"))
        assertEquals("星巴克", MerchantNormalizer.normalize("星巴克(海岸城分店)"))
        assertEquals("霸王茶姬", MerchantNormalizer.normalize("美团外卖-霸王茶姬"))
        assertEquals("张三", MerchantNormalizer.normalize("微信转账-张三"))
    }

    @Test
    fun explicitRuleOverridesPinnedAndDynamicMemoryAndCascadesAccount() {
        val rules = listOf(
            Rule(
                id = "r_meituan",
                name = "美团外卖餐饮",
                priority = 1,
                matchField = RuleMatchField.ANY,
                matchType = RuleMatchType.CONTAINS,
                pattern = "美团",
                maxAmountCents = 6_000L,
                targetCategoryId = "cat_food",
                targetAccountId = null, // rule leaves account unset -> should cascade to memory!
                setIncludeInStats = true
            )
        )
        val memories = listOf(
            MemoryProfile(
                id = "m_kfc_pin",
                memoryScope = MemoryScope.MERCHANT,
                matchKey = "肯德基",
                preferredAccountId = "acc_cmb_credit",
                preferredCategoryId = "cat_shopping", // conflicts with rule -> rule wins
                hitCount = 10,
                decayScore = 8.0,
                isPinned = true
            )
        )

        val res = SmartFillEngine.evaluate(
            input = SmartFillInput(
                merchantRaw = "美团外卖-肯德基",
                amountCents = 3_500L,
                occurredHour = 12
            ),
            rules = rules,
            memories = memories,
            defaultAccountId = "acc_wechat"
        )

        assertIs<MatchAttribution.Rule>(res.primaryAttribution)
        assertEquals("cat_food", res.categoryId) // Rule wins over pinned memory
        assertEquals("acc_cmb_credit", res.accountId) // Account cascaded from pinned memory
        assertIs<MatchAttribution.PinnedMemory>(res.accountAttribution)
    }

    @Test
    fun dynamicMemoryRequiresEligibilityThresholdBeforeApplying() {
        val lowHitMemory = MemoryProfile(
            id = "m_once",
            memoryScope = MemoryScope.MERCHANT,
            matchKey = "测试小店",
            preferredAccountId = "acc_cmb_credit",
            preferredCategoryId = "cat_fun",
            hitCount = 1,
            decayScore = 1.0,
            isPinned = false
        )
        val resLow = SmartFillEngine.evaluate(
            input = SmartFillInput(merchantRaw = "测试小店", amountCents = 2_000L),
            rules = emptyList(),
            memories = listOf(lowHitMemory),
            defaultAccountId = "acc_wechat"
        )
        assertEquals("cat_other_exp", resLow.categoryId)
        assertEquals("acc_wechat", resLow.accountId)

        val eligibleMemory = lowHitMemory.copy(hitCount = 2, decayScore = 1.9)
        val resEligible = SmartFillEngine.evaluate(
            input = SmartFillInput(merchantRaw = "测试小店", amountCents = 2_000L),
            rules = emptyList(),
            memories = listOf(eligibleMemory),
            defaultAccountId = "acc_wechat"
        )
        assertEquals("cat_fun", resEligible.categoryId)
        assertEquals("acc_cmb_credit", resEligible.accountId)
        assertIs<MatchAttribution.MerchantMemory>(resEligible.primaryAttribution)
    }

    @Test
    fun contextMemoryDistinguishesAmountBucketsForSameMerchant() {
        val memories = listOf(
            MemoryProfile(
                id = "m_meituan_small",
                memoryScope = MemoryScope.MERCHANT_CONTEXT,
                matchKey = "美团",
                amountBucket = AmountBucket.B_0_30,
                timeSlot = TimeSlot.NOON,
                preferredAccountId = "acc_wechat",
                preferredCategoryId = "cat_food",
                hitCount = 5,
                decayScore = 4.2
            ),
            MemoryProfile(
                id = "m_meituan_big",
                memoryScope = MemoryScope.MERCHANT_CONTEXT,
                matchKey = "美团",
                amountBucket = AmountBucket.B_100_500,
                timeSlot = TimeSlot.ANY,
                preferredAccountId = "acc_cmb_credit",
                preferredCategoryId = "cat_shopping",
                hitCount = 3,
                decayScore = 2.8
            )
        )

        val lunch = SmartFillEngine.evaluate(
            input = SmartFillInput(merchantRaw = "美团", amountCents = 2_500L, occurredHour = 12),
            rules = emptyList(),
            memories = memories
        )
        assertEquals("cat_food", lunch.categoryId)
        assertEquals("acc_wechat", lunch.accountId)

        val bigOrder = SmartFillEngine.evaluate(
            input = SmartFillInput(merchantRaw = "美团", amountCents = 26_000L, occurredHour = 21),
            rules = emptyList(),
            memories = memories
        )
        assertEquals("cat_shopping", bigOrder.categoryId)
        assertEquals("acc_cmb_credit", bigOrder.accountId)
    }

    @Test
    fun memoryLearnerDecayAndPinnedProtection() {
        val dayMs = 86_400_000L
        val halfLifeScore = MemoryLearner.decayedScore(oldScore = 2.0, deltaEpochMs = 30L * dayMs)
        // 2.0 * 0.5 + 1.0 = 2.0
        assertTrue(kotlin.math.abs(halfLifeScore - 2.0) < 0.01)

        val pinned = MemoryProfile(
            id = "mem_merchant_瑞幸咖啡_any_any",
            memoryScope = MemoryScope.MERCHANT,
            matchKey = "瑞幸咖啡",
            preferredAccountId = "acc_cmb_credit",
            preferredCategoryId = "cat_food",
            hitCount = 4,
            decayScore = 3.5,
            isPinned = true,
            lastUsedEpochMs = 1_000_000L
        )
        val tx = Transaction(
            id = "tx1",
            occurredAtEpochMs = 2_000_000L,
            occurredDate = "2026-12-14",
            occurredMonth = "2026-12",
            occurredTime = "09:10",
            txType = TxType.EXPENSE,
            amountCents = 1_500L,
            accountId = "acc_wechat", // temporarily paid with wechat instead of pinned cmb_credit
            categoryId = "cat_other_exp",
            merchantRaw = "瑞幸咖啡（科技园店）",
            merchantNorm = "瑞幸咖啡",
            source = TxSource.MANUAL
        )

        val updated = MemoryLearner.computeUpdatedProfiles(listOf(pinned), tx, nowEpochMs = 2_000_000L)
        val merchantProfile = updated.first { it.memoryScope == MemoryScope.MERCHANT }
        assertTrue(merchantProfile.isPinned)
        assertEquals("acc_cmb_credit", merchantProfile.preferredAccountId)
        assertEquals("cat_food", merchantProfile.preferredCategoryId)
        assertEquals(5, merchantProfile.hitCount)
        assertFalse(merchantProfile.preferredAccountId == "acc_wechat")
    }
}
