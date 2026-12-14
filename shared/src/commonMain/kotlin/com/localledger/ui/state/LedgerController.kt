package com.localledger.ui.state

import com.localledger.data.db.LedgerRepository
import com.localledger.domain.engine.MatchAttribution
import com.localledger.domain.engine.SmartFillResult
import com.localledger.domain.model.Account
import com.localledger.domain.model.MemoryProfile
import com.localledger.domain.model.Rule
import com.localledger.domain.model.Transaction
import com.localledger.domain.model.TxSource
import com.localledger.domain.model.TxType
import com.localledger.platform.PlatformBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

@OptIn(ExperimentalCoroutinesApi::class)
class LedgerController(
    private val repository: LedgerRepository,
    private val bridge: PlatformBridge,
    private val scope: CoroutineScope,
    private val timeZone: TimeZone = TimeZone.currentSystemDefault(),
    private val nowProvider: () -> Instant = { Clock.System.now() }
) {
    private val initialMonth = currentLocalDateTime().let {
        "${it.year}-${it.monthNumber.toString().padStart(2, '0')}"
    }

    private val selectedMonthFlow = MutableStateFlow(initialMonth)
    private val filterState = MutableStateFlow(initialFilterSnapshot(initialMonth, bridge))

    private val _uiState = MutableStateFlow(
        LedgerUiState(
            selectedMonth = initialMonth, availableMonths = listOf(initialMonth),
            hideAmounts = bridge.isAmountHiddenDefault(),
            isLocked = bridge.isAppLockEnabled() && bridge.supportsBiometric,
            appLockEnabled = bridge.isAppLockEnabled(),
            silentVoiceSaveEnabled = bridge.isSilentVoiceSaveEnabled(),
            supportsVoiceInput = bridge.supportsVoiceInput, supportsBiometric = bridge.supportsBiometric
        )
    )
    val uiState: StateFlow<LedgerUiState> = _uiState.asStateFlow()
    private var toastSeq = 0L

    private val detailsActions = DetailsActions(
        repository, scope, timeZone, { _uiState.value }, { selectedMonthFlow.value },
        ::selectMonth, ::nowEpochMs, ::showToast
    )
    private val voiceHandler = VoiceSessionHandler(
        repository, bridge, scope, timeZone, filterState, { _uiState.value },
        { selectedMonthFlow.value }, ::selectMonth, ::nowEpochMs, ::currentLocalDateTime, ::showToast
    )
    private val smartRuleActions = SmartRuleActions(
        repository, scope, filterState, { _uiState.value }, ::nowEpochMs,
        ::evaluateSmartFillPreview
    ) { msg -> showToast(msg) }
    private val backupImportActions = BackupImportActions(
        repository, bridge, scope, timeZone, filterState, ::nowEpochMs, ::todayDateString
    ) { msg -> showToast(msg) }

    val agentImport: AgentImportActions = AgentImportActions(
        repository, bridge, scope, timeZone, filterState,
        { selectedMonthFlow.value }, ::selectMonth, ::nowEpochMs,
        { currentLocalDateTime().year }, ::rollbackImportBatch, ::showToast
    )

    init {
        scope.launch {
            repository.seedDefaultsIfEmpty(nowEpochMs())
            filterState.update { it.copy(isInitialized = true) }
        }

        val monthTxsFlow = selectedMonthFlow.flatMapLatest { month ->
            repository.observeTransactionsByMonth(month)
        }

        val baseRepoFlow = combine(
            repository.observeAllAccounts(),
            repository.observeCategories(),
            repository.observeRules(),
            repository.observeMemories(),
            repository.observeImportBatches()
        ) { accounts, categories, rules, memories, batches ->
            RepoSnapshot(accounts, categories, rules, memories, batches, emptyList(), emptyList())
        }

        val repoFlow = combine(
            baseRepoFlow,
            repository.observeDistinctMonths(),
            monthTxsFlow
        ) { base, months, monthTxs ->
            base.copy(distinctMonths = months, monthTxs = monthTxs)
        }

        scope.launch {
            combine(repoFlow, filterState) { repo, filters ->
                AnalyticsReducer.buildUiState(repo, filters, initialMonth, bridge)
            }.collect { state ->
                _uiState.value = state
            }
        }

        scope.launch {
            combine(
                bridge.incomingImport,
                filterState.map { it.isInitialized && !it.isLocked }.distinctUntilChanged()
            ) { payload, canProcess ->
                if (canProcess) payload else null
            }.collect { payload ->
                if (payload != null) agentImport.handleIncomingPayload(payload)
            }
        }
    }

    fun selectTab(tab: LedgerTab) { filterState.update { it.copy(selectedTab = tab) } }
    fun selectSmartSubTab(subTab: SmartSubTab) { filterState.update { it.copy(selectedSmartSubTab = subTab) } }
    fun selectMonth(month: String) {
        selectedMonthFlow.value = month
        filterState.update { it.copy(selectedMonth = month, highlightedCategoryId = null) }
    }
    fun stepMonth(deltaMonths: Int) {
        val parts = selectedMonthFlow.value.split("-")
        val year = parts.getOrNull(0)?.toIntOrNull() ?: 2026
        val month = parts.getOrNull(1)?.toIntOrNull() ?: 12
        val totalMonths = year * 12 + (month - 1) + deltaMonths
        selectMonth("${totalMonths / 12}-${((totalMonths % 12) + 1).toString().padStart(2, '0')}")
    }
    fun updateSearchQuery(query: String) { filterState.update { it.copy(searchQuery = query) } }
    fun selectFilterCategory(categoryId: String?) {
        filterState.update { it.copy(filterCategoryId = if (it.filterCategoryId == categoryId) null else categoryId) }
    }
    fun selectFilterAccount(accountId: String?) {
        filterState.update { it.copy(filterAccountId = if (it.filterAccountId == accountId) null else accountId) }
    }
    fun toggleExcludeTransfers() {
        filterState.update { it.copy(excludeTransfers = !it.excludeTransfers, highlightedCategoryId = null) }
    }
    fun toggleHideAmounts() {
        val next = !filterState.value.hideAmounts
        bridge.setAmountHiddenDefault(next)
        filterState.update { it.copy(hideAmounts = next) }
    }
    fun selectAnalyticsType(type: TxType) {
        if (type == TxType.EXPENSE || type == TxType.INCOME) {
            filterState.update { it.copy(analyticsType = type, highlightedCategoryId = null) }
        }
    }
    fun toggleHighlightCategory(categoryId: String?) {
        filterState.update {
            val next = if (categoryId == null || it.highlightedCategoryId == categoryId) null else categoryId
            it.copy(highlightedCategoryId = next)
        }
    }
    fun dismissToast() { filterState.update { it.copy(toast = null) } }
    fun showToast(text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
        filterState.update { it.copy(toast = ToastMessage(++toastSeq, text, actionLabel, onAction)) }
    }

    fun evaluateSmartFillPreview(
        merchant: String,
        note: String,
        amountCents: Long,
        txTypeHint: TxType?,
        occurredTime: String,
        source: TxSource = TxSource.MANUAL
    ): SmartFillResult = detailsActions.evaluateSmartFillPreview(
        merchant, note, amountCents, txTypeHint, occurredTime, source
    )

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
    ) = detailsActions.saveTransaction(
        existing, txType, amountCents, accountId, toAccountId, categoryId,
        occurredDate, occurredTime, merchant, note, includeInStats, matchedBy, onCategoryChangedPrompt
    )

    fun deleteTransactionWithUndo(tx: Transaction) = detailsActions.deleteTransactionWithUndo(tx)

    fun startVoiceListening(onAutoSaved: () -> Unit = {}) = voiceHandler.startVoiceListening(onAutoSaved)
    fun stopVoiceListening() = voiceHandler.stopVoiceListening()
    fun parseVoiceText(text: String) = voiceHandler.parseVoiceText(text)
    fun updateVoiceDraft(
        index: Int, txType: TxType? = null, amountCents: Long? = null, categoryId: String? = null,
        accountId: String? = null, merchant: String? = null, note: String? = null, includeInStats: Boolean? = null
    ) = voiceHandler.updateVoiceDraft(
        index, txType, amountCents, categoryId, accountId, merchant, note, includeInStats
    )
    fun clearVoiceDrafts() = voiceHandler.clearVoiceDrafts()
    fun trySilentAutoSaveVoiceIfEligible(onSaved: () -> Unit): Boolean =
        voiceHandler.trySilentAutoSaveVoiceIfEligible(onSaved)
    fun commitVoiceDrafts(onComplete: () -> Unit = {}) = voiceHandler.commitVoiceDrafts(onComplete)

    fun saveAccount(account: Account) = smartRuleActions.saveAccount(account)
    fun setAccountArchived(accountId: String, archived: Boolean) = smartRuleActions.setAccountArchived(accountId, archived)
    fun saveCategory(name: String, icon: String, colorHex: String, txType: TxType) =
        smartRuleActions.saveCategory(name, icon, colorHex, txType)
    fun saveRule(rule: Rule) = smartRuleActions.saveRule(rule)
    fun createQuickRuleForMerchant(merchant: String, categoryId: String, accountId: String?) =
        smartRuleActions.createQuickRuleForMerchant(merchant, categoryId, accountId)
    fun deleteRule(ruleId: String) = smartRuleActions.deleteRule(ruleId)
    fun toggleRuleEnabled(rule: Rule) = smartRuleActions.toggleRuleEnabled(rule)
    fun moveRule(rule: Rule, direction: Int) = smartRuleActions.moveRule(rule, direction)
    fun testRuleSandbox(merchant: String, note: String, amountText: String, txType: TxType) =
        smartRuleActions.testRuleSandbox(merchant, note, amountText, txType)
    fun reapplyAllRules() = smartRuleActions.reapplyAllRules()
    fun toggleMemoryPinned(memory: MemoryProfile) = smartRuleActions.toggleMemoryPinned(memory)
    fun deleteMemory(memoryId: String) = smartRuleActions.deleteMemory(memoryId)

    fun exportPlainJson() = backupImportActions.exportPlainJson()
    fun exportEncryptedBackup(passphrase: String) = backupImportActions.exportEncryptedBackup(passphrase)
    fun exportCsv() = backupImportActions.exportCsv()
    fun importCsvViaPicker() = backupImportActions.importCsvViaPicker()
    fun importCsvRawText(csvText: String) = backupImportActions.importCsvRawText(csvText)
    fun importPlainJsonViaPicker(replaceExisting: Boolean) = backupImportActions.importPlainJsonViaPicker(replaceExisting)
    fun importPlainJsonRawText(rawJson: String, replaceExisting: Boolean) =
        backupImportActions.importPlainJsonRawText(rawJson, replaceExisting)
    fun importEncryptedViaPicker(passphrase: String, replaceExisting: Boolean) =
        backupImportActions.importEncryptedViaPicker(passphrase, replaceExisting)
    fun importEncryptedRawText(encryptedJson: String, passphrase: String, replaceExisting: Boolean) =
        backupImportActions.importEncryptedRawText(encryptedJson, passphrase, replaceExisting)
    fun rollbackImportBatch(batchId: String) = backupImportActions.rollbackImportBatch(batchId)

    fun toggleAppLock(enabled: Boolean) {
        if (enabled && !bridge.supportsBiometric) {
            showToast("当前设备未启用生物识别或锁屏凭据")
            return
        }
        bridge.setAppLockEnabled(enabled)
        filterState.update { it.copy(appLockEnabled = enabled) }
        showToast(if (enabled) "已开启应用生物识别锁" else "已关闭应用锁")
    }

    fun toggleSilentVoiceSave(enabled: Boolean) {
        bridge.setSilentVoiceSaveEnabled(enabled)
        filterState.update { it.copy(silentVoiceSaveEnabled = enabled) }
    }

    fun requestBiometricUnlock() {
        bridge.authenticateBiometric(
            title = "解锁简账 · LocalLedger",
            subtitle = "验证身份以查看本地账本",
            onSuccess = { filterState.update { it.copy(isLocked = false) } },
            onError = { msg -> showToast(msg) }
        )
    }

    fun lockIfNeeded() {
        if (bridge.isAppLockEnabled() && bridge.supportsBiometric) {
            filterState.update { it.copy(isLocked = true) }
        }
    }

    fun todayDateString(): String {
        val ldt = currentLocalDateTime()
        return "${ldt.year}-${ldt.monthNumber.toString().padStart(2, '0')}-${ldt.dayOfMonth.toString().padStart(2, '0')}"
    }

    fun currentTimeString(): String {
        val ldt = currentLocalDateTime()
        return "${ldt.hour.toString().padStart(2, '0')}:${ldt.minute.toString().padStart(2, '0')}"
    }

    fun formatAttribution(attr: MatchAttribution): String = formatMatchAttribution(attr)

    private fun nowEpochMs(): Long = nowProvider().toEpochMilliseconds()

    private fun currentLocalDateTime(): LocalDateTime = nowProvider().toLocalDateTime(timeZone)
}
