package com.localledger.ui.state

import com.localledger.domain.engine.MatchAttribution
import com.localledger.domain.engine.SmartFillResult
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
import com.localledger.platform.PlatformBridge
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

internal data class FilterSnapshot(
    val selectedTab: LedgerTab,
    val selectedSmartSubTab: SmartSubTab,
    val selectedMonth: String,
    val searchQuery: String,
    val filterCategoryId: String?,
    val filterAccountId: String?,
    val excludeTransfers: Boolean,
    val hideAmounts: Boolean,
    val isLocked: Boolean,
    val appLockEnabled: Boolean,
    val silentVoiceSaveEnabled: Boolean,
    val analyticsType: TxType,
    val highlightedCategoryId: String?,
    val voiceInputText: String,
    val voiceDrafts: List<VoiceDraftCard>,
    val isVoiceListening: Boolean,
    val sandboxResult: SmartFillResult?,
    val agentReviewSession: AgentReviewSession?,
    val activeAgentToken: IssuedAgentToken?,
    val clipboardSniffResult: ClipboardSniffResult.Detected?,
    val pendingSharedImageNames: List<String>,
    val toast: ToastMessage?,
    val isBusy: Boolean,
    val isInitialized: Boolean
)

internal data class RepoSnapshot(
    val allAccounts: List<Account>,
    val categories: List<Category>,
    val rules: List<Rule>,
    val memories: List<MemoryProfile>,
    val batches: List<ImportBatch>,
    val distinctMonths: List<String>,
    val monthTxs: List<Transaction>
)

internal fun initialFilterSnapshot(initialMonth: String, bridge: PlatformBridge): FilterSnapshot = FilterSnapshot(
    selectedTab = LedgerTab.DETAILS,
    selectedSmartSubTab = SmartSubTab.RULES,
    selectedMonth = initialMonth,
    searchQuery = "",
    filterCategoryId = null,
    filterAccountId = null,
    excludeTransfers = true,
    hideAmounts = bridge.isAmountHiddenDefault(),
    isLocked = bridge.isAppLockEnabled() && bridge.supportsBiometric,
    appLockEnabled = bridge.isAppLockEnabled(),
    silentVoiceSaveEnabled = bridge.isSilentVoiceSaveEnabled(),
    analyticsType = TxType.EXPENSE,
    highlightedCategoryId = null,
    voiceInputText = "",
    voiceDrafts = emptyList(),
    isVoiceListening = false,
    sandboxResult = null,
    agentReviewSession = null,
    activeAgentToken = null,
    clipboardSniffResult = null,
    pendingSharedImageNames = emptyList(),
    toast = null,
    isBusy = false,
    isInitialized = false
)

internal fun parseDateTimeEpochMs(
    dateStr: String,
    timeStr: String,
    timeZone: TimeZone,
    fallbackEpochMs: Long
): Long {
    val d = dateStr.split("-")
    val y = d.getOrNull(0)?.toIntOrNull() ?: 2026
    val m = d.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 12) ?: 1
    val day = d.getOrNull(2)?.toIntOrNull()?.coerceIn(1, 31) ?: 1
    val t = timeStr.split(":")
    val hh = t.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 12
    val mm = t.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
    return runCatching {
        LocalDateTime(y, m, day, hh, mm, 0, 0).toInstant(timeZone).toEpochMilliseconds()
    }.getOrElse { fallbackEpochMs }
}

internal fun formatMatchAttribution(attr: MatchAttribution): String = when (attr) {
    is MatchAttribution.Rule -> "规则：${attr.ruleName}"
    is MatchAttribution.PinnedMemory -> "锁定记忆"
    is MatchAttribution.ContextMemory -> "场景记忆"
    is MatchAttribution.MerchantMemory -> "商户记忆"
    is MatchAttribution.SemanticKeyword -> attr.label
    is MatchAttribution.SourceDefault -> "默认账户"
    MatchAttribution.Manual -> "手动"
}

