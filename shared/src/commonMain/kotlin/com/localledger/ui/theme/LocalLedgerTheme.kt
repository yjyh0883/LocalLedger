package com.localledger.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.localledger.domain.util.MoneyCents

object LedgerColors {
    val Emerald500 = Color(0xFF2EAE67)
    val Emerald600 = Color(0xFF259657)
    val Emerald700 = Color(0xFF1D7A46)
    val Emerald50 = Color(0xFFECFDF5)
    val Emerald100 = Color(0xFFD1FAE5)

    val CanvasBg = Color(0xFFF4F6F8)
    val CardBg = Color(0xFFFFFFFF)
    val BorderLight = Color(0xFFE2E8F0)
    val TextPrimary = Color(0xFF1E293B)
    val TextSecondary = Color(0xFF64748B)
    val TextMuted = Color(0xFF94A3B8)

    val ExpenseRed = Color(0xFFEF4444)
    val IncomeGreen = Color(0xFF10B981)
    val TransferSlate = Color(0xFF64748B)
    val WarningAmber = Color(0xFFF59E0B)
    val WarningBg = Color(0xFFFEF3C7)
}

private val LightColorScheme = lightColorScheme(
    primary = LedgerColors.Emerald500,
    onPrimary = Color.White,
    primaryContainer = LedgerColors.Emerald50,
    onPrimaryContainer = LedgerColors.Emerald700,
    secondary = LedgerColors.Emerald600,
    background = LedgerColors.CanvasBg,
    onBackground = LedgerColors.TextPrimary,
    surface = LedgerColors.CardBg,
    onSurface = LedgerColors.TextPrimary,
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = LedgerColors.TextSecondary,
    outline = LedgerColors.BorderLight,
    error = LedgerColors.ExpenseRed
)

@Composable
fun LocalLedgerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColorScheme,
        content = content
    )
}

fun parseHexColor(hex: String, fallback: Color = LedgerColors.TextMuted): Color {
    val clean = hex.trim().removePrefix("#")
    return runCatching {
        when (clean.length) {
            6 -> Color((0xFF000000L or clean.toLong(16)).toInt())
            8 -> Color(clean.toLong(16).toInt())
            else -> fallback
        }
    }.getOrDefault(fallback)
}

fun formatDisplayAmount(cents: Long, hideAmounts: Boolean, prefix: String = "¥"): String {
    if (hideAmounts) return "${prefix}****"
    return "$prefix${MoneyCents.formatYuan(cents)}"
}

fun formatMonthDisplay(ym: String): String {
    val parts = ym.split("-")
    val y = parts.getOrNull(0) ?: "2026"
    val m = parts.getOrNull(1)?.toIntOrNull() ?: 12
    return "${y}年${m}月"
}
