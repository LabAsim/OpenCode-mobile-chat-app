package com.opencodego.chat.ui.markdown

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InlineMarkdownTest {

    private val palette = InlinePalette(
        codeText = Color(0xFF102020),
        codeBackground = Color(0xFFE4ECE7),
        linkColor = Color(0xFF0B7A5C)
    )

    private fun inline(text: String) = buildMarkdownInline(text, palette)

    @Test
    fun plainTextHasNoSpans() {
        val result = inline("Hello world, 2 < 3 & 4 > 1.")
        assertEquals("Hello world, 2 < 3 & 4 > 1.", result.text)
        assertTrue(result.spanStyles.isEmpty())
    }

    @Test
    fun boldItalicAndStrikethrough() {
        val result = inline("**bold** and *italic* and _under_ and ~~gone~~")
        assertEquals("bold and italic and under and gone", result.text)
        assertTrue(result.spanStyles.any { style ->
            result.text.substring(style.start, style.end) == "bold" && style.item.fontWeight == FontWeight.Bold
        })
        assertTrue(result.spanStyles.any { style ->
            result.text.substring(style.start, style.end) == "italic" && style.item.fontStyle == FontStyle.Italic
        })
        assertTrue(result.spanStyles.any { style ->
            result.text.substring(style.start, style.end) == "under" && style.item.fontStyle == FontStyle.Italic
        })
        assertTrue(result.spanStyles.any { style ->
            result.text.substring(style.start, style.end) == "gone" &&
                style.item.textDecoration == TextDecoration.LineThrough
        })
    }

    @Test
    fun tripleEmphasisIsBoldAndItalic() {
        val result = inline("***wow***")
        assertEquals("wow", result.text)
        assertTrue(result.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
        assertTrue(result.spanStyles.any { it.item.fontStyle == FontStyle.Italic })
    }

    @Test
    fun inlineCodeUsesMonospaceAndBackground() {
        val result = inline("Use `println(1)` now")
        assertEquals("Use println(1) now", result.text)
        val codeSpan = result.spanStyles.firstOrNull { style ->
            result.text.substring(style.start, style.end) == "println(1)"
        }
        assertTrue(codeSpan != null)
        assertEquals(FontFamily.Monospace, codeSpan!!.item.fontFamily)
        assertEquals(palette.codeBackground, codeSpan.item.background)
        assertEquals(palette.codeText, codeSpan.item.color)
    }

    @Test
    fun doubleBacktickCodeTrimsOneSpace() {
        val result = inline("`` `x` ``")
        assertEquals("`x`", result.text)
    }

    @Test
    fun nestedCodeInsideBoldKeepsBothStyles() {
        val result = inline("**Use `x` now**")
        assertEquals("Use x now", result.text)
        val boldSpan = result.spanStyles.firstOrNull { it.item.fontWeight == FontWeight.Bold }
        assertTrue(boldSpan != null)
        assertTrue(result.text.substring(boldSpan!!.start, boldSpan.end) == "Use x now")
        val codeSpan = result.spanStyles.firstOrNull { it.item.fontFamily == FontFamily.Monospace }
        assertTrue(codeSpan != null)
        assertEquals("x", result.text.substring(codeSpan!!.start, codeSpan.end))
    }

    @Test
    fun markdownLinksBecomeLinkAnnotations() {
        val result = inline("See [OpenCode](https://opencode.ai) now")
        assertEquals("See OpenCode now", result.text)
        val links = result.getLinkAnnotations(0, result.length).map { it.item }
        assertEquals(1, links.size)
        assertTrue(links[0] is LinkAnnotation.Url)
        assertEquals("https://opencode.ai", (links[0] as LinkAnnotation.Url).url)
    }

    @Test
    fun unsafeLinkSchemesAreLeftAsPlainText() {
        val raw = "[x](javascript:alert(1))"
        val result = inline(raw)
        assertEquals(raw, result.text)
        assertTrue(result.getLinkAnnotations(0, result.length).isEmpty())
    }

    @Test
    fun angleAndBareUrlsBecomeLinks() {
        val result = inline("Visit <https://opencode.ai/docs> and https://example.com/a.")
        assertEquals("Visit https://opencode.ai/docs and https://example.com/a.", result.text)
        val urls = result.getLinkAnnotations(0, result.length)
            .map { (it.item as LinkAnnotation.Url).url }
        assertEquals(listOf("https://opencode.ai/docs", "https://example.com/a"), urls)
        assertEquals('.', result.text.last())
    }

    @Test
    fun bareUrlTrailingPunctuationIsKeptOutsideLink() {
        val result = inline("(see https://example.com/page), ok")
        val urls = result.getLinkAnnotations(0, result.length).map { (it.item as LinkAnnotation.Url).url }
        assertEquals(listOf("https://example.com/page"), urls)
        assertEquals("(see https://example.com/page), ok", result.text)
    }

    @Test
    fun backslashEscapesPreventFormatting() {
        val result = inline("\\*not italic\\*")
        assertEquals("*not italic*", result.text)
        assertTrue(result.spanStyles.isEmpty())
    }

    @Test
    fun htmlBreakBecomesNewline() {
        assertEquals("line1\nline2", inline("line1<br>line2").text)
        assertEquals("line1\nline2", inline("line1<br/>line2").text)
    }

    @Test
    fun unclosedAndIntrawordMarkersStayLiteral() {
        assertEquals("**bold", inline("**bold").text)
        val intraword = inline("snake_case_name")
        assertEquals("snake_case_name", intraword.text)
        assertTrue(intraword.spanStyles.isEmpty())
    }

    @Test
    fun imageSyntaxRendersAltAsLink() {
        val result = inline("![alt text](https://example.com/cat.png)")
        assertEquals("alt text", result.text)
        val urls = result.getLinkAnnotations(0, result.length).map { (it.item as LinkAnnotation.Url).url }
        assertEquals(listOf("https://example.com/cat.png"), urls)
    }

    @Test
    fun linkInsideBoldKeepsBoth() {
        val result = inline("**[Docs](https://opencode.ai/docs)**")
        assertEquals("Docs", result.text)
        assertTrue(result.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
        assertFalse(result.getLinkAnnotations(0, result.length).isEmpty())
    }
}
