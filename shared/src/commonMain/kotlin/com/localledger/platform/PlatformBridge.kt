package com.localledger.platform

/**
 * Thin cross-platform bridge for native voice ASR, SAF file I/O, biometric lock,
 * preferences, and clipboard integration.
 */
interface PlatformBridge {
    val supportsVoiceInput: Boolean
    val supportsBiometric: Boolean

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
}

object NoOpPlatformBridge : PlatformBridge {
    override val supportsVoiceInput: Boolean = false
    override val supportsBiometric: Boolean = false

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
}
