package com.localledger

import com.localledger.domain.engine.DedupCandidate
import com.localledger.domain.engine.DedupEngine
import com.localledger.domain.engine.DedupResult
import com.localledger.domain.model.Transaction
import com.localledger.domain.model.TxSource
import com.localledger.domain.protocol.CsvImporter
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CsvImporterTest {

    private val wechatSample = """
        微信支付账单明细,,,,,,,,
        微信昵称：[本地用户],,,,,,,,
        起始时间：[2026-12-01 00:00:00] 终止时间：[2026-12-14 23:59:59],,,,,,,,
        导出类型：[全部],,,,,,,,
        导出时间：[2026-12-14 12:00:00],,,,,,,,
        共5笔记录,,,,,,,,
        收入：0笔 0.00元,,,,,,,,
        支出：5笔 347.80元,,,,,,,,
        中性交易：0笔 0.00元,,,,,,,,
        注：,,,,,,,,
        1.充值/提现/理财通购买/零钱通存取/信用卡还款等交易，将计入中性交易,,,,,,,,
        2.本明细仅展示当前账单中的交易，不包括已删除的记录,,,,,,,,
        3.本明细仅供个人对账使用,,,,,,,,
        ----------------------微信支付账单明细列表--------------------,,,,,,,,
        交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号
        2026-12-14 11:31:00,商户消费,美团平台商户,午饭外卖,支出,¥13.00,零钱,支付成功,10001
        2026-12-14 13:15:00,商户消费,美团外卖-霸王茶姬,伯牙绝弦,支出,¥18.00,零钱,支付成功,10002
        2026-12-13 18:20:00,商户消费,滴滴出行,快车通勤,支出,¥24.80,零钱,支付成功,10003
        2026-12-12 21:05:00,零钱提现,招商银行,提现到银行卡,中性交易,"¥1,200.00",零钱,已到账,10004
    """.trimIndent()

    @Test
    fun parsesWeChatCsvSkipsHeaderAndHandlesNeutralTransactions() {
        val parsed = CsvImporter.parse(wechatSample, TimeZone.UTC)
        assertEquals(TxSource.WECHAT_CSV, parsed.source)
        assertEquals(4, parsed.items.size)
        assertEquals(0, parsed.skippedInvalidRows)

        assertEquals(1_300L, parsed.items[0].amountCents)
        assertTrue(parsed.items[0].includeInStats)
        assertEquals("霸王茶姬", parsed.items[1].merchantNorm)

        // Neutral transaction: ¥1,200.00 parsed accurately & excluded from consumer stats
        assertEquals(120_000L, parsed.items[3].amountCents)
        assertFalse(parsed.items[3].includeInStats)
    }

    @Test
    fun secondImportProducesZeroNewItemsViaExactDedup() {
        val parsed = CsvImporter.parse(wechatSample, TimeZone.UTC)
        val existingHashes = parsed.items.map { item ->
            DedupEngine.computeExactHash(
                item.occurredDate,
                item.occurredTime,
                item.txType,
                item.amountCents,
                item.merchantNorm
            )
        }.toSet()

        val newlyAdded = parsed.items.filter { item ->
            val hash = DedupEngine.computeExactHash(
                item.occurredDate,
                item.occurredTime,
                item.txType,
                item.amountCents,
                item.merchantNorm
            )
            val dup = DedupEngine.checkDuplicate(
                candidate = DedupCandidate(
                    item.occurredAtEpochMs,
                    item.occurredDate,
                    item.occurredTime,
                    item.txType,
                    item.amountCents,
                    item.merchantNorm
                ),
                exactMatchTxId = if (hash in existingHashes) "tx_in_db" else null,
                fuzzyWindowTransactions = emptyList<Transaction>()
            )
            dup is DedupResult.Unique
        }
        assertEquals(0, newlyAdded.size)
    }

    @Test
    fun parsesAlipayCsvCorrectly() {
        val alipay = """
            ------------------------------------------------------------------------------------
            交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态
            2026-12-08 20:10:00,生活缴费,国家电网,sgcc@alipay,11月电费缴纳,支出,128.49,余额宝,交易成功
            2026-12-10 14:00:00,收入,闲鱼二手出物,xianyu@alipay,旧书回血,收入,50.00,余额,交易成功
        """.trimIndent()
        val parsed = CsvImporter.parse(alipay, TimeZone.UTC)
        assertEquals(TxSource.ALIPAY_CSV, parsed.source)
        assertEquals(2, parsed.items.size)
        assertEquals(12_849L, parsed.items[0].amountCents)
        assertEquals(5_000L, parsed.items[1].amountCents)
    }
}
