package com.localledger.domain.protocol

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

enum class PayloadEncoding {
    RAW_JSON,
    BASE64_URL,
    BASE64_STANDARD
}

sealed interface DeepLinkParseResult {
    data class Parsed(
        val token: String?,
        val rawJson: String,
        val agentHint: String?,
        val encodingUsed: PayloadEncoding
    ) : DeepLinkParseResult

    data class Failure(val reason: String) : DeepLinkParseResult
}

sealed interface DeepLinkAuthResult {
    data class Authorized(
        val rawJson: String,
        val agentHint: String?,
        val encodingUsed: PayloadEncoding,
        val issuedToken: IssuedAgentToken
    ) : DeepLinkAuthResult

    data class Rejected(
        val reason: String,
        val tokenStatus: TokenVerifyResult? = null
    ) : DeepLinkAuthResult
}

/**
 * Pure Kotlin Deep Link parser and authorization coordinator for `localledger://import?...`.
 */
@OptIn(ExperimentalEncodingApi::class)
object AgentDeepLinkParser {
    const val SCHEME = "localledger"
    const val HOST = "import"
    const val MAX_PAYLOAD_BYTES = 1_048_576
    const val MAX_ENCODED_CHARS = 2_097_152

    private data class UriComponents(
        val token: String?,
        val agentHint: String?,
        val encodingHint: String?,
        val rawPayloadParam: String?
    )

    fun parse(uriString: String): DeepLinkParseResult {
        val components = extractUriComponents(uriString)
            .getOrElse { return DeepLinkParseResult.Failure(it.message ?: "无效的 Deep Link") }
        val (rawJson, encodingUsed) = decodePayload(components.rawPayloadParam, components.encodingHint)
            .getOrElse { return DeepLinkParseResult.Failure(it.message ?: "无效的导入载荷") }
        return DeepLinkParseResult.Parsed(components.token, rawJson, components.agentHint, encodingUsed)
    }

    fun parseAndAuthorize(
        uriString: String,
        tokenGate: AgentImportTokenGate,
        nowEpochMs: Long
    ): DeepLinkAuthResult {
        val components = extractUriComponents(uriString)
            .getOrElse { return DeepLinkAuthResult.Rejected(it.message ?: "无效的 Deep Link") }

        // Enforce one-time authorization token BEFORE decoding untrusted payloads.
        val tokenResult = tokenGate.verifyAndConsume(components.token, nowEpochMs)
        if (tokenResult !is TokenVerifyResult.Accepted) {
            val msg = when (tokenResult) {
                TokenVerifyResult.Missing -> "缺少一次性授权 Token，已拒绝外部导入请求"
                TokenVerifyResult.Invalid -> "授权 Token 无效，已拒绝外部导入请求"
                TokenVerifyResult.Expired -> "授权 Token 已过期，请在简账内重新生成"
                TokenVerifyResult.Replayed -> "授权 Token 已被使用（防重放拦截），请重新生成"
                is TokenVerifyResult.Accepted -> ""
            }
            return DeepLinkAuthResult.Rejected(msg, tokenResult)
        }

        val (rawJson, encodingUsed) = decodePayload(components.rawPayloadParam, components.encodingHint)
            .getOrElse { return DeepLinkAuthResult.Rejected(it.message ?: "无效的导入载荷", tokenResult) }
        return DeepLinkAuthResult.Authorized(rawJson, components.agentHint, encodingUsed, tokenResult.issuedToken)
    }

    fun buildDeepLink(
        token: String,
        rawJson: String,
        useBase64Url: Boolean = true,
        agentName: String? = null
    ): String {
        val params = mutableListOf<String>()
        params += "token=${percentEncodeUtf8(token)}"
        if (!agentName.isNullOrBlank()) params += "agent=${percentEncodeUtf8(agentName)}"
        if (useBase64Url) {
            val b64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(rawJson.encodeToByteArray())
            params += "encoding=base64url"
            params += "payload=$b64"
        } else {
            params += "encoding=raw"
            params += "payload=${percentEncodeUtf8(rawJson)}"
        }
        return "$SCHEME://$HOST?${params.joinToString("&")}"
    }

    private fun extractUriComponents(uriString: String): Result<UriComponents> = runCatching {
        val noFragment = uriString.trim().substringBefore('#')
        val schemeIdx = noFragment.indexOf("://")
        require(schemeIdx > 0) { "Deep Link 缺少协议头" }
        require(noFragment.substring(0, schemeIdx).equals(SCHEME, ignoreCase = true)) {
            "不支持的 Deep Link 协议，仅支持 $SCHEME://"
        }
        val afterScheme = noFragment.substring(schemeIdx + 3)
        val qIdx = afterScheme.indexOf('?')
        val authorityAndPath = if (qIdx >= 0) afterScheme.substring(0, qIdx) else afterScheme
        val slashIdx = authorityAndPath.indexOf('/')
        val host = if (slashIdx >= 0) authorityAndPath.substring(0, slashIdx) else authorityAndPath
        val path = if (slashIdx >= 0) authorityAndPath.substring(slashIdx) else ""
        require(host.equals(HOST, ignoreCase = true) && (path.isEmpty() || path == "/")) {
            "不支持的 Deep Link 路径，仅支持 $SCHEME://$HOST"
        }
        require(qIdx >= 0) { "Deep Link 缺少查询参数" }

        val queryMap = parseRawQuery(afterScheme.substring(qIdx + 1))
        val token = queryMap["token"]?.let { percentDecodeUtf8(it, plusAsSpace = false) }
        val agent = queryMap["agent"]?.let { percentDecodeUtf8(it, plusAsSpace = true) }?.takeIf { it.isNotBlank() }
        val encoding = queryMap["encoding"]?.let { percentDecodeUtf8(it, plusAsSpace = false) }?.lowercase()
        val rawPayload = queryMap["payload"] ?: queryMap["batch"] ?: queryMap["data"]
        UriComponents(token, agent, encoding, rawPayload)
    }

