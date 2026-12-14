package com.localledger.data.db

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import com.localledger.domain.engine.MatchAttribution
import com.localledger.domain.engine.SmartFillEngine
import com.localledger.domain.engine.SmartFillInput
import com.localledger.domain.engine.SmartFillResult
import com.localledger.domain.model.MemoryProfile
import com.localledger.domain.model.Rule
import com.localledger.domain.model.TxType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal class RuleMemoryRepoOps(private val db: AppDatabase) {
    private val accountDao = db.accountDao()
    private val txDao = db.transactionDao()
    private val ruleDao = db.ruleDao()
    private val memoryDao = db.memoryDao()

    fun observeRules(): Flow<List<Rule>> =
        ruleDao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeMemories(): Flow<List<MemoryProfile>> =
        memoryDao.observeAll().map { list -> list.map { it.toDomain() } }

    suspend fun upsertRule(rule: Rule) {
        ruleDao.upsert(rule.toEntity())
    }

    suspend fun deleteRule(ruleId: String) {
        ruleDao.deleteById(ruleId)
    }

    suspend fun setRuleEnabled(ruleId: String, enabled: Boolean) {
        ruleDao.setEnabled(ruleId, if (enabled) 1 else 0)
    }

    suspend fun swapRulePriority(ruleA: Rule, ruleB: Rule) {
        db.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                ruleDao.updatePriority(ruleA.id, ruleB.priority)
                ruleDao.updatePriority(ruleB.id, ruleA.priority)
            }
        }
    }

    suspend fun setMemoryPinned(memoryId: String, pinned: Boolean) {
        memoryDao.setPinned(memoryId, if (pinned) 1 else 0)
    }

    suspend fun deleteMemory(memoryId: String) {
        memoryDao.deleteById(memoryId)
    }

    suspend fun evaluateSmartFill(input: SmartFillInput): SmartFillResult {
        val rules = ruleDao.getAllOrdered().map { it.toDomain() }
        val memories = memoryDao.getAll().map { it.toDomain() }
        val defaultAccId = accountDao.getAll().firstOrNull { it.archived == 0 && it.isDefault == 1 }?.id
            ?: accountDao.getAll().firstOrNull { it.archived == 0 }?.id
        return SmartFillEngine.evaluate(input, rules, memories, defaultAccId)
    }

    suspend fun reapplyAllRules(nowEpochMs: Long): Int {
        return db.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val rules = ruleDao.getAllOrdered().map { it.toDomain() }
                val memories = memoryDao.getAll().map { it.toDomain() }
                val defaultAccId = accountDao.getAll().firstOrNull { it.isDefault == 1 }?.id
                val activeTxs = txDao.getAllActive().map { it.toDomain() }

                var updatedCount = 0
                for (tx in activeTxs) {
                    if (tx.txType == TxType.TRANSFER) continue
                    val hour = tx.occurredTime.substringBefore(':').toIntOrNull()
                    val eval = SmartFillEngine.evaluate(
                        input = SmartFillInput(
                            merchantRaw = tx.merchantRaw,
                            note = tx.note,
                            amountCents = tx.amountCents,
                            txTypeHint = tx.txType,
                            occurredHour = hour,
                            entrySource = tx.source
                        ),
                        rules = rules,
                        memories = memories,
                        defaultAccountId = defaultAccId
                    )
                    if (eval.primaryAttribution is MatchAttribution.Rule) {
                        val newCat = eval.categoryId ?: tx.categoryId
                        val newStats = eval.includeInStats
                        val newAttr = eval.primaryAttribution.toWire()
                        if (newCat != tx.categoryId || newStats != tx.includeInStats || newAttr != tx.matchedBy) {
                            txDao.update(
                                tx.copy(
                                    categoryId = newCat,
                                    includeInStats = newStats,
                                    matchedBy = newAttr,
                                    updatedAtEpochMs = nowEpochMs
                                ).toEntity()
                            )
                            updatedCount++
                        }
                    }
                }
                updatedCount
            }
        }
    }
}
