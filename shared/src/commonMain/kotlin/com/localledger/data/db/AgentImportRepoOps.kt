package com.localledger.data.db

import com.localledger.domain.engine.DedupCandidate
import com.localledger.domain.engine.DedupEngine
import com.localledger.domain.engine.DedupResult
import com.localledger.domain.engine.MatchAttribution
import com.localledger.domain.engine.SmartFillEngine
import com.localledger.domain.engine.SmartFillInput
import com.localledger.domain.model.BatchStatus
import com.localledger.domain.model.Category
import com.localledger.domain.model.ImportBatch
import com.localledger.domain.model.Transaction
import com.localledger.domain.model.TxSource
import com.localledger.domain.model.TxType
import com.localledger.domain.protocol.AgentCommitSummary
import com.localledger.domain.protocol.AgentImportSchema
import com.localledger.domain.protocol.AgentItemError
import com.localledger.domain.protocol.AgentReviewSession
import com.localledger.domain.protocol.ConfidenceLevel
import com.localledger.domain.protocol.ReviewDedupKind
import com.localledger.domain.protocol.ReviewableImportItem
import com.localledger.domain.protocol.ValidatedAgentItem
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.random.Random

/**
 * Coordinates Cross-Agent JSON pre-review, SmartFill prefill, 2-tier dedup, and ACID batch commit.
 */
