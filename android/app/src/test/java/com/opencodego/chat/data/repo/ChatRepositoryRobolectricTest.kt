package com.opencodego.chat.data.repo

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.opencodego.chat.data.files.AttachmentStore
import com.opencodego.chat.data.local.AppDatabase
import com.opencodego.chat.data.local.ChatDao
import com.opencodego.chat.data.local.ConversationEntity
import com.opencodego.chat.data.local.MessageEntity
import com.opencodego.chat.data.local.MessageRole
import com.opencodego.chat.data.model.Attachment
import com.opencodego.chat.data.model.AttachmentKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ChatRepositoryRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var dao: ChatDao
    private lateinit var attachmentStore: AttachmentStore
    private lateinit var repository: ChatRepository
    private lateinit var attachmentsDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        attachmentsDir = File(context.filesDir, "attachments")
        attachmentsDir.deleteRecursively()
        attachmentsDir.mkdirs()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.chatDao()
        attachmentStore = AttachmentStore(context)
        repository = ChatRepository(db, attachmentStore, PromptBuilder(attachmentStore))
    }

    @After
    fun tearDown() {
        db.close()
        attachmentsDir.deleteRecursively()
    }

    private fun attachment(
        id: String,
        fileName: String,
        kind: AttachmentKind,
        mime: String
    ): Attachment {
        val localPath = "attachments/$id-${fileName}"
        val file = File(context.filesDir, localPath)
        file.parentFile?.mkdirs()
        file.writeBytes("content-$id".toByteArray())
        return Attachment(
            id = id,
            fileName = fileName,
            mimeType = mime,
            localPath = localPath,
            sizeBytes = file.length(),
            kind = kind
        )
    }

    private fun message(
        id: String,
        conversationId: String,
        position: Int,
        role: String,
        content: String,
        attachments: List<Attachment> = emptyList()
    ) = MessageEntity(
        id = id,
        conversationId = conversationId,
        position = position,
        role = role,
        content = content,
        attachments = attachments,
        createdAt = 1_700_000_000_000L + position
    )

    @Test
    fun forkCopiesMessagesInclusivelyWithNewIdsAndSharedAttachments() = runBlocking {
        val sourceId = "source"
        val now = 1_700_000_000_000L
        val image = attachment("att1", "photo.jpg", AttachmentKind.IMAGE, "image/jpeg")
        dao.upsertConversation(
            ConversationEntity(
                id = sourceId,
                title = "Trip planning",
                modelId = "deepseek-v4.1-flash",
                createdAt = now,
                updatedAt = now
            )
        )
        dao.insertMessages(
            listOf(
                message("m1", sourceId, 0, MessageRole.USER, "Plan a trip", listOf(image)),
                message("m2", sourceId, 1, MessageRole.ASSISTANT, "Sure! Where to?"),
                message("m3", sourceId, 2, MessageRole.USER, "Day two?"),
                message("m4", sourceId, 3, MessageRole.ASSISTANT, "Visit the museum.")
            )
        )

        val forkAtAssistant = repository.forkConversation(sourceId, "m2")
        assertTrue(forkAtAssistant != null)
        assertFalse(forkAtAssistant!!.endsWithUserMessage)

        val forkConversation = dao.getConversation(forkAtAssistant.conversationId)!!
        assertEquals("Trip planning (fork)", forkConversation.title)
        assertEquals("deepseek-v4.1-flash", forkConversation.modelId)
        assertEquals(sourceId, forkConversation.forkedFromConversationId)
        assertEquals("m2", forkConversation.forkedFromMessageId)
        assertFalse(forkConversation.pinned)
        assertTrue(forkConversation.createdAt >= now)
        assertEquals(now + 0, dao.getMessages(forkConversation.id)[0].createdAt)
        assertEquals(now + 1, dao.getMessages(forkConversation.id)[1].createdAt)

        val copied = dao.getMessages(forkConversation.id)
        assertEquals(2, copied.size)
        assertEquals(listOf(MessageRole.USER, MessageRole.ASSISTANT), copied.map { it.role })
        assertEquals(listOf("Plan a trip", "Sure! Where to?"), copied.map { it.content })
        assertEquals(listOf(0, 1), copied.map { it.position })
        assertNotEquals("m1", copied[0].id)
        assertNotEquals("m2", copied[1].id)
        assertEquals(listOf(image), copied[0].attachments)
        assertTrue(File(context.filesDir, image.localPath).exists())
        // Source conversation is untouched.
        assertEquals(4, dao.getMessages(sourceId).size)

        // Forking from a user message copies through that user message.
        val forkAtUser = repository.forkConversation(sourceId, "m3")!!
        assertTrue(forkAtUser.endsWithUserMessage)
        val copiedUser = dao.getMessages(forkAtUser.conversationId)
        assertEquals(
            listOf(MessageRole.USER, MessageRole.ASSISTANT, MessageRole.USER),
            copiedUser.map { it.role }
        )
        assertEquals(listOf("Plan a trip", "Sure! Where to?", "Day two?"), copiedUser.map { it.content })
        assertEquals(listOf(0, 1, 2), copiedUser.map { it.position })
        assertEquals(3, copiedUser.map { it.id }.distinct().size)
        assertTrue(copiedUser.map { it.id }.none { it in setOf("m1", "m2", "m3") })
        assertEquals(3, dao.observeConversations().first().size)

        // Unknown conversation or message returns null and creates nothing.
        assertNull(repository.forkConversation(sourceId, "does-not-exist"))
        assertNull(repository.forkConversation("missing-conversation", "m1"))
        assertEquals(3, dao.observeConversations().first().size)
    }

    @Test
    fun deletingConversationsKeepsSharedFilesAndCleansUpWhenUnused() = runBlocking {
        val sourceId = "source"
        val now = 1_700_000_000_000L
        val image = attachment("photo", "photo.jpg", AttachmentKind.IMAGE, "image/jpeg")
        val pdf = attachment("doc", "doc.pdf", AttachmentKind.PDF, "application/pdf")
        val pdfCache = File(attachmentsDir, File(context.filesDir, pdf.localPath).name + ".extracted.txt")
        pdfCache.writeText("cached extracted text")
        val unrelated = File(attachmentsDir, "unrelated.bin").apply { writeText("junk") }
        val sourceFile = File(context.filesDir, image.localPath)
        val pdfFile = File(context.filesDir, pdf.localPath)

        dao.upsertConversation(
            ConversationEntity(sourceId, "Docs", "gpt-6-luna", now, now)
        )
        dao.insertMessages(
            listOf(
                message("u1", sourceId, 0, MessageRole.USER, "Check these", listOf(image, pdf)),
                message("a1", sourceId, 1, MessageRole.ASSISTANT, "Done")
            )
        )
        val forkId = repository.forkConversation(sourceId, "u1")!!.conversationId
        assertTrue(sourceFile.exists() && pdfFile.exists() && pdfCache.exists())

        repository.deleteConversation(sourceId)
        assertNull(dao.getConversation(sourceId))
        assertTrue("messages cascade-deleted", dao.getMessages(sourceId).isEmpty())
        // The fork still references the files, so they must survive; unrelated files are removed.
        assertTrue(sourceFile.exists())
        assertTrue(pdfFile.exists())
        assertTrue(pdfCache.exists())
        assertFalse(unrelated.exists())

        repository.deleteConversation(forkId)
        assertFalse(sourceFile.exists())
        assertFalse(pdfFile.exists())
        assertFalse(pdfCache.exists())
    }

    @Test
    fun deletingOnlyForkRemovesSharedFilesAfterSourceIsGone() = runBlocking {
        val sourceId = "source-only"
        val now = 1_700_000_000_000L
        val image = attachment("solo", "solo.jpg", AttachmentKind.IMAGE, "image/jpeg")
        val file = File(context.filesDir, image.localPath)
        dao.upsertConversation(ConversationEntity(sourceId, "Solo", "kimi-k3", now, now))
        dao.insertMessages(listOf(message("u1", sourceId, 0, MessageRole.USER, "Hi", listOf(image))))
        val forkId = repository.forkConversation(sourceId, "u1")!!.conversationId
        repository.deleteConversation(forkId)
        assertTrue("source still references the file", file.exists())
        repository.deleteConversation(sourceId)
        assertFalse(file.exists())
        assertEquals(0, dao.observeConversations().first().size)
    }

    @Test
    fun deleteAllConversationsRemovesMessagesAndAttachments() = runBlocking {
        val now = 1_700_000_000_000L
        val image = attachment("all", "all.jpg", AttachmentKind.IMAGE, "image/jpeg")
        val file = File(context.filesDir, image.localPath)
        dao.upsertConversation(ConversationEntity("c1", "One", "glm-5.3", now, now))
        dao.insertMessages(listOf(message("u1", "c1", 0, MessageRole.USER, "Hello", listOf(image))))
        assertTrue(file.exists())
        repository.deleteAllConversations()
        assertTrue(dao.observeConversations().first().isEmpty())
        assertTrue(dao.getAllMessages().isEmpty())
        assertFalse(file.exists())
        assertTrue((attachmentsDir.listFiles() ?: emptyArray()).isEmpty())
    }

    @Test
    fun conversationOrderingRenamePinModelUpdateAndCascade() = runBlocking {
        dao.upsertConversation(ConversationEntity("a", "Alpha", "glm-5.3", 1, 100))
        dao.upsertConversation(ConversationEntity("b", "Beta", "glm-5.3", 2, 200))
        dao.upsertConversation(ConversationEntity("c", "Gamma", "glm-5.3", 3, 300))
        dao.insertMessages(listOf(message("c-msg", "c", 0, MessageRole.USER, "hi")))

        assertEquals(listOf("c", "b", "a"), dao.observeConversations().first().map { it.id })

        dao.setPinned("a", true)
        assertEquals(listOf("a", "c", "b"), dao.observeConversations().first().map { it.id })

        dao.renameConversation("b", "Beta renamed")
        assertEquals("Beta renamed", dao.getConversation("b")!!.title)

        dao.setConversationModel("c", "kimi-k3")
        assertEquals("kimi-k3", dao.getConversation("c")!!.modelId)
        assertEquals(300L, dao.getConversation("c")!!.updatedAt)

        dao.updateConversationForSend("b", "gpt-6-luna", 500)
        assertEquals("gpt-6-luna", dao.getConversation("b")!!.modelId)
        assertEquals(500L, dao.getConversation("b")!!.updatedAt)
        assertEquals(listOf("a", "b", "c"), dao.observeConversations().first().map { it.id })

        dao.deleteConversation("c")
        assertTrue(dao.getMessages("c").isEmpty())
        assertEquals(listOf("a", "b"), dao.observeConversations().first().map { it.id })
    }
}
