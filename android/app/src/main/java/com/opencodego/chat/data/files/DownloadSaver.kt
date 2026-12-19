package com.opencodego.chat.data.files

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import java.util.Locale

sealed interface DownloadResult {
    data class Saved(val location: String) : DownloadResult
    /** The device needs the Storage Access Framework picker (Android 9 / API 28). */
    data object NeedsDestination : DownloadResult
    data class Failed(val message: String) : DownloadResult
}

interface DownloadSaver {
    fun save(fileName: String, mimeType: String, bytes: ByteArray): DownloadResult
    fun saveToUri(uri: Uri, bytes: ByteArray): Boolean
}

/** Saves files into the public Downloads collection on Android 10+ or via a SAF URI on Android 9. */
class AndroidDownloadSaver(
    context: Context,
    private val sdkInt: Int = Build.VERSION.SDK_INT
) : DownloadSaver {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver

    override fun save(fileName: String, mimeType: String, bytes: ByteArray): DownloadResult {
        if (sdkInt < Build.VERSION_CODES.Q || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return DownloadResult.NeedsDestination
        }
        return saveToDownloads(fileName, mimeType, bytes)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveToDownloads(fileName: String, mimeType: String, bytes: ByteArray): DownloadResult {
        val safeName = sanitizeDownloadFileName(fileName)
        val mime = mimeType.takeIf { it.isNotBlank() } ?: mimeTypeForFileName(safeName)
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/$DOWNLOAD_FOLDER"
        var uri: Uri? = null
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return DownloadResult.Failed("Couldn't create a file in Downloads.")
            resolver.openOutputStream(uri)?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: throw IllegalStateException("Couldn't open the download destination.")
            val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            DownloadResult.Saved("Downloads/$DOWNLOAD_FOLDER")
        } catch (e: Exception) {
            if (uri != null) runCatching { resolver.delete(uri, null, null) }
            DownloadResult.Failed("Couldn't save \"$safeName\". ${e.message.orEmpty().take(120)}".trim())
        }
    }

    override fun saveToUri(uri: Uri, bytes: ByteArray): Boolean = try {
        val out = resolver.openOutputStream(uri) ?: return false
        out.use { stream ->
            stream.write(bytes)
            stream.flush()
        }
        true
    } catch (e: Exception) {
        false
    }

    companion object {
        const val DOWNLOAD_FOLDER = "Opencode Chat"
    }
}

/** Strips path separators and control characters and keeps the extension intact. */
fun sanitizeDownloadFileName(raw: String, fallback: String = "download"): String {
    val base = raw.substringAfterLast('/').substringAfterLast('\\')
    val cleaned = base
        .filterNot { it.isISOControl() || it in "<>:\"|?*" }
        .replace(Regex("\\s+"), " ")
        .trim()
        .trimEnd('.')
    if (cleaned.isEmpty()) return fallback
    if (cleaned.length <= 120) return cleaned
    val dot = cleaned.lastIndexOf('.')
    val ext = if (dot > 0 && cleaned.length - dot <= 12) cleaned.substring(dot) else ""
    val stemLength = (120 - ext.length).coerceAtLeast(1)
    return cleaned.take(stemLength).trimEnd('.', ' ') + ext
}

fun mimeTypeForFileName(fileName: String): String {
    val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
    return when (ext) {
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "svg" -> "image/svg+xml"
        "pdf" -> "application/pdf"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "ogg", "opus" -> "audio/ogg"
        "flac" -> "audio/flac"
        "m4a" -> "audio/mp4"
        "json" -> "application/json"
        "html", "htm" -> "text/html"
        "css" -> "text/css"
        "js", "mjs" -> "text/javascript"
        "xml" -> "application/xml"
        "csv" -> "text/csv"
        "md", "markdown" -> "text/markdown"
        "txt", "log" -> "text/plain"
        "kt", "kts", "java", "py", "ts", "tsx", "jsx", "c", "h", "cpp", "cs", "go", "rs", "rb",
        "php", "swift", "sh", "bash", "sql", "yaml", "yml", "toml", "ini", "gradle" -> "text/plain"
        else -> "application/octet-stream"
    }
}
