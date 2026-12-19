package com.opencodego.chat.data.repo

import com.opencodego.chat.data.files.AttachmentStore
import com.opencodego.chat.data.files.limitExtractedChars
import com.opencodego.chat.data.local.MessageEntity
import com.opencodego.chat.data.local.MessageRole
import com.opencodego.chat.data.model.ApiProtocol
import com.opencodego.chat.data.model.AttachmentKind
import com.opencodego.chat.data.model.ModelInfo
import com.opencodego.chat.data.model.PreparedConversation
import com.opencodego.chat.data.model.ResolvedPart
import com.opencodego.chat.data.model.ResolvedTurn
import com.opencodego.chat.data.model.TurnRole
import com.opencodego.chat.data.model.UserFacingException
import java.io.File
import java.util.Base64

/**
 * Turns stored messages into a protocol-independent conversation, resolving attachments:
 * - Images are sent natively when the selected model accepts image input; otherwise replaced by
 *   a short placeholder so older turns remain usable with text-only models.
 * - PDFs are sent natively to models that support PDF input (Responses, Messages, Interactions);
 *   otherwise their text is extracted on-device with PDFBox.
 * - Text/code files and DOCX documents are extracted into the prompt with size limits.
 */
class PromptBuilder(private val attachmentStore: AttachmentStore) {

    suspend fun prepare(
        messages: List<MessageEntity>,
        model: ModelInfo,
        systemPrompt: String
    ): PreparedConversation {
        var remainingChars = TOTAL_EXTRACTED_CHAR_BUDGET
        val rawTurns = mutableListOf<ResolvedTurn>()

        for (message in messages) {
            when (message.role) {
                MessageRole.USER -> {
                    val parts = mutableListOf<ResolvedPart>()
                    val text = message.content.trim()
                    if (text.isNotEmpty()) addPart(parts, ResolvedPart.Text(text))

                    for (attachment in message.attachments) {
                        val part = resolveAttachment(
                            attachment = attachment,
                            model = model
                        ) { raw, label ->
                            val budget = remainingChars
                            if (budget <= 0) {
                                ResolvedPart.Text("[$label was omitted because this request reached its extracted-text limit.]")
                            } else {
                                val allowed = minOf(PER_FILE_CHAR_LIMIT, budget)
                                val truncated = limitExtractedChars(raw, allowed)
                                remainingChars = (budget - minOf(raw.length, allowed)).coerceAtLeast(0)
                                ResolvedPart.Text(formatExtractedAttachment(label, truncated))
                            }
                        }
                        addPart(parts, part)
                    }
                    if (parts.isNotEmpty()) rawTurns += ResolvedTurn(TurnRole.USER, parts)
                }

                MessageRole.ASSISTANT -> {
                    val content = message.content.trim()
                    if (content.isNotEmpty()) {
                        rawTurns += ResolvedTurn(TurnRole.ASSISTANT, listOf(ResolvedPart.Text(content)))
                    } else if (message.attachments.isNotEmpty()) {
                        val names = message.attachments.joinToString(", ") { it.fileName }
                        rawTurns += ResolvedTurn(
                            TurnRole.ASSISTANT,
                            listOf(ResolvedPart.Text("[Assistant generated image: $names]"))
                        )
                    }
                }
            }
        }

        val merged = mergeAdjacentTurns(rawTurns)
        while (merged.isNotEmpty() && merged.first().role == TurnRole.ASSISTANT) {
            merged.removeAt(0)
        }
        if (merged.isEmpty()) {
            throw UserFacingException("There's no message content to send.")
        }
        return PreparedConversation(
            systemPrompt = systemPrompt.trim().takeIf { it.isNotEmpty() },
            turns = merged
        )
    }

