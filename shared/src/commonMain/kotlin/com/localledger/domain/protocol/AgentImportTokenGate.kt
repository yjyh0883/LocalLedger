package com.localledger.domain.protocol

import com.localledger.domain.util.Sha256
import com.localledger.platform.PlatformCrypto
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

data class IssuedAgentToken(
    val token: String,
    val issuedAtEpochMs: Long,
    val expiresAtEpochMs: Long
)

sealed interface TokenVerifyResult {
    data class Accepted(val issuedToken: IssuedAgentToken) : TokenVerifyResult
    data object Missing : TokenVerifyResult
    data object Invalid : TokenVerifyResult
    data object Expired : TokenVerifyResult
    data object Replayed : TokenVerifyResult
}

/**
 * Single-use short-lived token gate preventing forged external Deep Link or bridge imports.
 */
@OptIn(ExperimentalEncodingApi::class)
class AgentImportTokenGate(
    private val randomBytesProvider: (Int) -> ByteArray = PlatformCrypto::secureRandomBytes
) {
    private val activeTokens = mutableListOf<IssuedAgentToken>()
    private val consumedTokenHashes = ArrayDeque<String>()

    fun issueToken(
        nowEpochMs: Long,
        ttlMs: Long = DEFAULT_TTL_MS
    ): IssuedAgentToken {
        require(ttlMs > 0L) { "Token TTL must be positive" }
        pruneExpired(nowEpochMs)

        val rawBytes = randomBytesProvider(TOKEN_RANDOM_BYTES)
        require(rawBytes.isNotEmpty()) { "Random byte provider must return non-empty bytes" }
        val encoded = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(rawBytes)
        val issued = IssuedAgentToken(
            token = TOKEN_PREFIX + encoded,
            issuedAtEpochMs = nowEpochMs,
            expiresAtEpochMs = nowEpochMs + ttlMs
        )
        while (activeTokens.size >= MAX_ACTIVE_TOKENS) {
            activeTokens.removeAt(0)
        }
        activeTokens += issued
        return issued
    }

    fun verifyAndConsume(
        candidateToken: String?,
        nowEpochMs: Long
    ): TokenVerifyResult {
        val candidate = candidateToken?.trim()
        if (candidate.isNullOrEmpty()) {
            return TokenVerifyResult.Missing
        }

        val candidateHash = Sha256.sha256Hex(candidate)
        if (consumedTokenHashes.contains(candidateHash)) {
            pruneExpired(nowEpochMs)
            return TokenVerifyResult.Replayed
        }

        var matchedIdx = -1
        for (i in activeTokens.indices) {
            if (constantTimeEquals(activeTokens[i].token, candidate)) {
                matchedIdx = i
            }
        }
        if (matchedIdx < 0) {
            pruneExpired(nowEpochMs)
            return TokenVerifyResult.Invalid
        }

        val matched = activeTokens.removeAt(matchedIdx)
        pruneExpired(nowEpochMs)
        if (nowEpochMs > matched.expiresAtEpochMs) {
            return TokenVerifyResult.Expired
        }

        recordConsumedHash(candidateHash)
        return TokenVerifyResult.Accepted(matched)
    }

    fun activeTokens(nowEpochMs: Long): List<IssuedAgentToken> {
        pruneExpired(nowEpochMs)
        return activeTokens.toList()
    }

    fun revokeAll() {
        activeTokens.clear()
    }

    private fun pruneExpired(nowEpochMs: Long) {
        activeTokens.removeAll { nowEpochMs > it.expiresAtEpochMs }
    }

    private fun recordConsumedHash(hash: String) {
        while (consumedTokenHashes.size >= MAX_CONSUMED_HISTORY) {
            consumedTokenHashes.removeFirst()
        }
        consumedTokenHashes.addLast(hash)
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        val aBytes = a.encodeToByteArray()
        val bBytes = b.encodeToByteArray()
        var diff = aBytes.size xor bBytes.size
        val maxLen = maxOf(aBytes.size, bBytes.size)
        for (i in 0 until maxLen) {
            val ab = if (i < aBytes.size) aBytes[i].toInt() else 0
            val bb = if (i < bBytes.size) bBytes[i].toInt() else 0
            diff = diff or (ab xor bb)
        }
        return diff == 0
    }

    companion object {
        const val DEFAULT_TTL_MS: Long = 10 * 60_000L
        const val TOKEN_PREFIX: String = "ll_"
        const val TOKEN_RANDOM_BYTES: Int = 16
        const val MAX_ACTIVE_TOKENS: Int = 8
        const val MAX_CONSUMED_HISTORY: Int = 32
    }
}
