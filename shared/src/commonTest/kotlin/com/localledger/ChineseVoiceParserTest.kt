package com.localledger

import com.localledger.domain.engine.ChineseVoiceParser
import com.localledger.domain.engine.MatchAttribution
import com.localledger.domain.engine.SmartFillResult
import com.localledger.domain.model.TxType
import kotlinx.datetime.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChineseVoiceParserTest {

    private val now = LocalDateTime(2026, 12, 14, 14, 30, 0)

    @Test
    fun spokenAmountsAndDatesAcrossSamples() {
        val cases = listOf(
            "中午吃螺蛳粉花了15块5" to Triple(TxType.EXPENSE, 1_550L, "2026-12-14"),
            "早上坐地铁2元" to Triple(TxType.EXPENSE, 200L, "2026-12-14"),
            "昨晚唯品会买衣服89.9" to Triple(TxType.EXPENSE, 8_990L, "2026-12-13"),
            "前天萨莉亚晚饭三十八块" to Triple(TxType.EXPENSE, 3_800L, "2026-12-12"),
            "收到兼职入账500块" to Triple(TxType.INCOME, 50_000L, "2026-12-14"),
            "买水两块二" to Triple(TxType.EXPENSE, 220L, "2026-12-14"),
            "中午瑞幸咖啡十二块五" to Triple(TxType.EXPENSE, 1_250L, "2026-12-14"),
            "公司报销入账一千二百元" to Triple(TxType.INCOME, 120_000L, "2026-12-14"),
            "下午买水果24.80" to Triple(TxType.EXPENSE, 2_480L, "2026-12-14"),
            "昨天超市日用品128块" to Triple(TxType.EXPENSE, 12_800L, "2026-12-13")
        )

        for ((input, expected) in cases) {
            val parsed = ChineseVoiceParser.parseMulti(input, now)
            assertEquals(1, parsed.size, "Expected 1 segment for '$input'")
            assertEquals(expected.first, parsed[0].txType, "txType mismatch for '$input'")
            assertEquals(expected.second, parsed[0].amountCents, "amount mismatch for '$input'")
            assertEquals(expected.third, parsed[0].occurredDate, "date mismatch for '$input'")
        }
    }

    @Test
    fun multiTransactionSplittingInheritsDateAndTime() {
        val segments = ChineseVoiceParser.parseMulti(
            "昨天早上吃包子花了6块5，然后坐地铁4块，还有买咖啡15元",
            now
        )
        assertEquals(3, segments.size)
        assertEquals(650L, segments[0].amountCents)
        assertEquals("2026-12-13", segments[0].occurredDate)
        assertEquals("08:15", segments[0].occurredTime)

        assertEquals(400L, segments[1].amountCents)
        assertEquals("2026-12-13", segments[1].occurredDate)

        assertEquals(1_500L, segments[2].amountCents)
        assertEquals("2026-12-13", segments[2].occurredDate)
    }

    @Test
    fun silentAutoSaveChecksConfidenceAndAttribution() {
        val single = ChineseVoiceParser.parseMulti("中午美团点外卖26块5", now)
        val ruleFill = SmartFillResult(
            txType = TxType.EXPENSE,
            categoryId = "cat_food",
            accountId = "acc_wechat",
            includeInStats = true,
            suggestedNote = null,
            primaryAttribution = MatchAttribution.Rule("r1", "美团外卖")
        )
        assertTrue(ChineseVoiceParser.canSilentAutoSave(single, ruleFill))

        val defaultFill = ruleFill.copy(primaryAttribution = MatchAttribution.SourceDefault("manual"))
        assertFalse(ChineseVoiceParser.canSilentAutoSave(single, defaultFill))

        val multi = ChineseVoiceParser.parseMulti("豆浆5块，地铁3块", now)
        assertFalse(ChineseVoiceParser.canSilentAutoSave(multi, ruleFill))
    }
}
