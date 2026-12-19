package com.opencodego.chat.ui.markdown

enum class TableAlign { LEFT, CENTER, RIGHT }

data class ListItem(
    val text: String,
    val level: Int = 0,
    val checked: Boolean? = null
)

sealed interface MarkdownBlock {
    data class Paragraph(val text: String) : MarkdownBlock
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Code(val language: String?, val code: String, val fileName: String? = null) : MarkdownBlock
    data class BulletList(val items: List<ListItem>) : MarkdownBlock
    data class OrderedList(val start: Int, val items: List<ListItem>) : MarkdownBlock
    data class Quote(val text: String) : MarkdownBlock
    data class Table(
        val headers: List<String>,
        val alignments: List<TableAlign>,
        val rows: List<List<String>>
    ) : MarkdownBlock

    data object Divider : MarkdownBlock
}

/**
 * A lightweight, dependency-free Markdown block parser tuned for chat responses.
 * Supports headings, fenced code, lists (including task lists), quotes, tables, dividers
 * and paragraphs. Inline formatting is handled by the Compose renderer.
 */
object MarkdownParser {

    private val bulletRegex = Regex("^(\\s*)[-*+]\\s+(.*)$")
    private val orderedRegex = Regex("^(\\s*)(\\d{1,9})[.)]\\s+(.*)$")
    private val headingRegex = Regex("^(#{1,6})(?:\\s+(.*))?$")
    private val fenceRegex = Regex("^(`{3,}|~{3,})\\s*(.*)$")
    private val fenceAttrRegex = Regex("""(?:title|filename|file)=(?:"([^"]+)"|'([^']+)'|(\S+))""", RegexOption.IGNORE_CASE)
    private val codeFileTokenRegex = Regex("""^[\w.\-]+\.[A-Za-z0-9]{1,8}$""")
    private val delimiterCellRegex = Regex("^:?-+:?$")

