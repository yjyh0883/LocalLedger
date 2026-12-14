package com.localledger.domain.protocol

import com.localledger.domain.engine.MerchantNormalizer
import com.localledger.domain.model.TxType
import com.localledger.domain.util.MoneyCents
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class AgentImportEnvelope(
    @SerialName("schema_version") val schemaVersion: String = "1.0",
    @SerialName("agent_name") val agentName: String = "ExternalAgent",
    @SerialName("batch_id") val batchId: String? = null,
    val items: List<AgentBillItem> = emptyList()
)

@Serializable
data class AgentBillItem(
    @SerialName("occurred_at") val occurredAt: String = "",
    @SerialName("tx_type") val txType: String = "expense",
    val amount: String = "",
    val currency: String = "CNY",
    val merchant: String = "",
    val note: String = "",
    @SerialName("payment_channel_hint") val paymentChannelHint: String? = null,
    @SerialName("category_hint") val categoryHint: String? = null,
    val confidence: Double = 0.85,
    @SerialName("source_ref") val sourceRef: String? = null
)

data class ValidatedAgentItem(
    val occurredAtEpochMs: Long,
    val occurredDate: String,
    val occurredTime: String,
    val txType: TxType,
    val amountCents: Long,
    val currency: String,
    val merchantRaw: String,
    val merchantNorm: String,
    val note: String,
    val paymentChannelHint: String?,
    val categoryHint: String?,
    val confidence: Double,
    val isLowConfidence: Boolean,
    val yearInferred: Boolean,
    val sourceRef: String?
)

data class AgentItemError(
    val index: Int,
    val reason: String
)

data class AgentImportParseResult(
    val envelopeError: String? = null,
    val agentName: String = "ExternalAgent",
    val batchId: String? = null,
    val validItems: List<ValidatedAgentItem> = emptyList(),
    val itemErrors: List<AgentItemError> = emptyList()
) {
    val isEnvelopeValid: Boolean get() = envelopeError == null
}

object AgentImportSchema {
    const val SUPPORTED_VERSION = "1.0"
    const val LOW_CONFIDENCE_THRESHOLD = 0.75

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val fullDateTimeRegex = Regex("""^(\d{4})[-/](\d{1,2})[-/](\d{1,2})(?:[T\s](\d{1,2}):(\d{2})(?::(\d{2}))?)?""")
    private val shortDateTimeRegex = Regex("""^(\d{1,2})[-/](\d{1,2})(?:[T\s](\d{1,2}):(\d{2}))?""")

    fun parseAndValidate(
        rawText: String,
        fallbackYear: Int,
        timeZone: TimeZone = TimeZone.currentSystemDefault()
    ): AgentImportParseResult {
        val stripped = stripMarkdownFence(rawText)
        if (stripped.isBlank()) {
            return AgentImportParseResult(envelopeError = "Empty agent payload")
        }

        val envelope = try {
            json.decodeFromString<AgentImportEnvelope>(stripped)
        } catch (e: Exception) {
            return AgentImportParseResult(envelopeError = "Malformed JSON: ${e.message}")
        }

        if (envelope.schemaVersion != SUPPORTED_VERSION) {
            return AgentImportParseResult(
                envelopeError = "Unsupported schema_version '${envelope.schemaVersion}', expected '$SUPPORTED_VERSION'"
            )
        }

        val valid = mutableListOf<ValidatedAgentItem>()
        val errors = mutableListOf<AgentItemError>()

        for ((idx, item) in envelope.items.withIndex()) {
            val amountCents = MoneyCents.parseToCents(item.amount)
            if (amountCents == null || amountCents <= 0L) {
                errors += AgentItemError(idx, "Invalid amount '${item.amount}'")
                continue
            }

            val parsedTime = parseOccurredAt(item.occurredAt.trim(), fallbackYear, timeZone)
            if (parsedTime == null) {
                errors += AgentItemError(idx, "Invalid occurred_at '${item.occurredAt}'")
                continue
            }

            val txType = TxType.fromWire(item.txType.trim())
            val merchantRaw = item.merchant.trim().ifEmpty { item.note.trim().ifEmpty { "未知商户" } }
            val confidence = item.confidence.coerceIn(0.0, 1.0)
            val isLowConf = confidence < LOW_CONFIDENCE_THRESHOLD || parsedTime.yearInferred

            valid += ValidatedAgentItem(
                occurredAtEpochMs = parsedTime.epochMs,
                occurredDate = parsedTime.date,
                occurredTime = parsedTime.time,
                txType = txType,
                amountCents = amountCents,
                currency = item.currency.ifBlank { "CNY" },
                merchantRaw = merchantRaw,
                merchantNorm = MerchantNormalizer.normalize(merchantRaw),
                note = item.note.trim(),
                paymentChannelHint = item.paymentChannelHint?.trim()?.takeIf { it.isNotEmpty() },
                categoryHint = item.categoryHint?.trim()?.takeIf { it.isNotEmpty() },
                confidence = confidence,
                isLowConfidence = isLowConf,
                yearInferred = parsedTime.yearInferred,
                sourceRef = item.sourceRef
            )
        }

        return AgentImportParseResult(
            envelopeError = null,
            agentName = envelope.agentName.ifBlank { "ExternalAgent" },
            batchId = envelope.batchId,
            validItems = valid,
            itemErrors = errors
        )
    }

