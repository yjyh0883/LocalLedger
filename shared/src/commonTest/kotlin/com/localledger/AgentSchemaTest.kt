package com.localledger

import com.localledger.data.backup.MigrationCodec
import com.localledger.domain.protocol.AgentImportSchema
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AgentSchemaTest {

    @Test
    fun parsesFencedValidJsonAndFlagsLowConfidenceOrInferredYear() {
        val raw = """
            ```json
            {
              "schema_version": "1.0",
              "agent_name": "SystemAssistant",
              "batch_id": "b_001",
              "items": [
                {
                  "occurred_at": "2026-12-14T11:31:00+08:00",
                  "tx_type": "expense",
                  "amount": "13.00",
                  "merchant": "美团平台商户",
                  "note": "午饭外卖",
                  "confidence": 0.96
                },
                {
                  "occurred_at": "12-12 19:20",
                  "tx_type": "expense",
                  "amount": "38.50",
                  "merchant": "萨莉亚",
                  "confidence": 0.90
                },
                {
                  "occurred_at": "2026-12-11 08:15",
                  "tx_type": "expense",
                  "amount": "abc",
                  "merchant": "坏金额项"
                }
              ]
            }
            ```
        """.trimIndent()

        val result = AgentImportSchema.parseAndValidate(raw, fallbackYear = 2026, timeZone = TimeZone.UTC)
        assertTrue(result.isEnvelopeValid)
        assertEquals("SystemAssistant", result.agentName)
        assertEquals(2, result.validItems.size)
        assertEquals(1, result.itemErrors.size)

        assertEquals(1_300L, result.validItems[0].amountCents)
        assertFalse(result.validItems[0].isLowConfidence)

        // Item 2 omitted year -> flagged yearInferred & low confidence for review
        assertEquals(3_850L, result.validItems[1].amountCents)
        assertTrue(result.validItems[1].yearInferred)
        assertTrue(result.validItems[1].isLowConfidence)
    }

    @Test
    fun rejectsMalformedOrUnsupportedVersionWithoutCrashing() {
        val badJson = AgentImportSchema.parseAndValidate("{not valid json", fallbackYear = 2026)
        assertFalse(badJson.isEnvelopeValid)
        assertNotNull(badJson.envelopeError)

        val badVer = AgentImportSchema.parseAndValidate(
            """{"schema_version":"2.0","items":[]}""",
            fallbackYear = 2026
        )
        assertFalse(badVer.isEnvelopeValid)
    }

    @Test
    fun upgradesLegacyV1PrototypeJsonToV2Snapshot() {
        val legacyV1 = """
            {
              "app": "简账 · LocalLedger",
              "version": "1.0",
              "exportedAt": "2026-12-14T04:00:00.000Z",
              "categories": [
                { "id": "cat_food", "name": "餐饮", "icon": "🍜", "color": "#2EAE67", "type": "expense" }
              ],
              "rules": [
                { "id": "rule_meituan", "name": "美团", "enabled": true, "matchField": "any", "matchType": "contains", "pattern": "美团", "minAmount": "", "maxAmount": "60", "targetCategoryId": "cat_food", "setIncludeInStats": true }
              ],
              "transactions": [
                { "id": "tx_init_1", "date": "2026-12-14", "time": "11:31", "type": "expense", "categoryId": "cat_food", "amount": 13.0, "merchant": "美团平台商户", "note": "午饭", "source": "wechat_csv", "includeInStats": true, "matchedRule": "美团" },
                { "id": "tx_init_2", "date": "2026-12-08", "time": "20:10", "type": "expense", "categoryId": "cat_food", "amount": 128.49, "merchant": "电费", "note": "", "source": "alipay_csv", "includeInStats": true }
              ]
            }
        """.trimIndent()

        val upgraded = MigrationCodec.decodeJsonAuto(legacyV1, defaultAccountId = "acc_wechat", timeZone = TimeZone.UTC)
        assertEquals(2, upgraded.formatVersion)
        assertEquals(2, upgraded.transactions.size)
        assertEquals(1_300L, upgraded.transactions[0].amountCents)
        assertEquals("acc_wechat", upgraded.transactions[0].accountId)
        assertEquals(12_849L, upgraded.transactions[1].amountCents)
        assertEquals("acc_alipay", upgraded.transactions[1].accountId)
        assertEquals(6_000L, upgraded.rules[0].maxAmountCents)
    }
}
