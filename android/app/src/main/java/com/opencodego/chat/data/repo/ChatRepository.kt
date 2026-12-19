package com.opencodego.chat.data.repo

import androidx.room.withTransaction
import com.opencodego.chat.data.files.AttachmentStore
import com.opencodego.chat.data.local.AppDatabase
import com.opencodego.chat.data.local.ConversationEntity
import com.opencodego.chat.data.local.MessageEntity
import com.opencodego.chat.data.local.MessageRole
import com.opencodego.chat.data.model.ModelInfo
import com.opencodego.chat.data.model.PreparedConversation
import java.util.UUID

data class ForkResult(
    val conversationId: String,
    val endsWithUserMessage: Boolean
)

class ChatRepository(
    private val db: AppDatabase,
    private val attachmentStore: AttachmentStore,
    private val promptBuilder: PromptBuilder
) {
    private val dao = db.chatDao()

    suspend fun prepareConversation(
        messages: List<MessageEntity>,
        model: ModelInfo,
        systemPrompt: String
    ): PreparedConversation = promptBuilder.prepare(messages, model, systemPrompt)

    /**
     * Creates a new conversation containing copies of the source conversation's messages from the
     * beginning through [messageId] (inclusive). Attachment files are shared between both chats.
     */
    suspend fun forkConversation(sourceConversationId: String, messageId: String): ForkResult? {
        return db.withTransaction {
            val source = dao.getConversation(sourceConversationId) ?: return@withTransaction null
            val messages = dao.getMessages(sourceConversationId)
            val forkIndex = messages.indexOfFirst { it.id == messageId }
            if (forkIndex < 0) return@withTransaction null

            val now = System.currentTimeMillis()
            val newConversationId = UUID.randomUUID().toString()
            val copiedMessages = messages.take(forkIndex + 1).mapIndexed { index, message ->
                message.copy(
                    id = UUID.randomUUID().toString(),
                    conversationId = newConversationId,
                    position = index
                )
            }
            val fork = ConversationEntity(
                id = newConversationId,
                title = forkTitle(source.title),
                modelId = source.modelId,
                createdAt = now,
                updatedAt = now,
                pinned = false,
                forkedFromConversationId = source.id,
                forkedFromMessageId = messageId
            )
            dao.upsertConversation(fork)
            dao.insertMessages(copiedMessages)
            ForkResult(
                conversationId = newConversationId,
                endsWithUserMessage = copiedMessages.lastOrNull()?.role == MessageRole.USER
            )
        }
    }

    suspend fun deleteConversation(conversationId: String) {
        dao.deleteConversation(conversationId)
        cleanupUnreferencedAttachments()
    }

    suspend fun deleteAllConversations() {
        dao.deleteAllConversations()
        attachmentStore.deleteAll()
    }

    suspend fun cleanupUnreferencedAttachments() {
        val referenced = dao.getAllMessages()
            .asSequence()
            .flatMap { it.attachments.asSequence() }
            .map { it.localPath }
            .toSet()
        attachmentStore.cleanupUnreferenced(referenced)
    }
}
