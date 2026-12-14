package com.localledger.ui.state

import com.localledger.data.backup.MigrationCodec
import com.localledger.data.db.LedgerRepository
import com.localledger.domain.engine.ChineseVoiceParser
import com.localledger.domain.engine.MatchAttribution
import com.localledger.domain.engine.MerchantNormalizer
import com.localledger.domain.engine.SmartFillEngine
import com.localledger.domain.engine.SmartFillInput
import com.localledger.domain.engine.SmartFillResult
import com.localledger.domain.model.Account
import com.localledger.domain.model.Category
import com.localledger.domain.model.ImportBatch
import com.localledger.domain.model.MemoryProfile
import com.localledger.domain.model.Rule
import com.localledger.domain.model.RuleMatchField
import com.localledger.domain.model.RuleMatchType
import com.localledger.domain.model.Transaction
import com.localledger.domain.model.TxSource
import com.localledger.domain.model.TxType
import com.localledger.domain.util.MoneyCents
import com.localledger.platform.PlatformBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.random.Random

private data class FilterSnapshot(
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
    val toast: ToastMessage?,
    val isBusy: Boolean,
    val isInitialized: Boolean
)

private data class RepoSnapshot(
    val allAccounts: List<Account>,
    val categories: List<Category>,
    val rules: List<Rule>,
    val memories: List<MemoryProfile>,
    val batches: List<ImportBatch>,
    val distinctMonths: List<String>,
    val monthTxs: List<Transaction>
)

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
    private val filterState = MutableStateFlow(
        FilterSnapshot(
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
            toast = null,
            isBusy = false,
            isInitialized = false
        )
    )

    private val _uiState = MutableStateFlow(
        LedgerUiState(
            selectedMonth = initialMonth,
            availableMonths = listOf(initialMonth),
            hideAmounts = bridge.isAmountHiddenDefault(),
            isLocked = bridge.isAppLockEnabled() && bridge.supportsBiometric,
            appLockEnabled = bridge.isAppLockEnabled(),
            silentVoiceSaveEnabled = bridge.isSilentVoiceSaveEnabled(),
            supportsVoiceInput = bridge.supportsVoiceInput,
            supportsBiometric = bridge.supportsBiometric
        )
    )
    val uiState: StateFlow<LedgerUiState> = _uiState.asStateFlow()

    private var toastSeq = 0L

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
                buildUiState(repo, filters)
            }.collect { state ->
                _uiState.value = state
            }
        }
    }

    fun selectTab(tab: LedgerTab) {
        filterState.update { it.copy(selectedTab = tab) }
    }

    fun selectSmartSubTab(subTab: SmartSubTab) {
        filterState.update { it.copy(selectedSmartSubTab = subTab) }
    }

    fun selectMonth(month: String) {
        selectedMonthFlow.value = month
        filterState.update { it.copy(selectedMonth = month, highlightedCategoryId = null) }
    }

    fun stepMonth(deltaMonths: Int) {
        val parts = selectedMonthFlow.value.split("-")
        val year = parts.getOrNull(0)?.toIntOrNull() ?: 2026
        val month = parts.getOrNull(1)?.toIntOrNull() ?: 12
        val totalMonths = year * 12 + (month - 1) + deltaMonths
        val newYear = totalMonths / 12
        val newMonth = (totalMonths % 12) + 1
        val formatted = "$newYear-${newMonth.toString().padStart(2, '0')}"
        selectMonth(formatted)
    }

    fun updateSearchQuery(query: String) {
        filterState.update { it.copy(searchQuery = query) }
    }

    fun selectFilterCategory(categoryId: String?) {
        filterState.update {
            it.copy(filterCategoryId = if (it.filterCategoryId == categoryId) null else categoryId)
        }
    }

    fun selectFilterAccount(accountId: String?) {
        filterState.update {
            it.copy(filterAccountId = if (it.filterAccountId == accountId) null else accountId)
        }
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

    fun dismissToast() {
        filterState.update { it.copy(toast = null) }
    }

    fun showToast(text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
        val nextId = ++toastSeq
        filterState.update { it.copy(toast = ToastMessage(nextId, text, actionLabel, onAction)) }
    }

    fun evaluateSmartFillPreview(
        merchant: String,
        note: String,
        amountCents: Long,
        txTypeHint: TxType?,
        occurredTime: String,
        source: TxSource = TxSource.MANUAL
    ): SmartFillResult {
        val state = _uiState.value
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
            showToast("金额必须大于 0")
            return
        }
        val now = nowEpochMs()
        val epochMs = parseDateTimeEpochMs(occurredDate, occurredTime)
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
                if (month != selectedMonthFlow.value) {
                    selectMonth(month)
                }
                showToast(if (existing == null) "已记入账本" else "账单已更新")
            }.onFailure { err ->
                showToast("保存失败：${err.message ?: "未知错误"}")
            }
        }
    }

    fun deleteTransactionWithUndo(tx: Transaction) {
        scope.launch {
            val now = nowEpochMs()
            val deleted = repository.softDeleteTransaction(tx.id, now)
            if (deleted) {
                showToast("已删除「${tx.merchantRaw.ifBlank { "账单" }}」", actionLabel = "撤销") {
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
                        showToast("已撤销删除")
                    }
                }
            }
        }
    }

    // -------------------- Voice Quick-Entry --------------------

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
                showToast(errMsg)
            }
        )
    }

    fun stopVoiceListening() {
        bridge.stopVoiceRecognition()
        filterState.update { it.copy(isVoiceListening = false) }
    }

    fun parseVoiceText(text: String) {
        val state = _uiState.value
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
                attributionLabel = formatAttribution(fill.primaryAttribution),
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
        val state = _uiState.value
        if (!state.silentVoiceSaveEnabled || state.voiceDrafts.size != 1) return false
        val draft = state.voiceDrafts.first()
        if (!ChineseVoiceParser.canSilentAutoSave(listOf(draft.segment), draft.fillResult)) return false
        commitVoiceDrafts(onComplete = onSaved)
        return true
    }

    fun commitVoiceDrafts(onComplete: () -> Unit = {}) {
        val drafts = _uiState.value.voiceDrafts.filter { it.amountCents > 0L && !it.accountId.isNullOrBlank() }
        if (drafts.isEmpty()) {
            showToast("请先输入有效金额的语音或文本")
            return
        }
        val now = nowEpochMs()
        scope.launch {
            val savedTxs = mutableListOf<Transaction>()
            runCatching {
                for ((idx, d) in drafts.withIndex()) {
                    val epochMs = parseDateTimeEpochMs(d.segment.occurredDate, d.segment.occurredTime)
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
                if (firstMonth != null && firstMonth != selectedMonthFlow.value) {
                    selectMonth(firstMonth)
                }
                showToast("已语音记入 ${savedTxs.size} 笔账单", actionLabel = "撤销") {
                    scope.launch {
                        val undoTs = nowEpochMs()
                        for (tx in savedTxs) {
                            repository.softDeleteTransaction(tx.id, undoTs)
                        }
                        showToast("已撤销语音记账")
                    }
                }
                onComplete()
            }.onFailure { err ->
                showToast("语音记账保存失败：${err.message ?: "未知错误"}")
            }
        }
    }

    // -------------------- Accounts & Categories --------------------

    fun saveAccount(account: Account) {
        scope.launch {
            runCatching {
                val now = nowEpochMs()
                val toSave = if (account.id.isBlank()) {
                    account.copy(
                        id = "acc_${now}_${Random.nextInt(100, 999)}",
                        createdAtEpochMs = now,
                        updatedAtEpochMs = now
                    )
                } else {
                    account.copy(updatedAtEpochMs = now)
                }
                repository.upsertAccount(toSave)
            }.onSuccess {
                showToast("账户「${account.name}」已保存")
            }.onFailure { err ->
                showToast("保存账户失败：${err.message}")
            }
        }
    }

    fun setAccountArchived(accountId: String, archived: Boolean) {
        scope.launch {
            repository.setAccountArchived(accountId, archived, nowEpochMs())
            showToast(if (archived) "账户已归档" else "账户已恢复")
        }
    }

    fun saveCategory(name: String, icon: String, colorHex: String, txType: TxType) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) {
            showToast("分类名称不能为空")
            return
        }
        scope.launch {
            val nextOrder = (_uiState.value.categories.maxOfOrNull { it.sortOrder } ?: 0) + 1
            val cat = Category(
                id = "cat_${nowEpochMs()}_${Random.nextInt(100, 999)}",
                name = cleanName,
                icon = icon.ifBlank { "🏷️" },
                colorHex = colorHex.ifBlank { "#2EAE67" },
                txType = txType,
                sortOrder = nextOrder,
                isSystem = false
            )
            repository.upsertCategory(cat)
            showToast("已新增分类「$cleanName」")
        }
    }

    // -------------------- Rules & Memory --------------------

    fun saveRule(rule: Rule) {
        if (rule.pattern.isBlank()) {
            showToast("匹配关键词/正则不能为空")
            return
        }
        scope.launch {
            val nextPriority = (_uiState.value.rules.maxOfOrNull { it.priority } ?: 0) + 1
            val finalRule = if (rule.id.isBlank()) {
                rule.copy(id = "rule_${nowEpochMs()}_${Random.nextInt(100, 999)}", priority = nextPriority)
            } else {
                rule
            }
            repository.upsertRule(finalRule)
            showToast("规则「${finalRule.name}」已保存")
        }
    }

    fun createQuickRuleForMerchant(merchant: String, categoryId: String, accountId: String?) {
        val norm = MerchantNormalizer.normalize(merchant).ifBlank { merchant.trim() }
        val nextPriority = (_uiState.value.rules.maxOfOrNull { it.priority } ?: 0) + 1
        val rule = Rule(
            id = "rule_quick_${nowEpochMs()}_${Random.nextInt(100, 999)}",
            name = "${norm}自动分类",
            priority = nextPriority,
            enabled = true,
            matchField = RuleMatchField.ANY,
            matchType = RuleMatchType.CONTAINS,
            pattern = norm,
            targetCategoryId = categoryId,
            targetAccountId = accountId,
            setIncludeInStats = true
        )
        scope.launch {
            repository.upsertRule(rule)
            showToast("已创建规则「${rule.name}」")
        }
    }

    fun deleteRule(ruleId: String) {
        scope.launch {
            repository.deleteRule(ruleId)
            showToast("规则已删除")
        }
    }

    fun toggleRuleEnabled(rule: Rule) {
        scope.launch {
            repository.setRuleEnabled(rule.id, !rule.enabled)
        }
    }

    fun moveRule(rule: Rule, direction: Int) {
        val rules = _uiState.value.rules.sortedBy { it.priority }
        val idx = rules.indexOfFirst { it.id == rule.id }
        val targetIdx = idx + direction
        if (idx !in rules.indices || targetIdx !in rules.indices) return
        val other = rules[targetIdx]
        scope.launch {
            repository.swapRulePriority(rule, other)
        }
    }

    fun testRuleSandbox(merchant: String, note: String, amountText: String, txType: TxType) {
        val cents = MoneyCents.parseToCents(amountText) ?: 0L
        val result = evaluateSmartFillPreview(
            merchant = merchant,
            note = note,
            amountCents = cents,
            txTypeHint = txType,
            occurredTime = "12:00"
        )
        filterState.update { it.copy(sandboxResult = result) }
    }

    fun reapplyAllRules() {
        scope.launch {
            filterState.update { it.copy(isBusy = true) }
            val updated = repository.reapplyAllRules(nowEpochMs())
            filterState.update { it.copy(isBusy = false) }
            showToast("重算完成，已更新 $updated 笔历史账单")
        }
    }

    fun toggleMemoryPinned(memory: MemoryProfile) {
        scope.launch {
            repository.setMemoryPinned(memory.id, !memory.isPinned)
            showToast(if (!memory.isPinned) "已锁定记忆（P2优先级）" else "已取消锁定")
        }
    }

    fun deleteMemory(memoryId: String) {
        scope.launch {
            repository.deleteMemory(memoryId)
            showToast("记忆已清除")
        }
    }

    // -------------------- Import / Export / Migration --------------------

    fun exportPlainJson() {
        scope.launch {
            filterState.update { it.copy(isBusy = true) }
            val snapshot = repository.exportBackupSnapshot(nowEpochMs())
            val json = MigrationCodec.encodeV2Json(snapshot)
            val date = todayDateString()
            filterState.update { it.copy(isBusy = false) }
            bridge.exportFile("LocalLedger_${date}.lledger.json", "application/json", json) { res ->
                res.onSuccess { showToast("已导出明文迁移包：$it") }
                    .onFailure { showToast("导出取消或失败：${it.message}") }
            }
        }
    }

    fun exportEncryptedBackup(passphrase: String) {
        if (passphrase.length < 4) {
            showToast("加密口令至少需要 4 位")
            return
        }
        scope.launch {
            filterState.update { it.copy(isBusy = true) }
            val resText = runCatching {
                val snapshot = repository.exportBackupSnapshot(nowEpochMs())
                MigrationCodec.encodeEncrypted(snapshot, passphrase)
            }
            filterState.update { it.copy(isBusy = false) }
            resText.onSuccess { enc ->
                val date = todayDateString()
                bridge.exportFile("LocalLedger_${date}.lledger.enc", "application/octet-stream", enc) { res ->
                    res.onSuccess { showToast("已导出 AES-256 加密包：$it") }
                        .onFailure { showToast("导出取消或失败：${it.message}") }
                }
            }.onFailure { err ->
                showToast("加密导出失败：${err.message}")
            }
        }
    }

    fun exportCsv() {
        scope.launch {
            filterState.update { it.copy(isBusy = true) }
            val csv = repository.exportCsvText()
            val date = todayDateString()
            filterState.update { it.copy(isBusy = false) }
            bridge.exportFile("LocalLedger_${date}.csv", "text/csv", csv) { res ->
                res.onSuccess { showToast("已导出 CSV：$it") }
                    .onFailure { showToast("导出取消或失败：${it.message}") }
            }
        }
    }

    fun importCsvViaPicker() {
        bridge.importFile(listOf("text/csv", "text/comma-separated-values", "text/plain", "*/*")) { res ->
            res.onSuccess { (_, content) -> importCsvRawText(content) }
                .onFailure { showToast("读取 CSV 失败：${it.message}") }
        }
    }

    fun importCsvRawText(csvText: String) {
        scope.launch {
            filterState.update { it.copy(isBusy = true) }
            val summary = runCatching { repository.importCsvContent(csvText, nowEpochMs(), timeZone) }
            filterState.update { it.copy(isBusy = false) }
            summary.onSuccess { s ->
                showToast("CSV 导入完成：新增 ${s.imported} 笔，去重跳过 ${s.duplicates} 笔")
            }.onFailure { err ->
                showToast("CSV 解析失败：${err.message}")
            }
        }
    }

    fun importPlainJsonViaPicker(replaceExisting: Boolean) {
        bridge.importFile(listOf("application/json", "text/plain", "*/*")) { res ->
            res.onSuccess { (_, content) -> importPlainJsonRawText(content, replaceExisting) }
                .onFailure { showToast("读取 JSON 失败：${it.message}") }
        }
    }

    fun importPlainJsonRawText(rawJson: String, replaceExisting: Boolean) {
        scope.launch {
            filterState.update { it.copy(isBusy = true) }
            val result = runCatching {
                val snapshot = MigrationCodec.decodeJsonAuto(rawJson, timeZone = timeZone)
                repository.restoreBackupSnapshot(snapshot, replaceExisting, nowEpochMs())
            }
            filterState.update { it.copy(isBusy = false) }
            result.onSuccess { s ->
                val modeText = if (s.replacedAll) "覆盖恢复" else "去重合并"
                showToast("${modeText}成功：导入 ${s.importedTransactions} 笔（跳过重复 ${s.skippedDuplicates} 笔）")
            }.onFailure { err ->
                showToast("JSON 迁移包解析失败：${err.message}")
            }
        }
    }

    fun importEncryptedViaPicker(passphrase: String, replaceExisting: Boolean) {
        if (passphrase.isEmpty()) {
            showToast("请输入解密口令")
            return
        }
        bridge.importFile(listOf("application/octet-stream", "application/json", "*/*")) { res ->
            res.onSuccess { (_, content) ->
                importEncryptedRawText(content, passphrase, replaceExisting)
            }.onFailure { showToast("读取加密包失败：${it.message}") }
        }
    }

    fun importEncryptedRawText(encryptedJson: String, passphrase: String, replaceExisting: Boolean) {
        scope.launch {
            filterState.update { it.copy(isBusy = true) }
            val result = runCatching {
                val snapshot = MigrationCodec.decodeEncrypted(encryptedJson, passphrase)
                repository.restoreBackupSnapshot(snapshot, replaceExisting, nowEpochMs())
            }
            filterState.update { it.copy(isBusy = false) }
            result.onSuccess { s ->
                val modeText = if (s.replacedAll) "覆盖恢复" else "去重合并"
                showToast("解密${modeText}成功：导入 ${s.importedTransactions} 笔")
            }.onFailure {
                showToast("解密失败：口令错误或文件已损坏")
            }
        }
    }

    fun rollbackImportBatch(batchId: String) {
        scope.launch {
            val count = repository.rollbackImportBatch(batchId, nowEpochMs())
            showToast("已整批撤销并回滚 $count 笔账单及余额")
        }
    }

    // -------------------- Security & Preferences --------------------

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

    // -------------------- Derived UI State Builder --------------------

    private fun buildUiState(repo: RepoSnapshot, filters: FilterSnapshot): LedgerUiState {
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
            toast = filters.toast,
            isBusy = filters.isBusy,
            isInitialized = filters.isInitialized
        )
    }

    fun todayDateString(): String {
        val ldt = currentLocalDateTime()
        return "${ldt.year}-${ldt.monthNumber.toString().padStart(2, '0')}-${ldt.dayOfMonth.toString().padStart(2, '0')}"
    }

    fun currentTimeString(): String {
        val ldt = currentLocalDateTime()
        return "${ldt.hour.toString().padStart(2, '0')}:${ldt.minute.toString().padStart(2, '0')}"
    }

    fun formatAttribution(attr: MatchAttribution): String = when (attr) {
        is MatchAttribution.Rule -> "规则：${attr.ruleName}"
        is MatchAttribution.PinnedMemory -> "锁定记忆"
        is MatchAttribution.ContextMemory -> "场景记忆"
        is MatchAttribution.MerchantMemory -> "商户记忆"
        is MatchAttribution.SemanticKeyword -> attr.label
        is MatchAttribution.SourceDefault -> "默认账户"
        MatchAttribution.Manual -> "手动"
    }

    private fun nowEpochMs(): Long = nowProvider().toEpochMilliseconds()

    private fun currentLocalDateTime(): LocalDateTime = nowProvider().toLocalDateTime(timeZone)

    private fun parseDateTimeEpochMs(dateStr: String, timeStr: String): Long {
        val d = dateStr.split("-")
        val y = d.getOrNull(0)?.toIntOrNull() ?: 2026
        val m = d.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 12) ?: 1
        val day = d.getOrNull(2)?.toIntOrNull()?.coerceIn(1, 31) ?: 1
        val t = timeStr.split(":")
        val hh = t.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 12
        val mm = t.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        return runCatching {
            LocalDateTime(y, m, day, hh, mm, 0, 0).toInstant(timeZone).toEpochMilliseconds()
        }.getOrElse { nowEpochMs() }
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
