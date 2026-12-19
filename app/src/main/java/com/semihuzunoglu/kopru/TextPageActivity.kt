package com.semihuzunoglu.kopru

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * About and Privacy pages. The text is split into headings, paragraphs and list items, each its
 * own row, so a screen reader never reads the whole page as one block. The text is read and
 * prepared in the background; only the visible rows are drawn.
 */
class TextPageActivity : BaseActivity() {
    companion object {
        private const val EXTRA_PAGE = "page"

        fun intent(c: Context, page: String): Intent = Intent(c, TextPageActivity::class.java).putExtra(EXTRA_PAGE, page)

        fun open(c: Context, page: String) {
            c.startActivity(intent(c, page))
        }

        fun load(c: Context, base: String): String {
            val lang = Text.uiLang(c)
            return try {
                c.assets.open("$base.$lang.txt").bufferedReader(Charsets.UTF_8).use { it.readText() }
            } catch (e: Exception) {
                ""
            }
        }

        /** Splits text into blocks: blank lines, headings and list items start a new block. */
        fun blocks(text: String): List<String> {
            val out = mutableListOf<String>()
            val cur = StringBuilder()
            fun flush() { if (cur.isNotBlank()) out.add(cur.toString()); cur.setLength(0) }
            text.replace("\r\n", "\n").lines().forEach { line ->
                val t = line.trim()
                when {
                    t.isEmpty() -> flush()
                    t.startsWith("#") -> { flush(); out.add(t) }
                    t.startsWith("- ") -> {
                        if (cur.isNotEmpty() && !cur.trimStart().startsWith("- ")) flush()
                        if (cur.isNotEmpty()) cur.append('\n')
                        cur.append(t)
                    }
                    else -> {
                        if (cur.trimStart().startsWith("- ")) flush()
                        if (cur.isNotEmpty()) cur.append('\n')
                        cur.append(t)
                    }
                }
            }
            flush()
            return out
        }

        /** Turns one block into rows. [prefix] keeps row keys unique across sections. */
        fun rows(c: Context, prefix: String, index: Int, block: String): List<Row> {
            val b = block.trim()
            val key = "$prefix:$index"
            return when {
                b.startsWith("# ") -> listOf(Row.heading(key, Text.span(b.removePrefix("# ").trim(), c = c), 1))
                b.startsWith("## ") -> listOf(Row.heading(key, Text.span(b.removePrefix("## ").trim(), c = c), 2))
                b.startsWith("### ") -> listOf(Row.heading(key, Text.span(b.removePrefix("### ").trim(), c = c), 3))
                b.lines().all { it.trim().startsWith("- ") } -> b.lines().mapIndexed { i, line ->
                    val t = line.trim().removePrefix("- ").trim()
                    Row.bullet("$key:$i", Text.span("•  $t", c = c), Text.span(t, c = c))
                }
                else -> listOf(Row.text(key, Text.span(b.lines().joinToString(" ") { it.trim() }, c = c)))
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = intent.getStringExtra(EXTRA_PAGE) ?: "about"
        screenTitle(if (page == "privacy") R.string.privacy else R.string.about)
        val adapter = rowsPage()
        lifecycleScope.launch {
            val rows = withContext(Dispatchers.Default) {
                val list = mutableListOf<Row>()
                blocks(load(this@TextPageActivity, page)).forEachIndexed { i, b -> list.addAll(rows(this@TextPageActivity, page, i, b)) }
                list
            }
            adapter.submitList(rows)
        }
    }
}
