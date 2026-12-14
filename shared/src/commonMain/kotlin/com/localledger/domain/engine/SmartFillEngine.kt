package com.localledger.domain.engine

import com.localledger.domain.model.AmountBucket
import com.localledger.domain.model.MemoryProfile
import com.localledger.domain.model.MemoryScope
import com.localledger.domain.model.Rule
import com.localledger.domain.model.RuleMatchField
import com.localledger.domain.model.RuleMatchType
import com.localledger.domain.model.TimeSlot
import com.localledger.domain.model.TxSource
import com.localledger.domain.model.TxType

sealed interface MatchAttribution {
    data class Rule(val ruleId: String, val ruleName: String) : MatchAttribution
    data class PinnedMemory(val memoryId: String) : MatchAttribution
    data class ContextMemory(val memoryId: String) : MatchAttribution
    data class MerchantMemory(val memoryId: String) : MatchAttribution
    data class SemanticKeyword(val label: String) : MatchAttribution
    data class SourceDefault(val source: String) : MatchAttribution
    data object Manual : MatchAttribution

    fun toWire(): String = when (this) {
        is Rule -> "rule:$ruleId"
        is PinnedMemory -> "memory:$memoryId"
        is ContextMemory -> "memory:$memoryId"
        is MerchantMemory -> "memory:$memoryId"
        is SemanticKeyword -> "smart"
        is SourceDefault -> "default"
        Manual -> "manual"
    }
}

data class SmartFillInput(
    val merchantRaw: String,
    val note: String = "",
    val amountCents: Long = 0L,
    val txTypeHint: TxType? = null,
    val occurredHour: Int? = null,
    val entrySource: TxSource = TxSource.MANUAL
)

data class SmartFillResult(
    val txType: TxType,
    val categoryId: String?,
    val accountId: String?,
    val includeInStats: Boolean,
    val suggestedNote: String?,
    val primaryAttribution: MatchAttribution,
    val accountAttribution: MatchAttribution? = null
)

/**
 * Deterministic 5-tier SmartFill engine with field-level cascading:
 *   P1: Explicit user custom rules (sorted by priority ASC)
 *   P2: User-pinned memory profiles (context -> merchant)
 *   P3: Dynamic learned memory profiles (hitCount >= 2 || decayScore >= 1.5; context -> merchant)
 *   P4: Built-in Chinese semantic keyword classifier
 *   P5: Source default memory -> global default account
 */
object SmartFillEngine {
    private val incomeSalaryRegex = Regex("""工资|薪资|发薪|奖金""")
    private val incomeSideRegex = Regex("""兼职|外快|稿费|闲鱼|二手""")
    private val incomeRedPacketRegex = Regex("""红包|转账|报销""")

    private val expenseSemanticRules: List<Triple<Regex, String, String>> = listOf(
        Triple(Regex("""吃|饭|粉|面|粥|奶茶|咖啡|外卖|餐厅|火锅|烧烤|早餐|午饭|晚饭|瑞幸|星巴克|麦当劳|肯德基|螺蛳粉"""), "cat_food", "智能语义: 餐饮"),
        Triple(Regex("""地铁|公交|打车|出行|高铁|火车|加油|停车|共享单车|滴滴"""), "cat_transport", "智能语义: 交通"),
        Triple(Regex("""买|衣服|鞋|超市|日用|数码|书|快递|百货|商城|淘宝|京东|拼多多|唯品会"""), "cat_shopping", "智能语义: 购物"),
        Triple(Regex("""电费|水费|燃气|物业|宽带|房租"""), "cat_bills", "智能语义: 生活缴费"),
        Triple(Regex("""话费|流量|会员|订阅|理发|洗车|充值"""), "cat_service", "智能语义: 服务"),
        Triple(Regex("""电影|游戏|KTV|门票|旅游|健身"""), "cat_fun", "智能语义: 娱乐"),
        Triple(Regex("""转账|红包|还款"""), "cat_transfer", "智能语义: 转账")
    )

