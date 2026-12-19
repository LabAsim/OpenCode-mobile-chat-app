package com.opencodego.chat.data.repo

import com.opencodego.chat.data.model.Attachment
import com.opencodego.chat.data.model.AttachmentKind

private const val MAX_TITLE_LENGTH = 56

/** Creates a short, readable conversation title from the first message. */
fun makeConversationTitle(text: String, attachments: List<Attachment> = emptyList()): String {
    val cleaned = text.replace(Regex("\\s+"), " ").trim()
    if (cleaned.isEmpty()) {
        val file = attachments.firstOrNull { it.kind != AttachmentKind.IMAGE } ?: attachments.firstOrNull()
        return file?.fileName?.take(MAX_TITLE_LENGTH) ?: "New chat"
    }
    return truncateAtWord(cleaned, MAX_TITLE_LENGTH)
}

fun forkTitle(original: String): String {
    val base = truncateAtWord(original.trim().ifEmpty { "New chat" }, MAX_TITLE_LENGTH - 7)
    return "$base (fork)"
}

private fun truncateAtWord(text: String, limit: Int): String {
    if (text.length <= limit) return text
    val slice = text.substring(0, limit - 1)
    val lastSpace = slice.lastIndexOf(' ')
    val cut = if (lastSpace >= limit / 2) slice.substring(0, lastSpace) else slice
    return cut.trimEnd().trimEnd(',', '.', ';', ':', '-') + "…"
}
