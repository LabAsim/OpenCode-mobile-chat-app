package com.opencodego.chat.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.opencodego.chat.data.model.Attachment

object MessageRole {
    const val USER = "user"
    const val ASSISTANT = "assistant"
}

object MessageStatus {
    const val COMPLETE = "complete"
    const val STOPPED = "stopped"
    const val ERROR = "error"
}

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val modelId: String,
    val createdAt: Long,
    val updatedAt: Long,
    val pinned: Boolean = false,
    val forkedFromConversationId: String? = null,
    val forkedFromMessageId: String? = null
)

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("conversationId")]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val conversationId: String,
    val position: Int,
    val role: String,
    val content: String = "",
    val reasoning: String = "",
    val attachments: List<Attachment> = emptyList(),
    val status: String = MessageStatus.COMPLETE,
    val errorMessage: String? = null,
    val modelId: String? = null,
    val inputTokens: Int? = null,
    val outputTokens: Int? = null,
    val costUsd: Double? = null,
    val latencyMs: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
)
