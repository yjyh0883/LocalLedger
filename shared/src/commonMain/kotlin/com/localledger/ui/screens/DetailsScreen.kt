package com.localledger.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localledger.domain.model.Account
import com.localledger.domain.model.Category
import com.localledger.domain.model.Rule
import com.localledger.domain.model.Transaction
import com.localledger.domain.model.TxType
import com.localledger.ui.components.AttributionBadge
import com.localledger.ui.state.LedgerController
import com.localledger.ui.state.LedgerUiState
import com.localledger.ui.theme.LedgerColors
import com.localledger.ui.theme.formatDisplayAmount
import com.localledger.ui.theme.formatMonthDisplay
import com.localledger.ui.theme.parseHexColor

@Composable
fun DetailsScreen(
    state: LedgerUiState,
    controller: LedgerController,
    onOpenManualModal: (Transaction?) -> Unit,
    onOpenVoiceModal: () -> Unit,
    modifier: Modifier = Modifier
) {
    val catMap = state.categories.associateBy { it.id }
    val accMap = state.allAccounts.associateBy { it.id }

    Box(modifier = modifier.fillMaxSize().background(LedgerColors.CanvasBg)) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 148.dp)
        ) {
            item {
                EmeraldHeaderCard(
                    state = state,
                    onPrevMonth = { controller.stepMonth(-1) },
                    onNextMonth = { controller.stepMonth(1) },
                    onToggleHideAmounts = { controller.toggleHideAmounts() },
                    onToggleExcludeTransfers = { controller.toggleExcludeTransfers() },
                    onSelectAccountFilter = { controller.selectFilterAccount(it) }
                )
            }

            item {
                SearchAndCategoryFilterBar(
                    state = state,
                    onQueryChange = { controller.updateSearchQuery(it) },
                    onSelectCategory = { controller.selectFilterCategory(it) }
                )
            }

            if (state.dayGroups.isEmpty()) {
                item {
                    EmptyDetailsCard(
                        onOpenManual = { onOpenManualModal(null) },
                        onOpenVoice = onOpenVoiceModal
                    )
                }
            } else {
                items(state.dayGroups, key = { it.date }) { group ->
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = group.date,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = LedgerColors.TextSecondary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (group.dayExpenseCents > 0L) {
                                    Text(
                                        text = "支 ${formatDisplayAmount(group.dayExpenseCents, state.hideAmounts)}",
                                        fontSize = 12.sp,
                                        color = LedgerColors.TextSecondary
                                    )
                                }
                                if (group.dayIncomeCents > 0L) {
                                    Text(
                                        text = "收 ${formatDisplayAmount(group.dayIncomeCents, state.hideAmounts)}",
                                        fontSize = 12.sp,
                                        color = LedgerColors.IncomeGreen
                                    )
                                }
                            }
                        }

                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = LedgerColors.CardBg),
                            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                        ) {
                            group.items.forEachIndexed { index, tx ->
                                TransactionRow(
                                    tx = tx,
                                    category = tx.categoryId?.let { catMap[it] },
                                    account = accMap[tx.accountId],
                                    toAccount = tx.toAccountId?.let { accMap[it] },
                                    rules = state.rules,
                                    hideAmounts = state.hideAmounts,
                                    onClick = { onOpenManualModal(tx) }
                                )
                                if (index < group.items.lastIndex) {
                                    HorizontalDivider(
                                        color = Color(0xFFF1F5F9),
                                        modifier = Modifier.padding(start = 64.dp, end = 16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom-right floating action cluster (Manual + Voice)
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = Color.White,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .border(1.dp, LedgerColors.Emerald100, RoundedCornerShape(28.dp))
                    .clip(RoundedCornerShape(28.dp))
                    .clickable { onOpenManualModal(null) }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = "记一笔",
                        tint = LedgerColors.Emerald600,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "记一笔",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = LedgerColors.Emerald600
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(30.dp),
                color = LedgerColors.Emerald500,
                shadowElevation = 10.dp,
                modifier = Modifier
                    .clip(RoundedCornerShape(30.dp))
                    .clickable { onOpenVoiceModal() }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(text = "🎙", fontSize = 16.sp)
                    Text(
                        text = "语音记账",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun EmeraldHeaderCard(
    state: LedgerUiState,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onToggleHideAmounts: () -> Unit,
    onToggleExcludeTransfers: () -> Unit,
    onSelectAccountFilter: (String?) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(LedgerColors.Emerald600, LedgerColors.Emerald500)
                ),
                shape = RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)
            )
            .padding(top = 16.dp, bottom = 18.dp, start = 16.dp, end = 16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onPrevMonth, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "上月",
                        tint = Color.White
                    )
                }
                Text(
                    text = formatMonthDisplay(state.selectedMonth),
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                IconButton(onClick = onNextMonth, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "下月",
                        tint = Color.White
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = if (state.excludeTransfers) Color.White else Color.White.copy(alpha = 0.22f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onToggleExcludeTransfers() }
                ) {
                    Text(
                        text = if (state.excludeTransfers) "✓ 已剔除转账" else "包含内部转账",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (state.excludeTransfers) LedgerColors.Emerald700 else Color.White,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }

                Surface(
                    color = Color.White.copy(alpha = 0.22f),
                    shape = CircleShape,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable { onToggleHideAmounts() }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = if (state.hideAmounts) "🙈" else "👁",
                            fontSize = 14.sp
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1.2f)) {
                Text("本月支出", fontSize = 12.sp, color = Color.White.copy(alpha = 0.85f))
                Spacer(Modifier.height(2.dp))
                Text(
                    text = formatDisplayAmount(state.monthExpenseCents, state.hideAmounts),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1
                )
                if (state.excludeTransfers && state.excludedTransferCents > 0L) {
                    Text(
                        text = "已剔除流转 ${formatDisplayAmount(state.excludedTransferCents, state.hideAmounts)}",
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.8f)
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.End
            ) {
                Text("本月收入", fontSize = 11.sp, color = Color.White.copy(alpha = 0.85f))
                Text(
                    text = formatDisplayAmount(state.monthIncomeCents, state.hideAmounts),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "月结余 ${formatDisplayAmount(state.monthNetCents, state.hideAmounts)}",
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = 0.9f)
                )
            }
        }

        if (state.activeAccounts.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                state.activeAccounts.forEach { acc ->
                    val selected = state.filterAccountId == acc.id
                    Surface(
                        color = if (selected) Color.White else Color.White.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectAccountFilter(acc.id) }
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Text(
                                text = acc.name,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (selected) LedgerColors.Emerald700 else Color.White.copy(alpha = 0.9f)
                            )
                            Text(
                                text = formatDisplayAmount(acc.currentBalanceCents, state.hideAmounts),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) LedgerColors.Emerald600 else Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchAndCategoryFilterBar(
    state: LedgerUiState,
    onQueryChange: (String) -> Unit,
    onSelectCategory: (String?) -> Unit
) {
    Column(modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)) {
        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = onQueryChange,
            placeholder = { Text("搜索商户、备注或分类…", fontSize = 13.sp, color = LedgerColors.TextMuted) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = LedgerColors.TextMuted) },
            trailingIcon = {
                if (state.searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Filled.Close, contentDescription = "清除", tint = LedgerColors.TextMuted)
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color.White,
                unfocusedContainerColor = Color.White,
                focusedBorderColor = LedgerColors.Emerald500,
                unfocusedBorderColor = LedgerColors.BorderLight
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        )

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = state.filterCategoryId == null,
                onClick = { onSelectCategory(null) },
                label = { Text("全部分类", fontSize = 12.sp) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = LedgerColors.Emerald50,
                    selectedLabelColor = LedgerColors.Emerald700
                )
            )
            state.categories.forEach { cat ->
                FilterChip(
                    selected = state.filterCategoryId == cat.id,
                    onClick = { onSelectCategory(cat.id) },
                    label = { Text("${cat.icon} ${cat.name}", fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = LedgerColors.Emerald50,
                        selectedLabelColor = LedgerColors.Emerald700
                    )
                )
            }
        }
    }
}

@Composable
private fun TransactionRow(
    tx: Transaction,
    category: Category?,
    account: Account?,
    toAccount: Account?,
    rules: List<Rule>,
    hideAmounts: Boolean,
    onClick: () -> Unit
) {
    val iconText = when (tx.txType) {
        TxType.TRANSFER -> "🔁"
        else -> category?.icon ?: "📦"
    }
    val circleColor = when (tx.txType) {
        TxType.TRANSFER -> LedgerColors.TransferSlate.copy(alpha = 0.14f)
        else -> parseHexColor(category?.colorHex ?: "#94A3B8").copy(alpha = 0.15f)
    }
    val titleText = when (tx.txType) {
        TxType.TRANSFER -> "${account?.name ?: "账户"} → ${toAccount?.name ?: "目标账户"}"
        else -> tx.merchantRaw.ifBlank { category?.name ?: "记一笔" }
    }
    val subtitleParts = buildList {
        if (tx.note.isNotBlank() && tx.note != tx.merchantRaw) add(tx.note)
        account?.name?.let { add(it) }
        add(tx.occurredTime)
        if (!tx.includeInStats && tx.txType != TxType.TRANSFER) add("不计统计")
    }.joinToString(" · ")

    val (amtPrefix, amtColor) = when (tx.txType) {
        TxType.EXPENSE -> "-" to LedgerColors.TextPrimary
        TxType.INCOME -> "+" to LedgerColors.IncomeGreen
        TxType.TRANSFER -> "⇄ " to LedgerColors.TransferSlate
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(circleColor, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(text = iconText, fontSize = 18.sp)
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = titleText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = LedgerColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                AttributionBadge(matchedBy = tx.matchedBy, rules = rules)
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitleParts,
                fontSize = 11.sp,
                color = LedgerColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.width(8.dp))

        Text(
            text = formatDisplayAmount(tx.amountCents, hideAmounts, prefix = "${amtPrefix}¥"),
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = amtColor
        )
    }
}

@Composable
private fun EmptyDetailsCard(
    onOpenManual: () -> Unit,
    onOpenVoice: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 20.dp)
    ) {
        Column(
            modifier = Modifier.padding(24.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("📒", fontSize = 36.sp)
            Spacer(Modifier.height(8.dp))
            Text(
                text = "本月暂无符合条件的账单",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = LedgerColors.TextPrimary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "试试右下角语音 3 秒快记，或在「数据」页导入微信/支付宝 CSV",
                fontSize = 12.sp,
                color = LedgerColors.TextSecondary
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onOpenManual) {
                    Text("手动记一笔")
                }
                Button(
                    onClick = onOpenVoice,
                    colors = ButtonDefaults.buttonColors(containerColor = LedgerColors.Emerald500)
                ) {
                    Text("🎙 语音记账")
                }
            }
        }
    }
}
