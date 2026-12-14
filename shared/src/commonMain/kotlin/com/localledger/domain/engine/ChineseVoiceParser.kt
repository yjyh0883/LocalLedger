package com.localledger.domain.engine

import com.localledger.domain.model.TxType
import com.localledger.domain.util.MoneyCents
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.minus

data class VoiceParsedSegment(
    val rawSegment: String,
    val txType: TxType,
    val amountCents: Long,
    val occurredDate: String,
    val occurredTime: String,
    val occurredHour: Int,
    val merchantRaw: String,
    val merchantNorm: String,
    val note: String,
    val confidence: Double
)

object ChineseVoiceParser {
    private val splitRegex = Regex("""[，。；！？,;!]+|\s*(?:然后|还有|顺便|以及|另外|接着|又)\s*""")
    private val incomeRegex = Regex("""收到|入账|工资|兼职|赚了|报销|退款|进账|发薪""")
    private val spokenArabicKuaiRegex = Regex("""(\d+(?:\.\d{1,2})?)\s*[块元]\s*(\d{1,2})?""")
    private val plainArabicRegex = Regex("""(\d+(?:\.\d{1,2})?)""")
    private val chineseNumRegex = Regex("""([零一二两三四五六七八九十百千万]+)\s*[块元]?\s*([一二三四五六七八九])?""")
    private val timePrefixOnlyRegex = Regex("""^(今天|昨天|前天|昨晚|今早|早上|早晨|清晨|中午|下午|晚上|刚才)$""")

    private val stripTimeWordsRegex = Regex("""今天|昨天|前天|昨晚|今早|早上|早晨|清晨|中午|下午|晚上|刚才""")
    private val stripArabicAmountRegex = Regex("""\d+(?:\.\d{1,2})?\s*[块元毛角分]?\s*\d{0,2}[毛角分]?""")
    private val stripCnAmountRegex = Regex("""[零一二两三四五六七八九十百千万]+[块元][一二三四五六七八九]?""")
    private val stripFillerWordsRegex = Regex("""花了|消费了|消费|支付了|付了|一共|总共|收到|入账|块钱|块|元""")
    private val stripPunctRegex = Regex("""[，。；！？,.!?]""")

    private val cnDigits = mapOf(
        '零' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3,
        '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9
    )

    fun parseMulti(text: String, now: LocalDateTime): List<VoiceParsedSegment> {
        val raw = text.trim()
        if (raw.isEmpty()) return emptyList()

        val rawParts = raw.split(splitRegex).map { it.trim() }.filter { it.isNotEmpty() }
        if (rawParts.isEmpty()) return emptyList()

        // Merge pure time prefix (e.g. "昨晚，吃烧烤花了80") into the next segment.
        val mergedParts = mutableListOf<String>()
        var pendingPrefix = ""
        for (part in rawParts) {
            if (timePrefixOnlyRegex.matches(part) && parseSpokenAmountCents(part) == 0L) {
                pendingPrefix = "$pendingPrefix $part".trim()
            } else {
                mergedParts += if (pendingPrefix.isNotEmpty()) "$pendingPrefix $part" else part
                pendingPrefix = ""
            }
        }
        if (pendingPrefix.isNotEmpty() && mergedParts.isEmpty()) {
            mergedParts += pendingPrefix
        }

        // Inherit date/time context from earlier segments if trailing segments omit them.
        var inheritedDate = formatDate(now.date)
        var inheritedTime = formatTime(now.hour, now.minute)
        var inheritedHour = now.hour

        val results = mutableListOf<VoiceParsedSegment>()
        for ((index, part) in mergedParts.withIndex()) {
            val hasExplicitDate = Regex("""今天|昨天|昨晚|前天|今早""").containsMatchIn(part)
            val hasExplicitSlot = Regex("""早上|早晨|清晨|早饭|早餐|中午|午饭|午餐|下午|晚上|昨晚|晚饭|晚餐|夜宵""").containsMatchIn(part)

            val date = if (hasExplicitDate || index == 0) {
                resolveDate(part, now.date)
            } else {
                inheritedDate
            }
            val (timeStr, hour) = if (hasExplicitSlot || index == 0) {
                resolveTime(part, now)
            } else {
                inheritedTime to inheritedHour
            }

            inheritedDate = date
            inheritedTime = timeStr
            inheritedHour = hour

            val amountCents = parseSpokenAmountCents(part)
            if (mergedParts.size > 1 && amountCents <= 0L) continue

            val txType = if (incomeRegex.containsMatchIn(part)) TxType.INCOME else TxType.EXPENSE
            var merchant = part
                .replace(stripTimeWordsRegex, "")
                .replace(stripArabicAmountRegex, "")
                .replace(stripCnAmountRegex, "")
                .replace(stripFillerWordsRegex, "")
                .replace(stripPunctRegex, "")
                .trim()

            val hasMeaningfulMerchant = merchant.isNotEmpty()
            if (!hasMeaningfulMerchant) {
                merchant = if (txType == TxType.INCOME) "语音入账" else "语音消费"
            }

            val confidence = when {
                amountCents <= 0L -> 0.35
                hasMeaningfulMerchant -> 0.92
                else -> 0.68
            }

            results += VoiceParsedSegment(
                rawSegment = part,
                txType = txType,
                amountCents = amountCents,
                occurredDate = date,
                occurredTime = timeStr,
                occurredHour = hour,
                merchantRaw = merchant,
                merchantNorm = MerchantNormalizer.normalize(merchant),
                note = part,
                confidence = confidence
            )
        }
        return results
    }