internal object AnalyticsReducer {
    fun buildUiState(
        repo: RepoSnapshot,
        filters: FilterSnapshot,
        initialMonth: String,
        bridge: PlatformBridge
    ): LedgerUiState {
        val activeAccounts = repo.allAccounts.filter { !it.archived }
        val monthsSet = linkedSetOf(initialMonth, filters.selectedMonth)
        monthsSet.addAll(repo.distinctMonths)
        val availableMonths = monthsSet.sortedDescending()

        val catMap = repo.categories.associateBy { it.id }

        val query = filters.searchQuery.trim().lowercase()
        val filteredTxs = repo.monthTxs.filter { tx ->
            if (filters.excludeTransfers && (!tx.includeInStats || tx.txType == TxType.TRANSFER)) return@filter false
            if (filters.filterCategoryId != null && tx.categoryId != filters.filterCategoryId) return@filter false
            if (filters.filterAccountId != null &&
                tx.accountId != filters.filterAccountId &&
                tx.toAccountId != filters.filterAccountId
            ) return@filter false
            if (query.isNotEmpty()) {
                val catName = tx.categoryId?.let { catMap[it]?.name.orEmpty() }.orEmpty()
                val hit = tx.merchantRaw.lowercase().contains(query) ||
                    tx.note.lowercase().contains(query) ||
                    catName.lowercase().contains(query)
                if (!hit) return@filter false
            }
            true
        }

        val dayGroups = filteredTxs
            .groupBy { it.occurredDate }
            .entries
            .sortedByDescending { it.key }
            .map { (date, list) ->
                val dayExp = list.filter { it.txType == TxType.EXPENSE && it.includeInStats }.sumOf { it.amountCents }
                val dayInc = list.filter { it.txType == TxType.INCOME && it.includeInStats }.sumOf { it.amountCents }
                DayGroup(
                    date = date,
                    dayExpenseCents = dayExp,
                    dayIncomeCents = dayInc,
                    items = list.sortedByDescending { it.occurredAtEpochMs }
                )
            }

        var monthExp = 0L
        var monthInc = 0L
        var excludedTransfers = 0L
        for (tx in repo.monthTxs) {
            if (!tx.includeInStats || tx.txType == TxType.TRANSFER) {
                excludedTransfers += tx.amountCents
                if (filters.excludeTransfers) continue
            }
            when (tx.txType) {
                TxType.EXPENSE -> monthExp += tx.amountCents
                TxType.INCOME -> monthInc += tx.amountCents
                TxType.TRANSFER -> Unit
            }
        }

        val totalNetWorth = activeAccounts.filter { it.includeInNetWorth }.sumOf { it.currentBalanceCents }

        val analyticsPool = repo.monthTxs.filter { tx ->
            tx.txType == filters.analyticsType &&
                (!filters.excludeTransfers || tx.includeInStats)
        }
        val analyticsTotal = analyticsPool.sumOf { it.amountCents }
        val fallbackCat = Category(
            id = "cat_uncategorized",
            name = "未分类",
            icon = "📦",
            colorHex = "#94A3B8",
            txType = filters.analyticsType
        )
        val catStats = analyticsPool
            .groupBy { it.categoryId ?: fallbackCat.id }
            .map { (catId, list) ->
                val sum = list.sumOf { it.amountCents }
                val cat = catMap[catId] ?: fallbackCat
                val pct = if (analyticsTotal > 0L) (sum.toFloat() / analyticsTotal.toFloat()) * 100f else 0f
                CategoryStat(category = cat, amountCents = sum, percentage = pct, count = list.size)
            }
            .sortedByDescending { it.amountCents }

        val daysInMonth = daysInYearMonth(filters.selectedMonth)
        val dailyMap = analyticsPool.groupBy { tx ->
            tx.occurredDate.substringAfterLast('-').toIntOrNull() ?: 1
        }
        val dailyBars = (1..daysInMonth).map { day ->
            val sum = dailyMap[day]?.sumOf { it.amountCents } ?: 0L
            DailyBarPoint(dayOfMonth = day, amountCents = sum)
        }

        return LedgerUiState(
            selectedTab = filters.selectedTab,
            selectedSmartSubTab = filters.selectedSmartSubTab,
            selectedMonth = filters.selectedMonth,
            availableMonths = availableMonths,
            searchQuery = filters.searchQuery,
            filterCategoryId = filters.filterCategoryId,
            filterAccountId = filters.filterAccountId,
            excludeTransfers = filters.excludeTransfers,
            hideAmounts = filters.hideAmounts,
            isLocked = filters.isLocked,
            appLockEnabled = filters.appLockEnabled,
            silentVoiceSaveEnabled = filters.silentVoiceSaveEnabled,
            supportsVoiceInput = bridge.supportsVoiceInput,
            supportsBiometric = bridge.supportsBiometric,
            analyticsType = filters.analyticsType,
            highlightedCategoryId = filters.highlightedCategoryId,
            activeAccounts = activeAccounts,
            allAccounts = repo.allAccounts,
            categories = repo.categories,
            rules = repo.rules,
            memories = repo.memories,
            importBatches = repo.batches,
            monthTransactions = repo.monthTxs,
            filteredTransactions = filteredTxs,
            dayGroups = dayGroups,
            monthExpenseCents = monthExp,
            monthIncomeCents = monthInc,
            monthNetCents = monthInc - monthExp,
            excludedTransferCents = excludedTransfers,
            totalNetWorthCents = totalNetWorth,
            categoryStats = catStats,
            analyticsTotalCents = analyticsTotal,
            dailyBars = dailyBars,
            voiceInputText = filters.voiceInputText,
            voiceDrafts = filters.voiceDrafts,
            isVoiceListening = filters.isVoiceListening,
            sandboxResult = filters.sandboxResult,
            agentReviewSession = filters.agentReviewSession,
            activeAgentToken = filters.activeAgentToken,
            clipboardSniffResult = filters.clipboardSniffResult,
            pendingSharedImageNames = filters.pendingSharedImageNames,
            toast = filters.toast,
            isBusy = filters.isBusy,
            isInitialized = filters.isInitialized
        )
    }

    private fun daysInYearMonth(ym: String): Int {
        val parts = ym.split("-")
        val y = parts.getOrNull(0)?.toIntOrNull() ?: 2026
        val m = parts.getOrNull(1)?.toIntOrNull() ?: 12
        return when (m) {
            1, 3, 5, 7, 8, 10, 12 -> 31
            4, 6, 9, 11 -> 30
            2 -> if ((y % 4 == 0 && y % 100 != 0) || (y % 400 == 0)) 29 else 28
            else -> 30
        }
    }
}
