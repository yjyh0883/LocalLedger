package com.localledger.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localledger.domain.model.AccountType
import com.localledger.domain.model.Rule
import com.localledger.ui.state.CategoryStat
import com.localledger.ui.state.DailyBarPoint
import com.localledger.ui.theme.LedgerColors
import com.localledger.ui.theme.formatDisplayAmount
import com.localledger.ui.theme.parseHexColor
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot

@Composable
fun CategoryDonutChart(
    stats: List<CategoryStat>,
    highlightedCategoryId: String?,
    totalCents: Long,
    hideAmounts: Boolean,
    onSelectCategory: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeStat = stats.firstOrNull { it.category.id == highlightedCategoryId }
    val centerTitle = activeStat?.category?.name ?: "总计"
    val centerAmount = activeStat?.amountCents ?: totalCents

    val sweepAngles = stats.map { stat ->
        if (totalCents > 0L) (stat.amountCents.toFloat() / totalCents.toFloat()) * 360f else 0f
    }

    Box(
        modifier = modifier.size(164.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .size(156.dp)
                .pointerInput(stats, totalCents, highlightedCategoryId) {
                    detectTapGestures { offset ->
                        if (totalCents <= 0L || stats.isEmpty()) return@detectTapGestures
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val dx = offset.x - cx
                        val dy = offset.y - cy
                        val dist = hypot(dx, dy)
                        if (dist < size.width * 0.20f) {
                            onSelectCategory(null)
                            return@detectTapGestures
                        }
                        var angle = (atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat() + 90f
                        if (angle < 0f) angle += 360f
                        var acc = 0f
                        for (i in stats.indices) {
                            val sweep = sweepAngles[i]
                            if (angle in acc..(acc + sweep)) {
                                onSelectCategory(stats[i].category.id)
                                return@detectTapGestures
                            }
                            acc += sweep
                        }
                    }
                }
        ) {
            val strokePx = 22.dp.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            val topLeft = Offset(inset, inset)

            if (stats.isEmpty() || totalCents <= 0L) {
                drawArc(
                    color = Color(0xFFE2E8F0),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx)
                )
            } else {
                var startAngle = -90f
                for (i in stats.indices) {
                    val stat = stats[i]
                    val sweep = sweepAngles[i]
                    val isDimmed = highlightedCategoryId != null && highlightedCategoryId != stat.category.id
                    val color = parseHexColor(stat.category.colorHex).copy(alpha = if (isDimmed) 0.25f else 1f)
                    val gap = if (stats.size > 1 && sweep > 4f) 2f else 0f
                    drawArc(
                        color = color,
                        startAngle = startAngle,
                        sweepAngle = (sweep - gap).coerceAtLeast(1f),
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Butt)
                    )
                    startAngle += sweep
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 24.dp)
        ) {
            Text(
                text = centerTitle,
                fontSize = 11.sp,
                color = LedgerColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = formatDisplayAmount(centerAmount, hideAmounts),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = LedgerColors.TextPrimary,
                maxLines = 1
            )
        }
    }
}

@Composable
fun DailyTrendBarChart(
    bars: List<DailyBarPoint>,
    barColor: Color,
    hideAmounts: Boolean,
    modifier: Modifier = Modifier
) {
    val maxCents = bars.maxOfOrNull { it.amountCents }?.coerceAtLeast(100L) ?: 100L
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "峰值 ${formatDisplayAmount(bars.maxOfOrNull { it.amountCents } ?: 0L, hideAmounts)}",
                fontSize = 11.sp,
                color = LedgerColors.TextSecondary
            )
            Text(
                text = "共 ${bars.count { it.amountCents > 0L }} 天有记录",
                fontSize = 11.sp,
                color = LedgerColors.TextMuted
            )
        }
        Spacer(Modifier.height(8.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(96.dp)
        ) {
            if (bars.isEmpty()) return@Canvas
            val count = bars.size
            val slotWidth = size.width / count.toFloat()
            val barWidth = (slotWidth * 0.62f).coerceAtLeast(2.dp.toPx())
            val baselineY = size.height

            // Baseline
            drawLine(
                color = Color(0xFFE2E8F0),
                start = Offset(0f, baselineY),
                end = Offset(size.width, baselineY),
                strokeWidth = 1.dp.toPx()
            )

            bars.forEachIndexed { idx, point ->
                val ratio = point.amountCents.toFloat() / maxCents.toFloat()
                val h = if (point.amountCents > 0L) (size.height * 0.92f * ratio).coerceAtLeast(4.dp.toPx()) else 2.dp.toPx()
                val x = idx * slotWidth + (slotWidth - barWidth) / 2f
                val y = size.height - h
                val color = if (point.amountCents > 0L) barColor else Color(0xFFE2E8F0)
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x, y),
                    size = Size(barWidth, h),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("1日", fontSize = 10.sp, color = LedgerColors.TextMuted)
            Text("10日", fontSize = 10.sp, color = LedgerColors.TextMuted)
            Text("20日", fontSize = 10.sp, color = LedgerColors.TextMuted)
            Text("${bars.size.coerceAtLeast(28)}日", fontSize = 10.sp, color = LedgerColors.TextMuted)
        }
    }
}

@Composable
fun AttributionBadge(
    matchedBy: String,
    rules: List<Rule>,
    modifier: Modifier = Modifier
) {
    val (label, bg, fg) = when {
        matchedBy.startsWith("rule:") -> {
            val ruleId = matchedBy.removePrefix("rule:")
            val name = rules.firstOrNull { it.id == ruleId }?.name ?: "规则"
            Triple("规则·$name", LedgerColors.Emerald50, LedgerColors.Emerald700)
        }
        matchedBy.startsWith("memory:") -> Triple("记忆预填", Color(0xFFEFF6FF), Color(0xFF1D4ED8))
        matchedBy == "smart" -> Triple("语义识别", Color(0xFFF5F3FF), Color(0xFF6D28D9))
        else -> return
    }

    Text(
        text = label,
        fontSize = 10.sp,
        fontWeight = FontWeight.Medium,
        color = fg,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .background(bg, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

fun accountTypeLabel(type: AccountType): String = when (type) {
    AccountType.CASH -> "现金"
    AccountType.DEBIT_CARD -> "储蓄卡"
    AccountType.CREDIT_CARD -> "信用卡"
    AccountType.WECHAT -> "微信"
    AccountType.ALIPAY -> "支付宝"
    AccountType.TRANSIT -> "交通卡"
    AccountType.OTHER -> "其他"
}