    fun parse(markdown: String): List<MarkdownBlock> {
        val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val blocks = mutableListOf<MarkdownBlock>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            if (trimmed.isEmpty()) {
                i++
                continue
            }

            // Fenced code block
            val fenceMatch = fenceRegex.matchEntire(line.trimStart())
            if (fenceMatch != null) {
                val fence = fenceMatch.groupValues[1]
                val fenceChar = fence[0]
                val (language, fileName) = parseFenceInfo(fenceMatch.groupValues[2])
                val codeLines = mutableListOf<String>()
                i++
                while (i < lines.size) {
                    val candidate = lines[i].trim()
                    if (candidate.length >= fence.length && candidate.all { it == fenceChar }) {
                        i++
                        break
                    }
                    codeLines += lines[i]
                    i++
                }
                blocks += MarkdownBlock.Code(language, codeLines.joinToString("\n"), fileName)
                continue
            }

            // ATX heading
            val headingMatch = headingRegex.matchEntire(line.trimStart())
            if (headingMatch != null) {
                val level = headingMatch.groupValues[1].length
                val text = headingMatch.groupValues[2].trim().trimEnd('#').trim()
                if (text.isNotEmpty()) blocks += MarkdownBlock.Heading(level, text)
                i++
                continue
            }

            // Horizontal rule
            if (isDivider(trimmed)) {
                blocks += MarkdownBlock.Divider
                i++
                continue
            }

            // Blockquote
            if (trimmed.startsWith(">")) {
                val quoteLines = mutableListOf<String>()
                while (i < lines.size && lines[i].trimStart().startsWith(">")) {
                    val raw = lines[i].trimStart().removePrefix(">")
                    quoteLines += raw.removePrefix(" ").trimEnd()
                    i++
                }
                blocks += MarkdownBlock.Quote(quoteLines.joinToString("\n").trim())
                continue
            }

            // Table: header line followed by a delimiter row
            if (i + 1 < lines.size && line.contains('|')) {
                val headers = splitTableRow(line)
                val delimiterCells = splitTableRow(lines[i + 1])
                if (headers.isNotEmpty() && delimiterCells.size == headers.size &&
                    delimiterCells.all { delimiterCellRegex.matches(it.trim()) }
                ) {
                    val alignments = delimiterCells.map { cell ->
                        val c = cell.trim()
                        when {
                            c.startsWith(":") && c.endsWith(":") -> TableAlign.CENTER
                            c.endsWith(":") -> TableAlign.RIGHT
                            else -> TableAlign.LEFT
                        }
                    }
                    i += 2
                    val rows = mutableListOf<List<String>>()
                    while (i < lines.size) {
                        val rowLine = lines[i]
                        if (rowLine.isBlank() || !rowLine.contains('|')) break
                        val cells = splitTableRow(rowLine)
                        rows += List(headers.size) { index -> cells.getOrElse(index) { "" } }
                        i++
                    }
                    blocks += MarkdownBlock.Table(headers, alignments, rows)
                    continue
                }
            }

            // Unordered list
            val bulletMatch = bulletRegex.matchEntire(line)
            if (bulletMatch != null) {
                val items = mutableListOf<ListItem>()
                while (i < lines.size) {
                    val match = bulletRegex.matchEntire(lines[i]) ?: break
                    val indent = indentWidth(match.groupValues[1])
                    val text = match.groupValues[2]
                    val (checked, remaining) = extractCheckbox(text)
                    items += ListItem(text = remaining, level = (indent / 2).coerceAtMost(8), checked = checked)
                    i++
                    // Consume indented continuation lines.
                    while (i < lines.size && lines[i].isNotBlank() &&
                        lines[i].first().isWhitespace() &&
                        bulletRegex.matchEntire(lines[i]) == null &&
                        orderedRegex.matchEntire(lines[i]) == null
                    ) {
                        val last = items.last()
                        items[items.lastIndex] = last.copy(text = last.text + "\n" + lines[i].trim())
                        i++
                    }
                    // Tolerate blank lines between items, but stop at any other block.
                    if (i < lines.size && lines[i].isBlank()) {
                        if (i + 1 < lines.size && bulletRegex.matches(lines[i + 1])) {
                            i++
                        } else {
                            break
                        }
                    }
                }
                if (items.isNotEmpty()) blocks += MarkdownBlock.BulletList(items)
                continue
            }

            // Ordered list
            val orderedMatch = orderedRegex.matchEntire(line)
            if (orderedMatch != null) {
                val start = orderedMatch.groupValues[2].toIntOrNull() ?: 1
                val items = mutableListOf<ListItem>()
                while (i < lines.size) {
                    val match = orderedRegex.matchEntire(lines[i]) ?: break
                    val indent = indentWidth(match.groupValues[1])
                    val (checked, remaining) = extractCheckbox(match.groupValues[3])
                    items += ListItem(text = remaining, level = (indent / 2).coerceAtMost(8), checked = checked)
                    i++
                    while (i < lines.size && lines[i].isNotBlank() &&
                        lines[i].first().isWhitespace() &&
                        orderedRegex.matchEntire(lines[i]) == null &&
                        bulletRegex.matchEntire(lines[i]) == null
                    ) {
                        val last = items.last()
                        items[items.lastIndex] = last.copy(text = last.text + "\n" + lines[i].trim())
                        i++
                    }
                    if (i < lines.size && lines[i].isBlank()) {
                        if (i + 1 < lines.size && orderedRegex.matches(lines[i + 1])) {
                            i++
                        } else {
                            break
                        }
                    }
                }
                if (items.isNotEmpty()) blocks += MarkdownBlock.OrderedList(start, items)
                continue
            }

            // Paragraph: collect until the next blank line or block element.
            val paragraphLines = mutableListOf<String>()
            while (i < lines.size) {
                val current = lines[i]
                if (current.isBlank()) break
                if (paragraphLines.isNotEmpty() && startsBlock(lines, i)) break
                paragraphLines += current.trimEnd()
                i++
            }
            val paragraph = paragraphLines.joinToString("\n").trim()
            if (paragraph.isNotEmpty()) blocks += MarkdownBlock.Paragraph(paragraph)
        }
        return blocks
    }

    private fun parseFenceInfo(rawInfo: String): Pair<String?, String?> {
        val info = rawInfo.trim()
        if (info.isEmpty()) return null to null
        val attrMatch = fenceAttrRegex.find(info)
        val explicitAttr = attrMatch?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }
        val remaining = if (attrMatch != null) info.replace(attrMatch.value, " ").trim() else info
        val tokens = remaining.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) {
            return null to explicitAttr?.let { sanitizeExplicitFileName(it, null) }
        }
        val first = tokens.first()
        val language: String?
        val rest: List<String>
        if (looksLikeFileName(first)) {
            language = codeExtensionForLanguage(first.substringAfterLast('.', "")) ?: first.substringAfterLast('.', "").lowercase()
            rest = tokens.drop(1)
        } else {
            language = first.trim('`').takeIf { it.isNotEmpty() }
            rest = tokens.drop(1)
        }
        val candidate = explicitAttr
            ?: rest.firstOrNull { looksLikeFileName(it) && !it.startsWith("title=", true) && !it.startsWith("filename=", true) }
            ?: first.takeIf { looksLikeFileName(it) }
        return language to candidate?.let { sanitizeExplicitFileName(it, language) }
    }

    private fun looksLikeFileName(token: String): Boolean =
        !token.contains('=') && codeFileTokenRegex.matches(token) && !token.startsWith(".")

    private fun sanitizeExplicitFileName(raw: String, language: String?): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\')
            .filterNot { it.isISOControl() || it in "<>:\"|?*" }
            .trim()
            .trimEnd('.')
            .take(100)
        if (base.isEmpty()) return suggestedFileName(language, null)
        if (!base.contains('.')) {
            val ext = codeExtensionForLanguage(language)
            if (ext != null) return "$base.$ext"
        }
        return base
    }

    /** Picks a safe download filename for a fenced code block. */
    fun suggestedFileName(language: String?, explicitFileName: String? = null): String {
        if (!explicitFileName.isNullOrBlank()) return sanitizeExplicitFileName(explicitFileName, language)
        val ext = codeExtensionForLanguage(language)
        return if (ext != null) "code.$ext" else "snippet.txt"
    }

    private fun codeExtensionForLanguage(language: String?): String? {
        val key = language?.trim()?.trimStart('.')?.lowercase() ?: return null
        if (key.isEmpty()) return null
        return CODE_EXTENSIONS[key] ?: if (key.matches(Regex("[a-z0-9]{1,8}"))) key else null
    }

    private val CODE_EXTENSIONS = mapOf(
        "kotlin" to "kt", "kt" to "kt", "kts" to "kts",
        "python" to "py", "py" to "py",
        "javascript" to "js", "js" to "js", "mjs" to "mjs", "cjs" to "cjs",
        "typescript" to "ts", "ts" to "ts", "tsx" to "tsx", "jsx" to "jsx",
        "json" to "json", "jsonl" to "jsonl",
        "html" to "html", "htm" to "html", "css" to "css", "scss" to "scss", "sass" to "sass", "less" to "less",
        "bash" to "sh", "sh" to "sh", "shell" to "sh", "zsh" to "sh", "fish" to "sh",
        "powershell" to "ps1", "ps1" to "ps1", "bat" to "bat", "cmd" to "cmd",
        "java" to "java", "c" to "c", "h" to "h", "cpp" to "cpp", "c++" to "cpp", "cc" to "cpp",
        "csharp" to "cs", "c#" to "cs", "cs" to "cs",
        "go" to "go", "golang" to "go", "rust" to "rs", "rs" to "rs",
        "ruby" to "rb", "rb" to "rb", "php" to "php", "swift" to "swift",
        "sql" to "sql", "yaml" to "yml", "yml" to "yml", "toml" to "toml",
        "xml" to "xml", "markdown" to "md", "md" to "md",
        "text" to "txt", "txt" to "txt", "plaintext" to "txt", "console" to "txt",
        "diff" to "diff", "patch" to "patch",
        "gradle" to "gradle", "groovy" to "groovy", "dart" to "dart", "lua" to "lua",
        "r" to "r", "scala" to "scala", "vue" to "vue", "svelte" to "svelte",
        "ini" to "ini", "cfg" to "ini", "csv" to "csv", "tsv" to "tsv",
        "graphql" to "graphql", "gql" to "graphql", "proto" to "proto"
    )

    private fun startsBlock(lines: List<String>, index: Int): Boolean {
        val line = lines[index]
        val trimmedStart = line.trimStart()
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return true
        if (fenceRegex.matches(trimmedStart)) return true
        if (headingRegex.matches(trimmedStart)) return true
        if (isDivider(trimmed)) return true
        if (trimmed.startsWith(">")) return true
        if (bulletRegex.matches(line) || orderedRegex.matches(line)) return true
        if (line.contains('|') && index + 1 < lines.size) {
            val headers = splitTableRow(line)
            val delimiterCells = splitTableRow(lines[index + 1])
            if (headers.isNotEmpty() && delimiterCells.size == headers.size &&
                delimiterCells.all { delimiterCellRegex.matches(it.trim()) }
            ) return true
        }
        return false
    }

    private fun isDivider(trimmed: String): Boolean {
        val compact = trimmed.replace(" ", "").replace("\t", "")
        if (compact.length < 3) return false
        return compact.all { it == '-' } || compact.all { it == '*' } || compact.all { it == '_' }
    }

    private fun extractCheckbox(text: String): Pair<Boolean?, String> {
        return when {
            text.startsWith("[ ] ") -> false to text.substring(4)
            text.startsWith("[x] ", ignoreCase = true) -> true to text.substring(4)
            else -> null to text
        }
    }

    private fun indentWidth(whitespace: String): Int {
        var width = 0
        for (ch in whitespace) width += if (ch == '\t') 4 else 1
        return width
    }

    internal fun splitTableRow(line: String): List<String> {
        var raw = line.trim()
        if (raw.startsWith("|")) raw = raw.substring(1)
        if (raw.endsWith("|") && !raw.endsWith("\\|")) raw = raw.dropLast(1)

        val cells = mutableListOf<String>()
        val current = StringBuilder()
        var escaped = false
        for (ch in raw) {
            if (escaped) {
                if (ch != '|') current.append('\\')
                current.append(ch)
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else if (ch == '|') {
                cells += current.toString().trim()
                current.setLength(0)
            } else {
                current.append(ch)
            }
        }
        if (escaped) current.append('\\')
        cells += current.toString().trim()
        return cells
    }
}