    fun canSilentAutoSave(segments: List<VoiceParsedSegment>, fillResult: SmartFillResult): Boolean {
        if (segments.size != 1) return false
        val seg = segments.first()
        if (seg.amountCents <= 0L || seg.confidence < 0.85 || seg.merchantNorm.isEmpty()) return false
        return when (fillResult.primaryAttribution) {
            is MatchAttribution.Rule,
            is MatchAttribution.PinnedMemory,
            is MatchAttribution.ContextMemory,
            is MatchAttribution.MerchantMemory -> !fillResult.categoryId.isNullOrBlank() && !fillResult.accountId.isNullOrBlank()
            else -> false
        }
    }

    fun parseSpokenAmountCents(text: String): Long {
        // 1. Spoken "15块5" or "15元5" or "26.5元"
        val kuaiMatch = spokenArabicKuaiRegex.find(text)
        if (kuaiMatch != null) {
            val baseStr = kuaiMatch.groupValues[1]
            val jiaoStr = kuaiMatch.groupValues[2]
            val baseCents = MoneyCents.parseToCents(baseStr)
            if (baseCents != null) {
                if (jiaoStr.isNotEmpty() && !baseStr.contains('.')) {
                    val tail = when (jiaoStr.length) {
                        1 -> jiaoStr.toLong() * 10L
                        2 -> jiaoStr.toLong()
                        else -> 0L
                    }
                    return baseCents + tail
                }
                return baseCents
            }
        }

        // 2. Plain Arabic decimal
        val plainMatch = plainArabicRegex.find(text)
        if (plainMatch != null) {
            val parsed = MoneyCents.parseToCents(plainMatch.groupValues[1])
            if (parsed != null) return parsed
        }

        // 3. Spoken Chinese numerals (e.g., 三十八块, 十二块五, 两块二, 一千二百)
        val cnMatch = chineseNumRegex.find(text)
        if (cnMatch != null) {
            val intYuan = parseChineseInteger(cnMatch.groupValues[1])
            val jiaoDigit = cnMatch.groupValues[2].firstOrNull()?.let { cnDigits[it] } ?: 0
            val totalCents = intYuan * 100L + jiaoDigit * 10L
            if (totalCents > 0L) return totalCents
        }
        return 0L
    }

    private fun parseChineseInteger(cn: String): Long {
        var total = 0L
        var curr = 0L
        for (ch in cn) {
            when (ch) {
                '十' -> {
                    total += (if (curr == 0L) 1L else curr) * 10L
                    curr = 0L
                }
                '百' -> {
                    total += (if (curr == 0L) 1L else curr) * 100L
                    curr = 0L
                }
                '千' -> {
                    total += (if (curr == 0L) 1L else curr) * 1000L
                    curr = 0L
                }
                '万' -> {
                    total = (total + curr) * 10000L
                    curr = 0L
                }
                else -> {
                    val d = cnDigits[ch]
                    if (d != null) curr = d.toLong()
                }
            }
        }
        return total + curr
    }

    private fun resolveDate(text: String, today: LocalDate): String {
        val target = when {
            text.contains("前天") -> today.minus(2, DateTimeUnit.DAY)
            text.contains("昨天") || text.contains("昨晚") -> today.minus(1, DateTimeUnit.DAY)
            else -> today
        }
        return formatDate(target)
    }

    private fun resolveTime(text: String, now: LocalDateTime): Pair<String, Int> = when {
        Regex("""早上|早晨|清晨|早饭|早餐|今早""").containsMatchIn(text) -> "08:15" to 8
        Regex("""中午|午饭|午餐""").containsMatchIn(text) -> "12:20" to 12
        text.contains("下午") -> "15:30" to 15
        Regex("""晚上|昨晚|晚饭|晚餐|夜宵""").containsMatchIn(text) -> "20:00" to 20
        else -> formatTime(now.hour, now.minute) to now.hour
    }

    private fun formatDate(d: LocalDate): String {
        val m = d.monthNumber.toString().padStart(2, '0')
        val day = d.dayOfMonth.toString().padStart(2, '0')
        return "${d.year}-$m-$day"
    }

    private fun formatTime(hour: Int, minute: Int): String =
        "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
}
