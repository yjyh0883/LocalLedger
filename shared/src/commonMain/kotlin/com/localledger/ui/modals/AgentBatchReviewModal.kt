package com.localledger.ui.modals

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localledger.domain.model.Account
import com.localledger.domain.model.Category
import com.localledger.domain.model.TxType
import com.localledger.domain.protocol.AgentReviewSession
import com.localledger.domain.protocol.ConfidenceLevel
import com.localledger.domain.protocol.ReviewDedupKind
import com.localledger.domain.protocol.ReviewableImportItem
import com.localledger.domain.util.MoneyCents
import com.localledger.ui.state.LedgerController
import com.localledger.ui.state.LedgerUiState
import com.localledger.ui.theme.LedgerColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentBatchReviewModal(
    session: AgentReviewSession,
    state: LedgerUiState,
    controller: LedgerController,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var filterMode by remember(session.draftBatchId) { mutableStateOf(0) }
    var showBulkPanel by remember(session.draftBatchId) { mutableStateOf(false) }
    var expandedId by remember(session.draftBatchId) { mutableStateOf<String?>(null) }

    val itemMap = remember(session.items) { session.items.associateBy { it.reviewId } }
    val accountMap = remember(state.allAccounts) { state.allAccounts.associateBy { it.id } }
    val categoryMap = remember(state.categories) { state.categories.associateBy { it.id } }
    val visibleItems = remember(session.items, filterMode) {
        when (filterMode) {
            1 -> session.items.filter { it.isLowConfidence && !it.isDuplicate }
            2 -> session.items.filter { it.isDuplicate }
            else -> session.items
        }
    }
    val validationError = remember(session.items) { validateSelectedItems(session.items) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = Color.White) {
        Column(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.92f).padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("跨 Agent 批量审核 · ${session.agentName}", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(
                text = "共 ${session.items.size} 条 · 已选 ${session.selectedCount} · 低置信 ${session.lowConfidenceCount} · 去重 ${session.duplicateCount}",
                fontSize = 12.sp, color = LedgerColors.TextSecondary
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(selected = filterMode == 0, onClick = { filterMode = 0 }, label = { Text("全部", fontSize = 11.sp) })
                FilterChip(selected = filterMode == 1, onClick = { filterMode = 1 }, label = { Text("低置信(${session.lowConfidenceCount})", fontSize = 11.sp) })
                FilterChip(selected = filterMode == 2, onClick = { filterMode = 2 }, label = { Text("疑似重复(${session.duplicateCount})", fontSize = 11.sp) })
                FilterChip(selected = showBulkPanel, onClick = { showBulkPanel = !showBulkPanel }, label = { Text("批量修正", fontSize = 11.sp) })
                TextButton(onClick = { controller.agentImport.selectAllUnique() }) { Text("全选非重复", fontSize = 11.sp) }
                TextButton(onClick = { controller.agentImport.deselectAll() }) { Text("全不选", fontSize = 11.sp) }
            }
            if (showBulkPanel) {
                BulkEditPanel(session.selectedCount, state.activeAccounts, state.categories, controller)
            }
            if (session.parseErrors.isNotEmpty()) {
                val preview = session.parseErrors.take(2).joinToString("；") { "#${it.index + 1} ${it.reason}" }
                Surface(color = LedgerColors.WarningBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "⚠ 有 ${session.parseErrors.size} 条原始记录未通过格式校验已跳过：$preview",
                        fontSize = 11.sp, color = Color(0xFF92400E), modifier = Modifier.padding(10.dp)
                    )
                }
            }
            LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(visibleItems, key = { it.reviewId }) { item ->
                    ReviewItemCard(
                        item, expandedId == item.reviewId, state, controller, itemMap, accountMap, categoryMap,
                        onToggle = { controller.agentImport.toggleItem(item.reviewId) },
                        onToggleExpand = { expandedId = if (expandedId == item.reviewId) null else item.reviewId },
                        onUpdate = { transform -> controller.agentImport.updateItem(item.reviewId, transform) }
                    )
                }
            }
            validationError?.let { Text(it, fontSize = 11.sp, color = LedgerColors.ExpenseRed) }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onDismiss, enabled = !state.isBusy, modifier = Modifier.weight(1f)) { Text("放弃") }
                Button(
                    onClick = { controller.agentImport.commitReview() },
                    enabled = !state.isBusy && session.selectedCount > 0 && validationError == null,
                    colors = ButtonDefaults.buttonColors(containerColor = LedgerColors.Emerald500),
                    modifier = Modifier.weight(2f)
                ) { Text("确认导入 ${session.selectedCount} 笔", fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun BulkEditPanel(selectedCount: Int, accounts: List<Account>, categories: List<Category>, controller: LedgerController) {
    var bulkCatType by remember { mutableStateOf(TxType.EXPENSE) }
    Surface(color = Color(0xFFF8FAFC), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = if (selectedCount > 0) "批量修正已勾选的 $selectedCount 笔（分类仅作用于非转账项）" else "请先勾选需要批量修正的条目",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                accounts.forEach { acc ->
                    FilterChip(
                        selected = false,
                        onClick = { controller.agentImport.bulkUpdateSelected(accountId = acc.id) },
                        label = { Text("改账户:${acc.name}", fontSize = 11.sp) }
                    )
                }
            }
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = bulkCatType == TxType.EXPENSE, onClick = { bulkCatType = TxType.EXPENSE }, label = { Text("支出分类", fontSize = 11.sp) })
                FilterChip(selected = bulkCatType == TxType.INCOME, onClick = { bulkCatType = TxType.INCOME }, label = { Text("入账分类", fontSize = 11.sp) })
                categories.filter { it.txType == bulkCatType }.forEach { cat ->
                    FilterChip(
                        selected = false,
                        onClick = { controller.agentImport.bulkUpdateSelected(categoryId = cat.id) },
                        label = { Text("${cat.icon}${cat.name}", fontSize = 11.sp) }
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { controller.agentImport.bulkUpdateSelected(includeInStats = true) }) { Text("设为计入统计", fontSize = 11.sp) }
                OutlinedButton(onClick = { controller.agentImport.bulkUpdateSelected(includeInStats = false) }) { Text("设为不计统计", fontSize = 11.sp) }
            }
        }
    }
}

