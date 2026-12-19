package com.opencodego.chat.data.files

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.OpenableColumns
import com.opencodego.chat.data.model.Attachment
import com.opencodego.chat.data.model.AttachmentKind
import com.opencodego.chat.data.model.GeneratedImage
import com.opencodego.chat.data.model.UserFacingException
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.math.roundToInt

/**
 * Stores attachments in app-private internal storage and extracts text from PDFs, DOCX and
 * plain-text/code files.
 */
class AttachmentStore(context: Context) {
    private val appContext = context.applicationContext
    private val resolver: ContentResolver = appContext.contentResolver
    private val attachmentsDir: File = File(appContext.filesDir, "attachments").apply { mkdirs() }

    fun resolve(attachment: Attachment): File {
        val file = File(appContext.filesDir, attachment.localPath)
        val canonicalRoot = attachmentsDir.canonicalPath + File.separator
        if (!file.canonicalPath.startsWith(canonicalRoot)) {
            return File(attachmentsDir, File(attachment.localPath).name)
        }
        return file
    }

    // --------------------------------------------------------------- Importing

    suspend fun importFromUri(uri: Uri): Attachment = withContext(Dispatchers.IO) {
        val name = sanitizeDisplayName(queryDisplayName(uri))
        val mime = resolver.getType(uri)?.lowercase(Locale.US)
        when (classify(name, mime)) {
            AttachmentKind.IMAGE -> importImageFromSource(
                source = ImageDecoder.createSource(resolver, uri),
                displayName = name,
                knownSize = querySize(uri),
                maxBytes = MAX_IMAGE_BYTES
            )

            AttachmentKind.PDF -> copyFromUri(uri, name, mime ?: "application/pdf", AttachmentKind.PDF, MAX_PDF_BYTES, "pdf")
            AttachmentKind.DOCX -> copyFromUri(uri, name, DOCX_MIME, AttachmentKind.DOCX, MAX_DOCX_BYTES, "docx")
            AttachmentKind.TEXT -> copyFromUri(uri, name, mime ?: "text/plain", AttachmentKind.TEXT, MAX_TEXT_BYTES, "txt")
            null -> throw UserFacingException(
                "\"$name\" isn't a supported file type. Attach photos, PDFs, Word documents, or text/code files."
            )
        }
    }

    suspend fun importCameraPhoto(tempFile: File): Attachment = withContext(Dispatchers.IO) {
        try {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            importImageFromSource(
                source = ImageDecoder.createSource(tempFile),
                displayName = "Photo_$stamp.jpg",
                knownSize = tempFile.length(),
                maxBytes = MAX_CAMERA_BYTES
            )
        } finally {
            tempFile.delete()
        }
    }

    private fun importImageFromSource(
        source: ImageDecoder.Source,
        displayName: String,
        knownSize: Long?,
        maxBytes: Long
    ): Attachment {
        if (knownSize != null && knownSize > maxBytes) {
            throw UserFacingException("\"$displayName\" is too large (${formatMb(knownSize)}). Maximum size is ${maxBytes / MB} MB.")
        }
        val bitmap = try {
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val width = info.size.width
                val height = info.size.height
                val longest = maxOf(width, height)
                if (longest > MAX_IMAGE_DIMENSION) {
                    val scale = MAX_IMAGE_DIMENSION.toFloat() / longest.toFloat()
                    decoder.setTargetSize(
                        maxOf(1, (width * scale).roundToInt()),
                        maxOf(1, (height * scale).roundToInt())
                    )
                }
            }
        } catch (e: Exception) {
            throw UserFacingException("Couldn't read \"$displayName\" as an image.", e)
        }

