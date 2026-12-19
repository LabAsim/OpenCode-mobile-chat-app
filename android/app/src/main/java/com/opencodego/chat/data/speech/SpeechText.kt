package com.opencodego.chat.data.speech

import com.opencodego.chat.data.model.MediaCatalogKeys

/** Converts Markdown assistant replies into clean text for text-to-speech models. */
object SpeechText {
    private val fencedCode = Regex("(?s)(```|~~~).*?\\1")
    private val image = Regex("!\\[([^\\]]*)]\\([^)]*\\)")
    private val link = Regex("\\[([^\\]]+)]\\([^)]*\\)")
    private val inlineCode = Regex("`([^`]+)`")
    private val heading = Regex("(?m)^\\s{0,3}#{1,6}\\s+")
    private val quote = Regex("(?m)^\\s*>\\s?")
    private val bullet = Regex("(?m)^\\s*[-*+]\\s+")
    private val ordered = Regex("(?m)^\\s*\\d{1,9}[.)]\\s+")
    private val checkbox = Regex("^\\[[ xX]]\\s+")
    private val tableDivider = Regex("(?m)^\\s*\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?\\s*$")
    private val htmlTag = Regex("<[^>]+>")
    private val emphasis = Regex("(\\*\\*|__|~~|\\*|_)")
    private val bareUrl = Regex("https?://\\S+")

    fun fromMarkdown(markdown: String): String {
        var text = markdown.replace("\r\n", "\n").replace('\r', '\n')
        // Code blocks read poorly aloud; drop them entirely.
        text = fencedCode.replace(text, " ")
        text = image.replace(text, "$1")
        text = link.replace(text, "$1")
        text = inlineCode.replace(text, "$1")
        text = tableDivider.replace(text, "")
        text = heading.replace(text, "")
        text = quote.replace(text, "")
        text = text.lines().joinToString("\n") { line ->
            var cleaned = bullet.replace(line, "")
            cleaned = ordered.replace(cleaned, "")
            cleaned = checkbox.replace(cleaned, "")
            if (cleaned.contains('|')) cleaned = cleaned.replace('|', ' ')
            cleaned
        }
        text = htmlTag.replace(text, " ")
        text = bareUrl.replace(text, " ")
        text = emphasis.replace(text, "")
        text = text.replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&amp;", "&")
        return fit(text.replace(Regex("\\s+"), " ").trim())
    }

    fun fit(text: String, maxChars: Int = MediaCatalogKeys.MAX_TTS_CHARS): String {
        if (text.length <= maxChars) return text
        val candidate = text.substring(0, maxChars)
        val sentenceEnd = candidate.lastIndexOfAny(charArrayOf('.', '!', '?', '\n'))
        if (sentenceEnd >= maxChars * 6 / 10) return candidate.substring(0, sentenceEnd + 1).trim()
        val space = candidate.lastIndexOf(' ')
        return (if (space >= maxChars * 6 / 10) candidate.substring(0, space) else candidate).trim()
    }
}