    private fun stripMarkdownFence(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val firstNewline = trimmed.indexOf('\n')
        if (firstNewline < 0) return trimmed
        val withoutOpen = trimmed.substring(firstNewline + 1)
        val closeIdx = withoutOpen.lastIndexOf("```")
        return if (closeIdx >= 0) withoutOpen.substring(0, closeIdx).trim() else withoutOpen.trim()
    }

    private data class ParsedTimestamp(
        val epochMs: Long,
        val date: String,
        val time: String,
        val yearInferred: Boolean
    )

    private fun parseOccurredAt(raw: String, fallbackYear: Int, tz: TimeZone): ParsedTimestamp? {
        if (raw.isEmpty()) return null

        // 1. Try strict ISO-8601 Instant (e.g. 2026-12-14T11:31:00+08:00 or Z)
        runCatching {
            val instant = Instant.parse(raw)
            val ldt = instant.toLocalDateTime(tz)
            return ParsedTimestamp(
                epochMs = instant.toEpochMilliseconds(),
                date = formatDate(ldt.year, ldt.monthNumber, ldt.dayOfMonth),
                time = formatTime(ldt.hour, ldt.minute),
                yearInferred = false
            )
        }

        // 2. Try YYYY-MM-DD[ HH:mm[:ss]]
        val full = fullDateTimeRegex.find(raw)
        if (full != null) {
            val y = full.groupValues[1].toIntOrNull() ?: return null
            val m = full.groupValues[2].toIntOrNull()?.takeIf { it in 1..12 } ?: return null
            val d = full.groupValues[3].toIntOrNull()?.takeIf { it in 1..31 } ?: return null
            val hh = full.groupValues[4].toIntOrNull()?.coerceIn(0, 23) ?: 12
            val mm = full.groupValues[5].toIntOrNull()?.coerceIn(0, 59) ?: 0
            val ss = full.groupValues[6].toIntOrNull()?.coerceIn(0, 59) ?: 0
            return runCatching {
                val epochMs = LocalDateTime(y, m, d, hh, mm, ss, 0).toInstant(tz).toEpochMilliseconds()
                ParsedTimestamp(epochMs, formatDate(y, m, d), formatTime(hh, mm), yearInferred = false)
            }.getOrNull()
        }

        // 3. Try MM-DD[ HH:mm] (year missing -> low confidence flag)
        val short = shortDateTimeRegex.find(raw)
        if (short != null) {
            val m = short.groupValues[1].toIntOrNull()?.takeIf { it in 1..12 } ?: return null
            val d = short.groupValues[2].toIntOrNull()?.takeIf { it in 1..31 } ?: return null
            val hh = short.groupValues[3].toIntOrNull()?.coerceIn(0, 23) ?: 12
            val mm = short.groupValues[4].toIntOrNull()?.coerceIn(0, 59) ?: 0
            return runCatching {
                val epochMs = LocalDateTime(fallbackYear, m, d, hh, mm, 0, 0).toInstant(tz).toEpochMilliseconds()
                ParsedTimestamp(epochMs, formatDate(fallbackYear, m, d), formatTime(hh, mm), yearInferred = true)
            }.getOrNull()
        }

        return null
    }

    private fun formatDate(y: Int, m: Int, d: Int): String =
        "$y-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"

    private fun formatTime(h: Int, m: Int): String =
        "${h.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}"
}