        val id = UUID.randomUUID().toString()
        val outFile = File(attachmentsDir, "$id.jpg")
        try {
            FileOutputStream(outFile).use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) {
                    throw UserFacingException("Couldn't prepare \"$displayName\".")
                }
            }
        } catch (e: UserFacingException) {
            outFile.delete()
            throw e
        } catch (e: Exception) {
            outFile.delete()
            throw UserFacingException("Couldn't prepare \"$displayName\".", e)
        } finally {
            bitmap.recycle()
        }
        val size = outFile.length()
        if (size <= 0L) {
            outFile.delete()
            throw UserFacingException("Couldn't prepare \"$displayName\".")
        }
        return Attachment(
            id = id,
            fileName = displayName,
            mimeType = "image/jpeg",
            localPath = "attachments/${outFile.name}",
            sizeBytes = size,
            kind = AttachmentKind.IMAGE
        )
    }

    private fun copyFromUri(
        uri: Uri,
        name: String,
        mime: String,
        kind: AttachmentKind,
        maxBytes: Long,
        fallbackExt: String
    ): Attachment {
        val knownSize = querySize(uri)
        if (knownSize != null && knownSize > maxBytes) {
            throw UserFacingException("\"$name\" is too large (${formatMb(knownSize)}). Maximum size is ${maxBytes / MB} MB.")
        }
        val input = try {
            resolver.openInputStream(uri)
        } catch (e: Exception) {
            null
        } ?: throw UserFacingException("Couldn't open \"$name\".")
        input.use { source ->
            return writeStreamToAttachment(source, name, mime, kind, maxBytes, fallbackExt)
        }
    }

    private fun writeStreamToAttachment(
        source: InputStream,
        name: String,
        mime: String,
        kind: AttachmentKind,
        maxBytes: Long,
        fallbackExt: String
    ): Attachment {
        val id = UUID.randomUUID().toString()
        val ext = safeExtension(name, fallbackExt)
        val outFile = File(attachmentsDir, "$id.$ext")
        var total = 0L
        try {
            FileOutputStream(outFile).use { out ->
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val read = source.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) {
                        throw UserFacingException("\"$name\" is too large. Maximum size is ${maxBytes / MB} MB.")
                    }
                    out.write(buffer, 0, read)
                }
            }
        } catch (e: UserFacingException) {
            outFile.delete()
            throw e
        } catch (e: Exception) {
            outFile.delete()
            throw UserFacingException("Couldn't attach \"$name\".", e)
        }
        return Attachment(
            id = id,
            fileName = name,
            mimeType = mime,
            localPath = "attachments/${outFile.name}",
            sizeBytes = total,
            kind = kind
        )
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    private fun querySize(uri: Uri): Long? {
        return runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
            }
        }.getOrNull()
    }

    private fun sanitizeDisplayName(raw: String?): String {
        val base = raw.orEmpty().substringAfterLast('/').substringAfterLast('\\').trim()
        return base.ifBlank { "file" }.take(180)
    }

    // ------------------------------------------------------- Generated images

    /**
     * Saves generated image bytes in original quality (no recompression) so they can be viewed,
     * sent to vision models, forked with the chat, and downloaded later.
     */
    suspend fun saveGeneratedImage(
        image: GeneratedImage,
        index: Int = 0,
        total: Int = 1
    ): Attachment = withContext(Dispatchers.IO) {
        val bytes = image.bytes
        if (bytes.isEmpty()) throw UserFacingException("The image model returned an empty image.")
        if (bytes.size > MAX_GENERATED_IMAGE_BYTES) {
            throw UserFacingException("The generated image is too large to store on this device.")
        }
        val (mime, ext) = detectImageFormat(bytes, image.mimeType)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val suffix = if (total > 1) "_${index + 1}" else ""
        val displayName = "image_${stamp}${suffix}.$ext"
        val id = UUID.randomUUID().toString()
        val outFile = File(attachmentsDir, "$id.$ext")
        try {
            outFile.writeBytes(bytes)
        } catch (e: Exception) {
            outFile.delete()
            throw UserFacingException("Couldn't store the generated image on this device.", e)
        }
        Attachment(
            id = id,
            fileName = displayName,
            mimeType = mime,
            localPath = "attachments/${outFile.name}",
            sizeBytes = bytes.size.toLong(),
            kind = AttachmentKind.IMAGE
        )
    }

    private fun detectImageFormat(bytes: ByteArray, declaredMime: String): Pair<String, String> {
        fun startsWith(vararg prefix: Int): Boolean {
            if (bytes.size < prefix.size) return false
            return prefix.indices.all { (bytes[it].toInt() and 0xFF) == prefix[it] }
        }
        return when {
            startsWith(0x89, 0x50, 0x4E, 0x47) -> "image/png" to "png"
            startsWith(0xFF, 0xD8, 0xFF) -> "image/jpeg" to "jpg"
            startsWith(0x47, 0x49, 0x46, 0x38) -> "image/gif" to "gif"
            bytes.size >= 12 &&
                String(bytes, 0, 4, Charsets.ISO_8859_1) == "RIFF" &&
                String(bytes, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "image/webp" to "webp"

            else -> {
                val head = runCatching { String(bytes, 0, minOf(bytes.size, 512), Charsets.UTF_8) }.getOrDefault("")
                if (declaredMime.equals("image/svg+xml", ignoreCase = true) || head.contains("<svg", ignoreCase = true)) {
                    "image/svg+xml" to "svg"
                } else {
                    when (declaredMime.lowercase(Locale.US)) {
                        "image/jpeg", "image/jpg" -> "image/jpeg" to "jpg"
                        "image/webp" -> "image/webp" to "webp"
                        "image/gif" -> "image/gif" to "gif"
                        else -> "image/png" to "png"
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------- Extraction

    suspend fun extractPdfText(attachment: Attachment): String = withContext(Dispatchers.IO) {
        val source = resolve(attachment)
        if (!source.exists()) {
            throw UserFacingException("The PDF \"${attachment.fileName}\" is no longer available on this device.")
        }
        val cacheFile = File(attachmentsDir, source.name + ".extracted.txt")
        if (cacheFile.exists()) {
            return@withContext cacheFile.readText(Charsets.UTF_8)
        }
        val extracted = try {
            PDDocument.load(source).use { document ->
                PDFTextStripper().getText(document)
            }
        } catch (e: Exception) {
            throw UserFacingException(
                "Couldn't read the PDF \"${attachment.fileName}\". It may be corrupted or password protected.",
                e
            )
        }
        val cleaned = extracted.replace("\u0000", "").replace("\r\n", "\n").trim()
        runCatching { cacheFile.writeText(cleaned, Charsets.UTF_8) }
        cleaned
    }

    suspend fun extractTextFile(attachment: Attachment): String = withContext(Dispatchers.IO) {
        val file = resolve(attachment)
        if (!file.exists()) {
            throw UserFacingException("The file \"${attachment.fileName}\" is no longer available on this device.")
        }
        decodeTextBytes(file.readBytes()).trim()
    }

    suspend fun extractDocxText(attachment: Attachment): String = withContext(Dispatchers.IO) {
        val file = resolve(attachment)
        if (!file.exists()) {
            throw UserFacingException("The document \"${attachment.fileName}\" is no longer available on this device.")
        }
        val xml = try {
            ZipInputStream(FileInputStream(file).buffered()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (entry.name == "word/document.xml") {
                        return@use readLimited(zip, MAX_DOCX_XML_BYTES).toString(Charsets.UTF_8)
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
                null
            }
        } catch (e: Exception) {
            throw UserFacingException("Couldn't read \"${attachment.fileName}\". It may be corrupted.", e)
        } ?: throw UserFacingException("\"${attachment.fileName}\" isn't a valid Word document.")
        docxXmlToText(xml)
    }

    private fun readLimited(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) throw UserFacingException("The document is too large to read.")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    // ----------------------------------------------------------------- Cleanup

    /** Deletes files for attachments that were never sent (e.g. removed from the composer). */
    fun deleteFiles(attachments: List<Attachment>) {
        for (attachment in attachments) {
            val file = resolve(attachment)
            runCatching { file.delete() }
            runCatching { File(attachmentsDir, file.name + ".extracted.txt").delete() }
        }
    }

    /**
     * Removes files not referenced by any stored message. PDF text caches are kept while their
     * source PDF is still referenced.
     */
    fun cleanupUnreferenced(referencedLocalPaths: Set<String>) {
        val files = attachmentsDir.listFiles() ?: return
        for (file in files) {
            if (!file.isFile) continue
            val localPath = "attachments/${file.name}"
            val keepDirect = localPath in referencedLocalPaths
            val keepAsCache = file.name.endsWith(".extracted.txt") &&
                ("attachments/" + file.name.removeSuffix(".extracted.txt")) in referencedLocalPaths
            if (!keepDirect && !keepAsCache) {
                runCatching { file.delete() }
            }
        }
    }

    fun deleteAll() {
        runCatching { attachmentsDir.deleteRecursively() }
        attachmentsDir.mkdirs()
    }

    // ------------------------------------------------------------ Classification

    private fun classify(name: String, mime: String?): AttachmentKind? {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        if (mime != null && mime.startsWith("image/") && mime != "image/svg+xml") return AttachmentKind.IMAGE
        if (ext in IMAGE_EXTENSIONS) return AttachmentKind.IMAGE
        if (mime == "application/pdf" || ext == "pdf") return AttachmentKind.PDF
        if (mime == DOCX_MIME || ext == "docx") return AttachmentKind.DOCX
        if (mime != null && (mime.startsWith("text/") || mime in TEXT_MIMES)) return AttachmentKind.TEXT
        if (ext in TEXT_EXTENSIONS) return AttachmentKind.TEXT
        return null
    }

    private fun safeExtension(name: String, fallback: String): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return if (ext.isNotEmpty() && ext.length <= 12 && ext.all { it.isLetterOrDigit() }) ext else fallback
    }

    private fun formatMb(bytes: Long): String = String.format(Locale.US, "%.1f MB", bytes.toDouble() / MB)

    companion object {
        private const val MB = 1024L * 1024L
        private const val MAX_IMAGE_DIMENSION = 2048
        private const val JPEG_QUALITY = 86
        private const val MAX_IMAGE_BYTES = 45L * MB
        private const val MAX_CAMERA_BYTES = 60L * MB
        private const val MAX_GENERATED_IMAGE_BYTES = 40L * MB
        private const val MAX_PDF_BYTES = 20L * MB
        private const val MAX_DOCX_BYTES = 10L * MB
        private const val MAX_TEXT_BYTES = 2L * MB
        private const val MAX_DOCX_XML_BYTES = 20 * 1024 * 1024
        const val DOCX_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        const val MAX_ATTACHMENTS_PER_MESSAGE = 8

        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "bmp", "avif")

        private val TEXT_EXTENSIONS = setOf(
            "txt", "md", "markdown", "mdx", "rst", "csv", "tsv", "json", "jsonl", "ndjson", "xml",
            "yaml", "yml", "toml", "ini", "cfg", "conf", "log", "html", "htm", "css", "scss", "sass",
            "less", "js", "jsx", "mjs", "cjs", "ts", "tsx", "py", "pyi", "java", "kt", "kts", "scala",
            "groovy", "gradle", "c", "h", "cc", "cpp", "cxx", "hpp", "hh", "cs", "go", "rs", "rb", "php",
            "swift", "m", "mm", "dart", "lua", "r", "pl", "pm", "sh", "bash", "zsh", "fish", "bat", "cmd",
            "ps1", "sql", "graphql", "gql", "proto", "tex", "bib", "properties", "env", "gitignore", "svg",
            "dockerfile", "makefile", "cmake", "vue", "svelte", "astro", "ex", "exs", "erl", "hrl", "clj",
            "cljs", "hs", "elm", "zig", "nim", "v", "sol"
        )

        private val TEXT_MIMES = setOf(
            "application/json", "application/xml", "application/javascript", "application/x-javascript",
            "application/x-yaml", "application/yaml", "application/x-sh", "application/x-httpd-php",
            "application/sql", "application/toml", "application/x-ndjson", "application/ld+json",
            "application/x-tex", "application/x-python-code", "application/x-ruby"
        )
    }
}
