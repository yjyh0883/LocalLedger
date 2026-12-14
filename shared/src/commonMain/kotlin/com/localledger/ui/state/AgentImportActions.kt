package com.localledger.ui.state

import com.localledger.data.db.LedgerRepository
import com.localledger.domain.model.TxSource
import com.localledger.domain.protocol.AgentCommitSummary
import com.localledger.domain.protocol.AgentDeepLinkParser
import com.localledger.domain.protocol.AgentImportSchema
import com.localledger.domain.protocol.AgentImportSniffer
import com.localledger.domain.protocol.AgentImportTokenGate
import com.localledger.domain.protocol.AgentReviewSession
import com.localledger.domain.protocol.ClipboardSniffResult
import com.localledger.domain.protocol.DeepLinkAuthResult
import com.localledger.domain.protocol.IssuedAgentToken
import com.localledger.domain.protocol.ReviewableImportItem
import com.localledger.platform.IncomingImagePayload
import com.localledger.platform.IncomingImportPayload
import com.localledger.platform.PlatformBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone

class AgentImportActions internal constructor(
    private val repository: LedgerRepository,
    private val bridge: PlatformBridge,
    private val scope: CoroutineScope,
    private val timeZone: TimeZone,
    private val filterState: MutableStateFlow<FilterSnapshot>,
    private val selectedMonth: () -> String,
    private val selectMonth: (String) -> Unit,
    private val nowEpochMs: () -> Long,
    private val currentYear: () -> Int,
    private val rollbackBatch: (String) -> Unit,
    private val showToast: (text: String, actionLabel: String?, onAction: (() -> Unit)?) -> Unit,
    private val tokenGate: AgentImportTokenGate = AgentImportTokenGate()
) {
    private var lastHandledEventId: Long = -1L
    private var pendingSharedImages: List<IncomingImagePayload> = emptyList()

    fun issueToken(
        copyToClipboard: Boolean = true,
        ttlMs: Long = AgentImportTokenGate.DEFAULT_TTL_MS
    ): IssuedAgentToken {
        val issued = tokenGate.issueToken(nowEpochMs(), ttlMs)
        filterState.update { it.copy(activeAgentToken = issued) }
        if (copyToClipboard) {
            bridge.copyToClipboard("LocalLedger Token", issued.token)
            showToast("已生成一次性授权 Token 并复制（10 分钟内单次有效）", null, null)
        } else {
            showToast("已生成一次性授权 Token", null, null)
        }
        return issued
    }

    fun revokeAllTokens() {
        tokenGate.revokeAll()
        filterState.update { it.copy(activeAgentToken = null) }
        showToast("已作废全部待用授权 Token", null, null)
    }

    fun refreshActiveToken() {
        val latest = tokenGate.activeTokens(nowEpochMs()).lastOrNull()
        filterState.update { it.copy(activeAgentToken = latest) }
    }

    fun sniffClipboard() {
        when (val res = AgentImportSniffer.sniffClipboard(bridge)) {
            ClipboardSniffResult.Empty -> showToast("剪贴板为空", null, null)
            ClipboardSniffResult.NotAgentPayload -> showToast("剪贴板未检测到标准 Agent 账单 JSON", null, null)
            is ClipboardSniffResult.Detected -> {
                if (!res.isSupportedVersion) {
                    showToast(
                        "不支持的协议版本：${res.schemaVersion}（仅支持 ${AgentImportSchema.SUPPORTED_VERSION}）",
                        null,
                        null
                    )
                } else {
                    filterState.update { it.copy(clipboardSniffResult = res) }
                }
            }
        }
    }

    fun dismissClipboardSniff() {
        filterState.update { it.copy(clipboardSniffResult = null) }
    }

    fun importFromClipboardSniff() {
        val detected = filterState.value.clipboardSniffResult ?: return
        filterState.update { it.copy(clipboardSniffResult = null) }
        prepareJsonReview(detected.extractedJson, TxSource.AGENT_JSON)
    }

    fun importJsonViaPicker() {
        bridge.importFile(listOf("application/json", "text/plain", "*/*")) { res ->
            res.onSuccess { (_, content) ->
                prepareJsonReview(content, TxSource.AGENT_JSON)
            }.onFailure { err ->
                showToast("读取 Agent JSON 失败：${err.message ?: "已取消"}", null, null)
            }
        }
    }

    fun prepareJsonReview(
        rawText: String,
        source: TxSource = TxSource.AGENT_JSON,
        agentNameOverride: String? = null
    ) {
        val candidateJson = (AgentImportSniffer.sniff(rawText) as? ClipboardSniffResult.Detected)
            ?.extractedJson
            ?: rawText
        scope.launch {
            filterState.update { it.copy(isBusy = true) }
            val result = runCatching {
                repository.prepareAgentJsonReview(candidateJson, currentYear(), nowEpochMs(), timeZone, source)
            }
            result.onFailure { err ->
                filterState.update { it.copy(isBusy = false) }
                showToast("Agent 导入解析失败：${err.message ?: "未知错误"}", null, null)
            }.onSuccess { rawSession ->
                if (!rawSession.isEnvelopeValid) {
                    filterState.update { it.copy(isBusy = false) }
                    showToast("Agent JSON 校验失败：${rawSession.envelopeError}", null, null)
                    return@onSuccess
                }
                if (rawSession.items.isEmpty() && rawSession.parseErrors.isEmpty()) {
                    filterState.update { it.copy(isBusy = false) }
                    showToast("未在导入内容中发现有效账单", null, null)
                    return@onSuccess
                }
                val session = if (!agentNameOverride.isNullOrBlank() && rawSession.agentName == "ExternalAgent") {
                    rawSession.copy(agentName = agentNameOverride)
                } else {
                    rawSession
                }
                filterState.update { it.copy(isBusy = false, agentReviewSession = session) }
            }
        }
    }

    fun handleIncomingPayload(payload: IncomingImportPayload) {
        if (payload.eventId == lastHandledEventId) return
        lastHandledEventId = payload.eventId
        bridge.consumeIncomingImport()

        when (payload) {
            is IncomingImportPayload.DeepLink -> handleDeepLinkUri(payload.uri)
            is IncomingImportPayload.SharedText -> {
                val sniffed = AgentImportSniffer.sniff(payload.text) as? ClipboardSniffResult.Detected
                when {
                    sniffed != null -> prepareJsonReview(sniffed.extractedJson, TxSource.AGENT_JSON)
                    payload.text.trimStart().startsWith("{") ->
                        prepareJsonReview(payload.text, TxSource.AGENT_JSON)
                    else -> showToast("分享内容未包含标准 Agent 账单 JSON（schema_version: 1.0）", null, null)
                }
            }
            is IncomingImportPayload.SharedImages -> {
                pendingSharedImages = payload.images
                filterState.update {
                    it.copy(pendingSharedImageNames = payload.images.map { img -> img.displayName })
                }
                showToast("已接收 ${payload.images.size} 张截图（仅驻留内存，待内置视觉识别切片接入）", null, null)
            }
            is IncomingImportPayload.RejectedShare -> showToast(payload.reason, null, null)
        }
    }

    fun handleDeepLinkUri(uri: String) {
        val now = nowEpochMs()
        val auth = AgentDeepLinkParser.parseAndAuthorize(uri, tokenGate, now)
        filterState.update { it.copy(activeAgentToken = tokenGate.activeTokens(now).lastOrNull()) }
        when (auth) {
            is DeepLinkAuthResult.Rejected -> showToast(auth.reason, null, null)
            is DeepLinkAuthResult.Authorized ->
                prepareJsonReview(auth.rawJson, TxSource.AGENT_JSON, auth.agentHint)
        }
    }

    fun toggleItem(reviewId: String) {
        updateSession { it.toggleSelection(reviewId) }
    }

    fun selectAllUnique() {
        updateSession { it.selectAllUnique() }
    }

    fun deselectAll() {
        updateSession { it.deselectAll() }
    }

    fun updateItem(reviewId: String, transform: (ReviewableImportItem) -> ReviewableImportItem) {
        updateSession { it.updateItem(reviewId, transform) }
    }

    fun bulkUpdateSelected(
        accountId: String? = null,
        categoryId: String? = null,
        includeInStats: Boolean? = null
    ) {
        updateSession { it.bulkUpdateSelected(accountId, categoryId, includeInStats) }
    }

    fun dismissReview() {
        filterState.update { it.copy(agentReviewSession = null) }
    }

    fun commitReview(onComplete: (AgentCommitSummary) -> Unit = {}) {
        var targetSession: AgentReviewSession? = null
        filterState.update { state ->
            targetSession = null
            if (state.isBusy || state.agentReviewSession == null) {
                state
            } else {
                targetSession = state.agentReviewSession
                state.copy(isBusy = true)
            }
        }
        val session = targetSession ?: return

        scope.launch {
            val result = runCatching {
                repository.commitAgentReviewSession(session, nowEpochMs(), timeZone, learnMemory = true)
            }
            result.onSuccess { summary ->
                filterState.update { it.copy(isBusy = false, agentReviewSession = null) }
                if (summary.importedCount > 0) {
                    val targetMonth = session.items
                        .filter { it.selected }
                        .maxByOrNull { it.occurredDate }
                        ?.occurredDate
                        ?.take(7)
                    if (targetMonth != null && targetMonth != selectedMonth()) {
                        selectMonth(targetMonth)
                    }
                    val batchId = summary.batchId
                    val msg = "已导入 ${summary.importedCount} 笔（去重 ${summary.duplicateCount} 笔，跳过 ${summary.skippedCount} 笔）"
                    if (batchId != null) {
                        showToast(msg, "整批撤销") { rollbackBatch(batchId) }
                    } else {
                        showToast(msg, null, null)
                    }
                } else {
                    showToast("未勾选任何账单，已关闭审核弹窗", null, null)
                }
                onComplete(summary)
            }.onFailure { err ->
                // Keep session open so user can fix missing fields such as transfer target account.
                filterState.update { it.copy(isBusy = false) }
                showToast("导入失败：${err.message ?: "请检查必填字段"}", null, null)
            }
        }
    }

    fun pendingSharedImagesSnapshot(): List<IncomingImagePayload> = pendingSharedImages

    fun clearPendingSharedImages() {
        pendingSharedImages = emptyList()
        filterState.update { it.copy(pendingSharedImageNames = emptyList()) }
    }

    private inline fun updateSession(
        transform: (AgentReviewSession) -> AgentReviewSession
    ) {
        filterState.update { state ->
            val current = state.agentReviewSession ?: return@update state
            state.copy(agentReviewSession = transform(current))
        }
    }
}
