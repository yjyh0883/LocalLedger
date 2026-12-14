package com.localledger

import com.localledger.domain.protocol.AgentDeepLinkParser
import com.localledger.domain.protocol.AgentImportSchema
import com.localledger.domain.protocol.AgentImportSniffer
import com.localledger.domain.protocol.AgentImportTokenGate
import com.localledger.domain.protocol.ClipboardSniffResult
import com.localledger.domain.protocol.DeepLinkAuthResult
import com.localledger.domain.protocol.DeepLinkParseResult
import com.localledger.domain.protocol.PayloadEncoding
import com.localledger.domain.protocol.TokenVerifyResult
import com.localledger.platform.IncomingImportPayload
import com.localledger.platform.PlatformBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.datetime.TimeZone
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

private class ClipboardStubBridge(private val clipboard: String?) : PlatformBridge {
    override val supportsVoiceInput: Boolean = false
    override val supportsBiometric: Boolean = false
    override val incomingImport: StateFlow<IncomingImportPayload?> = MutableStateFlow(null)
    override fun startVoiceRecognition(onPartialResult: (String) -> Unit, onFinalResult: (String) -> Unit, onError: (String) -> Unit) = Unit
    override fun stopVoiceRecognition() = Unit
    override fun exportFile(suggestedFileName: String, mimeType: String, content: String, onResult: (Result<String>) -> Unit) = Unit
    override fun importFile(mimeTypes: List<String>, onResult: (Result<Pair<String, String>>) -> Unit) = Unit
    override fun isAppLockEnabled(): Boolean = false
    override fun setAppLockEnabled(enabled: Boolean) = Unit
    override fun authenticateBiometric(title: String, subtitle: String, onSuccess: () -> Unit, onError: (String) -> Unit) = Unit
    override fun isAmountHiddenDefault(): Boolean = false
    override fun setAmountHiddenDefault(hidden: Boolean) = Unit
    override fun isSilentVoiceSaveEnabled(): Boolean = false
    override fun setSilentVoiceSaveEnabled(enabled: Boolean) = Unit
    override fun copyToClipboard(label: String, text: String) = Unit
    override fun readClipboardText(): String? = clipboard
    override fun consumeIncomingImport() = Unit
}

class AgentDeepLinkParserTest {
    private val sampleJson = """
        {
          "schema_version": "1.0",
          "agent_name": "SysAssistant",
          "batch_id": "b_001",
          "items": [
            {
              "occurred_at": "2026-12-14T12:30:00+08:00",
              "tx_type": "expense",
              "amount": "28.50",
              "merchant": "美团外卖（科技园店）",
              "note": "午饭",
              "confidence": 0.94
            }
          ]
        }
    """.trimIndent()

    @Test
    fun tokenGateAcceptsOnceRejectsReplayMissingInvalidAndExpired() {
        val gate = AgentImportTokenGate()
        val now = 1_765_700_000_000L
        val t1 = gate.issueToken(now, ttlMs = 5_000L)
        val t2 = gate.issueToken(now, ttlMs = 5_000L)
        assertTrue(t1.token.startsWith(AgentImportTokenGate.TOKEN_PREFIX))
        assertTrue(t1.token != t2.token)

        assertIs<TokenVerifyResult.Missing>(gate.verifyAndConsume(null, now))
        assertIs<TokenVerifyResult.Missing>(gate.verifyAndConsume("   ", now))
        assertIs<TokenVerifyResult.Invalid>(gate.verifyAndConsume("ll_forged_token", now))

        val accepted = assertIs<TokenVerifyResult.Accepted>(gate.verifyAndConsume(t1.token, t1.expiresAtEpochMs))
        assertEquals(t1.token, accepted.issuedToken.token)
        assertIs<TokenVerifyResult.Replayed>(gate.verifyAndConsume(t1.token, now + 100L))

        assertIs<TokenVerifyResult.Expired>(gate.verifyAndConsume(t2.token, t2.expiresAtEpochMs + 1L))

        val t3 = gate.issueToken(now + 10_000L, ttlMs = 5_000L)
        gate.revokeAll()
        assertIs<TokenVerifyResult.Invalid>(gate.verifyAndConsume(t3.token, now + 10_100L))
    }

    @OptIn(ExperimentalEncodingApi::class)
    @Test
    fun deepLinkParsesUrlEncodedBase64UrlStandardBase64AndAliases() {
        val rawUri = AgentDeepLinkParser.buildDeepLink("ll_tok", sampleJson, useBase64Url = false, agentName = "小艺")
        val parsedRaw = assertIs<DeepLinkParseResult.Parsed>(AgentDeepLinkParser.parse(rawUri))
        assertEquals(PayloadEncoding.RAW_JSON, parsedRaw.encodingUsed)
        assertEquals("小艺", parsedRaw.agentHint)
        val schemaRaw = AgentImportSchema.parseAndValidate(parsedRaw.rawJson, 2026, TimeZone.of("Asia/Shanghai"))
        assertTrue(schemaRaw.isEnvelopeValid)
        assertEquals(2850L, schemaRaw.validItems.single().amountCents)

        val b64UrlUri = AgentDeepLinkParser.buildDeepLink("ll_tok2", sampleJson, useBase64Url = true, agentName = "Vision")
        val parsedB64Url = assertIs<DeepLinkParseResult.Parsed>(AgentDeepLinkParser.parse(b64UrlUri))
        assertEquals(PayloadEncoding.BASE64_URL, parsedB64Url.encodingUsed)
        assertEquals(sampleJson, parsedB64Url.rawJson)

        val paddedJson = "$sampleJson "
        val stdB64 = Base64.Default.encode(paddedJson.encodeToByteArray())
        val aliasUri = "localledger://import?token=ll_std&batch=$stdB64#section"
        val parsedAlias = assertIs<DeepLinkParseResult.Parsed>(AgentDeepLinkParser.parse(aliasUri))
        assertEquals(PayloadEncoding.BASE64_STANDARD, parsedAlias.encodingUsed)
        assertEquals(paddedJson, parsedAlias.rawJson)
    }

