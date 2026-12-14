package com.localledger.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.IntentCompat
import com.localledger.domain.protocol.AgentDeepLinkParser
import com.localledger.platform.IncomingImagePayload
import com.localledger.platform.IncomingImportPayload
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

internal fun queryDisplayName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull()
}

internal fun decodeTextSmart(bytes: ByteArray): String {
    val utf8Decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
    return runCatching {
        utf8Decoder.decode(ByteBuffer.wrap(bytes)).toString()
    }.getOrElse {
        // Fall back to GB18030 for legacy Alipay/WeChat Windows CSV exports.
        String(bytes, Charset.forName("GB18030"))
    }
}

/**
 * Parses Android Share Sheet (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`) and Deep Link
 * (`ACTION_VIEW`) intents into bounded, in-memory `IncomingImportPayload` items.
 */
internal object IncomingIntentParser {
    const val MAX_SHARED_IMAGES = 20
    const val MAX_SINGLE_IMAGE_BYTES = 15 * 1024 * 1024
    const val MAX_TOTAL_IMAGES_BYTES = 60 * 1024 * 1024
    const val MAX_SHARED_TEXT_BYTES = 2 * 1024 * 1024

    fun isSupportedImportIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return false
        return when (intent.action) {
            Intent.ACTION_VIEW -> {
                val uri = intent.data ?: return false
                uri.scheme.equals(AgentDeepLinkParser.SCHEME, ignoreCase = true) &&
                    uri.host.equals(AgentDeepLinkParser.HOST, ignoreCase = true)
            }
            Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> true
            else -> false
        }
    }

    fun parse(
        context: Context,
        intent: Intent,
        eventId: Long,
        nowEpochMs: Long
    ): IncomingImportPayload? {
        if (!isSupportedImportIntent(intent)) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> {
                val uriString = intent.dataString ?: intent.data?.toString() ?: return null
                IncomingImportPayload.DeepLink(eventId, uriString, nowEpochMs)
            }
            Intent.ACTION_SEND -> parseSingleSend(context, intent, eventId, nowEpochMs)
            Intent.ACTION_SEND_MULTIPLE -> parseMultipleSend(context, intent, eventId, nowEpochMs)
            else -> null
        }
    }

    private fun parseSingleSend(
        context: Context,
        intent: Intent,
        eventId: Long,
        nowEpochMs: Long
    ): IncomingImportPayload {
        val streamUri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            ?: firstClipUri(intent)
        val mimeHint = intent.type?.lowercase().orEmpty()
        val resolvedMime = streamUri?.let { context.contentResolver.getType(it)?.lowercase() }
            ?: mimeHint

        if (streamUri != null && resolvedMime.startsWith("image/")) {
            val image = readImageUri(context, streamUri, resolvedMime, MAX_SINGLE_IMAGE_BYTES)
                .getOrElse { return IncomingImportPayload.RejectedShare(eventId, it.message ?: "无法读取分享图片", nowEpochMs) }
            return IncomingImportPayload.SharedImages(eventId, listOf(image), nowEpochMs)
        }

        val extraText = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        if (!extraText.isNullOrBlank()) {
            if (extraText.encodeToByteArray().size > MAX_SHARED_TEXT_BYTES) {
                return IncomingImportPayload.RejectedShare(eventId, "分享文本超出 2MB 上限", nowEpochMs)
            }
            return IncomingImportPayload.SharedText(
                eventId = eventId,
                text = extraText,
                mimeType = resolvedMime.ifBlank { "text/plain" },
                displayName = null,
                receivedAtEpochMs = nowEpochMs
            )
        }

        if (streamUri != null) {
            val bytes = readUriBytes(context, streamUri, MAX_SHARED_TEXT_BYTES)
                .getOrElse { return IncomingImportPayload.RejectedShare(eventId, it.message ?: "无法读取分享文件", nowEpochMs) }
            val name = queryDisplayName(context, streamUri)
            return IncomingImportPayload.SharedText(
                eventId = eventId,
                text = decodeTextSmart(bytes),
                mimeType = resolvedMime.ifBlank { "text/plain" },
                displayName = name,
                receivedAtEpochMs = nowEpochMs
            )
        }

        val clipText = firstClipText(intent)
        if (!clipText.isNullOrBlank()) {
            if (clipText.encodeToByteArray().size > MAX_SHARED_TEXT_BYTES) {
                return IncomingImportPayload.RejectedShare(eventId, "分享文本超出 2MB 上限", nowEpochMs)
            }
            return IncomingImportPayload.SharedText(eventId, clipText, "text/plain", null, nowEpochMs)
        }

        return IncomingImportPayload.RejectedShare(eventId, "未在分享内容中检测到支持的 JSON 或图片", nowEpochMs)
    }

    private fun parseMultipleSend(
        context: Context,
        intent: Intent,
        eventId: Long,
        nowEpochMs: Long
    ): IncomingImportPayload {
        val uris = collectMultipleUris(intent)
        if (uris.isEmpty()) {
            return IncomingImportPayload.RejectedShare(eventId, "未读取到分享的图片列表", nowEpochMs)
        }
        if (uris.size > MAX_SHARED_IMAGES) {
            return IncomingImportPayload.RejectedShare(eventId, "单次最多支持分享 $MAX_SHARED_IMAGES 张截图", nowEpochMs)
        }

        val images = ArrayList<IncomingImagePayload>(uris.size)
        var totalBytes = 0L
        for (uri in uris) {
            val remaining = (MAX_TOTAL_IMAGES_BYTES - totalBytes).coerceAtLeast(0L)
            val cap = minOf(MAX_SINGLE_IMAGE_BYTES.toLong(), remaining).toInt()
            if (cap <= 0) {
                return IncomingImportPayload.RejectedShare(eventId, "多图总大小超出 60MB 上限", nowEpochMs)
            }
            val mime = context.contentResolver.getType(uri)?.lowercase() ?: "image/*"
            if (!mime.startsWith("image/")) {
                return IncomingImportPayload.RejectedShare(eventId, "多文件分享仅支持图片类型", nowEpochMs)
            }
            val img = readImageUri(context, uri, mime, cap)
                .getOrElse { return IncomingImportPayload.RejectedShare(eventId, it.message ?: "读取图片失败", nowEpochMs) }
            totalBytes += img.bytes.size
            images += img
        }
        return IncomingImportPayload.SharedImages(eventId, images, nowEpochMs)
    }

    private fun readImageUri(
        context: Context,
        uri: Uri,
        mimeType: String,
        maxBytes: Int
    ): Result<IncomingImagePayload> = runCatching {
        val bytes = readUriBytes(context, uri, maxBytes).getOrThrow()
        val name = queryDisplayName(context, uri) ?: uri.lastPathSegment ?: "shared_image"
        IncomingImagePayload(displayName = name, mimeType = mimeType, bytes = bytes)
    }

    private fun readUriBytes(context: Context, uri: Uri, maxBytes: Int): Result<ByteArray> = runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            readBytesBounded(stream, maxBytes)
        } ?: error("无法打开分享内容读取流")
    }

    private fun readBytesBounded(input: InputStream, maxBytes: Int): ByteArray {
        val buffer = ByteArray(16 * 1024)
        val out = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) {
                error("分享内容超出大小限制（上限 ${maxBytes / (1024 * 1024)}MB）")
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun collectMultipleUris(intent: Intent): List<Uri> {
        val unique = LinkedHashSet<Uri>()
        IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            ?.let { unique.addAll(it) }
        val clip = intent.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i).uri?.let { unique.add(it) }
            }
        }
        return unique.toList()
    }

    private fun firstClipUri(intent: Intent): Uri? {
        val clip = intent.clipData ?: return null
        for (i in 0 until clip.itemCount) {
            clip.getItemAt(i).uri?.let { return it }
        }
        return null
    }

    private fun firstClipText(intent: Intent): String? {
        val clip = intent.clipData ?: return null
        for (i in 0 until clip.itemCount) {
            val txt = clip.getItemAt(i).text?.toString()
            if (!txt.isNullOrBlank()) return txt
        }
        return null
    }
}
