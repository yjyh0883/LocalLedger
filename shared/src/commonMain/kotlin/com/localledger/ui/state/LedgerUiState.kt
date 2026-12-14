package com.localledger.ui.state

import com.localledger.domain.engine.SmartFillResult
import com.localledger.domain.engine.VoiceParsedSegment
import com.localledger.domain.model.Account
import com.localledger.domain.model.Category
import com.localledger.domain.model.ImportBatch
import com.localledger.domain.model.MemoryProfile
import com.localledger.domain.model.Rule
import com.localledger.domain.model.Transaction
import com.localledger.domain.model.TxType
import com.localledger.domain.protocol.AgentReviewSession
import com.localledger.domain.protocol.ClipboardSniffResult
import com.localledger.domain.protocol.IssuedAgentToken

enum class LedgerTab(val label: String) {
    DETAILS("明细"),
    ANALYTICS("统计"),
    SMART("智能"),
    DATA("数据")
}

enum class SmartSubTab(val label: String) {
    RULES("规则"),
    MEMORY("记忆"),
    ACCOUNTS("账户与分类")
}

data class DayGroup(
    val date: String,
    val dayExpenseCents: Long,
    val dayIncomeCents: Long,
    val items: List<Transaction>
)

data class CategoryStat(
    val category: Category,
    val amountCents: Long,
    val percentage: Float,
    val count: Int
)

data class DailyBarPoint(
    val dayOfMonth: Int,
    val amountCents: Long
)

data class VoiceDraftCard(
    val segment: VoiceParsedSegment,
    val txType: TxType,
    val amountCents: Long,
    val categoryId: String?,
    val accountId: String?,
    val includeInStats: Boolean,
    val merchant: String,
    val note: String,
    val attributionLabel: String,
    val fillResult: SmartFillResult
)

data class ToastMessage(
    val id: Long,
    val text: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null
)

data class LedgerUiState(
    val selectedTab: LedgerTab = LedgerTab.DETAILS,
    val selectedSmartSubTab: SmartSubTab = SmartSubTab.RULES,
    val selectedMonth: String = "2026-12",
    val availableMonths: List<String> = listOf("2026-12"),
    val searchQuery: String = "",
    val filterCategoryId: String? = null,
    val filterAccountId: String? = null,
    val excludeTransfers: Boolean = true,
    val hideAmounts: Boolean = false,
    val isLocked: Boolean = false,
    val appLockEnabled: Boolean = false,
    val silentVoiceSaveEnabled: Boolean = false,
    val supportsVoiceInput: Boolean = false,
    val supportsBiometric: Boolean = false,
    val analyticsType: TxType = TxType.EXPENSE,
    val highlightedCategoryId: String? = null,
    val activeAccounts: List<Account> = emptyList(),
    val allAccounts: List<Account> = emptyList(),
    val categories: List<Category> = emptyList(),
    val rules: List<Rule> = emptyList(),
    val memories: List<MemoryProfile> = emptyList(),
    val importBatches: List<ImportBatch> = emptyList(),
    val monthTransactions: List<Transaction> = emptyList(),
    val filteredTransactions: List<Transaction> = emptyList(),
    val dayGroups: List<DayGroup> = emptyList(),
    val monthExpenseCents: Long = 0L,
    val monthIncomeCents: Long = 0L,
    val monthNetCents: Long = 0L,
    val excludedTransferCents: Long = 0L,
    val totalNetWorthCents: Long = 0L,
    val categoryStats: List<CategoryStat> = emptyList(),
    val analyticsTotalCents: Long = 0L,
    val dailyBars: List<DailyBarPoint> = emptyList(),
    val voiceInputText: String = "",
    val voiceDrafts: List<VoiceDraftCard> = emptyList(),
    val isVoiceListening: Boolean = false,
    val sandboxResult: SmartFillResult? = null,
    val agentReviewSession: AgentReviewSession? = null,
    val activeAgentToken: IssuedAgentToken? = null,
    val clipboardSniffResult: ClipboardSniffResult.Detected? = null,
    val pendingSharedImageNames: List<String> = emptyList(),
    val toast: ToastMessage? = null,
    val isBusy: Boolean = false,
    val isInitialized: Boolean = false
)