    fun evaluate(
        input: SmartFillInput,
        rules: List<Rule>,
        memories: List<MemoryProfile>,
        defaultAccountId: String? = null
    ): SmartFillResult {
        val merchantNorm = MerchantNormalizer.normalize(input.merchantRaw)
        val amountBucket = AmountBucket.fromCents(input.amountCents)
        val timeSlot = TimeSlot.fromHour(input.occurredHour)

        var resolvedTxType: TxType = input.txTypeHint ?: TxType.EXPENSE
        var resolvedCategoryId: String? = null
        var resolvedAccountId: String? = null
        var resolvedIncludeInStats: Boolean? = null
        var resolvedNote: String? = null
        var primaryAttr: MatchAttribution? = null
        var accountAttr: MatchAttribution? = null

        fun applyCandidate(
            attr: MatchAttribution,
            categoryId: String? = null,
            accountId: String? = null,
            txType: TxType? = null,
            includeInStats: Boolean? = null,
            note: String? = null
        ) {
            if (primaryAttr == null) primaryAttr = attr
            if (input.txTypeHint == null && txType != null) resolvedTxType = txType
            if (resolvedCategoryId == null && !categoryId.isNullOrBlank()) resolvedCategoryId = categoryId
            if (resolvedAccountId == null && !accountId.isNullOrBlank()) {
                resolvedAccountId = accountId
                accountAttr = attr
            }
            if (resolvedIncludeInStats == null && includeInStats != null) resolvedIncludeInStats = includeInStats
            if (resolvedNote == null && !note.isNullOrBlank()) resolvedNote = note
        }

        // P1: Explicit user custom rules (priority ASC)
        val matchedRule = rules
            .asSequence()
            .filter { it.enabled }
            .sortedBy { it.priority }
            .firstOrNull { matchesRule(it, input, timeSlot) }

        if (matchedRule != null) {
            applyCandidate(
                attr = MatchAttribution.Rule(matchedRule.id, matchedRule.name),
                categoryId = matchedRule.targetCategoryId,
                accountId = matchedRule.targetAccountId,
                includeInStats = matchedRule.setIncludeInStats,
                note = matchedRule.customNote.takeIf { it.isNotBlank() }
            )
        }

        // P2: Pinned memories (context first, then merchant)
        if (merchantNorm.isNotEmpty()) {
            val pinnedList = memories.filter { it.isPinned && it.matchKey == merchantNorm }
            val pinnedContext = bestContextMatch(pinnedList, amountBucket, timeSlot)
            if (pinnedContext != null) {
                applyCandidate(
                    attr = MatchAttribution.PinnedMemory(pinnedContext.id),
                    categoryId = pinnedContext.preferredCategoryId,
                    accountId = pinnedContext.preferredAccountId,
                    txType = pinnedContext.preferredTxType,
                    includeInStats = pinnedContext.preferredIncludeInStats,
                    note = pinnedContext.preferredNote
                )
            }
            val pinnedMerchant = pinnedList
                .filter { it.memoryScope == MemoryScope.MERCHANT }
                .maxByOrNull { it.decayScore }
            if (pinnedMerchant != null) {
                applyCandidate(
                    attr = MatchAttribution.PinnedMemory(pinnedMerchant.id),
                    categoryId = pinnedMerchant.preferredCategoryId,
                    accountId = pinnedMerchant.preferredAccountId,
                    txType = pinnedMerchant.preferredTxType,
                    includeInStats = pinnedMerchant.preferredIncludeInStats,
                    note = pinnedMerchant.preferredNote
                )
            }
        }

        // P3: Dynamic learned memories (must pass eligibility threshold)
        if (merchantNorm.isNotEmpty()) {
            val dynamicList = memories.filter {
                !it.isPinned &&
                    it.matchKey == merchantNorm &&
                    MemoryLearner.isEligibleDynamicMemory(it)
            }
            val dynamicContext = bestContextMatch(dynamicList, amountBucket, timeSlot)
            if (dynamicContext != null) {
                applyCandidate(
                    attr = MatchAttribution.ContextMemory(dynamicContext.id),
                    categoryId = dynamicContext.preferredCategoryId,
                    accountId = dynamicContext.preferredAccountId,
                    txType = dynamicContext.preferredTxType,
                    includeInStats = dynamicContext.preferredIncludeInStats,
                    note = dynamicContext.preferredNote
                )
            }
            val dynamicMerchant = dynamicList
                .filter { it.memoryScope == MemoryScope.MERCHANT }
                .maxByOrNull { it.decayScore }
            if (dynamicMerchant != null) {
                applyCandidate(
                    attr = MatchAttribution.MerchantMemory(dynamicMerchant.id),
                    categoryId = dynamicMerchant.preferredCategoryId,
                    accountId = dynamicMerchant.preferredAccountId,
                    txType = dynamicMerchant.preferredTxType,
                    includeInStats = dynamicMerchant.preferredIncludeInStats,
                    note = dynamicMerchant.preferredNote
                )
            }
        }

        // P4: Built-in Chinese semantic keyword classifier (only fills category if still missing)
        if (resolvedCategoryId == null) {
            val combined = "${input.merchantRaw} ${input.note}".trim()
            if (resolvedTxType == TxType.INCOME) {
                val (catId, label) = when {
                    incomeSalaryRegex.containsMatchIn(combined) -> "cat_salary" to "智能语义: 工资"
                    incomeSideRegex.containsMatchIn(combined) -> "cat_side" to "智能语义: 兼职"
                    incomeRedPacketRegex.containsMatchIn(combined) -> "cat_redpacket" to "智能语义: 红包转账"
                    else -> "cat_other_inc" to "默认入账"
                }
                if (catId != "cat_other_inc") {
                    applyCandidate(MatchAttribution.SemanticKeyword(label), categoryId = catId)
                } else if (primaryAttr == null) {
                    applyCandidate(MatchAttribution.Manual, categoryId = catId)
                }
            } else if (resolvedTxType == TxType.EXPENSE) {
                val semanticHit = expenseSemanticRules.firstOrNull { it.first.containsMatchIn(combined) }
                if (semanticHit != null) {
                    applyCandidate(MatchAttribution.SemanticKeyword(semanticHit.third), categoryId = semanticHit.second)
                } else {
                    if (resolvedCategoryId == null) resolvedCategoryId = "cat_other_exp"
                }
            }
        }

        // P5: Source default memory -> global default account
        if (resolvedAccountId == null) {
            val sourceKey = "source:${input.entrySource.wire}"
            val sourceMem = memories
                .filter { it.memoryScope == MemoryScope.SOURCE_DEFAULT && it.matchKey == sourceKey }
                .maxWithOrNull(compareBy<MemoryProfile> { it.isPinned }.thenBy { it.decayScore })
            if (sourceMem?.preferredAccountId != null) {
                applyCandidate(
                    attr = MatchAttribution.SourceDefault(input.entrySource.wire),
                    accountId = sourceMem.preferredAccountId
                )
            } else if (!defaultAccountId.isNullOrBlank()) {
                applyCandidate(
                    attr = MatchAttribution.SourceDefault("global_default"),
                    accountId = defaultAccountId
                )
            }
        }

        val finalPrimary = primaryAttr ?: MatchAttribution.Manual
        return SmartFillResult(
            txType = resolvedTxType,
            categoryId = resolvedCategoryId,
            accountId = resolvedAccountId,
            includeInStats = resolvedIncludeInStats ?: (resolvedTxType != TxType.TRANSFER),
            suggestedNote = resolvedNote,
            primaryAttribution = finalPrimary,
            accountAttribution = accountAttr ?: finalPrimary
        )
    }

