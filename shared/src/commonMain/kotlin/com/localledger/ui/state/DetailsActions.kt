package com.localledger.ui.state

import com.localledger.data.db.LedgerRepository
import com.localledger.domain.engine.MerchantNormalizer
import com.localledger.domain.engine.SmartFillEngine
import com.localledger.domain.engine.SmartFillInput
import com.localledger.domain.engine.SmartFillResult
import com.localledger.domain.model.Transaction
import com.localledger.domain.model.TxSource
import com.localledger.domain.model.TxType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlin.random.Random

internal class DetailsActions(
    private val repository: LedgerRepository,
    private val scope: CoroutineScope,
    private val timeZone: TimeZone,
    private val currentState: () -> LedgerUiState,
    private val selectedMonth: () -> String,
    private val selectMonth: (String) -> Unit,
    private val nowEpochMs: () -> Long,
    private val showToast: (text: String, actionLabel: String?, onAction: (() -> Unit)?) -> Unit
) {
    fun evaluateSmartFillPreview(
        merchant: String,
        note: String,
        amountCents: Long,
        txTypeHint: TxType?,
        occurredTime: String,
        source: TxSource = TxSource.MANUAL
    ): SmartFillResult {
        val state = currentState()
        val hour = occurredTime.substringBefore(':').toIntOrNull()
        val defaultAccId = state.activeAccounts.firstOrNull { it.isDefault }?.id
            ?: state.activeAccounts.firstOrNull()?.id
        return SmartFillEngine.evaluate(
            input = SmartFillInput(
                merchantRaw = merchant,
                note = note,
                amountCents = amountCents,
                txTypeHint = txTypeHint,
                occurredHour = hour,
                entrySource = source
            ),
            rules = state.rules,
            memories = state.memories,
            defaultAccountId = defaultAccId
        )
    }

    fun saveTransaction(
        existing: Transaction?,
        txType: TxType,
        amountCents: Long,
        accountId: String,
        toAccountId: String?,
        categoryId: String?,
        occurredDate: String,
        occurredTime: String,
        merchant: String,
        note: String,
        includeInStats: Boolean,
        matchedBy: String = "manual",
        onCategoryChangedPrompt: ((merchant: String, newCategoryId: String, accountId: String) -> Unit)? = null
    ) {
        if (amountCents <= 0L) {
            showToast("金额必须大于 0", null, null)
            return
        }
        val now = nowEpochMs()
        val epochMs = parseDateTimeEpochMs(occurredDate, occurredTime, timeZone, now)
        val norm = MerchantNormalizer.normalize(merchant)
        val month = occurredDate.take(7)

        scope.launch {
            runCatching {
                if (existing == null) {
                    val tx = Transaction(
                        id = "tx_${now}_${Random.nextInt(1000, 9999)}",
                        occurredAtEpochMs = epochMs,
                        occurredDate = occurredDate,
                        occurredMonth = month,
                        occurredTime = occurredTime,
                        txType = txType,
                        amountCents = amountCents,
                        accountId = accountId,
                        toAccountId = if (txType == TxType.TRANSFER) toAccountId else null,
                        categoryId = if (txType == TxType.TRANSFER) null else categoryId,
                        merchantRaw = merchant.trim(),
                        merchantNorm = norm,
                        note = note.trim(),
                        includeInStats = if (txType == TxType.TRANSFER) false else includeInStats,
                        source = TxSource.MANUAL,
                        matchedBy = matchedBy,
                        createdAtEpochMs = now,
                        updatedAtEpochMs = now
                    )
                    repository.createTransaction(tx, learnMemory = true)
                } else {
                    val updated = existing.copy(
                        occurredAtEpochMs = epochMs,
                        occurredDate = occurredDate,
                        occurredMonth = month,
                        occurredTime = occurredTime,
                        txType = txType,
                        amountCents = amountCents,
                        accountId = accountId,
                        toAccountId = if (txType == TxType.TRANSFER) toAccountId else null,
                        categoryId = if (txType == TxType.TRANSFER) null else categoryId,
                        merchantRaw = merchant.trim(),
                        merchantNorm = norm,
                        note = note.trim(),
                        includeInStats = if (txType == TxType.TRANSFER) false else includeInStats,
                        updatedAtEpochMs = now
                    )
                    repository.updateTransaction(updated, learnMemory = true)
                    if (
                        txType != TxType.TRANSFER &&
                        !categoryId.isNullOrBlank() &&
                        existing.categoryId != categoryId &&
                        merchant.isNotBlank()
                    ) {
                        onCategoryChangedPrompt?.invoke(merchant.trim(), categoryId, accountId)
                    }
                }
            }.onSuccess {
                if (month != selectedMonth()) {
                    selectMonth(month)
                }
                showToast(if (existing == null) "已记入账本" else "账单已更新", null, null)
            }.onFailure { err ->
                showToast("保存失败：${err.message ?: "未知错误"}", null, null)
            }
        }
    }

    fun deleteTransactionWithUndo(tx: Transaction) {
        scope.launch {
            val now = nowEpochMs()
            val deleted = repository.softDeleteTransaction(tx.id, now)
            if (deleted) {
                showToast("已删除「${tx.merchantRaw.ifBlank { "账单" }}」", "撤销") {
                    scope.launch {
                        repository.createTransaction(
                            tx.copy(
                                id = "tx_undo_${nowEpochMs()}_${Random.nextInt(100, 999)}",
                                deletedAtEpochMs = null,
                                dedupHash = "",
                                updatedAtEpochMs = nowEpochMs()
                            ),
                            learnMemory = false
                        )
                        showToast("已撤销删除", null, null)
                    }
                }
            }
        }
    }
}
