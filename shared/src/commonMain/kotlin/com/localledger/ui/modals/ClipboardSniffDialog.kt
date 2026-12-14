package com.localledger.ui.modals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localledger.domain.protocol.ClipboardSniffResult
import com.localledger.ui.theme.LedgerColors

@Composable
fun ClipboardSniffDialog(
    detected: ClipboardSniffResult.Detected,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("发现剪贴板 Agent 账单", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    color = LedgerColors.Emerald50,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "来源 Agent：${detected.agentName}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = LedgerColors.Emerald700
                        )
                        Text(
                            text = "协议版本：v${detected.schemaVersion} · 检测到 ${detected.itemCount} 笔候选账单",
                            fontSize = 12.sp,
                            color = LedgerColors.TextPrimary
                        )
                    }
                }
                Text(
                    text = "点击「进入批量审核」后将进行智能预填、低置信标黄置顶与跨源去重对照，在您手动确认前不会写入本地账本。",
                    fontSize = 12.sp,
                    color = LedgerColors.TextSecondary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = LedgerColors.Emerald500)
            ) {
                Text("进入批量审核")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("暂不导入") }
        }
    )
}