    @Test
    fun deepLinkRejectsUnauthorizedCallsBeforeDecodingAndRejectsMalformedUris() {
        val gate = AgentImportTokenGate()
        val now = 1_765_700_000_000L
        val token = gate.issueToken(now, ttlMs = 1_000L)

        // Malformed Base64 must still be rejected at token gate before attempting payload decode.
        val missingAuth = assertIs<DeepLinkAuthResult.Rejected>(
            AgentDeepLinkParser.parseAndAuthorize("localledger://import?payload=%%%notbase64%%%", gate, now)
        )
        assertEquals(TokenVerifyResult.Missing, missingAuth.tokenStatus)

        val wrongAuth = assertIs<DeepLinkAuthResult.Rejected>(
            AgentDeepLinkParser.parseAndAuthorize("localledger://import?token=ll_bad&data=!!!", gate, now)
        )
        assertEquals(TokenVerifyResult.Invalid, wrongAuth.tokenStatus)

        val expiredToken = gate.issueToken(now, ttlMs = 500L)
        val expiredAuth = assertIs<DeepLinkAuthResult.Rejected>(
            AgentDeepLinkParser.parseAndAuthorize("localledger://import?token=${expiredToken.token}&payload=!!!", gate, now + 600L)
        )
        assertEquals(TokenVerifyResult.Expired, expiredAuth.tokenStatus)

        val validUri = AgentDeepLinkParser.buildDeepLink(token.token, sampleJson, useBase64Url = true, agentName = "SysAgent")
        val ok = assertIs<DeepLinkAuthResult.Authorized>(AgentDeepLinkParser.parseAndAuthorize(validUri, gate, now + 100L))
        assertEquals("SysAgent", ok.agentHint)

        val replay = assertIs<DeepLinkAuthResult.Rejected>(AgentDeepLinkParser.parseAndAuthorize(validUri, gate, now + 200L))
        assertEquals(TokenVerifyResult.Replayed, replay.tokenStatus)

        assertIs<DeepLinkParseResult.Failure>(AgentDeepLinkParser.parse("https://import?token=a&payload=e30="))
        assertIs<DeepLinkParseResult.Failure>(AgentDeepLinkParser.parse("localledger://settings?token=a&payload=e30="))
        assertIs<DeepLinkParseResult.Failure>(AgentDeepLinkParser.parse("localledger://import?encoding=raw&payload=%ZZ"))
        assertIs<DeepLinkParseResult.Failure>(AgentDeepLinkParser.parse("localledger://import?encoding=base64&payload=aGVsbG8="))
    }

    @Test
    fun snifferDetectsRawAndMarkdownAgentJsonAndRejectsNormalOrBackupText() {
        val rawDetected = assertIs<ClipboardSniffResult.Detected>(AgentImportSniffer.sniff(sampleJson))
        assertTrue(rawDetected.isSupportedVersion)
        assertEquals(1, rawDetected.itemCount)

        val aiText = """
            已为你识别截图中的账单，内容如下：
            ```json
            {"schema_version":"1.0","agent_name":"OCR","items":[{"occurred_at":"2026-12-14 09:00","amount":"9.90","merchant":"瑞幸{联名}"}]}
            ```
            请复制到简账导入。
        """.trimIndent()
        val mdDetected = assertIs<ClipboardSniffResult.Detected>(AgentImportSniffer.sniffClipboard(ClipboardStubBridge(aiText)))
        assertTrue(mdDetected.isSupportedVersion)
        assertEquals("OCR", mdDetected.agentName)
        assertTrue(AgentImportSniffer.looksLikeAgentJson(aiText))

        val v2Unsupported = """{"schema_version":"2.0","items":[]}"""
        val v2Result = assertIs<ClipboardSniffResult.Detected>(AgentImportSniffer.sniff(v2Unsupported))
        assertFalse(v2Result.isSupportedVersion)
        assertFalse(AgentImportSniffer.looksLikeAgentJson(v2Unsupported))

        assertIs<ClipboardSniffResult.Empty>(AgentImportSniffer.sniff("   "))
        assertIs<ClipboardSniffResult.NotAgentPayload>(AgentImportSniffer.sniff("今天中午吃面花了25元"))
        assertIs<ClipboardSniffResult.NotAgentPayload>(
            AgentImportSniffer.sniff("""{"formatVersion":2,"accounts":[],"transactions":[]}""")
        )
        assertIs<ClipboardSniffResult.NotAgentPayload>(
            AgentImportSniffer.sniff("""{"version":"1.0","items":[]}""")
        )
    }
}
