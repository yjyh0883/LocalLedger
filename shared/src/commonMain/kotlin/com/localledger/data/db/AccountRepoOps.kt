package com.localledger.data.db

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import com.localledger.domain.model.Account
import com.localledger.domain.model.Category
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal class AccountRepoOps(private val db: AppDatabase) {
    private val accountDao = db.accountDao()
    private val categoryDao = db.categoryDao()

    suspend fun getAccount(accountId: String): Account? = accountDao.getById(accountId)?.toDomain()

    suspend fun getAllAccounts(): List<Account> = accountDao.getAll().map { it.toDomain() }

    fun observeActiveAccounts(): Flow<List<Account>> =
        accountDao.observeActive().map { list -> list.map { it.toDomain() } }

    fun observeAllAccounts(): Flow<List<Account>> =
        accountDao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeCategories(): Flow<List<Category>> =
        categoryDao.observeAll().map { list -> list.map { it.toDomain() } }

    suspend fun upsertAccount(account: Account) {
        db.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val existing = accountDao.getById(account.id)
                val finalAccount = if (existing == null) {
                    account.copy(currentBalanceCents = account.initialBalanceCents)
                } else {
                    val initialDelta = account.initialBalanceCents - existing.initialBalanceCents
                    account.copy(currentBalanceCents = existing.currentBalanceCents + initialDelta)
                }
                if (finalAccount.isDefault && !finalAccount.archived) {
                    accountDao.clearDefaultExcept(finalAccount.id)
                }
                accountDao.upsert(finalAccount.toEntity())
            }
        }
    }

    suspend fun setAccountArchived(accountId: String, archived: Boolean, nowEpochMs: Long) {
        db.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                accountDao.setArchived(accountId, if (archived) 1 else 0, nowEpochMs)
                if (archived) {
                    val remaining = accountDao.getAll().filter { it.archived == 0 }
                    if (remaining.isNotEmpty() && remaining.none { it.isDefault == 1 }) {
                        val promote = remaining.first()
                        accountDao.upsert(promote.copy(isDefault = 1, updatedAtEpochMs = nowEpochMs))
                    }
                }
            }
        }
    }

    suspend fun upsertCategory(category: Category) {
        categoryDao.upsert(category.toEntity())
    }
}
