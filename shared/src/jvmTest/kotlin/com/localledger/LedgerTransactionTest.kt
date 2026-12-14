package com.localledger

import com.localledger.data.db.AppDatabase
import com.localledger.data.db.DatabaseFactory
import com.localledger.data.db.LedgerRepository
import com.localledger.domain.model.Account
import com.localledger.domain.model.AccountType
import com.localledger.domain.model.BatchStatus
import com.localledger.domain.model.ImportBatch
import com.localledger.domain.model.Transaction
import com.localledger.domain.model.TxSource
import com.localledger.domain.model.TxType
import com.localledger.domain.util.MoneyCents
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LedgerTransactionTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: LedgerRepository

    @BeforeTest
    fun setup() = runTest {
        db = DatabaseFactory().buildInMemory()
        repo = LedgerRepository(db)
        repo.seedDefaultsIfEmpty(nowEpochMs = 1_700_000_000_000L)
    }

    @AfterTest
    fun tearDown() {
        db.close()
    }

    @Test
    fun thousandSmallTransactionsHaveZeroFloatingPointDrift() = runTest {
        val batch = ImportBatch(
            id = "batch_1000",
            sourceType = "agent_json",
            totalCount = 1000,
            importedCount = 1000,
            createdAtEpochMs = 1_700_000_000_000L
        )
        val txs = (1..1000).map { idx ->
            val cents = MoneyCents.parseToCents("0.10")!!
            Transaction(
                id = "tx_drift_$idx",
                occurredAtEpochMs = 1_700_000_000_000L + idx * 1000L,
                occurredDate = "2026-12-14",
                occurredMonth = "2026-12",
                occurredTime = "10:00",
                txType = TxType.EXPENSE,
                amountCents = cents,
                accountId = "acc_wechat",
                categoryId = "cat_food",
                merchantRaw = "测试商户$idx",
                source = TxSource.AGENT_JSON,
                createdAtEpochMs = 1_700_000_000_000L,
                updatedAtEpochMs = 1_700_000_000_000L
            )
        }

        repo.commitImportBatch(batch, txs, learnMemory = false)
        val wechat = repo.getAccount("acc_wechat")!!
        // 1000 * 10 cents = -10,000 cents (-100.00 yuan), zero IEEE-754 drift
        assertEquals(-10_000L, wechat.currentBalanceCents)
        assertEquals("-100.00", MoneyCents.formatYuan(wechat.currentBalanceCents))
    }

    @Test
    fun createUpdateDeleteAndTransferMaintainExactBalances() = runTest {
        // Give salary debit 5000.00 initially via an income tx
        repo.createTransaction(
            Transaction(
                id = "tx_sal",
                occurredAtEpochMs = 1_700_000_001_000L,
                occurredDate = "2026-12-01",
                occurredMonth = "2026-12",
                occurredTime = "10:00",
                txType = TxType.INCOME,
                amountCents = 500_000L,
                accountId = "acc_salary_debit",
                categoryId = "cat_salary",
                merchantRaw = "工资入账",
                createdAtEpochMs = 1_700_000_001_000L,
                updatedAtEpochMs = 1_700_000_001_000L
            )
        )

        // Transfer 1500.00 from salary debit -> cmb credit card
        val transfer = repo.createTransaction(
            Transaction(
                id = "tx_xfer",
                occurredAtEpochMs = 1_700_000_002_000L,
                occurredDate = "2026-12-05",
                occurredMonth = "2026-12",
                occurredTime = "12:00",
                txType = TxType.TRANSFER,
                amountCents = 150_000L,
                accountId = "acc_salary_debit",
                toAccountId = "acc_cmb_credit",
                categoryId = "cat_transfer",
                includeInStats = false,
                merchantRaw = "信用卡还款",
                createdAtEpochMs = 1_700_000_002_000L,
                updatedAtEpochMs = 1_700_000_002_000L
            )
        )
        assertEquals(350_000L, repo.getAccount("acc_salary_debit")!!.currentBalanceCents)
        assertEquals(150_000L, repo.getAccount("acc_cmb_credit")!!.currentBalanceCents)

        // Update transfer to 2000.00 and switch source account to acc_wechat
        repo.updateTransaction(
            transfer.copy(
                amountCents = 200_000L,
                accountId = "acc_wechat",
                updatedAtEpochMs = 1_700_000_003_000L
            )
        )
        assertEquals(500_000L, repo.getAccount("acc_salary_debit")!!.currentBalanceCents)
        assertEquals(-200_000L, repo.getAccount("acc_wechat")!!.currentBalanceCents)
        assertEquals(200_000L, repo.getAccount("acc_cmb_credit")!!.currentBalanceCents)

        // Soft delete transfer -> idempotent balance restoration
        assertTrue(repo.softDeleteTransaction("tx_xfer", 1_700_000_004_000L))
        assertFalse(repo.softDeleteTransaction("tx_xfer", 1_700_000_005_000L))
        assertEquals(0L, repo.getAccount("acc_wechat")!!.currentBalanceCents)
        assertEquals(0L, repo.getAccount("acc_cmb_credit")!!.currentBalanceCents)
    }

    @Test
    fun batchImportAndRollbackRestoresExactBalances() = runTest {
        val batch = ImportBatch(
            id = "batch_wx_01",
            sourceType = "agent_json",
            agentName = "SystemAssistant",
            totalCount = 3,
            importedCount = 3,
            createdAtEpochMs = 1_700_000_010_000L
        )
        val txs = listOf(
            Transaction(
                id = "tx_b1",
                occurredAtEpochMs = 1_700_000_010_000L,
                occurredDate = "2026-12-14",
                occurredMonth = "2026-12",
                occurredTime = "08:00",
                txType = TxType.EXPENSE,
                amountCents = 1_300L,
                accountId = "acc_wechat",
                categoryId = "cat_food",
                merchantRaw = "美团外卖",
                source = TxSource.AGENT_JSON,
                createdAtEpochMs = 1_700_000_010_000L,
                updatedAtEpochMs = 1_700_000_010_000L
            ),
            Transaction(
                id = "tx_b2",
                occurredAtEpochMs = 1_700_000_011_000L,
                occurredDate = "2026-12-14",
                occurredMonth = "2026-12",
                occurredTime = "09:00",
                txType = TxType.EXPENSE,
                amountCents = 2_480L,
                accountId = "acc_alipay",
                categoryId = "cat_transport",
                merchantRaw = "滴滴出行",
                source = TxSource.AGENT_JSON,
                createdAtEpochMs = 1_700_000_011_000L,
                updatedAtEpochMs = 1_700_000_011_000L
            ),
            Transaction(
                id = "tx_b3",
                occurredAtEpochMs = 1_700_000_012_000L,
                occurredDate = "2026-12-14",
                occurredMonth = "2026-12",
                occurredTime = "10:00",
                txType = TxType.INCOME,
                amountCents = 5_000L,
                accountId = "acc_wechat",
                categoryId = "cat_side",
                merchantRaw = "闲鱼出物",
                source = TxSource.AGENT_JSON,
                createdAtEpochMs = 1_700_000_012_000L,
                updatedAtEpochMs = 1_700_000_012_000L
            )
        )

        repo.commitImportBatch(batch, txs)
        assertEquals(3_700L, repo.getAccount("acc_wechat")!!.currentBalanceCents) // +5000 - 1300
        assertEquals(-2_480L, repo.getAccount("acc_alipay")!!.currentBalanceCents)
        assertEquals(3, repo.getAllActiveTransactions().size)

        val rolledBack = repo.rollbackImportBatch("batch_wx_01", 1_700_000_020_000L)
        assertEquals(3, rolledBack)
        assertEquals(0L, repo.getAccount("acc_wechat")!!.currentBalanceCents)
        assertEquals(0L, repo.getAccount("acc_alipay")!!.currentBalanceCents)
        assertEquals(0, repo.getAllActiveTransactions().size)
        assertEquals(BatchStatus.ROLLED_BACK, repo.getImportBatch("batch_wx_01")!!.status)

        // Second rollback is a safe no-op
        assertEquals(0, repo.rollbackImportBatch("batch_wx_01", 1_700_000_021_000L))
    }
}
