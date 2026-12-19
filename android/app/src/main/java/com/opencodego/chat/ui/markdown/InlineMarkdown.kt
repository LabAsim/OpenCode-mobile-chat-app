package com.opencodego.chat.ui.markdown

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.em

data class InlinePalette(
    val codeText: Color,
    val codeBackground: Color,
    val linkColor: Color
)

/**
 * Converts inline Markdown (bold, italic, strikethrough, inline code, links and bare URLs)
 * into an [AnnotatedString].
 */
fun buildMarkdownInline(text: String, palette: InlinePalette): AnnotatedString =
    buildAnnotatedString {
        InlineParser(text, palette, this).parseRange(0, text.length)
    }

private class InlineParser(
    private val src: String,
    private val palette: InlinePalette,
    private val out: AnnotatedString.Builder
) {
    fun parseRange(
        start: Int,
        end: Int,
        bold: Boolean = false,
        italic: Boolean = false,
        strike: Boolean = false,
        insideLink: Boolean = false
    ) {
        var pushes = 0
        if (bold) {
            out.pushStyle(SpanStyle(fontWeight = FontWeight.Bold)); pushes++
        }
        if (italic) {
            out.pushStyle(SpanStyle(fontStyle = FontStyle.Italic)); pushes++
        }
        if (strike) {
            out.pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)); pushes++
        }
        try {
            parseInternal(start, end, bold, italic, strike, insideLink)
        } finally {
            repeat(pushes) { out.pop() }
        }
    }

    private fun parseInternal(
        start: Int,
        end: Int,
        bold: Boolean,
        italic: Boolean,
        strike: Boolean,
        insideLink: Boolean
    ) {
        var i = start
        while (i < end) {
            val c = src[i]

            // Backslash escape
            if (c == '\\' && i + 1 < end && src[i + 1] in ESCAPABLE) {
                out.append(src[i + 1])
                i += 2
                continue
            }

            // <br> / <br/> line break
            if (c == '<' && src.startsWith("br", i + 1, ignoreCase = true)) {
                val close = src.indexOf('>', i + 1)
                if (close in (i + 2)..(i + 5)) {
                    val between = src.substring(i + 1, close).trim().trimEnd('/').trim()
                    if (between.equals("br", ignoreCase = true)) {
                        out.append('\n')
                        i = close + 1
                        continue
                    }
                }
            }

            // Angle-bracket autolink: <https://example.com>
            if (c == '<' && !insideLink) {
                val close = src.indexOf('>', i + 1)
                if (close in (i + 1) until end) {
                    val candidate = src.substring(i + 1, close).trim()
                    if (isSafeUrl(candidate) && !candidate.contains(' ')) {
                        appendLink(candidate, candidate)
                        i = close + 1
                        continue
                    }
                }
            }

            // Inline code
            if (c == '`') {
                val ticks = countRun(src, i, end, '`')
                val closing = findClosingRun(src, i + ticks, end, '`', ticks)
                if (closing >= 0) {
                    var code = src.substring(i + ticks, closing).replace('\n', ' ')
                    if (code.length >= 2 && code.startsWith(" ") && code.endsWith(" ") && code.isNotBlank()) {
                        code = code.substring(1, code.length - 1)
                    }
                    out.pushStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 0.9.em,
                            fontWeight = FontWeight.Normal,
                            fontStyle = FontStyle.Normal,
                            color = palette.codeText,
                            background = palette.codeBackground
                        )
                    )
                    out.append(code)
                    out.pop()
                    i = closing + ticks
                    continue
                }
            }

            // Strikethrough
            if (c == '~' && i + 1 < end && src[i + 1] == '~') {
                val close = src.indexOf("~~", i + 2)
                if (close in (i + 2) until end) {
                    parseRange(i + 2, close, strike = true, insideLink = insideLink)
                    i = close + 2
                    continue
                }
            }

            // Emphasis (***, **, *, ___, __, _)
            if (c == '*' || c == '_') {
                val run = countRun(src, i, end, c)
                val intraword = c == '_' && i > start && src[i - 1].isLetterOrDigit() &&
                    i + run < end && src[i + run].isLetterOrDigit()
                if (!intraword) {
                    if (run >= 3) {
                        val close = src.indexOf("$c$c$c", i + 3)
                        if (close in (i + 3) until end && close > i + 3) {
                            parseRange(i + 3, close, bold = true, italic = true, insideLink = insideLink)
                            i = close + 3
                            continue
                        }
                    }
                    if (run >= 2) {
                        val close = src.indexOf("$c$c", i + 2)
                        if (close in (i + 2) until end && close > i + 2) {
                            parseRange(i + 2, close, bold = true, insideLink = insideLink)
                            i = close + 2
                            continue
                        }
                    }
                    if (run >= 1) {
                        val close = findSingleEmphasisClose(c, i + 1, end)
                        if (close > i + 1) {
                            parseRange(i + 1, close, italic = true, insideLink = insideLink)
                            i = close + 1
                            continue
                        }
                    }
                }
            }

            // Markdown links: [label](url) and images ![alt](url)
            if (c == '[' || (c == '!' && i + 1 < end && src[i + 1] == '[')) {
                val bracketStart = if (c == '!') i + 1 else i
                val parsed = parseLinkAt(bracketStart, end)
                if (parsed != null) {
                    val (labelStart, labelEnd, url, nextIndex) = parsed
                    if (insideLink) {
                        parseRange(labelStart, labelEnd, bold = bold, italic = italic, strike = strike, insideLink = true)
                    } else {
                        out.withLink(
                            LinkAnnotation.Url(
                                url = url,
                                styles = TextLinkStyles(
                                    style = SpanStyle(
                                        color = palette.linkColor,
                                        textDecoration = TextDecoration.Underline
                                    )
                                )
                            )
                        ) {
                            parseRange(labelStart, labelEnd, bold = bold, italic = italic, strike = strike, insideLink = true)
                        }
                    }
                    i = nextIndex
                    continue
                }
            }

            // Bare URLs
            if (!insideLink && (c == 'h' || c == 'H')) {
                val prefix = when {
                    src.startsWith("https://", i, ignoreCase = true) -> "https://"
                    src.startsWith("http://", i, ignoreCase = true) -> "http://"
                    else -> null
                }
                if (prefix != null && (i == start || !src[i - 1].isLetterOrDigit())) {
                    var j = i + prefix.length
                    while (j < end && !src[j].isWhitespace() && src[j] !in "<>\"") j++
                    var url = src.substring(i, j)
                    while (url.isNotEmpty() && url.last() in ".,;:!?)]}") {
                        val last = url.last()
                        val trimmed = url.dropLast(1)
                        val balanced = (last == ')' && trimmed.count { it == '(' } > trimmed.count { it == ')' }) ||
                            (last == ']' && trimmed.count { it == '[' } > trimmed.count { it == ']' }) ||
                            (last == '}' && trimmed.count { it == '{' } > trimmed.count { it == '}' })
                        if (balanced) break
                        url = trimmed
                        j--
                    }
                    if (url.length > prefix.length) {
                        appendLink(url, url)
                        i = j
                        continue
                    }
                }
            }

            out.append(c)
            i++
        }
    }

    private data class ParsedLink(val labelStart: Int, val labelEnd: Int, val url: String, val nextIndex: Int)

    private fun parseLinkAt(bracketStart: Int, end: Int): ParsedLink? {
        // Find the matching closing bracket for the label.
        var depth = 0
        var labelEnd = -1
        var j = bracketStart + 1
        while (j < end) {
            val ch = src[j]
            if (ch == '\\') {
                j += 2
                continue
            }
            if (ch == '[') depth++
            if (ch == ']') {
                if (depth == 0) {
                    labelEnd = j
                    break
                }
                depth--
            }
            j++
        }
        if (labelEnd < 0 || labelEnd + 1 >= end || src[labelEnd + 1] != '(') return null
        var parenDepth = 0
        var urlEnd = -1
        var k = labelEnd + 2
        while (k < end) {
            val ch = src[k]
            if (ch == '(') parenDepth++
            if (ch == ')') {
                if (parenDepth == 0) {
                    urlEnd = k
                    break
                }
                parenDepth--
            }
            if (ch == '\n') return null
            k++
        }
        if (urlEnd < 0) return null
        var url = src.substring(labelEnd + 2, urlEnd).trim()
        // Drop optional Markdown link titles: [text](url "title")
        val space = url.indexOf(' ')
        if (space > 0) url = url.substring(0, space)
        if (url.startsWith("<") && url.endsWith(">")) url = url.substring(1, url.length - 1)
        if (!isSafeUrl(url)) return null
        val labelStart = bracketStart + 1
        return ParsedLink(labelStart, labelEnd, url, urlEnd + 1)
    }

    private fun appendLink(label: String, url: String) {
        out.withLink(
            LinkAnnotation.Url(
                url = url,
                styles = TextLinkStyles(
                    style = SpanStyle(color = palette.linkColor, textDecoration = TextDecoration.Underline)
                )
            )
        ) {
            out.append(label)
        }
    }

    private fun findSingleEmphasisClose(ch: Char, from: Int, end: Int): Int {
        var j = from
        while (j < end) {
            if (src[j] == '\\') {
                j += 2
                continue
            }
            if (src[j] == ch) {
                // Skip closing markers that are part of a double marker.
                if (j + 1 < end && src[j + 1] == ch) {
                    j += 2
                    continue
                }
                if (j > from) return j
            }
            j++
        }
        return -1
    }

    private fun countRun(src: String, start: Int, end: Int, ch: Char): Int {
        var i = start
        while (i < end && src[i] == ch) i++
        return i - start
    }

    private fun findClosingRun(src: String, from: Int, end: Int, ch: Char, count: Int): Int {
        var i = from
        while (i < end) {
            if (src[i] == ch) {
                if (countRun(src, i, end, ch) == count) return i
                while (i < end && src[i] == ch) i++
            } else {
                i++
            }
        }
        return -1
    }

    private fun isSafeUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.startsWith("https://") || lower.startsWith("http://") || lower.startsWith("mailto:")
    }

    companion object {
        private val ESCAPABLE = "\\`*_{}[]()#+-.!~|<>".toSet()
    }
}
