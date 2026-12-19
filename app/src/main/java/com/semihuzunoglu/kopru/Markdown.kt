package com.semihuzunoglu.kopru

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.URLSpan

sealed class Block {
    class Heading(val level: Int, val text: CharSequence) : Block()
    class Paragraph(val text: CharSequence) : Block()
    class Item(val text: CharSequence, val marker: String, val depth: Int) : Block()
    class Code(val lang: String, val code: String) : Block()
    class Quote(val text: CharSequence) : Block()
    class Table(val header: List<CharSequence>, val rows: List<List<CharSequence>>) : Block()
}

/** A small Markdown reader. Turns a reply into separate blocks so each can be read on its own. */
object Markdown {
    // A closing run of # only counts after a space, so "C#" keeps its sign.
    private val heading = Regex("^(#{1,6})\\s+(.*?)(?:\\s+#+)?\\s*$")
    private val rule = Regex("^\\s*([*\\-_])(\\s*\\1){2,}\\s*$")
    private val item = Regex("^(\\s*)([-*+•]|\\d{1,3}[.)])\\s+(.*)$")
    private val fence = Regex("^\\s*(```+|~~~+)\\s*([^`\\s]*).*$")
    private val tableSep = Regex("^\\s*\\|?\\s*:?-{1,}:?\\s*(\\|\\s*:?-{1,}:?\\s*)*\\|?\\s*$")