private val datePattern = Regex("""^\d{4}-\d{2}-\d{2}$""")
private val timePattern = Regex("""^\d{2}:\d{2}$""")

private fun validateSelectedItems(items: List<ReviewableImportItem>): String? {
    for (item in items) {
        if (!item.selected) continue
        if (item.amountCents <= 0L) return "条目「${item.merchantRaw}」金额须大于 0"
        if (!datePattern.matches(item.occurredDate) || !timePattern.matches(item.occurredTime)) {
            return "条目「${item.merchantRaw}」日期或时间格式无效（需 YYYY-MM-DD 与 HH:mm）"
        }
        val d = item.occurredDate.split("-")
        val t = item.occurredTime.split(":")
        val m = d.getOrNull(1)?.toIntOrNull() ?: 0
        val day = d.getOrNull(2)?.toIntOrNull() ?: 0
        val hh = t.getOrNull(0)?.toIntOrNull() ?: -1
        val mm = t.getOrNull(1)?.toIntOrNull() ?: -1
        if (m !in 1..12 || day !in 1..31 || hh !in 0..23 || mm !in 0..59) {
            return "条目「${item.merchantRaw}」日期或时间超出有效范围"
        }
        if (item.txType == TxType.TRANSFER && (item.toAccountId.isNullOrBlank() || item.toAccountId == item.accountId)) {
            return "转账条目「${item.merchantRaw}」须指定不同的转入账户"
        }
    }
    return null
}

