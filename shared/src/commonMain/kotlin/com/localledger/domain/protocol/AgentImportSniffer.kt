package com.localledger.domain.protocol

import com.localledger.platform.PlatformBridge
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

sealed interface ClipboardSniffResult {
    data object Empty : ClipboardSniffResult
    data object NotAgentPayload : ClipboardSniffResult
    data class Detected(
        val extractedJson: String,
        val schemaVersion: String,
        val agentName: String,
        val itemCount: Int,
        val isSupportedVersion: Boolean
    ) : ClipboardSniffResult
}

/**
 * Explicit on-demand sniffer for Agent JSON v1 envelopes in clipboard or shared text.
 * Never runs background polling.
 */
object AgentImportSniffer {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val markdownFenceRegex = Regex("""```(?:json)?\s*\r?\n([\s\S]*?)```""", RegexOption.IGNORE_CASE)

    fun sniff(rawText: String?): ClipboardSniffResult {
        if (rawText == null || rawText.isBlank()) return ClipboardSniffResult.Empty
        if (!rawText.contains("\"schema_version\"") || !rawText.contains("\"items\"")) {
            return ClipboardSniffResult.NotAgentPayload
        }

        // 1. Prefer fenced Markdown blocks returned by assistant chats.
        for (match in markdownFenceRegex.findAll(rawText)) {
            val candidate = match.groupValues[1].trim()
            if (candidate.contains("\"schema_version\"")) {
                tryParseCandidate(candidate)?.let { return it }
            }
        }

        // 2. Fall back to balanced JSON object slices embedded in surrounding prose.
        for (candidate in extractBalancedJsonObjects(rawText)) {
            if (candidate.contains("\"schema_version\"") && candidate.contains("\"items\"")) {
                tryParseCandidate(candidate)?.let { return it }
            }
        }

        return ClipboardSniffResult.NotAgentPayload
    }

    fun sniffClipboard(bridge: PlatformBridge): ClipboardSniffResult = sniff(bridge.readClipboardText())

    fun looksLikeAgentJson(rawText: String?): Boolean =
        (sniff(rawText) as? ClipboardSniffResult.Detected)?.isSupportedVersion == true

    private fun tryParseCandidate(candidate: String): ClipboardSniffResult.Detected? {
        val trimmed = candidate.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return null
        val obj = runCatching { json.parseToJsonElement(trimmed) as? JsonObject }.getOrNull() ?: return null

        val versionPrim = obj["schema_version"] as? JsonPrimitive ?: return null
        if (!versionPrim.isString || versionPrim.content.isBlank()) return null

        val itemsArray = obj["items"] as? JsonArray ?: return null
        val agentName = (obj["agent_name"] as? JsonPrimitive)
            ?.takeIf { it.isString && it.content.isNotBlank() }
            ?.content
            ?: "ExternalAgent"
        val version = versionPrim.jsonPrimitive.content.trim()

        return ClipboardSniffResult.Detected(
            extractedJson = trimmed,
            schemaVersion = version,
            agentName = agentName,
            itemCount = itemsArray.size,
            isSupportedVersion = version == AgentImportSchema.SUPPORTED_VERSION
        )
    }

    private fun extractBalancedJsonObjects(text: String): List<String> {
        val results = mutableListOf<String>()
        var depth = 0
        var startIdx = -1
        var inString = false
        var escaped = false

        for (i in text.indices) {
            val ch = text[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && inString) {
                escaped = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                continue
            }
            if (inString) continue

            if (ch == '{') {
                if (depth == 0) startIdx = i
                depth++
            } else if (ch == '}' && depth > 0) {
                depth--
                if (depth == 0 && startIdx >= 0) {
                    results += text.substring(startIdx, i + 1)
                    startIdx = -1
                }
            }
        }
        return results
    }
}