    private suspend fun resolveAttachment(
        attachment: com.opencodego.chat.data.model.Attachment,
        model: ModelInfo,
        extractedPart: (raw: String, label: String) -> ResolvedPart
    ): ResolvedPart {
        val file: File = attachmentStore.resolve(attachment)
        val label = attachment.fileName
        return when (attachment.kind) {
            AttachmentKind.IMAGE -> {
                if (!model.supportsImages) {
                    ResolvedPart.Text(
                        "[Photo \"$label\" is not visible to ${model.name} because this model doesn't accept image input.]"
                    )
                } else if (!file.exists()) {
                    ResolvedPart.Text("[Photo \"$label\" is no longer available on this device.]")
                } else {
                    val bytes = runCatching { file.readBytes() }.getOrNull()
                    if (bytes == null || bytes.isEmpty()) {
                        ResolvedPart.Text("[Photo \"$label\" could not be read from this device.]")
                    } else {
                        ResolvedPart.Image(
                            base64 = Base64.getEncoder().encodeToString(bytes),
                            mimeType = attachment.mimeType.takeIf { it.startsWith("image/") } ?: "image/jpeg",
                            fileName = label
                        )
                    }
                }
            }

            AttachmentKind.PDF -> {
                val useNativePdf = model.supportsPdf &&
                    model.protocol != ApiProtocol.CHAT_COMPLETIONS &&
                    file.exists() &&
                    file.length() in 1..NATIVE_PDF_MAX_BYTES
                if (useNativePdf) {
                    val bytes = runCatching { file.readBytes() }.getOrNull()
                    if (bytes != null && bytes.isNotEmpty()) {
                        ResolvedPart.Pdf(
                            base64 = Base64.getEncoder().encodeToString(bytes),
                            mimeType = "application/pdf",
                            fileName = label
                        )
                    } else {
                        ResolvedPart.Text("[Attached PDF: $label]\n(The PDF could not be read from this device.)\n[/Attached PDF]")
                    }
                } else {
                    val text = attachmentStore.extractPdfText(attachment)
                    if (text.isBlank()) {
                        ResolvedPart.Text(
                            "[Attached PDF: $label]\nNo extractable text was found in this PDF. " +
                                "Choose a model with native PDF support to read scanned pages. " +
                                "If this message has other text, answer using that context and mention that the PDF could not be read."
                        )
                    } else {
                        extractedPart(text, "Attached PDF: $label")
                    }
                }
            }

            AttachmentKind.DOCX -> {
                val text = attachmentStore.extractDocxText(attachment)
                if (text.isBlank()) {
                    ResolvedPart.Text("[Attached document: $label]\n(No readable text was found in this document.)")
                } else {
                    extractedPart(text, "Attached document: $label")
                }
            }

            AttachmentKind.TEXT -> {
                val text = attachmentStore.extractTextFile(attachment)
                if (text.isBlank()) {
                    ResolvedPart.Text("[Attached file: $label]\n(The file is empty.)")
                } else {
                    extractedPart(text, "Attached file: $label")
                }
            }
        }
    }

    private fun formatExtractedAttachment(label: String, content: String): String =
        "[$label]\n$content\n[/$label]"

    private fun addPart(parts: MutableList<ResolvedPart>, part: ResolvedPart) {
        if (part is ResolvedPart.Text) {
            if (part.text.isBlank()) return
            val last = parts.lastOrNull()
            if (last is ResolvedPart.Text) {
                parts[parts.lastIndex] = ResolvedPart.Text(last.text + "\n\n" + part.text)
            } else {
                parts += part
            }
        } else {
            parts += part
        }
    }

    private fun mergeAdjacentTurns(turns: List<ResolvedTurn>): MutableList<ResolvedTurn> {
        val merged = mutableListOf<ResolvedTurn>()
        for (turn in turns) {
            val last = merged.lastOrNull()
            if (last != null && last.role == turn.role) {
                if (turn.role == TurnRole.USER) {
                    val combined = last.parts.toMutableList()
                    for (part in turn.parts) addPart(combined, part)
                    merged[merged.lastIndex] = ResolvedTurn(turn.role, combined)
                } else {
                    val previousText = last.parts.filterIsInstance<ResolvedPart.Text>().joinToString("\n\n") { it.text }
                    val nextText = turn.parts.filterIsInstance<ResolvedPart.Text>().joinToString("\n\n") { it.text }
                    merged[merged.lastIndex] = ResolvedTurn(
                        turn.role,
                        listOf(ResolvedPart.Text(listOf(previousText, nextText).filter { it.isNotBlank() }.joinToString("\n\n")))
                    )
                }
            } else {
                merged += turn
            }
        }
        return merged
    }

    companion object {
        const val MAX_ATTACHMENTS = 8
        private const val NATIVE_PDF_MAX_BYTES = 8L * 1024L * 1024L
        private const val PER_FILE_CHAR_LIMIT = 120_000
        private const val TOTAL_EXTRACTED_CHAR_BUDGET = 400_000
    }
}