private fun dedupLabel(item: ReviewableImportItem): String = when (item.dedupKind) {
    ReviewDedupKind.NONE -> ""
    ReviewDedupKind.EXACT_DB -> "精确重复"
    ReviewDedupKind.FUZZY_DB -> "疑似重复 ${((item.fuzzySimilarity ?: 0.0) * 100).toInt()}%"
    ReviewDedupKind.INTRA_BATCH_EXACT -> "批内精确重复"
    ReviewDedupKind.INTRA_BATCH_FUZZY -> "批内疑似重复 ${((item.fuzzySimilarity ?: 0.0) * 100).toInt()}%"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewItemCard(
    item: ReviewableImportItem, expanded: Boolean, state: LedgerUiState, controller: LedgerController,
    itemMap: Map<String, ReviewableImportItem>, accountMap: Map<String, Account>, categoryMap: Map<String, Category>,
    onToggle: (Boolean) -> Unit, onToggleExpand: () -> Unit, onUpdate: ((ReviewableImportItem) -> ReviewableImportItem) -> Unit
) {
    val isYellow = item.isLowConfidence && !item.isDuplicate
    val cardBg = when { isYellow -> LedgerColors.WarningBg; item.isDuplicate -> Color(0xFFF8FAFC); else -> Color.White }
    val cardBorder = BorderStroke(1.dp, if (isYellow) LedgerColors.WarningAmber else LedgerColors.BorderLight)
    val (confBg, confFg) = when (item.confidenceLevel) {
        ConfidenceLevel.HIGH -> LedgerColors.Emerald50 to LedgerColors.Emerald700
        ConfidenceLevel.MEDIUM -> Color(0xFFF1F5F9) to LedgerColors.TextSecondary
        ConfidenceLevel.LOW -> Color(0xFFFDE68A) to Color(0xFF92400E)
    }
    val (amtPrefix, amtColor) = when (item.txType) {
        TxType.EXPENSE -> "-¥" to LedgerColors.ExpenseRed
        TxType.INCOME -> "+¥" to LedgerColors.IncomeGreen
        TxType.TRANSFER -> "¥" to LedgerColors.TransferSlate
    }
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        border = cardBorder,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Checkbox(checked = item.selected, onCheckedChange = onToggle)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(item.merchantRaw.ifBlank { "(未命名商户)" }, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = LedgerColors.TextPrimary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${item.occurredDate} ${item.occurredTime}", fontSize = 11.sp, color = LedgerColors.TextSecondary)
                        Text(
                            "${item.confidenceLevel.label} ${(item.confidence * 100).toInt()}%",
                            fontSize = 10.sp, fontWeight = FontWeight.Medium, color = confFg,
                            modifier = Modifier.background(confBg, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                        if (item.isDuplicate) {
                            Text(
                                dedupLabel(item), fontSize = 10.sp, fontWeight = FontWeight.Medium, color = Color(0xFFB91C1C),
                                modifier = Modifier.background(Color(0xFFFEE2E2), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("$amtPrefix${MoneyCents.formatYuan(item.amountCents)}", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = amtColor)
                    Text(
                        if (expanded) "收起" else "修改", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = LedgerColors.Emerald600,
                        modifier = Modifier.clickable(onClick = onToggleExpand).padding(top = 2.dp)
                    )
                }
            }
            val attention = item.attentionReason?.takeIf { it.isNotBlank() } ?: if (item.yearInferred) "年份由当前年份自动补全，请核对日期" else null
            attention?.let { Text("⚠ $it", fontSize = 11.sp, color = Color(0xFFB45309)) }
            if (item.isDuplicate) {
                val simSuffix = item.fuzzySimilarity?.let { " · 相似度 ${(it * 100).toInt()}%" } ?: ""
                val peerText = item.duplicateOfTx?.let { tx ->
                    "对照库中已有：${tx.occurredDate} ${tx.occurredTime} · ${tx.merchantRaw} · ¥${MoneyCents.formatYuan(tx.amountCents)} · ${accountMap[tx.accountId]?.name ?: tx.accountId}$simSuffix"
                } ?: item.duplicateOfReviewId?.let { itemMap[it] }?.let { peer ->
                    "对照批内 #${peer.originalIndex + 1}：${peer.occurredDate} ${peer.occurredTime} · ${peer.merchantRaw} · ¥${MoneyCents.formatYuan(peer.amountCents)}$simSuffix"
                }
                peerText?.let {
                    Surface(color = Color(0xFFFEF2F2), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(it, fontSize = 11.sp, color = Color(0xFF991B1B), modifier = Modifier.padding(8.dp))
                    }
                }
            }
            val catLabel = item.categoryId?.let { categoryMap[it] }?.let { "${it.icon}${it.name}" } ?: if (item.txType == TxType.TRANSFER) "转账" else "未分类"
            val fromAcc = accountMap[item.accountId]?.name ?: item.accountId
            val accLabel = if (item.txType == TxType.TRANSFER) "$fromAcc → ${item.toAccountId?.let { accountMap[it]?.name ?: it } ?: "待选转入账户"}" else fromAcc
            val statsTag = if (item.includeInStats) "" else " · 不计统计"
            Text("$catLabel · $accLabel · ${controller.formatAttribution(item.attribution)}$statsTag", fontSize = 11.sp, color = LedgerColors.TextSecondary)
            if (expanded) ReviewItemInlineEditor(item, state, onUpdate)
        }
    }
}

@Composable
private fun ReviewItemInlineEditor(
    item: ReviewableImportItem, state: LedgerUiState, onUpdate: ((ReviewableImportItem) -> ReviewableImportItem) -> Unit
) {
    var amountText by remember(item.reviewId) { mutableStateOf(if (item.amountCents > 0L) MoneyCents.formatYuan(item.amountCents) else "") }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(TxType.EXPENSE to "支出", TxType.INCOME to "入账", TxType.TRANSFER to "转账").forEach { (t, label) ->
            FilterChip(selected = item.txType == t, label = { Text(label, fontSize = 11.sp) }, onClick = {
                onUpdate { cur ->
                    if (t == TxType.TRANSFER) cur.copy(
                        txType = t, categoryId = null, includeInStats = false,
                        toAccountId = cur.toAccountId?.takeIf { it != cur.accountId } ?: state.activeAccounts.firstOrNull { it.id != cur.accountId }?.id
                    ) else cur.copy(
                        txType = t, toAccountId = null,
                        categoryId = state.categories.firstOrNull { it.id == cur.categoryId && it.txType == t }?.id ?: state.categories.firstOrNull { it.txType == t }?.id
                    )
                }
            })
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = item.merchantRaw, onValueChange = { v -> onUpdate { it.copy(merchantRaw = v) } }, label = { Text("商户") }, singleLine = true, modifier = Modifier.weight(1.4f))
        OutlinedTextField(
            value = amountText, onValueChange = { v -> amountText = v; onUpdate { it.copy(amountCents = MoneyCents.parseToCents(v) ?: 0L) } },
            label = { Text("金额(元)") }, isError = item.amountCents <= 0L, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f)
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = item.occurredDate, onValueChange = { v -> onUpdate { it.copy(occurredDate = v) } }, label = { Text("日期 YYYY-MM-DD") }, isError = !datePattern.matches(item.occurredDate), singleLine = true, modifier = Modifier.weight(1.3f))
        OutlinedTextField(value = item.occurredTime, onValueChange = { v -> onUpdate { it.copy(occurredTime = v) } }, label = { Text("时间 HH:mm") }, isError = !timePattern.matches(item.occurredTime), singleLine = true, modifier = Modifier.weight(1f))
    }
    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (item.txType == TxType.TRANSFER) "转出:" else "账户:", fontSize = 11.sp, color = LedgerColors.TextSecondary)
        state.activeAccounts.forEach { acc ->
            FilterChip(selected = item.accountId == acc.id, label = { Text(acc.name, fontSize = 11.sp) }, onClick = {
                onUpdate { cur -> cur.copy(accountId = acc.id, toAccountId = if (cur.txType == TxType.TRANSFER && cur.toAccountId == acc.id) null else cur.toAccountId) }
            })
        }
    }
    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (item.txType == TxType.TRANSFER) {
            Text("转入:", fontSize = 11.sp, color = LedgerColors.TextSecondary)
            state.activeAccounts.filter { it.id != item.accountId }.forEach { acc ->
                FilterChip(selected = item.toAccountId == acc.id, onClick = { onUpdate { it.copy(toAccountId = acc.id) } }, label = { Text(acc.name, fontSize = 11.sp) })
            }
        } else {
            state.categories.filter { it.txType == item.txType }.forEach { cat ->
                FilterChip(selected = item.categoryId == cat.id, onClick = { onUpdate { it.copy(categoryId = cat.id) } }, label = { Text("${cat.icon}${cat.name}", fontSize = 11.sp) })
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = item.note, onValueChange = { v -> onUpdate { it.copy(note = v) } }, label = { Text("备注") }, singleLine = true, modifier = Modifier.weight(1f))
        Text("计入统计", fontSize = 12.sp)
        Switch(checked = item.includeInStats, onCheckedChange = { v -> onUpdate { it.copy(includeInStats = v) } })
    }
}
