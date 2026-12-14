package com.localledger.ui.state

import com.localledger.data.db.LedgerRepository
import com.localledger.domain.engine.MerchantNormalizer
import com.localledger.domain.engine.SmartFillResult
import com.localledger.domain.model.Account
import com.localledger.domain.model.Category
import com.localledger.domain.model.MemoryProfile
import com.localledger.domain.model.Rule
import com.localledger.domain.model.RuleMatchField
import com.localledger.domain.model.RuleMatchType
import com.localledger.domain.model.TxSource
import com.localledger.domain.model.TxType
import com.localledger.domain.util.MoneyCents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.random.Random

internal class SmartRuleActions(
    private val repository: LedgerRepository,
    private val scope: CoroutineScope,
    private val filterState: MutableStateFlow<FilterSnapshot>,
    private val currentState: () -> LedgerUiState,
    private val nowEpochMs: () -> Long,
    private val evaluatePreview: (
        merchant: String,
        note: String,
        amountCents: Long,
        txTypeHint: TxType?,
        occurredTime: String,
        source: TxSource
    ) -> SmartFillResult,
    private val showToast: (text: String) -> Unit
) {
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
            val nextOrder = (currentState().categories.maxOfOrNull { it.sortOrder } ?: 0) + 1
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

    fun saveRule(rule: Rule) {
        if (rule.pattern.isBlank()) {
            showToast("匹配关键词/正则不能为空")
            return
        }
        scope.launch {
            val nextPriority = (currentState().rules.maxOfOrNull { it.priority } ?: 0) + 1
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
        val nextPriority = (currentState().rules.maxOfOrNull { it.priority } ?: 0) + 1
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
        val rules = currentState().rules.sortedBy { it.priority }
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
        val result = evaluatePreview(merchant, note, cents, txType, "12:00", TxSource.MANUAL)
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
}
