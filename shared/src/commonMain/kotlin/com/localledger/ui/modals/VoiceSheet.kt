package com.localledger.ui.modals

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.localledger.domain.model.TxType
import com.localledger.domain.util.MoneyCents
import com.localledger.ui.state.LedgerController
import com.localledger.ui.state.LedgerUiState
import com.localledger.ui.theme.LedgerColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VoiceSheet(
    state: LedgerUiState,
    controller: LedgerController,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val examples = listOf(
        "中午美团点外卖26块5",
        "昨天瑞幸咖啡十五块",
        "早饭豆浆8块，然后坐地铁3块"
    )

    val pulseTransition = rememberInfiniteTransition()
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (state.isVoiceListening) 1.24f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700),
            repeatMode = RepeatMode.Reverse
        )
    )

    ModalBottomSheet(
        onDismissRequest = {
            if (state.isVoiceListening) controller.stopVoiceListening()
            onDismiss()
        },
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
                Column {
                    Text("语音快速记账", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = "支持中文口语小数、昨晚/前天、以及多笔消费自动拆单",
                        fontSize = 11.sp,
                        color = LedgerColors.TextSecondary
                    )
                }
            }

            // Big Microphone Button + Pulse Ring
            Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                if (state.isVoiceListening) {
                    Box(
                        modifier = Modifier
                            .size(84.dp)
                            .scale(pulseScale)
                            .background(LedgerColors.Emerald100, CircleShape)
                    )
                }
                Surface(
                    color = if (state.isVoiceListening) LedgerColors.ExpenseRed else LedgerColors.Emerald500,
                    shape = CircleShape,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .clickable {
                            if (state.isVoiceListening) {
                                controller.stopVoiceListening()
                            } else {
                                controller.startVoiceListening(onAutoSaved = onDismiss)
                            }
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = if (state.isVoiceListening) "⏹" else "🎙",
                            fontSize = 26.sp,
                            color = Color.White
                        )
                    }
                }
            }
            Text(
                text = when {
                    state.isVoiceListening -> "正在聆听中…点击按钮停止"
                    state.supportsVoiceInput -> "点击麦克风说话，或在下方直接输入口语文本"
                    else -> "当前环境请直接使用下方自然语言输入"
                },
                fontSize = 12.sp,
                color = LedgerColors.TextSecondary,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )

            // Fallback / direct natural language input
            OutlinedTextField(
                value = state.voiceInputText,
                onValueChange = { controller.parseVoiceText(it) },
                label = { Text("口语识别文本（可随时手动修改）") },
                placeholder = { Text("例如：昨晚打车花了38块5") },
                modifier = Modifier.fillMaxWidth()
            )

            // Quick example chips
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                examples.forEach { ex ->
                    Surface(
                        color = LedgerColors.Emerald50,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { controller.parseVoiceText(ex) }
                    ) {
                        Text(
                            text = ex,
                            fontSize = 11.sp,
                            color = LedgerColors.Emerald700,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            // Parsed Draft Cards
            if (state.voiceDrafts.isNotEmpty()) {
                Text(
                    text = "识别结果（共 ${state.voiceDrafts.size} 笔，点击可微调）",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                state.voiceDrafts.forEachIndexed { idx, draft ->
                    val catList = state.categories.filter { it.txType == draft.txType }
                    var amountEdit by remember(idx, draft.segment.rawSegment) {
                        mutableStateOf(
                            if (draft.amountCents > 0L) MoneyCents.formatYuan(draft.amountCents) else ""
                        )
                    }
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFF8FAFC))
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "#${idx + 1} · ${draft.segment.occurredDate} ${draft.segment.occurredTime}",
                                    fontSize = 11.sp,
                                    color = LedgerColors.TextSecondary
                                )
                                Text(
                                    text = draft.attributionLabel,
                                    fontSize = 10.sp,
                                    color = LedgerColors.Emerald700,
                                    modifier = Modifier
                                        .background(LedgerColors.Emerald50, RoundedCornerShape(6.dp))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = draft.merchant,
                                    onValueChange = { controller.updateVoiceDraft(idx, merchant = it) },
                                    label = { Text("商户/项目", fontSize = 11.sp) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1.4f)
                                )
                                OutlinedTextField(
                                    value = amountEdit,
                                    onValueChange = { v ->
                                        amountEdit = v
                                        MoneyCents.parseToCents(v)?.let { cents ->
                                            controller.updateVoiceDraft(idx, amountCents = cents)
                                        }
                                    },
                                    label = { Text("金额", fontSize = 11.sp) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                catList.take(6).forEach { cat ->
                                    FilterChip(
                                        selected = draft.categoryId == cat.id,
                                        onClick = { controller.updateVoiceDraft(idx, categoryId = cat.id) },
                                        label = { Text("${cat.icon} ${cat.name}", fontSize = 11.sp) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = LedgerColors.Emerald50,
                                            selectedLabelColor = LedgerColors.Emerald700
                                        )
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                state.activeAccounts.forEach { acc ->
                                    FilterChip(
                                        selected = draft.accountId == acc.id,
                                        onClick = { controller.updateVoiceDraft(idx, accountId = acc.id) },
                                        label = { Text(acc.name, fontSize = 11.sp) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = LedgerColors.Emerald50,
                                            selectedLabelColor = LedgerColors.Emerald700
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        controller.clearVoiceDrafts()
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("取消")
                }
                Button(
                    onClick = {
                        controller.commitVoiceDrafts(onComplete = onDismiss)
                    },
                    enabled = state.voiceDrafts.any { it.amountCents > 0L },
                    colors = ButtonDefaults.buttonColors(containerColor = LedgerColors.Emerald500),
                    modifier = Modifier.weight(2f)
                ) {
                    Text(
                        text = if (state.voiceDrafts.size > 1) "一键记入 ${state.voiceDrafts.size} 笔" else "确认记入",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
