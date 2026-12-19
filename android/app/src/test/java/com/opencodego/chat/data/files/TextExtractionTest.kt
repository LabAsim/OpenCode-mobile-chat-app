package com.opencodego.chat.data.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextExtractionTest {

    @Test
    fun docxXmlExtractsParagraphsBreaksTabsAndEntities() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p><w:r><w:t>Hello &amp; welcome</w:t></w:r></w:p>
                <w:p><w:r><w:t>Line A</w:t><w:br/><w:t>Line B</w:t><w:tab/><w:t>Tabbed</w:t></w:r></w:p>
                <w:p><w:r><w:t>Quote: &quot;hi&quot; &lt;ok&gt; &#x1F600;</w:t></w:r></w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        val text = docxXmlToText(xml)
        assertEquals("Hello & welcome\nLine A\nLine B\tTabbed\nQuote: \"hi\" <ok> \uD83D\uDE00", text)
    }

    @Test
    fun unescapeXmlHandlesNamedAndInvalidNumericEntities() {
        assertEquals("a < b & c > d \"e\" 'f'", unescapeXml("a &lt; b &amp; c &gt; d &quot;e&quot; &apos;f&apos;"))
        assertEquals("A", unescapeXml("&#65;"))
        assertEquals("\uD83D\uDE00", unescapeXml("&#x1F600;"))
        assertEquals("&#xZZ;", unescapeXml("&#xZZ;"))
    }

    @Test
    fun decodeTextBytesHonoursUtf8BomAndStripsNulls() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val body = "héllo\u0000world".toByteArray(Charsets.UTF_8)
        assertEquals("héllo world".replace(" ", ""), decodeTextBytes(bom + body))
    }

    @Test
    fun decodeTextBytesHonoursUtf16Boms() {
        val le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "Hello LE".toByteArray(Charsets.UTF_16LE)
        val be = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + "Hello BE".toByteArray(Charsets.UTF_16BE)
        assertEquals("Hello LE", decodeTextBytes(le))
        assertEquals("Hello BE", decodeTextBytes(be))
    }

    @Test
    fun limitExtractedCharsLeavesShortTextAlone() {
        assertEquals("short", limitExtractedChars("short", 20))
        assertEquals("exact", limitExtractedChars("exact", 5))
    }

    @Test
    fun limitExtractedCharsTruncatesAndDoesNotSplitSurrogatePairs() {
        val text = "a".repeat(9) + "\uD83D\uDE00" + "b".repeat(10)
        val limited = limitExtractedChars(text, 10)
        assertTrue(limited.startsWith("aaaaaaaaa\n\n[… truncated"))
        assertFalse(limited.contains("\uD83D"))
        assertTrue(limited.contains("longer than 10 characters"))
    }

    @Test
    fun limitExtractedCharsTruncatesNormalText() {
        val limited = limitExtractedChars("abcdefghij", 4)
        assertEquals("abcd\n\n[… truncated: file is longer than 4 characters]", limited)
    }
}
