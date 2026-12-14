package com.localledger.ui.modals

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localledger.domain.model.Account
import com.localledger.domain.model.AccountType
import com.localledger.domain.model.Category
import com.localledger.domain.model.Rule
import com.localledger.domain.model.RuleMatchField
import com.localledger.domain.model.RuleMatchType
import com.localledger.domain.model.TxType
import com.localledger.domain.util.MoneyCents
import com.localledger.ui.components.accountTypeLabel
import com.localledger.ui.theme.LedgerColors

@Composable
fun AccountFormDialog(
    existing: Account?,
    onDismiss: () -> Unit,
    onSave: (Account) -> Unit,
    onToggleArchive: (Account) -> Unit
) {
    var name by remember(existing) { mutableStateOf(existing?.name ?: "") }
    var accountType by remember(existing) { mutableStateOf(existing?.accountType ?: AccountType.DEBIT_CARD) }
    var initialText by remember(existing) {
        mutableStateOf(existing?.let { MoneyCents.formatYuan(it.initialBalanceCents) } ?: "0.00")
    }
    var billingDay by remember(existing) { mutableStateOf(existing?.billingDay?.toString() ?: "") }
    var dueDay by remember(existing) { mutableStateOf(existing?.dueDay?.toString() ?: "") }
    var isDefault by remember(existing) { mutableStateOf(existing?.isDefault ?: false) }
    var includeInNetWorth by remember(existing) { mutableStateOf(existing?.includeInNetWorth ?: true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "新增账户" else "编辑账户", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("账户名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("账户类型", fontSize = 12.sp, color = LedgerColors.TextSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AccountType.entries.forEach { t ->
                        FilterChip(
                            selected = accountType == t,
                            onClick = { accountType = t },
                            label = { Text(accountTypeLabel(t), fontSize = 11.sp) }
                        )
                    }
                }
                OutlinedTextField(
                    value = initialText,
                    onValueChange = { initialText = it },
                    label = { Text("期初余额（元）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (accountType == AccountType.CREDIT_CARD) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = billingDay,
                            onValueChange = { billingDay = it },
                            label = { Text("账单日(1-31)", fontSize = 11.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = dueDay,
                            onValueChange = { dueDay = it },
                            label = { Text("还款日(1-31)", fontSize = 11.sp) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("设为默认记账账户", fontSize = 13.sp)
                    Switch(checked = isDefault, onCheckedChange = { isDefault = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("计入净资产统计", fontSize = 13.sp)
                    Switch(checked = includeInNetWorth, onCheckedChange = { includeInNetWorth = it })
                }
                if (existing != null) {
                    OutlinedButton(
                        onClick = {
                            onToggleArchive(existing)
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (existing.archived) "取消归档" else "归档隐藏此账户")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanName = name.trim()
                    if (cleanName.isEmpty()) return@Button
                    val initCents = MoneyCents.parseToCents(initialText) ?: 0L
                    val base = existing ?: Account(id = "", name = cleanName, accountType = accountType)
                    onSave(
                        base.copy(
                            name = cleanName,
                            accountType = accountType,
                            initialBalanceCents = initCents,
                            billingDay = billingDay.toIntOrNull()?.coerceIn(1, 31),
                            dueDay = dueDay.toIntOrNull()?.coerceIn(1, 31),
                            isDefault = isDefault,
                            includeInNetWorth = includeInNetWorth
                        )
                    )
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = LedgerColors.Emerald500)
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryFormDialog(
    onDismiss: () -> Unit,
    onSave: (name: String, icon: String, colorHex: String, txType: TxType) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var icon by remember { mutableStateOf("☕") }
    var txType by remember { mutableStateOf(TxType.EXPENSE) }
    var colorHex by remember { mutableStateOf("#2EAE67") }

    val icons = listOf("☕", "🧋", "🍔", "🚗", "🏠", "📱", "🎁", "🏥", "📚", "🐾", "🎵", "💼")
    val colors = listOf("#2EAE67", "#3B82F6", "#F59E0B", "#8B5CF6", "#EC4899", "#06B6D4", "#EF4444")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新增自定义分类", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = txType == TxType.EXPENSE,
                        onClick = { txType = TxType.EXPENSE },
                        label = { Text("支出分类") }
                    )
                    FilterChip(
                        selected = txType == TxType.INCOME,
                        onClick = { txType = TxType.INCOME },
                        label = { Text("入账分类") }
                    )
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("分类名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("选择图标", fontSize = 12.sp, color = LedgerColors.TextSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    icons.forEach { ic ->
                        FilterChip(
                            selected = icon == ic,
                            onClick = { icon = ic },
                            label = { Text(ic, fontSize = 15.sp) }
                        )
                    }
                }
                Text("选择色标", fontSize = 12.sp, color = LedgerColors.TextSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    colors.forEach { hex ->
                        FilterChip(
                            selected = colorHex == hex,
                            onClick = { colorHex = hex },
                            label = { Text("●", color = com.localledger.ui.theme.parseHexColor(hex)) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isBlank()) return@Button
                    onSave(name.trim(), icon, colorHex, txType)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = LedgerColors.Emerald500)
            ) {
                Text("创建")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RuleFormDialog(
    existing: Rule?,
    categories: List<Category>,
    accounts: List<Account>,
    onDismiss: () -> Unit,
    onSave: (Rule) -> Unit
) {
    var name by remember(existing) { mutableStateOf(existing?.name ?: "") }
    var matchType by remember(existing) { mutableStateOf(existing?.matchType ?: RuleMatchType.CONTAINS) }
    var pattern by remember(existing) { mutableStateOf(existing?.pattern ?: "") }
    var minAmt by remember(existing) { mutableStateOf(existing?.minAmountCents?.let { MoneyCents.formatYuan(it) } ?: "") }
    var maxAmt by remember(existing) { mutableStateOf(existing?.maxAmountCents?.let { MoneyCents.formatYuan(it) } ?: "") }
    var targetCatId by remember(existing) { mutableStateOf(existing?.targetCategoryId ?: categories.firstOrNull()?.id) }
    var targetAccId by remember(existing) { mutableStateOf(existing?.targetAccountId) }
    var includeInStats by remember(existing) { mutableStateOf(existing?.setIncludeInStats ?: true) }
    var customNote by remember(existing) { mutableStateOf(existing?.customNote ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "新建自动规则" else "编辑规则", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("规则名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RuleMatchType.entries.forEach { mt ->
                        FilterChip(
                            selected = matchType == mt,
                            onClick = { matchType = mt },
                            label = {
                                Text(
                                    when (mt) {
                                        RuleMatchType.CONTAINS -> "包含"
                                        RuleMatchType.REGEX -> "正则"
                                        RuleMatchType.EXACT -> "精确"
                                    },
                                    fontSize = 11.sp
                                )
                            }
                        )
                    }
                }
                OutlinedTextField(
                    value = pattern,
                    onValueChange = { pattern = it },
                    label = { Text("匹配关键词或正则表达式") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = minAmt,
                        onValueChange = { minAmt = it },
                        label = { Text("最小金额", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxAmt,
                        onValueChange = { maxAmt = it },
                        label = { Text("最大金额", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text("命中后归入分类", fontSize = 12.sp, color = LedgerColors.TextSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    categories.forEach { cat ->
                        FilterChip(
                            selected = targetCatId == cat.id,
                            onClick = { targetCatId = cat.id },
                            label = { Text("${cat.icon} ${cat.name}", fontSize = 11.sp) }
                        )
                    }
                }
                Text("指定默认账户（可选）", fontSize = 12.sp, color = LedgerColors.TextSecondary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = targetAccId == null,
                        onClick = { targetAccId = null },
                        label = { Text("不指定", fontSize = 11.sp) }
                    )
                    accounts.forEach { acc ->
                        FilterChip(
                            selected = targetAccId == acc.id,
                            onClick = { targetAccId = acc.id },
                            label = { Text(acc.name, fontSize = 11.sp) }
                        )
                    }
                }
                OutlinedTextField(
                    value = customNote,
                    onValueChange = { customNote = it },
                    label = { Text("自动补充备注（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("计入真实消费统计", fontSize = 13.sp)
                    Switch(checked = includeInStats, onCheckedChange = { includeInStats = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (pattern.isBlank()) return@Button
                    val base = existing ?: Rule(
                        id = "",
                        name = name.ifBlank { "${pattern.trim()}规则" },
                        priority = 1,
                        matchField = RuleMatchField.ANY,
                        pattern = pattern.trim()
                    )
                    onSave(
                        base.copy(
                            name = name.ifBlank { "${pattern.trim()}规则" },
                            matchType = matchType,
                            pattern = pattern.trim(),
                            minAmountCents = minAmt.takeIf { it.isNotBlank() }?.let { MoneyCents.parseToCents(it) },
                            maxAmountCents = maxAmt.takeIf { it.isNotBlank() }?.let { MoneyCents.parseToCents(it) },
                            targetCategoryId = targetCatId,
                            targetAccountId = targetAccId,
                            setIncludeInStats = includeInStats,
                            customNote = customNote.trim()
                        )
                    )
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = LedgerColors.Emerald500)
            ) {
                Text("保存规则")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
fun PassphraseDialog(
    isExport: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (passphrase: String, replaceExisting: Boolean) -> Unit
) {
    var passphrase by remember { mutableStateOf("") }
    var confirmPass by remember { mutableStateOf("") }
    var replaceExisting by remember { mutableStateOf(false) }
    var errMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (isExport) "导出 AES-256 加密迁移包" else "导入加密迁移包（.lledger.enc）",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (isExport) {
                        "将使用 PBKDF2-HMAC-SHA256 + AES-256-GCM 对账单、账户、规则与记忆全量加密，请牢记口令。"
                    } else {
                        "请输入导出该加密包时设置的口令，随后选择文件完成还原。"
                    },
                    fontSize = 12.sp,
                    color = LedgerColors.TextSecondary
                )
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it; errMsg = null },
                    label = { Text("口令（至少 4 位）") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (isExport) {
                    OutlinedTextField(
                        value = confirmPass,
                        onValueChange = { confirmPass = it; errMsg = null },
                        label = { Text("确认口令") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("覆盖当前本地全部数据", fontSize = 13.sp)
                        Switch(checked = replaceExisting, onCheckedChange = { replaceExisting = it })
                    }
                    Text(
                        text = if (replaceExisting) "注意：将清空现有账单并以备份完全替换" else "安全模式：保留本地数据并按去重指纹增量合并",
                        fontSize = 11.sp,
                        color = LedgerColors.TextSecondary
                    )
                }
                errMsg?.let { Text(it, fontSize = 12.sp, color = LedgerColors.ExpenseRed) }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (passphrase.length < 4) {
                        errMsg = "口令至少需要 4 位"
                        return@Button
                    }
                    if (isExport && passphrase != confirmPass) {
                        errMsg = "两次输入的口令不一致"
                        return@Button
                    }
                    onConfirm(passphrase, replaceExisting)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = LedgerColors.Emerald500)
            ) {
                Text(if (isExport) "加密并保存文件" else "选择文件并解密")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
fun PasteJsonImportDialog(
    onDismiss: () -> Unit,
    onImport: (rawJson: String, replaceExisting: Boolean) -> Unit
) {
    var rawJson by remember { mutableStateOf("") }
    var replaceExisting by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("粘贴 v1.0 / v2 JSON 迁移包", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "可直接粘贴旧版 localledger.html 导出的 JSON 文本，系统将自动升级为整数分并迁移。",
                    fontSize = 12.sp,
                    color = LedgerColors.TextSecondary
                )
                OutlinedTextField(
                    value = rawJson,
                    onValueChange = { rawJson = it },
                    label = { Text("JSON 内容") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("覆盖现有账本", fontSize = 13.sp)
                    Switch(checked = replaceExisting, onCheckedChange = { replaceExisting = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (rawJson.isBlank()) return@Button
                    onImport(rawJson, replaceExisting)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = LedgerColors.Emerald500)
            ) {
                Text("立即导入")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
