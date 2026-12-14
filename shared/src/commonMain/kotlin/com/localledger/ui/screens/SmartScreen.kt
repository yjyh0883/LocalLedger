package com.localledger.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localledger.domain.model.Account
import com.localledger.domain.model.Rule
import com.localledger.domain.model.TxType
import com.localledger.ui.components.accountTypeLabel
import com.localledger.ui.state.LedgerController
import com.localledger.ui.state.LedgerUiState
import com.localledger.ui.state.SmartSubTab
import com.localledger.ui.theme.LedgerColors
import com.localledger.ui.theme.formatDisplayAmount

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartScreen(
    state: LedgerUiState,
    controller: LedgerController,
    onOpenRuleForm: (Rule?) -> Unit,
    onOpenAccountForm: (Account?) -> Unit,
    onOpenCategoryForm: () -> Unit,
    modifier: Modifier = Modifier
) {
    val catMap = state.categories.associateBy { it.id }
    val accMap = state.allAccounts.associateBy { it.id }

    var sandboxMerchant by remember { mutableStateOf("美团外卖-瑞幸咖啡") }
    var sandboxAmount by remember { mutableStateOf("28.5") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LedgerColors.CanvasBg)
    ) {
        // Segmented sub-tab header
        Surface(color = Color.White, shadowElevation = 1.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .background(Color(0xFFF1F5F9), RoundedCornerShape(12.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                SmartSubTab.entries.forEach { sub ->
                    val selected = state.selectedSmartSubTab == sub
                    Surface(
                        color = if (selected) Color.White else Color.Transparent,
                        shape = RoundedCornerShape(10.dp),
                        shadowElevation = if (selected) 1.dp else 0.dp,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { controller.selectSmartSubTab(sub) }
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = sub.label,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) LedgerColors.Emerald600 else LedgerColors.TextSecondary
                            )
                        }
                    }
                }
            }
        }

        when (state.selectedSmartSubTab) {
            SmartSubTab.RULES -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { onOpenRuleForm(null) },
                                colors = ButtonDefaults.buttonColors(containerColor = LedgerColors.Emerald500),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(" 新建规则", fontSize = 13.sp)
                            }
                            OutlinedButton(
                                onClick = { controller.reapplyAllRules() },
                                enabled = !state.isBusy,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(" 重算历史账单", fontSize = 13.sp)
                            }
                        }
                    }

                    // Rule Test Sandbox
                    item {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("规则测试沙盒（模拟 5 级智能预填）", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = sandboxMerchant,
                                        onValueChange = { sandboxMerchant = it },
                                        label = { Text("商户/备注", fontSize = 12.sp) },
                                        singleLine = true,
                                        modifier = Modifier.weight(1.6f)
                                    )
                                    OutlinedTextField(
                                        value = sandboxAmount,
                                        onValueChange = { sandboxAmount = it },
                                        label = { Text("金额", fontSize = 12.sp) },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Button(
                                    onClick = {
                                        controller.testRuleSandbox(sandboxMerchant, "", sandboxAmount, TxType.EXPENSE)
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = LedgerColors.Emerald600),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("运行命中测试", fontSize = 13.sp)
                                }
                                state.sandboxResult?.let { res ->
                                    val catName = res.categoryId?.let { catMap[it]?.let { c -> "${c.icon} ${c.name}" } } ?: "未分类"
                                    val accName = res.accountId?.let { accMap[it]?.name } ?: "默认"
                                    Surface(
                                        color = LedgerColors.Emerald50,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "命中：${controller.formatAttribution(res.primaryAttribution)}\n" +
                                                "预填分类：$catName · 账户：$accName · 计入统计：${if (res.includeInStats) "是" else "否"}",
                                            fontSize = 12.sp,
                                            color = LedgerColors.Emerald700,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    itemsIndexed(state.rules, key = { _, r -> r.id }) { idx, rule ->
                        val cat = rule.targetCategoryId?.let { catMap[it] }
                        val acc = rule.targetAccountId?.let { accMap[it] }
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White)
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "#${idx + 1} ${rule.name}",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "${rule.matchType.wire}: ${rule.pattern}",
                                            fontSize = 12.sp,
                                            color = LedgerColors.TextSecondary
                                        )
                                    }
                                    Switch(
                                        checked = rule.enabled,
                                        onCheckedChange = { controller.toggleRuleEnabled(rule) }
                                    )
                                }

                                Spacer(Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = buildString {
                                            append(cat?.let { "${it.icon} ${it.name}" } ?: "未指派分类")
                                            if (acc != null) append(" · 💳 ${acc.name}")
                                            if (!rule.setIncludeInStats) append(" · 剔除统计")
                                        },
                                        fontSize = 11.sp,
                                        color = LedgerColors.Emerald700,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Row {
                                        IconButton(
                                            onClick = { controller.moveRule(rule, -1) },
                                            enabled = idx > 0,
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "上移", modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(
                                            onClick = { controller.moveRule(rule, +1) },
                                            enabled = idx < state.rules.lastIndex,
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "下移", modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(onClick = { onOpenRuleForm(rule) }, modifier = Modifier.size(32.dp)) {
                                            Icon(Icons.Filled.Edit, contentDescription = "编辑", modifier = Modifier.size(16.dp))
                                        }
                                        IconButton(onClick = { controller.deleteRule(rule.id) }, modifier = Modifier.size(32.dp)) {
                                            Icon(Icons.Filled.Delete, contentDescription = "删除", tint = LedgerColors.ExpenseRed, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            SmartSubTab.MEMORY -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = LedgerColors.Emerald50)
                        ) {
                            Text(
                                text = "优先级：显式规则 (P1) > 锁定记忆 (P2) > 动态记忆 (P3，命中 ≥ 2 次生效) > 语义兜底 (P4)。点击星标可锁定常用商户，防止被偶发消费覆盖。",
                                fontSize = 12.sp,
                                color = LedgerColors.Emerald700,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                    if (state.memories.isEmpty()) {
                        item {
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = Color.White)
                            ) {
                                Text(
                                    text = "暂无学习记忆，正常记账 2 笔以上后系统将自动生成账户与分类记忆。",
                                    fontSize = 13.sp,
                                    color = LedgerColors.TextSecondary,
                                    modifier = Modifier.padding(20.dp)
                                )
                            }
                        }
                    } else {
                        itemsIndexed(state.memories, key = { _, m -> m.id }) { _, mem ->
                            val cat = mem.preferredCategoryId?.let { catMap[it] }
                            val acc = mem.preferredAccountId?.let { accMap[it] }
                            val scoreFmt = ((mem.decayScore * 100.0).toInt() / 100.0)
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = Color.White)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(mem.matchKey, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                            if (mem.isPinned) {
                                                Text(
                                                    text = "已锁定",
                                                    fontSize = 10.sp,
                                                    color = LedgerColors.Emerald700,
                                                    modifier = Modifier
                                                        .background(LedgerColors.Emerald50, RoundedCornerShape(6.dp))
                                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            text = "分类：${cat?.let { "${it.icon} ${it.name}" } ?: "-"} · 账户：${acc?.name ?: "-"}",
                                            fontSize = 12.sp,
                                            color = LedgerColors.TextPrimary
                                        )
                                        Text(
                                            text = "${mem.memoryScope.wire} · 桶 ${mem.amountBucket.wire}/${mem.timeSlot.wire} · 命中 ${mem.hitCount} 次 · 权重 $scoreFmt",
                                            fontSize = 11.sp,
                                            color = LedgerColors.TextSecondary
                                        )
                                    }

                                    IconButton(onClick = { controller.toggleMemoryPinned(mem) }) {
                                        Icon(
                                            Icons.Filled.Star,
                                            contentDescription = "锁定",
                                            tint = if (mem.isPinned) LedgerColors.WarningAmber else LedgerColors.TextMuted
                                        )
                                    }
                                    IconButton(onClick = { controller.deleteMemory(mem.id) }) {
                                        Icon(
                                            Icons.Filled.Delete,
                                            contentDescription = "删除",
                                            tint = LedgerColors.ExpenseRed
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            SmartSubTab.ACCOUNTS -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = LedgerColors.Emerald600)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("计入净资产账户总额", fontSize = 12.sp, color = Color.White.copy(alpha = 0.85f))
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = formatDisplayAmount(state.totalNetWorthCents, state.hideAmounts),
                                        fontSize = 22.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                                Button(
                                    onClick = { onOpenAccountForm(null) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color.White,
                                        contentColor = LedgerColors.Emerald700
                                    )
                                ) {
                                    Text("+ 新增账户", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    itemsIndexed(state.allAccounts, key = { _, a -> a.id }) { _, acc ->
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (acc.archived) Color(0xFFF8FAFC) else Color.White
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = acc.name,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (acc.archived) LedgerColors.TextMuted else LedgerColors.TextPrimary
                                        )
                                        Text(
                                            text = accountTypeLabel(acc.accountType),
                                            fontSize = 10.sp,
                                            color = LedgerColors.TextSecondary,
                                            modifier = Modifier
                                                .background(Color(0xFFF1F5F9), RoundedCornerShape(6.dp))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                        if (acc.isDefault) {
                                            Text(
                                                text = "默认",
                                                fontSize = 10.sp,
                                                color = LedgerColors.Emerald700,
                                                modifier = Modifier
                                                    .background(LedgerColors.Emerald50, RoundedCornerShape(6.dp))
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        if (acc.archived) {
                                            Text("已归档", fontSize = 10.sp, color = LedgerColors.ExpenseRed)
                                        }
                                    }
                                    if (acc.billingDay != null && acc.dueDay != null) {
                                        Text(
                                            text = "账单日每月 ${acc.billingDay} 日 · 还款日 ${acc.dueDay} 日",
                                            fontSize = 11.sp,
                                            color = LedgerColors.TextSecondary
                                        )
                                    }
                                }

                                Text(
                                    text = formatDisplayAmount(acc.currentBalanceCents, state.hideAmounts),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = LedgerColors.TextPrimary,
                                    modifier = Modifier.padding(end = 4.dp)
                                )
                                IconButton(onClick = { onOpenAccountForm(acc) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Filled.Edit, contentDescription = "编辑账户", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }

                    // Categories Section
                    item {
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White)
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("收支分类（${state.categories.size}个）", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                    OutlinedButton(onClick = onOpenCategoryForm) {
                                        Text("+ 新增分类", fontSize = 12.sp)
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    state.categories.forEach { cat ->
                                        Surface(
                                            color = Color(0xFFF8FAFC),
                                            shape = RoundedCornerShape(10.dp)
                                        ) {
                                            Text(
                                                text = "${cat.icon} ${cat.name}",
                                                fontSize = 12.sp,
                                                color = LedgerColors.TextPrimary,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
