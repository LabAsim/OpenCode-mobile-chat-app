package com.opencodego.chat.data.repo

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.opencodego.chat.data.files.AttachmentStore
import com.opencodego.chat.data.local.MessageEntity
import com.opencodego.chat.data.local.MessageRole
import com.opencodego.chat.data.model.ApiProtocol
import com.opencodego.chat.data.model.Attachment
import com.opencodego.chat.data.model.AttachmentKind
import com.opencodego.chat.data.model.ModelInfo
import com.opencodego.chat.data.model.ResolvedPart
import com.opencodego.chat.data.model.TurnRole
import com.opencodego.chat.data.model.UserFacingException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PromptBuilderRobolectricTest {

    private lateinit var context: Context
    private lateinit var attachmentsDir: File
    private lateinit var attachmentStore: AttachmentStore
    private lateinit var promptBuilder: PromptBuilder

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        attachmentsDir = File(context.filesDir, "attachments")
        attachmentsDir.deleteRecursively()
        attachmentsDir.mkdirs()
        attachmentStore = AttachmentStore(context)
        promptBuilder = PromptBuilder(attachmentStore)
    }

    @After
    fun tearDown() {
        attachmentsDir.deleteRecursively()
    }

    private fun model(
        protocol: ApiProtocol = ApiProtocol.CHAT_COMPLETIONS,
        supportsImages: Boolean = true,
        supportsPdf: Boolean = false
    ) = ModelInfo(
        id = "test-model",
        name = "Test Model",
        protocol = protocol,
        baseUrl = "https://example.invalid/v1",
        supportsImages = supportsImages,
        supportsPdf = supportsPdf
    )

    private fun fileAttachment(
        storageName: String,
        displayName: String = storageName,
        kind: AttachmentKind,
        mime: String,
        bytes: ByteArray
    ): Attachment {
        val file = File(attachmentsDir, storageName)
        file.writeBytes(bytes)
        return Attachment(
            id = storageName,
            fileName = displayName,
            mimeType = mime,
            localPath = "attachments/$storageName",
            sizeBytes = bytes.size.toLong(),
            kind = kind
        )
    }

    private fun msg(
        id: String,
        role: String,
        content: String,
        attachments: List<Attachment> = emptyList()
    ) = MessageEntity(
        id = id,
        conversationId = "conv",
        position = 0,
        role = role,
        content = content,
        attachments = attachments
    )

    @Test
    fun visionModelReceivesImageAndExtractedTextFile() = runBlocking {
        val imageBytes = "fake-image-bytes".toByteArray()
        val image = fileAttachment("photo.jpg", "photo.jpg", AttachmentKind.IMAGE, "image/jpeg", imageBytes)
        val text = fileAttachment("notes.txt", "notes.txt", AttachmentKind.TEXT, "text/plain", "Line one\nLine two\n".toByteArray())
        val messages = listOf(
            msg("u1", MessageRole.USER, "Look at this", listOf(image, text)),
            msg("a1", MessageRole.ASSISTANT, "ok"),
            msg("u2", MessageRole.USER, "Follow up")
        )

        val prepared = promptBuilder.prepare(messages, model(), "   Be kind.   ")

        assertEquals("Be kind.", prepared.systemPrompt)
        assertEquals(3, prepared.turns.size)
        val first = prepared.turns[0]
        assertEquals(TurnRole.USER, first.role)
        assertEquals(3, first.parts.size)
        assertEquals(ResolvedPart.Text("Look at this"), first.parts[0])

        val imagePart = first.parts[1] as ResolvedPart.Image
        assertEquals("image/jpeg", imagePart.mimeType)
        assertEquals("photo.jpg", imagePart.fileName)
        assertEquals(Base64.getEncoder().encodeToString(imageBytes), imagePart.base64)

        val textPart = first.parts[2] as ResolvedPart.Text
        assertTrue(textPart.text.startsWith("[Attached file: notes.txt]"))
        assertTrue(textPart.text.contains("Line one\nLine two"))
        assertTrue(textPart.text.endsWith("[/Attached file: notes.txt]"))

        assertEquals(TurnRole.ASSISTANT, prepared.turns[1].role)
        assertEquals(listOf(ResolvedPart.Text("ok")), prepared.turns[1].parts)
        assertEquals(TurnRole.USER, prepared.turns[2].role)
        assertEquals(listOf(ResolvedPart.Text("Follow up")), prepared.turns[2].parts)
    }

    @Test
    fun textOnlyModelGetsPlaceholderInsteadOfHistoricalImages() = runBlocking {
        val image = fileAttachment("photo.jpg", "holiday.jpg", AttachmentKind.IMAGE, "image/jpeg", "img".toByteArray())
        val messages = listOf(
            msg("u1", MessageRole.USER, "Look", listOf(image)),
            msg("a1", MessageRole.ASSISTANT, "Nice photo"),
            msg("u2", MessageRole.USER, "What colour was the sky?")
        )

        val prepared = promptBuilder.prepare(messages, model(supportsImages = false), "")

        assertEquals(null, prepared.systemPrompt)
        assertEquals(3, prepared.turns.size)
        val firstParts = prepared.turns[0].parts
        // The placeholder is adjacent text, so it is merged with the user's text into one part.
        assertEquals(1, firstParts.size)
        assertTrue(firstParts.none { it is ResolvedPart.Image })
        val placeholder = firstParts[0] as ResolvedPart.Text
        assertTrue(placeholder.text.startsWith("Look\n\n"))
        assertTrue(placeholder.text.contains("holiday.jpg"))
        assertTrue(placeholder.text.contains("not visible to Test Model"))
        assertTrue(placeholder.text.contains("doesn't accept image input"))
    }

    @Test
    fun docxAttachmentIsExtractedIntoPrompt() = runBlocking {
        val docxFile = File(attachmentsDir, "doc.docx")
        val xml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p><w:r><w:t>Quarterly report</w:t></w:r></w:p>
                <w:p><w:r><w:t>Revenue up 20%</w:t></w:r></w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        ZipOutputStream(FileOutputStream(docxFile)).use { zip ->
            zip.putNextEntry(ZipEntry("word/document.xml"))
            zip.write(xml.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        val docx = Attachment(
            id = "docx",
            fileName = "Quarterly.docx",
            mimeType = AttachmentStore.DOCX_MIME,
            localPath = "attachments/doc.docx",
            sizeBytes = docxFile.length(),
            kind = AttachmentKind.DOCX
        )
        val prepared = promptBuilder.prepare(
            listOf(msg("u1", MessageRole.USER, "Summarize this", listOf(docx))),
            model(),
            ""
        )
        val parts = prepared.turns.single().parts
        assertEquals(1, parts.size)
        val extracted = (parts[0] as ResolvedPart.Text).text
        assertTrue(extracted.startsWith("Summarize this\n\n"))
        assertTrue(extracted.contains("[Attached document: Quarterly.docx]"))
        assertTrue(extracted.contains("Quarterly report\nRevenue up 20%"))
        assertTrue(extracted.contains("[/Attached document: Quarterly.docx]"))
    }

    @Test
    fun adjacentSameRoleTurnsAreMergedAndLeadingAssistantDropped() = runBlocking {
        val messages = listOf(
            msg("a0", MessageRole.ASSISTANT, "Leading assistant"),
            msg("u1", MessageRole.USER, "one"),
            msg("u2", MessageRole.USER, "two"),
            msg("a1", MessageRole.ASSISTANT, "reply"),
            msg("a2", MessageRole.ASSISTANT, "more"),
            msg("u3", MessageRole.USER, "three")
        )
        val prepared = promptBuilder.prepare(messages, model(), "")
        assertEquals(3, prepared.turns.size)
        assertEquals(TurnRole.USER, prepared.turns[0].role)
        assertEquals(listOf(ResolvedPart.Text("one\n\ntwo")), prepared.turns[0].parts)
        assertEquals(TurnRole.ASSISTANT, prepared.turns[1].role)
        assertEquals(listOf(ResolvedPart.Text("reply\n\nmore")), prepared.turns[1].parts)
        assertEquals(TurnRole.USER, prepared.turns[2].role)
        assertEquals(listOf(ResolvedPart.Text("three")), prepared.turns[2].parts)
    }

    @Test
    fun conversationWithOnlyAssistantMessagesFailsGracefully() {
        try {
            runBlocking {
                promptBuilder.prepare(
                    listOf(msg("a1", MessageRole.ASSISTANT, "only assistant")),
                    model(),
                    ""
                )
            }
            fail("Expected UserFacingException")
        } catch (e: UserFacingException) {
            assertTrue(e.message!!.contains("no message content"))
        }
    }

    @Test
    fun nativePdfIsSentToPdfCapableModels() = runBlocking {
        val pdfBytes = "%PDF-1.4 fake pdf bytes".toByteArray()
        val pdf = fileAttachment("report.pdf", "report.pdf", AttachmentKind.PDF, "application/pdf", pdfBytes)
        val prepared = promptBuilder.prepare(
            listOf(msg("u1", MessageRole.USER, "Read this", listOf(pdf))),
            model(protocol = ApiProtocol.RESPONSES, supportsPdf = true),
            ""
        )
        val parts = prepared.turns.single().parts
        assertEquals(ResolvedPart.Text("Read this"), parts[0])
        val pdfPart = parts[1] as ResolvedPart.Pdf
        assertEquals("application/pdf", pdfPart.mimeType)
        assertEquals("report.pdf", pdfPart.fileName)
        assertEquals(Base64.getEncoder().encodeToString(pdfBytes), pdfPart.base64)
    }

    @Test
    fun missingImageFileDegradesToPlaceholder() = runBlocking {
        val missing = Attachment(
            id = "gone",
            fileName = "gone.jpg",
            mimeType = "image/jpeg",
            localPath = "attachments/gone.jpg",
            sizeBytes = 10,
            kind = AttachmentKind.IMAGE
        )
        val prepared = promptBuilder.prepare(
            listOf(msg("u1", MessageRole.USER, "Describe", listOf(missing))),
            model(supportsImages = true),
            ""
        )
        val parts = prepared.turns.single().parts
        assertEquals(1, parts.size)
        assertTrue(parts.none { it is ResolvedPart.Image })
        val text = (parts[0] as ResolvedPart.Text).text
        assertTrue(text.startsWith("Describe\n\n"))
        assertTrue(text.contains("gone.jpg"))
        assertTrue(text.contains("no longer available"))
    }

    @Test
    fun longTextFilesAreTruncatedAndBudgetLimitsFurtherAttachments() = runBlocking {
        val longContent = "x".repeat(150_000)
        val files = (1..5).map { index ->
            fileAttachment("f$index.txt", "file$index.txt", AttachmentKind.TEXT, "text/plain", longContent.toByteArray())
        }
        val prepared = promptBuilder.prepare(
            listOf(msg("u1", MessageRole.USER, "Read all", files)),
            model(),
            ""
        )
        val parts = prepared.turns.single().parts
        // All placeholders are text and merge with the user's text into one part.
        assertEquals(1, parts.size)
        val combined = (parts[0] as ResolvedPart.Text).text
        assertTrue(combined.contains("Read all"))
        assertTrue(combined.contains("file1.txt"))
        assertTrue(combined.contains("file5.txt"))
        assertTrue(combined.contains("truncated: file is longer than 120000 characters"))
        assertTrue(combined.contains("omitted because this request reached its extracted-text limit"))
        assertFalse(combined.contains("x".repeat(150_000)))
        assertTrue(combined.count { it == 'x' } <= 402_000)
    }
}
