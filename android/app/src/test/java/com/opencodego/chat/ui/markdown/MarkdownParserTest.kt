package com.opencodego.chat.ui.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {

    @Test
    fun emptyInputProducesNoBlocks() {
        assertTrue(MarkdownParser.parse("").isEmpty())
        assertTrue(MarkdownParser.parse("   \n\n  \n").isEmpty())
    }

    @Test
    fun headingsAndParagraphs() {
        val blocks = MarkdownParser.parse("# Title\n\nHello **world**\nthis continues\n\nSecond paragraph.")
        assertEquals(
            listOf(
                MarkdownBlock.Heading(1, "Title"),
                MarkdownBlock.Paragraph("Hello **world**\nthis continues"),
                MarkdownBlock.Paragraph("Second paragraph.")
            ),
            blocks
        )
    }

    @Test
    fun headingLevelsAndTrailingHashes() {
        val blocks = MarkdownParser.parse("## Second ##\n###### Sixth\n#NotAHeading")
        assertEquals(MarkdownBlock.Heading(2, "Second"), blocks[0])
        assertEquals(MarkdownBlock.Heading(6, "Sixth"), blocks[1])
        assertEquals(MarkdownBlock.Paragraph("#NotAHeading"), blocks[2])
    }

    @Test
    fun fencedCodeBlockPreservesWhitespaceAndLanguage() {
        val markdown = "Here:\n\n```kotlin\nfun main() {\n  println(\"hi\")\n}\n```\n\nDone."
        val blocks = MarkdownParser.parse(markdown)
        assertEquals(3, blocks.size)
        assertEquals(MarkdownBlock.Paragraph("Here:"), blocks[0])
        val code = blocks[1] as MarkdownBlock.Code
        assertEquals("kotlin", code.language)
        assertEquals("fun main() {\n  println(\"hi\")\n}", code.code)
        assertEquals(MarkdownBlock.Paragraph("Done."), blocks[2])
    }

    @Test
    fun unclosedFenceConsumesRestAsCode() {
        val blocks = MarkdownParser.parse("```python\nprint('hello')\n\nprint('still code')")
        assertEquals(1, blocks.size)
        val code = blocks[0] as MarkdownBlock.Code
        assertEquals("python", code.language)
        assertEquals("print('hello')\n\nprint('still code')", code.code)
    }

    @Test
    fun tildeFenceAndLongerClosingFence() {
        val blocks = MarkdownParser.parse("~~~js\nconst a = 1;\n````\nconst b = 2;\n~~~~\nAfter")
        assertEquals(2, blocks.size)
        val code = blocks[0] as MarkdownBlock.Code
        assertEquals("js", code.language)
        assertTrue(code.code.contains("const a = 1;"))
        assertTrue(code.code.contains("````"))
        assertTrue(code.code.contains("const b = 2;"))
        assertEquals(MarkdownBlock.Paragraph("After"), blocks[1])
    }

    @Test
    fun unorderedListWithNestingAndTasks() {
        val blocks = MarkdownParser.parse("- One\n- Two\n  - Nested\n- [x] Done\n- [ ] Todo\n\nAfter")
        assertEquals(2, blocks.size)
        val list = blocks[0] as MarkdownBlock.BulletList
        assertEquals(
            listOf(
                ListItem("One", 0, null),
                ListItem("Two", 0, null),
                ListItem("Nested", 1, null),
                ListItem("Done", 0, true),
                ListItem("Todo", 0, false)
            ),
            list.items
        )
        assertEquals(MarkdownBlock.Paragraph("After"), blocks[1])
    }

    @Test
    fun orderedListKeepsStartNumberAndContinuation() {
        val blocks = MarkdownParser.parse("3. Third\n4. Fourth\n   continued line\n\n5. Still in the list because the marker type matches")
        assertEquals(1, blocks.size)
        val list = blocks[0] as MarkdownBlock.OrderedList
        assertEquals(3, list.start)
        assertEquals(3, list.items.size)
        assertEquals("Third", list.items[0].text)
        assertEquals("Fourth\ncontinued line", list.items[1].text)
        assertEquals("Still in the list because the marker type matches", list.items[2].text)
    }

    @Test
    fun orderedListEndsWhenAnotherBlockStarts() {
        val blocks = MarkdownParser.parse("1. First\n2. Second\n\nA paragraph.")
        assertEquals(2, blocks.size)
        assertEquals(2, (blocks[0] as MarkdownBlock.OrderedList).items.size)
        assertEquals(MarkdownBlock.Paragraph("A paragraph."), blocks[1])
    }

    @Test
    fun asteriskBulletsAndOrderedParens() {
        val blocks = MarkdownParser.parse("* Alpha\n* Beta\n\n1) First\n2) Second")
        val bullets = blocks[0] as MarkdownBlock.BulletList
        assertEquals(listOf("Alpha", "Beta"), bullets.items.map { it.text })
        val ordered = blocks[1] as MarkdownBlock.OrderedList
        assertEquals(1, ordered.start)
        assertEquals(listOf("First", "Second"), ordered.items.map { it.text })
    }

    @Test
    fun blockquotesAreCollectedAndStripped() {
        val blocks = MarkdownParser.parse("> First line\n> Second line\n\nOutside")
        assertEquals(2, blocks.size)
        assertEquals(MarkdownBlock.Quote("First line\nSecond line"), blocks[0])
        assertEquals(MarkdownBlock.Paragraph("Outside"), blocks[1])
    }

    @Test
    fun tableParsesAlignmentsRowsAndEscapedPipes() {
        val markdown = """
            | Name | Score | Note |
            |:-----|:-----:|-----:|
            | Alice | 10 | a \| b |
            | Bob | 9 | ok |
        """.trimIndent()
        val blocks = MarkdownParser.parse(markdown)
        assertEquals(1, blocks.size)
        val table = blocks[0] as MarkdownBlock.Table
        assertEquals(listOf("Name", "Score", "Note"), table.headers)
        assertEquals(listOf(TableAlign.LEFT, TableAlign.CENTER, TableAlign.RIGHT), table.alignments)
        assertEquals(2, table.rows.size)
        assertEquals(listOf("Alice", "10", "a | b"), table.rows[0])
        assertEquals(listOf("Bob", "9", "ok"), table.rows[1])
    }

    @Test
    fun tableWithoutOuterPipesAndRaggedRows() {
        val blocks = MarkdownParser.parse("A | B\n--- | ---\n1 | 2\nonly-one |\n")
        assertEquals(1, blocks.size)
        val table = blocks[0] as MarkdownBlock.Table
        assertEquals(listOf("A", "B"), table.headers)
        assertEquals(listOf(TableAlign.LEFT, TableAlign.LEFT), table.alignments)
        assertEquals(listOf(listOf("1", "2"), listOf("only-one", "")), table.rows)
    }

    @Test
    fun dividersAreRecognised() {
        val blocks = MarkdownParser.parse("Above\n\n---\n\n***\n\n___\n\nBelow")
        assertEquals(
            listOf(
                MarkdownBlock.Paragraph("Above"),
                MarkdownBlock.Divider,
                MarkdownBlock.Divider,
                MarkdownBlock.Divider,
                MarkdownBlock.Paragraph("Below")
            ),
            blocks
        )
    }

    @Test
    fun paragraphStopsBeforeBlocks() {
        val markdown = "Intro line\ncontinues here\n## Heading\n- item\n1. one\n> quote\n```\ncode\n```\nAfter"
        val blocks = MarkdownParser.parse(markdown)
        assertEquals(MarkdownBlock.Paragraph("Intro line\ncontinues here"), blocks[0])
        assertEquals(MarkdownBlock.Heading(2, "Heading"), blocks[1])
        assertTrue(blocks[2] is MarkdownBlock.BulletList)
        assertTrue(blocks[3] is MarkdownBlock.OrderedList)
        assertTrue(blocks[4] is MarkdownBlock.Quote)
        assertTrue(blocks[5] is MarkdownBlock.Code)
        assertEquals(MarkdownBlock.Paragraph("After"), blocks[6])
    }

    @Test
    fun crlfIsNormalisedAndTableStopsAtBlankLine() {
        val blocks = MarkdownParser.parse("| A | B |\r\n| --- | --- |\r\n| 1 | 2 |\r\n\r\nText after")
        assertEquals(2, blocks.size)
        assertTrue(blocks[0] is MarkdownBlock.Table)
        assertEquals(MarkdownBlock.Paragraph("Text after"), blocks[1])
    }

    @Test
    fun splitTableRowHandlesOuterPipesAndEscapes() {
        assertEquals(listOf("a", "b | c"), MarkdownParser.splitTableRow("| a | b \\| c |"))
        assertEquals(listOf("A", "B"), MarkdownParser.splitTableRow("A | B"))
        assertEquals(listOf(""), MarkdownParser.splitTableRow(""))
    }
}
