package com.localledger.domain.util

import kotlin.math.abs
import kotlin.math.roundToLong

object MoneyCents {
    private val validAmountRegex = Regex("""^\d+(?:\.\d{1,2})?$""")

    /**
     * Parses a decimal yuan string (e.g. "13.00", "¥1,234.5", "38") directly into integer cents
     * using pure Long arithmetic to eliminate IEEE-754 floating-point drift.
     */
    fun parseToCents(raw: String): Long? {
        val cleaned = raw
            .replace("¥", "")
            .replace("￥", "")
            .replace(",", "")
            .replace(" ", "")
            .trim()
        if (!validAmountRegex.matches(cleaned)) return null

        val dotIdx = cleaned.indexOf('.')
        return if (dotIdx < 0) {
            val yuan = cleaned.toLongOrNull() ?: return null
            if (yuan > Long.MAX_VALUE / 100L) return null
            yuan * 100L
        } else {
            val yuanPart = cleaned.substring(0, dotIdx)
            val fracPart = cleaned.substring(dotIdx + 1)
            val yuan = yuanPart.toLongOrNull() ?: return null
            val cents = when (fracPart.length) {
                1 -> fracPart.toLong() * 10L
                2 -> fracPart.toLong()
                else -> return null
            }
            if (yuan > (Long.MAX_VALUE - cents) / 100L) return null
            yuan * 100L + cents
        }
    }

    /**
     * Used strictly when migrating legacy v1.0 JSON backups that stored JS floats.
     */
    fun fromDoubleRounded(amount: Double): Long {
        require(!amount.isNaN() && !amount.isInfinite()) { "Invalid floating-point amount: $amount" }
        return (amount * 100.0).roundToLong()
    }

    fun formatYuan(cents: Long): String {
        val sign = if (cents < 0) "-" else ""
        val absCents = abs(cents)
        val yuan = absCents / 100L
        val rem = absCents % 100L
        val remStr = if (rem < 10) "0$rem" else "$rem"
        return "$sign$yuan.$remStr"
    }
}