    private fun bestContextMatch(
        candidates: List<MemoryProfile>,
        amountBucket: AmountBucket,
        timeSlot: TimeSlot
    ): MemoryProfile? {
        return candidates
            .filter { it.memoryScope == MemoryScope.MERCHANT_CONTEXT }
            .filter {
                (it.amountBucket == amountBucket || it.amountBucket == AmountBucket.ANY) &&
                    (it.timeSlot == timeSlot || it.timeSlot == TimeSlot.ANY)
            }
            .maxWithOrNull(
                compareBy<MemoryProfile> {
                    (if (it.amountBucket == amountBucket && amountBucket != AmountBucket.ANY) 2 else 0) +
                        (if (it.timeSlot == timeSlot && timeSlot != TimeSlot.ANY) 1 else 0)
                }.thenBy { it.decayScore }
            )
    }

    private fun matchesRule(rule: Rule, input: SmartFillInput, currentSlot: TimeSlot): Boolean {
        val targetText = when (rule.matchField) {
            RuleMatchField.MERCHANT -> input.merchantRaw
            RuleMatchField.NOTE -> input.note
            RuleMatchField.ANY -> "${input.merchantRaw} ${input.note}".trim()
        }
        val textMatched = when (rule.matchType) {
            RuleMatchType.EXACT -> targetText.equals(rule.pattern, ignoreCase = true)
            RuleMatchType.CONTAINS -> rule.pattern.isNotEmpty() && targetText.contains(rule.pattern, ignoreCase = true)
            RuleMatchType.REGEX -> runCatching {
                Regex(rule.pattern, RegexOption.IGNORE_CASE).containsMatchIn(targetText)
            }.getOrDefault(false)
        }
        if (!textMatched) return false
        if (rule.minAmountCents != null && input.amountCents < rule.minAmountCents) return false
        if (rule.maxAmountCents != null && input.amountCents > rule.maxAmountCents) return false
        if (rule.timeSlot != null && rule.timeSlot != TimeSlot.ANY && rule.timeSlot != currentSlot) return false
        return true
    }
}
