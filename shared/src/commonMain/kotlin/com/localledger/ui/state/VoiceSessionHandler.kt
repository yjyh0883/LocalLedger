package com.localledger.ui.state

import com.localledger.data.db.LedgerRepository
import com.localledger.domain.engine.ChineseVoiceParser
import com.localledger.domain.engine.MerchantNormalizer
import com.localledger.domain.engine.SmartFillEngine
import com.localledger.domain.engine.SmartFillInput
import com.localledger.domain.model.Transaction
import com.localledger.domain.model.TxSource
import com.localledger.domain.model.TxType
import com.localledger.platform.PlatformBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlin.random.Random

internal class VoiceSessionHandler(
    private val repository: LedgerRepository,
    private val bridge: PlatformBridge,
    private val scope: CoroutineScope,
    private val timeZone: TimeZone,
    private val filterState: MutableStateFlow<FilterSnapshot>,
    private val currentState: () -> LedgerUiState,
    private val selectedMonth: () -> String,
    private val selectMonth: (String) -> Unit,
    private val nowEpochMs: () -> Long,
    private val currentLocalDateTime: () -> LocalDateTime,
    private val showToast: (text: String, actionLabel: String?, onAction: (() -> Unit)?) -> Unit
) {
    fun startVoiceListening(onAutoSaved: () -> Unit = {}) {
        filterState.update { it.copy(isVoiceListening = true) }
        bridge.startVoiceRecognition(
            onPartialResult = { partial ->
                parseVoiceText(partial)
            },
            onFinalResult = { finalText ->
                filterState.update { it.copy(isVoiceListening = false) }
                parseVoiceText(finalText)
                trySilentAutoSaveVoiceIfEligible(onAutoSaved)
            },
            onError = { errMsg ->
                filterState.update { it.copy(isVoiceListening = false) }
                showToast(errMsg, null, null)
            }
        )
    }

    fun stopVoiceListening() {
        bridge.stopVoiceRecognition()
        filterState.update { it.copy(isVoiceListening = false) }
    }

    fun parseVoiceText(text: String) {
        val state = currentState()
        val nowLdt = currentLocalDateTime()
        val segments = ChineseVoiceParser.parseMulti(text, nowLdt)
        val defaultAccId = state.activeAccounts.firstOrNull { it.isDefault }?.id
            ?: state.activeAccounts.firstOrNull()?.id

        val drafts = segments.map { seg ->
            val fill = SmartFillEngine.evaluate(
                input = SmartFillInput(
                    merchantRaw = seg.merchantRaw,
                    note = seg.note,
                    amountCents = seg.amountCents,
                    txTypeHint = seg.txType,
                    occurredHour = seg.occurredHour,
                    entrySource = TxSource.VOICE
                ),
                rules = state.rules,
                memories = state.memories,
                defaultAccountId = defaultAccId
            )
            VoiceDraftCard(
                segment = seg,
                txType = fill.txType,
                amountCents = seg.amountCents,
                categoryId = fill.categoryId,
                accountId = fill.accountId ?: defaultAccId,
                includeInStats = fill.includeInStats,
                merchant = seg.merchantRaw,
                note = fill.suggestedNote ?: seg.note,
                attributionLabel = formatMatchAttribution(fill.primaryAttribution),
                fillResult = fill
            )
        }

        filterState.update { it.copy(voiceInputText = text, voiceDrafts = drafts) }
    }

    fun updateVoiceDraft(
        index: Int,
        txType: TxType? = null,
        amountCents: Long? = null,
        categoryId: String? = null,
        accountId: String? = null,
        merchant: String? = null,
        note: String? = null,
        includeInStats: Boolean? = null
    ) {
        filterState.update { current ->
            val list = current.voiceDrafts.toMutableList()
            if (index !in list.indices) return@update current
            val old = list[index]
            list[index] = old.copy(
                txType = txType ?: old.txType,
                amountCents = amountCents ?: old.amountCents,
                categoryId = categoryId ?: old.categoryId,
                accountId = accountId ?: old.accountId,
                merchant = merchant ?: old.merchant,
                note = note ?: old.note,
                includeInStats = includeInStats ?: old.includeInStats
            )
            current.copy(voiceDrafts = list)
        }
    }

    fun clearVoiceDrafts() {
        filterState.update { it.copy(voiceInputText = "", voiceDrafts = emptyList(), isVoiceListening = false) }
    }

    fun trySilentAutoSaveVoiceIfEligible(onSaved: () -> Unit): Boolean {
        val state = currentState()
        if (!state.silentVoiceSaveEnabled || state.voiceDrafts.size != 1) return false
        val draft = state.voiceDrafts.first()
        if (!ChineseVoiceParser.canSilentAutoSave(listOf(draft.segment), draft.fillResult)) return false
        commitVoiceDrafts(onComplete = onSaved)
        return true
    }

    fun commitVoiceDrafts(onComplete: () -> Unit = {}) {
        val drafts = currentState().voiceDrafts.filter { it.amountCents > 0L && !it.accountId.isNullOrBlank() }
        if (drafts.isEmpty()) {
            showToast("请先输入有效金额的语音或文本", null, null)
            return
        }
        val now = nowEpochMs()
        scope.launch {
            val savedTxs = mutableListOf<Transaction>()
            runCatching {
                for ((idx, d) in drafts.withIndex()) {
                    val epochMs = parseDateTimeEpochMs(d.segment.occurredDate, d.segment.occurredTime, timeZone, now)
                    val tx = Transaction(
                        id = "tx_voice_${now}_${idx}_${Random.nextInt(100, 999)}",
                        occurredAtEpochMs = epochMs,
                        occurredDate = d.segment.occurredDate,
                        occurredMonth = d.segment.occurredDate.take(7),
                        occurredTime = d.segment.occurredTime,
                        txType = d.txType,
                        amountCents = d.amountCents,
                        accountId = d.accountId!!,
                        categoryId = d.categoryId,
                        merchantRaw = d.merchant.trim(),
                        merchantNorm = MerchantNormalizer.normalize(d.merchant),
                        note = d.note.trim(),
                        includeInStats = d.includeInStats,
                        source = TxSource.VOICE,
                        matchedBy = d.fillResult.primaryAttribution.toWire(),
                        confidenceScore = d.segment.confidence,
                        rawPayload = d.segment.rawSegment,
                        createdAtEpochMs = now,
                        updatedAtEpochMs = now
                    )
                    savedTxs += repository.createTransaction(tx, learnMemory = true)
                }
            }.onSuccess {
                clearVoiceDrafts()
                val firstMonth = savedTxs.firstOrNull()?.occurredMonth
                if (firstMonth != null && firstMonth != selectedMonth()) {
                    selectMonth(firstMonth)
                }
                showToast("已语音记入 ${savedTxs.size} 笔账单", "撤销") {
                    scope.launch {
                        val undoTs = nowEpochMs()
                        for (tx in savedTxs) {
                            repository.softDeleteTransaction(tx.id, undoTs)
                        }
                        showToast("已撤销语音记账", null, null)
                    }
                }
                onComplete()
            }.onFailure { err ->
                showToast("语音记账保存失败：${err.message ?: "未知错误"}", null, null)
            }
        }
    }
}
