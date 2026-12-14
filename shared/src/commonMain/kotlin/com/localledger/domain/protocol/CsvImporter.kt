package com.localledger.domain.protocol

import com.localledger.domain.engine.MerchantNormalizer
import com.localledger.domain.model.TxSource
import com.localledger.domain.model.TxType
import com.localledger.domain.util.MoneyCents
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

data class CsvDraftItem(
    val occurredAtEpochMs: Long,
    val occurredDate: String,
    val occurredTime: String,
    val txType: TxType,
    val amountCents: Long,
    val merchantRaw: String,
    val merchantNorm: String,
    val note: String,
    val source: TxSource,
    val includeInStats: Boolean,
    val paymentChannelHint: String?
)

data class ParsedCsvResult(
    val source: TxSource,
    val items: List<CsvDraftItem>,
    val skippedInvalidRows: Int
)

object CsvImporter {
    private val dateRegex = Regex("""(\d{4})[-/](\d{1,2})[-/](\d{1,2})""")
    private val timeRegex = Regex("""(\d{1,2}):(\d{2})""")

    fun parse(csvContent: String, timeZone: TimeZone = TimeZone.currentSystemDefault()): ParsedCsvResult {
        val cleanContent = csvContent.removePrefix("\uFEFF")
        val lines = cleanContent.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()

        var headerIdx = -1
        var detectedSource = TxSource.WECHAT_CSV

        for (i in lines.indices) {
            val line = lines[i]
            if (line.contains("交易时间") && (line.contains("交易对方") || line.contains("金额"))) {
                headerIdx = i
                if (line.contains("商品说明") || line.contains("收/付款方式") || line.contains("支付宝")) {
                    detectedSource = TxSource.ALIPAY_CSV
                }
                break
            }
        }

        if (headerIdx == -1) {
            return ParsedCsvResult(source = detectedSource, items = emptyList(), skippedInvalidRows = 0)
        }

        val headers = parseCsvLine(lines[headerIdx])
        val idxTime = headers.indexOfFirst { it.contains("交易时间") }
        val idxTxCategory = headers.indexOfFirst { it.contains("交易类型") || it.contains("交易分类") }
        val idxMerchant = headers.indexOfFirst { it.contains("交易对方") }
        val idxGoods = headers.indexOfFirst { it.contains("商品") }
        val idxType = headers.indexOfFirst { it.contains("收/支") }
        val idxAmount = headers.indexOfFirst { it.contains("金额") }
        val idxChannel = headers.indexOfFirst { it.contains("支付方式") || it.contains("收/付款方式") }

        if (idxTime < 0 || idxAmount < 0) {
            return ParsedCsvResult(source = detectedSource, items = emptyList(), skippedInvalidRows = 0)
        }

        val items = mutableListOf<CsvDraftItem>()
        var skipped = 0

        for (i in (headerIdx + 1) until lines.size) {
            val line = lines[i]
            if (line.startsWith("---")) continue
            val cols = parseCsvLine(line)
            if (cols.size <= maxOf(idxTime, idxAmount)) {
                skipped++
                continue
            }

            val rawTime = cols[idxTime]
            val dateMatch = dateRegex.find(rawTime)
            if (dateMatch == null) {
                skipped++
                continue
            }
            val year = dateMatch.groupValues[1].toInt()
            val month = dateMatch.groupValues[2].toInt()
            val day = dateMatch.groupValues[3].toInt()
            val dateStr = "$year-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"

            val timeMatch = timeRegex.find(rawTime)
            val hour = timeMatch?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 23) ?: 12
            val minute = timeMatch?.groupValues?.get(2)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
            val timeStr = "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"

            val amountCents = MoneyCents.parseToCents(cols[idxAmount])
            if (amountCents == null || amountCents <= 0L) {
                skipped++
                continue
            }

            val rawType = cols.getOrNull(idxType) ?: "支出"
            val isNeutral = rawType.contains("中性") || rawType.contains("不计收支")
            val txType = when {
                rawType.contains("收入") -> TxType.INCOME
                isNeutral -> TxType.EXPENSE
                else -> TxType.EXPENSE
            }

            val merchantRaw = cols.getOrNull(idxMerchant)?.trim().orEmpty().ifEmpty { "未知商户" }
            val merchantNorm = MerchantNormalizer.normalize(merchantRaw)
            val goods = cols.getOrNull(idxGoods)?.trim().orEmpty().let { if (it == "/") "" else it }
            val txKind = cols.getOrNull(idxTxCategory)?.trim().orEmpty()
            val note = goods.ifEmpty { txKind }
            val channelHint = cols.getOrNull(idxChannel)?.trim()?.takeIf { it.isNotEmpty() && it != "/" }

            val epochMs = LocalDateTime(year, month, day, hour, minute, 0, 0)
                .toInstant(timeZone)
                .toEpochMilliseconds()

            items += CsvDraftItem(
                occurredAtEpochMs = epochMs,
                occurredDate = dateStr,
                occurredTime = timeStr,
                txType = txType,
                amountCents = amountCents,
                merchantRaw = merchantRaw,
                merchantNorm = merchantNorm,
                note = note,
                source = detectedSource,
                includeInStats = !isNeutral,
                paymentChannelHint = channelHint
            )
        }

        return ParsedCsvResult(source = detectedSource, items = items, skippedInvalidRows = skipped)
    }

    fun parseCsvLine(line: String): List<String> {
        val res = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        cur.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == ',' && !inQuotes -> {
                    res += cur.toString().trim()
                    cur.clear()
                }
                else -> cur.append(ch)
            }
            i++
        }
        res += cur.toString().trim()
        return res
    }
}
