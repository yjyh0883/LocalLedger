package com.localledger.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localledger.domain.model.BatchStatus
import com.localledger.ui.state.LedgerController
import com.localledger.ui.state.LedgerUiState
import com.localledger.ui.theme.LedgerColors

@Composable
fun DataScreen(
    state: LedgerUiState,
    controller: LedgerController,
    onRequestExportEncrypted: () -> Unit,
    onRequestImportEncrypted: () -> Unit,
    onRequestPasteJson: () -> Unit,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(Unit) {
        controller.agentImport.refreshActiveToken()
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(LedgerColors.CanvasBg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 0. Cross-Agent import workbench
        item {
            AgentImportSection(state = state, controller = controller)
        }

        // 1. Data migration & encrypted backup
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("换机迁移与加密备份", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = "100% 本地闭环，支持导出明文 JSON、PBKDF2+AES-256-GCM 加密迁移包（.lledger.enc）与 UTF-8 CSV；导入时自动兼容升级 v1.0 原型 JSON。",
                        fontSize = 12.sp,
                        color = LedgerColors.TextSecondary
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onRequestExportEncrypted,
                            enabled = !state.isBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = LedgerColors.Emerald500),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("导出加密包", fontSize = 13.sp)
                        }
                        OutlinedButton(
                            onClick = { controller.exportPlainJson() },
                            enabled = !state.isBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("导出 JSON", fontSize = 13.sp)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onRequestImportEncrypted,
                            enabled = !state.isBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("导入加密包", fontSize = 13.sp)
                        }
                        OutlinedButton(
                            onClick = { controller.importPlainJsonViaPicker(replaceExisting = false) },
                            enabled = !state.isBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("导入 JSON", fontSize = 13.sp)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { controller.exportCsv() },
                            enabled = !state.isBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("导出 CSV 表格", fontSize = 13.sp)
                        }
                        OutlinedButton(
                            onClick = onRequestPasteJson,
                            enabled = !state.isBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("粘贴 v1/v2 JSON", fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        // 2. WeChat / Alipay CSV import
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("微信 / 支付宝官方账单 CSV 导入", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = "自动识别 UTF-8 与 GB18030(GBK) 编码，跳过微信 16 行注释表头、清洗 ¥ 符号、匹配规则与账户记忆，并执行 SHA-256 + ±3 分钟跨源去重。",
                        fontSize = 12.sp,
                        color = LedgerColors.TextSecondary
                    )
                    Button(
                        onClick = { controller.importCsvViaPicker() },
                        enabled = !state.isBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = LedgerColors.Emerald600),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("选择微信 / 支付宝 CSV 文件导入", fontSize = 13.sp)
                    }
                }
            }
        }

        // 3. Privacy & Security
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("隐私与记账偏好", fontSize = 15.sp, fontWeight = FontWeight.Bold)

                    SettingToggleRow(
                        title = "生物识别应用锁",
                        subtitle = if (state.supportsBiometric) {
                            "冷启动或切回后台超过 60 秒后需验证指纹/锁屏凭据"
                        } else {
                            "当前设备未配置系统生物识别或锁屏凭据"
                        },
                        checked = state.appLockEnabled,
                        enabled = state.supportsBiometric,
                        onCheckedChange = { controller.toggleAppLock(it) }
                    )

                    SettingToggleRow(
                        title = "首页默认隐藏金额",
                        subtitle = "开启后金额默认脱敏显示为 ¥****，可点击顶栏眼睛随时切换",
                        checked = state.hideAmounts,
                        enabled = true,
                        onCheckedChange = { controller.toggleHideAmounts() }
                    )

                    SettingToggleRow(
                        title = "语音高置信静默直存",
                        subtitle = "单句语音命中明确规则或记忆且置信度 ≥ 0.85 时免确认入库（支持 3 秒撤销）",
                        checked = state.silentVoiceSaveEnabled,
                        enabled = true,
                        onCheckedChange = { controller.toggleSilentVoiceSave(it) }
                    )
                }
            }
        }

        // 4. Import batch history & rollback
        item {
            Text(
                text = "导入批次记录（支持整批一键撤销）",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = LedgerColors.TextPrimary,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (state.importBatches.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White)
                ) {
                    Text(
                        text = "暂无批量导入记录",
                        fontSize = 13.sp,
                        color = LedgerColors.TextMuted,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(state.importBatches, key = { it.id }) { batch ->
                val isRolledBack = batch.status == BatchStatus.ROLLED_BACK
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${batch.agentName ?: batch.sourceType} · ${if (isRolledBack) "已撤销" else "已入库"}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isRolledBack) LedgerColors.TextMuted else LedgerColors.TextPrimary
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "共 ${batch.totalCount} 条 · 入库 ${batch.importedCount} 笔 · 去重 ${batch.duplicateCount} 笔",
                                fontSize = 11.sp,
                                color = LedgerColors.TextSecondary
                            )
                        }
                        if (!isRolledBack) {
                            OutlinedButton(
                                onClick = { controller.rollbackImportBatch(batch.id) },
                                enabled = !state.isBusy
                            ) {
                                Text("整批撤销", fontSize = 12.sp, color = LedgerColors.ExpenseRed)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = LedgerColors.TextPrimary)
            Text(subtitle, fontSize = 11.sp, color = LedgerColors.TextSecondary)
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange
        )
    }
}