internal class AgentImportRepoOps(
    private val db: AppDatabase,
    private val txOps: TransactionRepoOps,
    private val importBatchOps: ImportBatchRepoOps
) {
    private val accountDao = db.accountDao()
    private val categoryDao = db.categoryDao()
    private val txDao = db.transactionDao()
    private val ruleDao = db.ruleDao()
    private val memoryDao = db.memoryDao()

    suspend fun prepareAgentJsonReview(
        rawJson: String,
        fallbackYear: Int,
        nowEpochMs: Long,
        timeZone: TimeZone = TimeZone.currentSystemDefault(),
        source: TxSource = TxSource.AGENT_JSON
    ): AgentReviewSession {
        val parsed = AgentImportSchema.parseAndValidate(rawJson, fallbackYear, timeZone)
        if (!parsed.isEnvelopeValid) {
            return AgentReviewSession(
                draftBatchId = newBatchId(source, nowEpochMs),
                source = source,
                agentName = parsed.agentName,
                externalBatchId = parsed.batchId,
                items = emptyList(),
                parseErrors = parsed.itemErrors,
                envelopeError = parsed.envelopeError,
                createdAtEpochMs = nowEpochMs
            )
        }
        return prepareValidatedItemsReview(
            items = parsed.validItems,
            agentName = parsed.agentName,
            externalBatchId = parsed.batchId,
            parseErrors = parsed.itemErrors,
            source = source,
            nowEpochMs = nowEpochMs
        )
    }

    suspend fun prepareValidatedItemsReview(
        items: List<ValidatedAgentItem>,
        agentName: String,
        externalBatchId: String?,
        parseErrors: List<AgentItemError>,
        source: TxSource,
        nowEpochMs: Long
    ): AgentReviewSession {
        val activeAccounts = accountDao.getAll().map { it.toDomain() }.filter { !it.archived }
        val batchId = newBatchId(source, nowEpochMs)
        if (activeAccounts.isEmpty()) {
            return AgentReviewSession(
                draftBatchId = batchId,
                source = source,
                agentName = agentName,
                externalBatchId = externalBatchId,
                items = emptyList(),
                parseErrors = parseErrors,
                envelopeError = "No active account available",
                createdAtEpochMs = nowEpochMs
            )
        }

        val categories = categoryDao.getAll().map { it.toDomain() }
        val rules = ruleDao.getAllOrdered().map { it.toDomain() }
        val memories = memoryDao.getAll().map { it.toDomain() }
        val existingActiveTxs = txDao.getAllActive().map { it.toDomain() }
        val defaultAccId = activeAccounts.firstOrNull { it.isDefault }?.id ?: activeAccounts.first().id

        val existingByHash = existingActiveTxs.associateBy { it.dedupHash }
        val existingById = existingActiveTxs.associateBy { it.id }
        val existingByTypeAmount = existingActiveTxs.groupBy { it.txType to it.amountCents }
        val seenBatchByHash = mutableMapOf<String, String>()
        val seenBatchByTypeAmount = mutableMapOf<Pair<TxType, Long>, MutableList<Transaction>>()

        val reviewItems = items.mapIndexed { idx, item ->
            val reviewId = "rev_$idx"
            val hour = item.occurredTime.substringBefore(':').toIntOrNull()
            val fill = SmartFillEngine.evaluate(
                SmartFillInput(item.merchantRaw, item.note, item.amountCents, item.txType, hour, source),
                rules, memories, defaultAccId
            )
            val hintAccId = importBatchOps.matchAccountByHint(item.paymentChannelHint, activeAccounts)
            val resolvedAccId = when (fill.accountAttribution) {
                is MatchAttribution.Rule, is MatchAttribution.PinnedMemory -> fill.accountId ?: hintAccId ?: defaultAccId
                else -> hintAccId ?: fill.accountId ?: defaultAccId
            }
            val resolvedCatId = when {
                item.txType == TxType.TRANSFER -> null
                fill.categoryId != null && isExplicitOrMemory(fill.primaryAttribution) -> fill.categoryId
                else -> matchCategoryByHint(item.categoryHint, item.txType, categories) ?: fill.categoryId
            }
            val toAccId = if (item.txType == TxType.TRANSFER) activeAccounts.firstOrNull { it.id != resolvedAccId }?.id else null
            val dedupHash = DedupEngine.computeExactHash(
                item.occurredDate, item.occurredTime, item.txType, item.amountCents, item.merchantNorm
            )
            val candidate = DedupCandidate(
                item.occurredAtEpochMs, item.occurredDate, item.occurredTime, item.txType, item.amountCents, item.merchantNorm
            )
            val key = item.txType to item.amountCents
            val dedup = detectDedup(
                reviewId, item, resolvedAccId, dedupHash, candidate,
                existingByHash, existingById, existingByTypeAmount[key].orEmpty(),
                seenBatchByHash, seenBatchByTypeAmount.getOrPut(key) { mutableListOf() }
            )
            val confLevel = when {
                item.isLowConfidence || item.txType == TxType.TRANSFER -> ConfidenceLevel.LOW
                item.confidence >= 0.85 -> ConfidenceLevel.HIGH
                else -> ConfidenceLevel.MEDIUM
            }
            val attention = when {
                item.txType == TxType.TRANSFER && toAccId == null -> "转账缺少可用转入账户，请修改类型或新增账户"
                item.txType == TxType.TRANSFER -> "转账记录请核对转入账户"
                item.yearInferred -> "日期缺少年份，已按默认年份补全"
                item.isLowConfidence -> "识别置信度偏低，请核对金额与商户"
                else -> null
            }
            ReviewableImportItem(
                reviewId = reviewId, originalIndex = idx, selected = dedup.kind == ReviewDedupKind.NONE,
                occurredAtEpochMs = item.occurredAtEpochMs, occurredDate = item.occurredDate, occurredTime = item.occurredTime,
                txType = item.txType, amountCents = item.amountCents, currency = item.currency,
                accountId = resolvedAccId, toAccountId = toAccId, categoryId = resolvedCatId,
                merchantRaw = item.merchantRaw, merchantNorm = item.merchantNorm,
                note = fill.suggestedNote ?: item.note,
                includeInStats = if (item.txType == TxType.TRANSFER) false else fill.includeInStats,
                matchedBy = fill.primaryAttribution.toWire(), attribution = fill.primaryAttribution,
                confidence = item.confidence, confidenceLevel = confLevel, yearInferred = item.yearInferred,
                attentionReason = attention, dedupKind = dedup.kind, duplicateOfTx = dedup.txMatch,
                duplicateOfReviewId = dedup.reviewMatchId, fuzzySimilarity = dedup.similarity, sourceRef = item.sourceRef
            )
        }.sortedWith(compareBy({ when { !it.isDuplicate && it.isLowConfidence -> 0; !it.isDuplicate -> 1; else -> 2 } }, { it.originalIndex }))

        return AgentReviewSession(
            draftBatchId = batchId, source = source, agentName = agentName, externalBatchId = externalBatchId,
            items = reviewItems, parseErrors = parseErrors, envelopeError = null, createdAtEpochMs = nowEpochMs
        )
    }

    suspend fun commitAgentReviewSession(
        session: AgentReviewSession,
        nowEpochMs: Long,
        timeZone: TimeZone = TimeZone.currentSystemDefault(),
        learnMemory: Boolean = true
    ): AgentCommitSummary {
        require(session.isEnvelopeValid) { session.envelopeError ?: "Invalid agent import envelope" }
        val selectedItems = session.items.filter { it.selected }
        val unselectedDuplicates = session.items.count { !it.selected && it.isDuplicate }
        val unselectedSkipped = session.items.count { !it.selected && !it.isDuplicate } + session.parseErrors.size
        val totalCount = session.items.size + session.parseErrors.size
        if (selectedItems.isEmpty()) {
            return AgentCommitSummary(
                batchId = null, agentName = session.agentName, source = session.source,
                totalCount = totalCount, importedCount = 0, duplicateCount = unselectedDuplicates, skippedCount = unselectedSkipped
            )
        }
        val txs = selectedItems.mapIndexed { idx, item ->
            val occurredAt = if (item.dateTimeEdited) {
                parseDateTimeEpochMs(item.occurredDate, item.occurredTime, timeZone, item.occurredAtEpochMs)
            } else {
                item.occurredAtEpochMs
            }
            Transaction(
                id = "tx_ag_${nowEpochMs}_${idx}_${Random.nextInt(100, 999)}",
                occurredAtEpochMs = occurredAt, occurredDate = item.occurredDate,
                occurredMonth = item.occurredDate.take(7), occurredTime = item.occurredTime,
                txType = item.txType, amountCents = item.amountCents, currency = item.currency,
                accountId = item.accountId, toAccountId = item.toAccountId, categoryId = item.categoryId,
                merchantRaw = item.merchantRaw, merchantNorm = "", note = item.note,
                includeInStats = item.includeInStats, source = session.source,
                importBatchId = session.draftBatchId, matchedBy = item.matchedBy,
                confidenceScore = item.confidence, dedupHash = "", rawPayload = item.sourceRef,
                createdAtEpochMs = nowEpochMs, updatedAtEpochMs = nowEpochMs
            )
        }
        importBatchOps.commitImportBatch(
            batch = ImportBatch(
                id = session.draftBatchId, sourceType = session.source.wire, agentName = session.agentName,
                totalCount = totalCount, importedCount = txs.size,
                duplicateCount = unselectedDuplicates, skippedCount = unselectedSkipped,
                status = BatchStatus.COMMITTED, createdAtEpochMs = nowEpochMs
            ),
            transactions = txs,
            learnMemory = learnMemory
        )
        return AgentCommitSummary(
            batchId = session.draftBatchId, agentName = session.agentName, source = session.source,
            totalCount = totalCount, importedCount = txs.size,
            duplicateCount = unselectedDuplicates, skippedCount = unselectedSkipped
        )
    }

    private data class DedupCheck(
        val kind: ReviewDedupKind,
        val txMatch: Transaction? = null,
        val reviewMatchId: String? = null,
        val similarity: Double? = null
    )

    private fun detectDedup(
        reviewId: String, item: ValidatedAgentItem, resolvedAccId: String, dedupHash: String, candidate: DedupCandidate,
        existingByHash: Map<String, Transaction>, existingById: Map<String, Transaction>, dbBucket: List<Transaction>,
        seenBatchByHash: MutableMap<String, String>, batchBucket: MutableList<Transaction>
    ): DedupCheck {
        existingByHash[dedupHash]?.let { return DedupCheck(ReviewDedupKind.EXACT_DB, txMatch = it) }
        val fuzzyDb = DedupEngine.checkDuplicate(candidate, null, dbBucket)
        if (fuzzyDb is DedupResult.FuzzyDuplicate) {
            return DedupCheck(ReviewDedupKind.FUZZY_DB, txMatch = existingById[fuzzyDb.existingTxId], similarity = fuzzyDb.similarity)
        }
        seenBatchByHash[dedupHash]?.let { return DedupCheck(ReviewDedupKind.INTRA_BATCH_EXACT, reviewMatchId = it) }
        val fuzzyBatch = DedupEngine.checkDuplicate(candidate, null, batchBucket)
        if (fuzzyBatch is DedupResult.FuzzyDuplicate) {
            return DedupCheck(ReviewDedupKind.INTRA_BATCH_FUZZY, reviewMatchId = fuzzyBatch.existingTxId, similarity = fuzzyBatch.similarity)
        }
        seenBatchByHash[dedupHash] = reviewId
        batchBucket += Transaction(
            id = reviewId, occurredAtEpochMs = item.occurredAtEpochMs, occurredDate = item.occurredDate,
            occurredMonth = item.occurredDate.take(7), occurredTime = item.occurredTime, txType = item.txType,
            amountCents = item.amountCents, accountId = resolvedAccId, merchantRaw = item.merchantRaw,
            merchantNorm = item.merchantNorm, dedupHash = dedupHash
        )
        return DedupCheck(ReviewDedupKind.NONE)
    }

    private fun isExplicitOrMemory(attr: MatchAttribution): Boolean =
        attr is MatchAttribution.Rule || attr is MatchAttribution.PinnedMemory ||
            attr is MatchAttribution.ContextMemory || attr is MatchAttribution.MerchantMemory

    private fun matchCategoryByHint(hint: String?, txType: TxType, categories: List<Category>): String? {
        val normalized = hint?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val scoped = categories.filter { it.txType == txType }
        return scoped.firstOrNull { it.name.equals(normalized, ignoreCase = true) }?.id
            ?: scoped.firstOrNull { normalized.contains(it.name, ignoreCase = true) || it.name.contains(normalized, ignoreCase = true) }?.id
    }

    private fun newBatchId(source: TxSource, nowEpochMs: Long): String =
        "batch_${source.wire}_${nowEpochMs}_${Random.nextInt(1000, 9999)}"

    private fun parseDateTimeEpochMs(dateStr: String, timeStr: String, tz: TimeZone, fallbackEpochMs: Long): Long {
        val d = dateStr.split("-")
        val t = timeStr.split(":")
        val y = d.getOrNull(0)?.toIntOrNull() ?: return fallbackEpochMs
        val m = d.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..12 } ?: return fallbackEpochMs
        val day = d.getOrNull(2)?.toIntOrNull()?.takeIf { it in 1..31 } ?: return fallbackEpochMs
        val hh = t.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 12
        val mm = t.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        return runCatching { LocalDateTime(y, m, day, hh, mm, 0, 0).toInstant(tz).toEpochMilliseconds() }
            .getOrElse { fallbackEpochMs }
    }
}
