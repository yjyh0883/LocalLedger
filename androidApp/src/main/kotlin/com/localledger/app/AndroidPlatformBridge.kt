package com.localledger.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.localledger.platform.PlatformBridge
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

class AndroidPlatformBridge(
    private val activity: FragmentActivity
) : PlatformBridge {
    private val prefs = activity.applicationContext.getSharedPreferences("localledger_prefs", Context.MODE_PRIVATE)
    private var speechRecognizer: SpeechRecognizer? = null

    private var pendingVoiceCallbacks: Triple<(String) -> Unit, (String) -> Unit, (String) -> Unit>? = null
    private var pendingExportContent: String? = null
    private var pendingExportCallback: ((Result<String>) -> Unit)? = null
    private var pendingImportCallback: ((Result<Pair<String, String>>) -> Unit)? = null

    private val audioPermissionLauncher = activity.registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val cbs = pendingVoiceCallbacks
        pendingVoiceCallbacks = null
        if (granted && cbs != null) {
            beginSpeechRecognition(cbs.first, cbs.second, cbs.third)
        } else {
            cbs?.third?.invoke("未授予麦克风权限，请直接在下方输入口语文本")
        }
    }

    private val createDocLauncher = activity.registerForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val content = pendingExportContent
        val callback = pendingExportCallback
        pendingExportContent = null
        pendingExportCallback = null
        if (uri == null || content == null) {
            callback?.invoke(Result.failure(IllegalStateException("已取消保存")))
            return@registerForActivityResult
        }
        val res = runCatching {
            activity.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("无法打开输出流")
            queryDisplayName(uri) ?: "已导出文件"
        }
        callback?.invoke(res)
    }

    private val openDocLauncher = activity.registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val callback = pendingImportCallback
        pendingImportCallback = null
        if (uri == null) {
            callback?.invoke(Result.failure(IllegalStateException("已取消选择文件")))
            return@registerForActivityResult
        }
        val res = runCatching {
            val bytes = activity.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("无法读取文件内容")
            val text = decodeTextSmart(bytes)
            val name = queryDisplayName(uri) ?: "imported_file"
            name to text
        }
        callback?.invoke(res)
    }

    override val supportsVoiceInput: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(activity)

    override val supportsBiometric: Boolean
        get() {
            val status = BiometricManager.from(activity).canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            return status == BiometricManager.BIOMETRIC_SUCCESS
        }

    override fun startVoiceRecognition(
        onPartialResult: (String) -> Unit,
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!SpeechRecognizer.isRecognitionAvailable(activity)) {
            onError("系统未提供语音识别服务，请直接输入文本")
            return
        }
        val granted = ContextCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            pendingVoiceCallbacks = Triple(onPartialResult, onFinalResult, onError)
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        beginSpeechRecognition(onPartialResult, onFinalResult, onError)
    }

    private fun beginSpeechRecognition(
        onPartialResult: (String) -> Unit,
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        stopVoiceRecognition()
        val recognizer = SpeechRecognizer.createSpeechRecognizer(activity)
        speechRecognizer = recognizer
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                if (!text.isNullOrEmpty()) onPartialResult(text)
            }

            override fun onResults(results: Bundle?) {
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                if (!text.isNullOrEmpty()) {
                    onFinalResult(text)
                } else {
                    onError("未识别到有效语音，请重试或直接输入文本")
                }
            }

            override fun onError(error: Int) {
                val msg = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH -> "未匹配到语音内容，请再说一遍"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "未检测到说话，请再试一次"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "缺少麦克风权限"
                    else -> "语音识别中断（错误码 $error），可直接输入文本"
                }
                onError(msg)
            }
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        recognizer.startListening(intent)
    }

    override fun stopVoiceRecognition() {
        runCatching {
            speechRecognizer?.stopListening()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    override fun exportFile(
        suggestedFileName: String,
        mimeType: String,
        content: String,
        onResult: (Result<String>) -> Unit
    ) {
        pendingExportContent = content
        pendingExportCallback = onResult
        createDocLauncher.launch(suggestedFileName)
    }

    override fun importFile(
        mimeTypes: List<String>,
        onResult: (Result<Pair<String, String>>) -> Unit
    ) {
        pendingImportCallback = onResult
        openDocLauncher.launch(mimeTypes.toTypedArray())
    }

    override fun isAppLockEnabled(): Boolean = prefs.getBoolean("app_lock_enabled", false)
    override fun setAppLockEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("app_lock_enabled", enabled).apply()
    }

    override fun authenticateBiometric(
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (!supportsBiometric) {
            onSuccess()
            return
        }
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onError(errString.toString())
                }
            }
        )
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()
        prompt.authenticate(promptInfo)
    }

    override fun isAmountHiddenDefault(): Boolean = prefs.getBoolean("hide_amounts_default", false)
    override fun setAmountHiddenDefault(hidden: Boolean) {
        prefs.edit().putBoolean("hide_amounts_default", hidden).apply()
    }

    override fun isSilentVoiceSaveEnabled(): Boolean = prefs.getBoolean("silent_voice_save", false)
    override fun setSilentVoiceSaveEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("silent_voice_save", enabled).apply()
    }

    override fun copyToClipboard(label: String, text: String) {
        val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    override fun readClipboardText(): String? {
        val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
        val clip = cm.primaryClip ?: return null
        if (clip.itemCount == 0) return null
        return clip.getItemAt(0).coerceToText(activity)?.toString()
    }

    fun release() {
        stopVoiceRecognition()
    }

    private fun queryDisplayName(uri: Uri): String? {
        return activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }

    private fun decodeTextSmart(bytes: ByteArray): String {
        val utf8Decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return runCatching {
            utf8Decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        }.getOrElse {
            // Fall back to GB18030 for legacy Alipay/WeChat Windows CSV exports.
            String(bytes, Charset.forName("GB18030"))
        }
    }
}