    fun parse(src: String): List<Block> {
        val lines = src.replace("\r\n", "\n").split("\n")
        val out = mutableListOf<Block>()
        val para = StringBuilder()

        fun flush() {
            if (para.isNotBlank()) out.add(Block.Paragraph(inline(para.toString().trim())))
            para.setLength(0)
        }

        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val f = fence.find(line)
            if (f != null) {
                flush()
                val marker = f.groupValues[1]
                val lang = f.groupValues[2].trim()
                val code = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trim().startsWith(marker.substring(0, 3))) {
                    if (code.isNotEmpty()) code.append('\n')
                    code.append(lines[i])
                    i++
                }
                out.add(Block.Code(lang, code.toString()))
                i++
                continue
            }
            if (line.isBlank()) { flush(); i++; continue }
            val h = heading.find(line)
            if (h != null) {
                flush()
                out.add(Block.Heading(h.groupValues[1].length, inline(h.groupValues[2])))
                i++; continue
            }
            if (rule.matches(line)) { flush(); i++; continue }
            if (line.contains('|') && i + 1 < lines.size && tableSep.matches(lines[i + 1]) && lines[i + 1].contains('-')) {
                flush()
                val header = cells(line)
                val rows = mutableListOf<List<CharSequence>>()
                i += 2
                while (i < lines.size && lines[i].contains('|') && lines[i].isNotBlank()) {
                    rows.add(cells(lines[i]))
                    i++
                }
                out.add(Block.Table(header, rows))
                continue
            }
            val it = item.find(line)?.takeIf { m ->
                // "100. yıl" or "2023. yılda" at the start of a sentence is not a numbered list.
                // A number starts a list only inside a list, as 1, or as a small number after a blank line.
                val mk = m.groupValues[2]
                val n = mk.trimEnd(')', '.').toIntOrNull()
                n == null || out.lastOrNull() is Block.Item && para.isEmpty() || n == 1 || (n <= 9 && para.isEmpty())
            }
            if (it != null) {
                flush()
                val depth = it.groupValues[1].replace("\t", "    ").length / 2
                val m = it.groupValues[2]
                val marker = if (m[0].isDigit()) m.trimEnd(')', '.') + "." else "•"
                val text = StringBuilder(it.groupValues[3])
                i++
                // Lines that continue the same item.
                while (i < lines.size && lines[i].isNotBlank() && lines[i].startsWith("  ") && item.find(lines[i]) == null && fence.find(lines[i]) == null) {
                    text.append('\n').append(lines[i].trim())
                    i++
                }
                out.add(Block.Item(inline(text.toString()), marker, depth))
                continue
            }
            if (line.trimStart().startsWith(">")) {
                flush()
                val q = StringBuilder()
                while (i < lines.size && lines[i].trimStart().startsWith(">")) {
                    if (q.isNotEmpty()) q.append('\n')
                    q.append(lines[i].trimStart().removePrefix(">").removePrefix(" "))
                    i++
                }
                out.add(Block.Quote(inline(q.toString())))
                continue
            }
            if (para.isNotEmpty()) para.append('\n')
            para.append(line.trimEnd())
            i++
        }
        flush()
        return out
    }

    private fun cells(line: String): List<CharSequence> {
        var l = line.trim()
        if (l.startsWith("|")) l = l.substring(1)
        if (l.endsWith("|")) l = l.substring(0, l.length - 1)
        return l.split(Regex("(?<!\\\\)\\|")).map { inline(it.trim().replace("\\|", "|")) }
    }

    /** Bold, italic, code, strike and links, with the marks removed. */
    fun inline(s: String): CharSequence {
        val out = SpannableStringBuilder()
        var i = 0
        val n = s.length
        while (i < n) {
            val c = s[i]
            if (c == '\\' && i + 1 < n && s[i + 1] in "\\`*_{}[]()#+-.!|~>") {
                out.append(s[i + 1]); i += 2; continue
            }
            if (c == '`') {
                val end = s.indexOf('`', i + 1)
                if (end > i + 1) {
                    val st = out.length
                    out.append(s, i + 1, end)
                    out.setSpan(TypefaceSpan("monospace"), st, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    i = end + 1; continue
                }
            }
            if ((s.startsWith("**", i) || s.startsWith("__", i))) {
                val mk = s.substring(i, i + 2)
                val end = s.indexOf(mk, i + 2)
                if (end > i + 2) {
                    val st = out.length
                    out.append(inline(s.substring(i + 2, end)))
                    out.setSpan(StyleSpan(Typeface.BOLD), st, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    i = end + 2; continue
                }
            }
            if (s.startsWith("~~", i)) {
                val end = s.indexOf("~~", i + 2)
                if (end > i + 2) {
                    val st = out.length
                    out.append(inline(s.substring(i + 2, end)))
                    out.setSpan(StrikethroughSpan(), st, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    i = end + 2; continue
                }
            }
            if ((c == '*' || c == '_') && i + 1 < n && !s[i + 1].isWhitespace()) {
                val prevOk = c == '*' || i == 0 || !s[i - 1].isLetterOrDigit()
                if (prevOk) {
                    var end = i + 1
                    var found = -1
                    while (end < n) {
                        if (s[end] == c && !s[end - 1].isWhitespace() && (end + 1 >= n || s[end + 1] != c) &&
                            (c == '*' || end + 1 >= n || !s[end + 1].isLetterOrDigit())
                        ) { found = end; break }
                        end++
                    }
                    if (found > i + 1) {
                        val st = out.length
                        out.append(inline(s.substring(i + 1, found)))
                        out.setSpan(StyleSpan(Typeface.ITALIC), st, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        i = found + 1; continue
                    }
                }
            }
            if (c == '[') {
                val close = s.indexOf("](", i + 1)
                val end = if (close > 0) s.indexOf(')', close + 2) else -1
                if (close > i && end > close) {
                    val url = s.substring(close + 2, end).trim().substringBefore(' ')
                    val st = out.length
                    out.append(inline(s.substring(i + 1, close)))
                    if (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("mailto:")) {
                        out.setSpan(URLSpan(url), st, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    i = end + 1; continue
                }
            }
            out.append(c)
            i++
        }
        autoLink(out)
        return out
    }

    private val bareUrl = Regex("https?://[^\\s<>()\\[\\]\"']+[^\\s<>()\\[\\]\"'.,;:!?]")

    /** Web addresses written without Markdown become real links too, so they show in the reader's links menu. */
    private fun autoLink(sb: SpannableStringBuilder) {
        bareUrl.findAll(sb).forEach { m ->
            val s = m.range.first
            val e = m.range.last + 1
            if (sb.getSpans(s, e, URLSpan::class.java).isEmpty()) {
                sb.setSpan(URLSpan(m.value), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }

    /** Plain text without Markdown marks, for copying and reading aloud. */
    fun plain(src: String): String = parse(src).joinToString("\n\n") { plainBlock(it) }

    fun plainBlock(b: Block): String = when (b) {
        is Block.Heading -> b.text.toString()
        is Block.Paragraph -> b.text.toString()
        is Block.Item -> "  ".repeat(b.depth) + b.marker + " " + b.text
        is Block.Code -> b.code
        is Block.Quote -> b.text.toString()
        is Block.Table -> (listOf(b.header) + b.rows).joinToString("\n") { r -> r.joinToString(" | ") }
    }

    private val extensions = mapOf(
        "kotlin" to "kt", "kt" to "kt", "java" to "java", "python" to "py", "py" to "py", "javascript" to "js", "js" to "js",
        "typescript" to "ts", "ts" to "ts", "tsx" to "tsx", "jsx" to "jsx", "html" to "html", "css" to "css", "scss" to "scss",
        "json" to "json", "xml" to "xml", "yaml" to "yaml", "yml" to "yml", "bash" to "sh", "sh" to "sh", "shell" to "sh",
        "zsh" to "sh", "powershell" to "ps1", "ps1" to "ps1", "bat" to "bat", "batch" to "bat", "c" to "c", "cpp" to "cpp",
        "c++" to "cpp", "csharp" to "cs", "cs" to "cs", "go" to "go", "golang" to "go", "rust" to "rs", "rs" to "rs",
        "swift" to "swift", "php" to "php", "ruby" to "rb", "rb" to "rb", "sql" to "sql", "dart" to "dart", "lua" to "lua",
        "r" to "r", "perl" to "pl", "markdown" to "md", "md" to "md", "gradle" to "gradle", "groovy" to "groovy",
        "toml" to "toml", "ini" to "ini", "dockerfile" to "Dockerfile", "makefile" to "mk", "csv" to "csv", "text" to "txt",
        "txt" to "txt", "plaintext" to "txt", "svg" to "svg", "vue" to "vue", "scala" to "scala", "haskell" to "hs",
        "angelscript" to "as", "nvgt" to "nvgt", "properties" to "properties", "diff" to "diff", "latex" to "tex", "tex" to "tex"
    )

    fun extension(lang: String): String = extensions[lang.lowercase()] ?: if (lang.isBlank()) "txt" else lang.lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "txt" }
}
