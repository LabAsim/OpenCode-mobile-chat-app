package com.opencodego.chat.data.repo

import com.opencodego.chat.data.model.Attachment
import com.opencodego.chat.data.model.AttachmentKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationUtilsTest {

    private fun image(name: String) = Attachment(
        id = "1",
        fileName = name,
        mimeType = "image/jpeg",
        localPath = "attachments/x.jpg",
        sizeBytes = 10,
        kind = AttachmentKind.IMAGE
    )

    private fun document(name: String) = Attachment(
        id = "2",
        fileName = name,
        mimeType = "application/pdf",
        localPath = "attachments/x.pdf",
        sizeBytes = 10,
        kind = AttachmentKind.PDF
    )

    @Test
    fun titleUsesFirstLineCollapsedWhitespace() {
        assertEquals("Hello world how are you", makeConversationTitle("Hello   world\nhow are\tyou"))
        assertEquals("Short title", makeConversationTitle("  Short title  "))
    }

    @Test
    fun longTitlesAreTruncatedAtWordBoundary() {
        val title = makeConversationTitle("Explain how large language models learn from data and why scaling works")
        assertTrue(title.length <= 56)
        assertTrue(title.endsWith("…"))
        assertTrue(title.startsWith("Explain how large language models"))
        assertTrue(!title.dropLast(1).endsWith(" "))
    }

    @Test
    fun veryLongSingleWordIsHardTruncated() {
        val title = makeConversationTitle("a".repeat(120))
        assertEquals(56, title.length)
        assertTrue(title.endsWith("…"))
    }

    @Test
    fun emptyTextFallsBackToAttachmentName() {
        assertEquals("report.pdf", makeConversationTitle("", listOf(image("photo.jpg"), document("report.pdf"))))
        assertEquals("photo.jpg", makeConversationTitle("   ", listOf(image("photo.jpg"))))
        assertEquals("New chat", makeConversationTitle("", emptyList()))
    }

    @Test
    fun forkTitleAppendsSuffixAndStaysWithinLimit() {
        assertEquals("Trip planning (fork)", forkTitle("Trip planning"))
        assertEquals("New chat (fork)", forkTitle("   "))
        val long = forkTitle("A very long conversation title that keeps going and going and going forever")
        assertTrue(long.endsWith(" (fork)"))
        assertTrue(long.length <= 56)
    }
}