    private fun parseRawQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val eqIdx = pair.indexOf('=')
            val rawKey = if (eqIdx >= 0) pair.substring(0, eqIdx) else pair
            val rawVal = if (eqIdx >= 0) pair.substring(eqIdx + 1) else ""
            val key = percentDecodeUtf8(rawKey, plusAsSpace = true).lowercase()
            if (key.isNotEmpty()) map[key] = rawVal
        }
        return map
    }

    private fun decodePayload(rawParam: String?, encodingHint: String?): Result<Pair<String, PayloadEncoding>> =
        runCatching {
            val param = rawParam?.takeIf { it.isNotBlank() } ?: error("Deep Link 缺少 payload 或 batch 参数")
            require(param.length <= MAX_ENCODED_CHARS) { "Deep Link 载荷超出最大字符限制" }

            return@runCatching when (encodingHint) {
                "raw", "json" -> decodeRawJson(param) to PayloadEncoding.RAW_JSON
                "base64url" -> decodeBase64Json(param, urlSafe = true) to PayloadEncoding.BASE64_URL
                "base64" -> decodeBase64Json(param, urlSafe = false) to PayloadEncoding.BASE64_STANDARD
                null, "" -> {
                    val asText = runCatching { percentDecodeUtf8(param, plusAsSpace = true) }.getOrNull()
                    val textTrim = asText?.trim()
                    if (textTrim != null && (textTrim.startsWith("{") || textTrim.startsWith("```"))) {
                        require(asText.encodeToByteArray().size <= MAX_PAYLOAD_BYTES) { "导入 JSON 体积超出限制" }
                        asText to PayloadEncoding.RAW_JSON
                    } else {
                        val cleaned = percentDecodeUtf8(param, plusAsSpace = false).filterNot { it.isWhitespace() }
                        val hasStdChars = cleaned.contains('+') || cleaned.contains('/') || cleaned.contains('=')
                        val urlSafe = !hasStdChars
                        val decoded = decodeBase64Json(param, urlSafe = urlSafe)
                        decoded to if (urlSafe) PayloadEncoding.BASE64_URL else PayloadEncoding.BASE64_STANDARD
                    }
                }
                else -> error("不支持的 encoding 参数：$encodingHint")
            }
        }

    private fun decodeRawJson(param: String): String {
        val text = percentDecodeUtf8(param, plusAsSpace = true)
        require(text.encodeToByteArray().size <= MAX_PAYLOAD_BYTES) { "导入 JSON 体积超出限制" }
        val trimmed = text.trim()
        require(trimmed.startsWith("{") || trimmed.startsWith("```")) { "原始载荷不是合法 JSON 对象" }
        return text
    }

    private fun decodeBase64Json(param: String, urlSafe: Boolean): String {
        val cleaned = percentDecodeUtf8(param, plusAsSpace = false).filterNot { it.isWhitespace() }
        require(cleaned.isNotEmpty()) { "Base64 载荷为空" }
        val codec = if (urlSafe) Base64.UrlSafe else Base64.Default
        val bytes = codec.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL).decode(cleaned)
        require(bytes.size <= MAX_PAYLOAD_BYTES) { "解码后载荷超出 1MB 限制" }
        val text = bytes.decodeToString(throwOnInvalidSequence = true)
        require(text.trim().startsWith("{")) { "Base64 解码内容不是合法 JSON 对象" }
        return text
    }

    private fun percentDecodeUtf8(input: String, plusAsSpace: Boolean): String {
        val out = ByteArray(input.length * 3 + 4)
        var outLen = 0
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            when {
                ch == '%' -> {
                    require(i + 2 < input.length) { "URL 转义序列不完整" }
                    val hi = hexDigit(input[i + 1])
                    val lo = hexDigit(input[i + 2])
                    require(hi >= 0 && lo >= 0) { "非法 URL 转义序列" }
                    out[outLen++] = ((hi shl 4) or lo).toByte()
                    i += 3
                }
                ch == '+' && plusAsSpace -> {
                    out[outLen++] = ' '.code.toByte()
                    i++
                }
                ch.code < 0x80 -> {
                    out[outLen++] = ch.code.toByte()
                    i++
                }
                else -> {
                    val end = if (ch.isHighSurrogate() && i + 1 < input.length && input[i + 1].isLowSurrogate()) i + 2 else i + 1
                    val utf8 = input.substring(i, end).encodeToByteArray()
                    utf8.copyInto(out, outLen)
                    outLen += utf8.size
                    i = end
                }
            }
        }
        return out.decodeToString(0, outLen, throwOnInvalidSequence = true)
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    private fun percentEncodeUtf8(input: String): String {
        val hex = "0123456789ABCDEF"
        val sb = StringBuilder(input.length * 2)
        for (b in input.encodeToByteArray()) {
            val v = b.toInt() and 0xFF
            val isUnreserved = v in 'A'.code..'Z'.code || v in 'a'.code..'z'.code ||
                v in '0'.code..'9'.code || v == '-'.code || v == '_'.code || v == '.'.code || v == '~'.code
            if (isUnreserved) sb.append(v.toChar())
            else sb.append('%').append(hex[v ushr 4]).append(hex[v and 0x0F])
        }
        return sb.toString()
    }
}
