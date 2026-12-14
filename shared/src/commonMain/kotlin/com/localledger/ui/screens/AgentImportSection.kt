package com.localledger.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localledger.ui.state.LedgerController
import com.localledger.ui.state.LedgerUiState
import com.localledger.ui.theme.LedgerColors
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

@Composable
fun AgentImportSection(
    state: LedgerUiState,
    controller: LedgerController,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("跨 Agent 账单导入工作台", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(
                text = "支持外部 Agent 分享、一次性 Token Deep Link、剪贴板显式嗅探与标准 JSON 文件导入；所有条目均须经批量审核确认后入库。",
                fontSize = 12.sp,
                color = LedgerColors.TextSecondary
            )

            state.activeAgentToken?.let { token ->
                val ldt = Instant.fromEpochMilliseconds(token.expiresAtEpochMs)
                    .toLocalDateTime(TimeZone.currentSystemDefault())
                val expText = "${ldt.hour.toString().padStart(2, '0')}:${ldt.minute.toString().padStart(2, '0')}"
                Surface(
                    color = LedgerColors.Emerald50,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "当前一次性授权 Token（单次有效，$expText 过期）",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = LedgerColors.Emerald700
                            )
                            SelectionContainer {
                                Text(
                                    text = token.token,
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = LedgerColors.TextPrimary
                                )
                            }
                        }
                        TextButton(
                            onClick = { controller.agentImport.revokeAllTokens() },
                            enabled = !state.isBusy
                        ) {
                            Text("作废", fontSize = 12.sp, color = LedgerColors.ExpenseRed)
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { controller.agentImport.issueToken(copyToClipboard = true) },
                    enabled = !state.isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = LedgerColors.Emerald500),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = if (state.activeAgentToken == null) "生成并复制 Token" else "重新生成 Token",
                        fontSize = 13.sp
                    )
                }
                OutlinedButton(
                    onClick = { controller.agentImport.sniffClipboard() },
                    enabled = !state.isBusy,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("嗅探剪贴板 JSON", fontSize = 13.sp)
                }
            }

            OutlinedButton(
                onClick = { controller.agentImport.importJsonViaPicker() },
                enabled = !state.isBusy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("选择 Agent 标准 JSON 文件导入", fontSize = 13.sp)
            }

            if (state.pendingSharedImageNames.isNotEmpty()) {
                val names = state.pendingSharedImageNames
                Surface(
                    color = LedgerColors.WarningBg,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "已暂存 ${names.size} 张待识别截图（仅驻留内存）：${names.take(2).joinToString("、")}",
                            fontSize = 11.sp,
                            color = Color(0xFF92400E),
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { controller.agentImport.clearPendingSharedImages() },
                            enabled = !state.isBusy
                        ) {
                            Text("清空", fontSize = 12.sp, color = LedgerColors.ExpenseRed)
                        }
                    }
                }
            }

            Text(
                text = "Deep Link：localledger://import?token=<一次性Token>&payload=<Base64URL>",
                fontSize = 11.sp,
                color = LedgerColors.TextMuted
            )
        }
    }
}
