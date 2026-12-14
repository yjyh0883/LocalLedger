package com.localledger.domain.model

enum class TxType(val wire: String) {
    EXPENSE("expense"),
    INCOME("income"),
    TRANSFER("transfer");

    companion object {
        fun fromWire(value: String?): TxType =
            entries.firstOrNull { it.wire.equals(value, ignoreCase = true) } ?: EXPENSE
    }
}

enum class AccountType(val wire: String) {
    CASH("cash"),
    DEBIT_CARD("debit_card"),
    CREDIT_CARD("credit_card"),
    WECHAT("wechat"),
    ALIPAY("alipay"),
    TRANSIT("transit"),
    OTHER("other");

    companion object {
        fun fromWire(value: String?): AccountType =
            entries.firstOrNull { it.wire.equals(value, ignoreCase = true) } ?: OTHER
    }
}

enum class TxSource(val wire: String) {
    MANUAL("manual"),
    VOICE("voice"),
    AGENT_JSON("agent_json"),
    SCREENSHOT_OCR("screenshot_ocr"),
    WECHAT_CSV("wechat_csv"),
    ALIPAY_CSV("alipay_csv");

    companion object {
        fun fromWire(value: String?): TxSource =
            entries.firstOrNull { it.wire.equals(value, ignoreCase = true) } ?: MANUAL
    }
}

enum class RuleMatchField(val wire: String) {
    ANY("any"),
    MERCHANT("merchant"),
    NOTE("note");

    companion object {
        fun fromWire(value: String?): RuleMatchField =
            entries.firstOrNull { it.wire.equals(value, ignoreCase = true) } ?: ANY
    }
}

enum class RuleMatchType(val wire: String) {
    CONTAINS("contains"),
    REGEX("regex"),
    EXACT("exact");

    companion object {
        fun fromWire(value: String?): RuleMatchType =
            entries.firstOrNull { it.wire.equals(value, ignoreCase = true) } ?: CONTAINS
    }
}

enum class MemoryScope(val wire: String) {
    MERCHANT("merchant"),
    MERCHANT_CONTEXT("merchant_context"),
    SOURCE_DEFAULT("source_default");

    companion object {
        fun fromWire(value: String?): MemoryScope =
            entries.firstOrNull { it.wire.equals(value, ignoreCase = true) } ?: MERCHANT
    }
}

enum class AmountBucket(val wire: String) {
    ANY("any"),
    B_0_30("0-30"),
    B_30_100("30-100"),
    B_100_500("100-500"),
    B_500_PLUS("500+");

    companion object {
        fun fromCents(cents: Long): AmountBucket = when {
            cents <= 0L -> ANY
            cents <= 3_000L -> B_0_30
            cents <= 10_000L -> B_30_100
            cents <= 50_000L -> B_100_500
            else -> B_500_PLUS
        }

        fun fromWire(value: String?): AmountBucket =
            entries.firstOrNull { it.wire.equals(value, ignoreCase = true) } ?: ANY
    }
}

enum class TimeSlot(val wire: String) {
    ANY("any"),
    MORNING("morning"),
    NOON("noon"),
    AFTERNOON("afternoon"),
    EVENING("evening"),
    NIGHT("night");

    companion object {
        fun fromHour(hour: Int?): TimeSlot = when (hour) {
            null -> ANY
            in 5..10 -> MORNING
            in 11..14 -> NOON
            in 15..17 -> AFTERNOON
            in 18..22 -> EVENING
            in 0..4, 23 -> NIGHT
            else -> ANY
        }

        fun fromWire(value: String?): TimeSlot =
            entries.firstOrNull { it.wire.equals(value, ignoreCase = true) } ?: ANY
    }
}

enum class BatchStatus(val wire: String) {
    COMMITTED("committed"),
    ROLLED_BACK("rolled_back");

    companion object {
        fun fromWire(value: String?): BatchStatus =
            entries.firstOrNull { it.wire.equals(value, ignoreCase = true) } ?: COMMITTED
    }
}

data class Account(
    val id: String,
    val name: String,
    val accountType: AccountType,
    val currency: String = "CNY",
    val initialBalanceCents: Long = 0L,
    val currentBalanceCents: Long = 0L,
    val billingDay: Int? = null,
    val dueDay: Int? = null,
    val isDefault: Boolean = false,
    val includeInNetWorth: Boolean = true,
    val archived: Boolean = false,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)

data class Category(
    val id: String,
    val parentId: String? = null,
    val name: String,
    val icon: String,
    val colorHex: String,
    val txType: TxType,
    val sortOrder: Int = 0,
    val isSystem: Boolean = false
)

data class ImportBatch(
    val id: String,
    val sourceType: String,
    val agentName: String? = null,
    val totalCount: Int,
    val importedCount: Int,
    val duplicateCount: Int = 0,
    val skippedCount: Int = 0,
    val status: BatchStatus = BatchStatus.COMMITTED,
    val createdAtEpochMs: Long
)

data class Transaction(
    val id: String,
    val occurredAtEpochMs: Long,
    val occurredDate: String,
    val occurredMonth: String,
    val occurredTime: String,
    val txType: TxType,
    val amountCents: Long,
    val currency: String = "CNY",
    val accountId: String,
    val toAccountId: String? = null,
    val categoryId: String? = null,
    val merchantRaw: String = "",
    val merchantNorm: String = "",
    val note: String = "",
    val includeInStats: Boolean = true,
    val source: TxSource = TxSource.MANUAL,
    val importBatchId: String? = null,
    val matchedBy: String = "manual",
    val confidenceScore: Double? = null,
    val dedupHash: String = "",
    val rawPayload: String? = null,
    val deletedAtEpochMs: Long? = null,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L
)

data class Rule(
    val id: String,
    val name: String,
    val priority: Int,
    val enabled: Boolean = true,
    val matchField: RuleMatchField = RuleMatchField.ANY,
    val matchType: RuleMatchType = RuleMatchType.CONTAINS,
    val pattern: String,
    val minAmountCents: Long? = null,
    val maxAmountCents: Long? = null,
    val timeSlot: TimeSlot? = null,
    val targetCategoryId: String? = null,
    val targetAccountId: String? = null,
    val setIncludeInStats: Boolean = true,
    val customNote: String = ""
)

data class MemoryProfile(
    val id: String,
    val memoryScope: MemoryScope,
    val matchKey: String,
    val amountBucket: AmountBucket = AmountBucket.ANY,
    val timeSlot: TimeSlot = TimeSlot.ANY,
    val preferredAccountId: String? = null,
    val preferredCategoryId: String? = null,
    val preferredTxType: TxType? = null,
    val preferredIncludeInStats: Boolean? = null,
    val preferredNote: String? = null,
    val hitCount: Int = 1,
    val decayScore: Double = 1.0,
    val isPinned: Boolean = false,
    val lastUsedEpochMs: Long = 0L
)
