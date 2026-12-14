package com.localledger.platform

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * In-memory shared screenshot bytes; never written to disk and released on consumption.
 */
data class IncomingImagePayload(
    val displayName: String,
    val mimeType: String,
    val bytes: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is IncomingImagePayload) return false
        return displayName == other.displayName && mimeType == other.mimeType && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = displayName.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + bytes.contentHashCode()
        return result
    }

    override fun toString(): String =
        "IncomingImagePayload(displayName='$displayName', mimeType='$mimeType', bytes=${bytes.size})"
}

sealed interface IncomingImportPayload {
    val eventId: Long
    val receivedAtEpochMs: Long

    data class DeepLink(
        override val eventId: Long,
        val uri: String,
        override val receivedAtEpochMs: Long
    ) : IncomingImportPayload

    data class SharedText(
        override val eventId: Long,
        val text: String,
        val mimeType: String,
        val displayName: String? = null,
        override val receivedAtEpochMs: Long
    ) : IncomingImportPayload

    data class SharedImages(
        override val eventId: Long,
        val images: List<IncomingImagePayload>,
        override val receivedAtEpochMs: Long
    ) : IncomingImportPayload

    data class RejectedShare(
        override val eventId: Long,
        val reason: String,
        override val receivedAtEpochMs: Long
    ) : IncomingImportPayload
}

/**
 * Thin cross-platform bridge for native voice ASR, SAF file I/O, biometric lock,
 * preferences, clipboard, and incoming Share Sheet / Deep Link payloads.
 */
interface PlatformBridge {
    val supportsVoiceInput: Boolean
    val supportsBiometric: Boolean
    val incomingImport: StateFlow<IncomingImportPayload?>

    fun startVoiceRecognition(
        onPartialResult: (String) -> Unit,
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit
    )

    fun stopVoiceRecognition()

    fun exportFile(
        suggestedFileName: String,
        mimeType: String,
        content: String,
        onResult: (Result<String>) -> Unit
    )

    fun importFile(
        mimeTypes: List<String>,
        onResult: (Result<Pair<String, String>>) -> Unit
    )

    fun isAppLockEnabled(): Boolean
    fun setAppLockEnabled(enabled: Boolean)

    fun authenticateBiometric(
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    )

    fun isAmountHiddenDefault(): Boolean
    fun setAmountHiddenDefault(hidden: Boolean)

    fun isSilentVoiceSaveEnabled(): Boolean
    fun setSilentVoiceSaveEnabled(enabled: Boolean)

    fun copyToClipboard(label: String, text: String)
    fun readClipboardText(): String?
    fun consumeIncomingImport()
}

object NoOpPlatformBridge : PlatformBridge {
    override val supportsVoiceInput: Boolean = false
    override val supportsBiometric: Boolean = false
    override val incomingImport: StateFlow<IncomingImportPayload?> = MutableStateFlow(null)

    override fun startVoiceRecognition(
        onPartialResult: (String) -> Unit,
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        onError("当前平台暂不支持系统语音听写，请直接输入文本")
    }

    override fun stopVoiceRecognition() = Unit

    override fun exportFile(
        suggestedFileName: String,
        mimeType: String,
        content: String,
        onResult: (Result<String>) -> Unit
    ) {
        onResult(Result.failure(UnsupportedOperationException("File export unavailable")))
    }

    override fun importFile(
        mimeTypes: List<String>,
        onResult: (Result<Pair<String, String>>) -> Unit
    ) {
        onResult(Result.failure(UnsupportedOperationException("File import unavailable")))
    }

    override fun isAppLockEnabled(): Boolean = false
    override fun setAppLockEnabled(enabled: Boolean) = Unit

    override fun authenticateBiometric(
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        onSuccess()
    }

    override fun isAmountHiddenDefault(): Boolean = false
    override fun setAmountHiddenDefault(hidden: Boolean) = Unit

    override fun isSilentVoiceSaveEnabled(): Boolean = false
    override fun setSilentVoiceSaveEnabled(enabled: Boolean) = Unit

    override fun copyToClipboard(label: String, text: String) = Unit
    override fun readClipboardText(): String? = null
    override fun consumeIncomingImport() = Unit
}
