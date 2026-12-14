package com.localledger.domain.engine

object MerchantNormalizer {
    private val trailingBranchRegex = Regex(
        """[（(][^）)]{1,20}(?:店|分店|广场店|中心店|旗舰店|专营店|小程序)[）)]$"""
    )
    private val prefixRegex = Regex(
        """^(?:美团外卖[-—]?|美团平台商户[-—]?|微信转账[-—]?|支付宝[-—]?)"""
    )

    fun normalize(raw: String): String {
        val halfWidth = toHalfWidth(raw).trim()
        if (halfWidth.isEmpty()) return ""
        val noPrefix = prefixRegex.replace(halfWidth, "").trim()
        val base = if (noPrefix.isNotEmpty()) noPrefix else halfWidth
        val noBranch = trailingBranchRegex.replace(base, "").trim()
        return (if (noBranch.isNotEmpty()) noBranch else base).lowercase()
    }

    private fun toHalfWidth(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch.code) {
                0x3000 -> sb.append(' ')
                in 0xFF01..0xFF5E -> sb.append((ch.code - 0xFEE0).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
