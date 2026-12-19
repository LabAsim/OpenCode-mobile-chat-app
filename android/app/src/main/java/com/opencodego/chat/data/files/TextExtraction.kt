package com.opencodego.chat.data.files

private val XML_TOKEN = Regex("<[^>]+>")
private val NUMERIC_ENTITY = Regex("&#(x?[0-9a-fA-F]+);")

/** Extracts readable text from the main document XML of a .docx archive. */
internal fun docxXmlToText(xml: String): String {
    var text = xml
    text = text.replace(Regex("</w:p\\s*>"), "\n")
    text = text.replace(Regex("<w:br[^>]*/>"), "\n")
    text = text.replace(Regex("<w:cr[^>]*/>"), "\n")
    text = text.replace(Regex("<w:tab[^>]*/>"), "\t")
    text = text.replace(Regex("</w:tc\\s*>"), "\t")
    text = text.replace(Regex("<w:noBreakHyphen[^>]*/>"), "-")
    text = XML_TOKEN.replace(text, "")
    text = unescapeXml(text)
    return text.lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n")
        .trim()
}

internal fun unescapeXml(input: String): String {
    var out = input
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
    out = NUMERIC_ENTITY.replace(out) { match ->
        val raw = match.groupValues[1]
        val codePoint = runCatching {
            if (raw.startsWith("x") || raw.startsWith("X")) raw.substring(1).toInt(16)
            else raw.toInt()
        }.getOrNull() ?: return@replace match.value
        if (codePoint in 0..0x10FFFF) String(Character.toChars(codePoint)) else match.value
    }
    return out
}

/** Decodes a text file, honouring UTF-16 and UTF-8 BOMs. */
internal fun decodeTextBytes(bytes: ByteArray): String {
    if (bytes.size >= 2) {
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        if (b0 == 0xFF && b1 == 0xFE) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        if (b0 == 0xFE && b1 == 0xFF) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
    }
    val start = if (bytes.size >= 3 && (bytes[0].toInt() and 0xFF) == 0xEF &&
        (bytes[1].toInt() and 0xFF) == 0xBB && (bytes[2].toInt() and 0xFF) == 0xBF
    ) 3 else 0
    return String(bytes, start, bytes.size - start, Charsets.UTF_8)
        .replace("\u0000", "")
}

internal fun limitExtractedChars(text: String, maxChars: Int): String {
    if (text.length <= maxChars) return text
    var end = maxChars
    // Avoid splitting a surrogate pair.
    if (end > 0 && Character.isHighSurrogate(text[end - 1])) end -= 1
    return text.substring(0, end).trimEnd() + "\n\n[… truncated: file is longer than $maxChars characters]"
}
