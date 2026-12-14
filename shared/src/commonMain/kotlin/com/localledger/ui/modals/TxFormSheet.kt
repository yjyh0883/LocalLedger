package com.localledger.ui.modals

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localledger.domain.engine.MatchAttribution
import com.localledger.domain.model.Transaction
import com.localledger.domain.model.TxType
import com.localledger.domain.util.MoneyCents
import com.localledger.ui.state.LedgerController
import com.localledger.ui.state.LedgerUiState
import com.localledger.ui.theme.LedgerColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TxFormSheet(
    existing: Transaction?,
    state: LedgerUiState,
    controller: LedgerController,
    onDismiss: () -> Unit,
    onCategoryChangedPrompt: (merchant: String, newCategoryId: String, accountId: String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val defaultAccId = state.activeAccounts.firstOrNull { it.isDefault }?.id
        ?: state.activeAccounts.firstOrNull()?.id.orEmpty()

    var txType by remember(existing) { mutableStateOf(existing?.txType ?: TxType.EXPENSE) }
    var amountText by remember(existing) {
        mutableStateOf(existing?.let { MoneyCents.formatYuan(it.amountCents) } ?: "")
    }
    var merchant by remember(existing) { mutableStateOf(existing?.merchantRaw ?: "") }
    var note by remember(existing) { mutableStateOf(existing?.note ?: "") }
    var accountId by remember(existing) { mutableStateOf(existing?.accountId ?: defaultAccId) }
    var toAccountId by remember(existing) {
        mutableStateOf(
            existing?.toAccountId ?: state.activeAccounts.firstOrNull { it.id != defaultAccId }?.id
        )
    }
    var categoryId by remember(existing) { mutableStateOf(existing?.categoryId) }
    var occurredDate by remember(existing) {
        mutableStateOf(existing?.occurredDate ?: controller.todayDateString())
    }
    var occurredTime by remember(existing) {
        mutableStateOf(existing?.occurredTime ?: controller.currentTimeString())
    }
    var includeInStats by remember(existing) {
        mutableStateOf(existing?.includeInStats ?: true)
    }

    var userPickedCategory by remember(existing) { mutableStateOf(existing != null) }
    var userPickedAccount by remember(existing) { mutableStateOf(existing != null) }
    var userPickedStats by remember(existing) { mutableStateOf(existing != null) }
    var previewAttribution by remember(existing) { mutableStateOf<String?>(null) }
    var matchedByWire by remember(existing) { mutableStateOf(existing?.matchedBy ?: "manual") }

    val availableCategories = remember(state.categories, txType) {
        state.categories.filter { it.txType == txType }
    }

    // Live SmartFill preview when adding a new transaction
    LaunchedEffect(merchant, note, amountText, txType, occurredTime) {
        if (existing != null || txType == TxType.TRANSFER) return@LaunchedEffect
        val cents = MoneyCents.parseToCents(amountText) ?: 0L
        val res = controller.evaluateSmartFillPreview(
            merchant = merchant,
            note = note,
            amountCents = cents,
            txTypeHint = txType,
            occurredTime = occurredTime
        )
        if (!userPickedCategory && res.categoryId != null) {
            categoryId = res.categoryId
        }
        if (!userPickedAccount && res.accountId != null) {
            accountId = res.accountId
        }
        if (!userPickedStats) {
            includeInStats = res.includeInStats
        }
        matchedByWire = res.primaryAttribution.toWire()
        previewAttribution = if (res.primaryAttribution != MatchAttribution.Manual || merchant.isNotBlank()) {
            controller.formatAttribution(res.primaryAttribution)
        } else {
            null
        }
    }

    LaunchedEffect(txType, availableCategories) {
        if (txType != TxType.TRANSFER && availableCategories.none { it.id == categoryId }) {
            categoryId = availableCategories.firstOrNull()?.id
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (existing == null) "记一笔" else "编辑账单",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                previewAttribution?.let { attr ->
                    Text(
                        text = "✨ $attr",
                        fontSize = 11.sp,
                        color = LedgerColors.Emerald700,
                        modifier = Modifier
                            .background(LedgerColors.Emerald50, RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Type segmented selector
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFF1F5F9), RoundedCornerShape(12.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(
                    TxType.EXPENSE to "支出",
                    TxType.INCOME to "入账",
                    TxType.TRANSFER to "内部转账"
                ).forEach { (t, label) ->
                    val selected = txType == t
                    Surface(
                        color = if (selected) Color.White else Color.Transparent,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                txType = t
                                if (t == TxType.TRANSFER) includeInStats = false
                            }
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

            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it },
                label = { Text("金额（元）") },
                prefix = { Text("¥ ", fontWeight = FontWeight.Bold) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = merchant,
                onValueChange = { merchant = it },
                label = { Text(if (txType == TxType.TRANSFER) "转账说明（可选）" else "商户 / 交易对方（输入自动联想记忆）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            // Account chips
            Text(
                text = if (txType == TxType.TRANSFER) "转出账户" else "支付 / 入账账户",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = LedgerColors.TextSecondary
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                state.activeAccounts.forEach { acc ->
                    FilterChip(
                        selected = accountId == acc.id,
                        onClick = {
                            accountId = acc.id
                            userPickedAccount = true
                        },
                        label = { Text(acc.name, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = LedgerColors.Emerald50,
                            selectedLabelColor = LedgerColors.Emerald700
                        )
                    )
                }
            }

            if (txType == TxType.TRANSFER) {
                Text("转入目标账户", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = LedgerColors.TextSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.activeAccounts.filter { it.id != accountId }.forEach { acc ->
                        FilterChip(
                            selected = toAccountId == acc.id,
                            onClick = { toAccountId = acc.id },
                            label = { Text(acc.name, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = LedgerColors.Emerald50,
                                selectedLabelColor = LedgerColors.Emerald700
                            )
                        )
                    }
                }
            } else {
                Text("分类", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = LedgerColors.TextSecondary)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    availableCategories.forEach { cat ->
                        FilterChip(
                            selected = categoryId == cat.id,
                            onClick = {
                                categoryId = cat.id
                                userPickedCategory = true
                            },
                            label = { Text("${cat.icon} ${cat.name}", fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = LedgerColors.Emerald50,
                                selectedLabelColor = LedgerColors.Emerald700
                            )
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = occurredDate,
                    onValueChange = { occurredDate = it },
                    label = { Text("日期 (YYYY-MM-DD)", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1.3f)
                )
                OutlinedTextField(
                    value = occurredTime,
                    onValueChange = { occurredTime = it },
                    label = { Text("时间 (HH:mm)", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("备注") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (txType != TxType.TRANSFER) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("计入月度真实收支统计", fontSize = 13.sp, color = LedgerColors.TextPrimary)
                    Switch(
                        checked = includeInStats,
                        onCheckedChange = {
                            includeInStats = it
                            userPickedStats = true
                        }
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (existing != null) {
                    OutlinedButton(
                        onClick = {
                            controller.deleteTransactionWithUndo(existing)
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("删除", color = LedgerColors.ExpenseRed)
                    }
                }
                Button(
                    onClick = {
                        val cents = MoneyCents.parseToCents(amountText) ?: 0L
                        if (cents <= 0L) {
                            controller.showToast("请输入有效正数金额")
                            return@Button
                        }
                        if (accountId.isBlank()) {
                            controller.showToast("请先选择账户")
                            return@Button
                        }
                        if (txType == TxType.TRANSFER && (toAccountId.isNullOrBlank() || toAccountId == accountId)) {
                            controller.showToast("请选择不同的转入目标账户")
                            return@Button
                        }
                        controller.saveTransaction(
                            existing = existing,
                            txType = txType,
                            amountCents = cents,
                            accountId = accountId,
                            toAccountId = toAccountId,
                            categoryId = categoryId,
                            occurredDate = occurredDate,
                            occurredTime = occurredTime,
                            merchant = merchant,
                            note = note,
                            includeInStats = includeInStats,
                            matchedBy = matchedByWire,
                            onCategoryChangedPrompt = onCategoryChangedPrompt
                        )
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LedgerColors.Emerald500),
                    modifier = Modifier.weight(2f)
                ) {
                    Text(if (existing == null) "确认记入" else "保存修改", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
