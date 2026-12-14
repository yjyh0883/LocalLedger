package com.localledger.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localledger.domain.model.Transaction
import com.localledger.domain.model.TxType
import com.localledger.ui.components.CategoryDonutChart
import com.localledger.ui.components.DailyTrendBarChart
import com.localledger.ui.state.LedgerController
import com.localledger.ui.state.LedgerUiState
import com.localledger.ui.theme.LedgerColors
import com.localledger.ui.theme.formatDisplayAmount
import com.localledger.ui.theme.formatMonthDisplay
import com.localledger.ui.theme.parseHexColor

@Composable
fun AnalyticsScreen(
    state: LedgerUiState,
    controller: LedgerController,
    onOpenTx: (Transaction) -> Unit,
    modifier: Modifier = Modifier
) {
    val barColor = if (state.analyticsType == TxType.EXPENSE) LedgerColors.Emerald500 else LedgerColors.IncomeGreen
    val drillDownTxs = if (state.highlightedCategoryId == null) {
        emptyList()
    } else {
        state.monthTransactions.filter {
            it.txType == state.analyticsType &&
                (!state.excludeTransfers || it.includeInStats) &&
                (it.categoryId ?: "cat_uncategorized") == state.highlightedCategoryId
        }.sortedByDescending { it.amountCents }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(LedgerColors.CanvasBg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top header controls
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { controller.stepMonth(-1) }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "上月")
                            }
                            Text(
                                text = formatMonthDisplay(state.selectedMonth),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = LedgerColors.TextPrimary
                            )
                            IconButton(onClick = { controller.stepMonth(1) }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "下月")
                            }
                        }

                        Surface(
                            color = if (state.excludeTransfers) LedgerColors.Emerald50 else Color(0xFFF1F5F9),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { controller.toggleExcludeTransfers() }
                        ) {
                            Text(
                                text = if (state.excludeTransfers) "✓ 已剔除转账" else "包含转账",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (state.excludeTransfers) LedgerColors.Emerald700 else LedgerColors.TextSecondary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFFF1F5F9), RoundedCornerShape(12.dp))
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(TxType.EXPENSE to "支出构成", TxType.INCOME to "收入构成").forEach { (type, label) ->
                            val selected = state.analyticsType == type
                            Surface(
                                color = if (selected) Color.White else Color.Transparent,
                                shape = RoundedCornerShape(10.dp),
                                shadowElevation = if (selected) 1.dp else 0.dp,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { controller.selectAnalyticsType(type) }
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) LedgerColors.Emerald600 else LedgerColors.TextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Donut chart + Top 5 legend
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("分类占比环形图", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        if (state.highlightedCategoryId != null) {
                            Text(
                                text = "点击清除筛选",
                                fontSize = 11.sp,
                                color = LedgerColors.Emerald600,
                                modifier = Modifier.clickable { controller.toggleHighlightCategory(null) }
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    if (state.categoryStats.isEmpty()) {
                        Text(
                            text = "本月暂无该类型记账数据",
                            fontSize = 13.sp,
                            color = LedgerColors.TextMuted,
                            modifier = Modifier.padding(vertical = 24.dp)
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CategoryDonutChart(
                                stats = state.categoryStats,
                                highlightedCategoryId = state.highlightedCategoryId,
                                totalCents = state.analyticsTotalCents,
                                hideAmounts = state.hideAmounts,
                                onSelectCategory = { controller.toggleHighlightCategory(it) }
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                state.categoryStats.take(5).forEach { stat ->
                                    val highlighted = state.highlightedCategoryId == stat.category.id
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(
                                                if (highlighted) LedgerColors.Emerald50 else Color.Transparent,
                                                RoundedCornerShape(8.dp)
                                            )
                                            .clickable { controller.toggleHighlightCategory(stat.category.id) }
                                            .padding(horizontal = 6.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .background(parseHexColor(stat.category.colorHex), CircleShape)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = stat.category.name,
                                            fontSize = 12.sp,
                                            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = "${((stat.percentage * 10f).toInt() / 10f)}%",
                                            fontSize = 11.sp,
                                            color = LedgerColors.TextSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Daily trend bar chart
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("每日趋势", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    DailyTrendBarChart(
                        bars = state.dailyBars,
                        barColor = barColor,
                        hideAmounts = state.hideAmounts
                    )
                }
            }
        }

        // Ranked progress bars
        if (state.categoryStats.isNotEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("分类排行（点击下钻明细）", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        state.categoryStats.forEach { stat ->
                            val highlighted = state.highlightedCategoryId == stat.category.id
                            val catColor = parseHexColor(stat.category.colorHex)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (highlighted) LedgerColors.Emerald50 else Color.Transparent,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable { controller.toggleHighlightCategory(stat.category.id) }
                                    .padding(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${stat.category.icon} ${stat.category.name} (${stat.count}笔)",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = LedgerColors.TextPrimary
                                    )
                                    Text(
                                        text = "${formatDisplayAmount(stat.amountCents, state.hideAmounts)} (${((stat.percentage * 10f).toInt() / 10f)}%)",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = LedgerColors.TextPrimary
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { (stat.percentage / 100f).coerceIn(0f, 1f) },
                                    color = catColor,
                                    trackColor = Color(0xFFF1F5F9),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                )
                            }
                        }
                    }
                }
            }
        }

        // Drill-down transactions for highlighted category
        if (drillDownTxs.isNotEmpty()) {
            item {
                Text(
                    text = "下钻明细（${drillDownTxs.size} 笔）",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = LedgerColors.TextSecondary,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(drillDownTxs, key = { it.id }) { tx ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.clickable { onOpenTx(tx) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tx.merchantRaw.ifBlank { "未命名商户" },
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "${tx.occurredDate} ${tx.occurredTime} · ${tx.note}".trimEnd(' ', '·'),
                                fontSize = 11.sp,
                                color = LedgerColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = formatDisplayAmount(tx.amountCents, state.hideAmounts),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
