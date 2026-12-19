package com.semihuzunoglu.kopru

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout

/**
 * About and Privacy pages. The text is split into headings, paragraphs and list items,
 * each its own item, so a screen reader never reads the whole page as one block.
 */
class TextPageActivity : BaseActivity() {
    companion object {
        private const val EXTRA_PAGE = "page"

        fun open(c: Context, page: String) {
            c.startActivity(Intent(c, TextPageActivity::class.java).putExtra(EXTRA_PAGE, page))
        }

        fun load(c: Context, base: String): String {
            val lang = Text.uiLang(c)
            return try {
                c.assets.open("$base.$lang.txt").bufferedReader(Charsets.UTF_8).use { it.readText() }
            } catch (e: Exception) {
                ""
            }
        }

        /** Adds one piece of page text: "## " is a heading, "- " a list item, anything else a paragraph. */
        fun addBlock(c: Context, into: LinearLayout, block: String) {
            val b = block.trim()
            if (b.isEmpty()) return
            when {
                b.startsWith("## ") -> into.addView(Ui.heading(c, b.removePrefix("## ").trim(), 2))
                b.startsWith("### ") -> into.addView(Ui.heading(c, b.removePrefix("### ").trim(), 3))
                b.lines().all { it.trim().startsWith("- ") } -> b.lines().forEach { line ->
                    val t = line.trim().removePrefix("- ").trim()
                    into.addView(Ui.text(c, "•  $t").apply {
                        contentDescription = Text.span(t, c = c)
                        setPadding(c.dp(16), c.dp(3), c.dp(4), c.dp(3))
                    })
                }
                else -> into.addView(Ui.text(c, b.lines().joinToString(" ") { it.trim() }))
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
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = intent.getStringExtra(EXTRA_PAGE) ?: "about"
        val titleId = if (page == "privacy") R.string.privacy else R.string.about
        screenTitle(titleId)
        val body = scrollPage().second
        val text = load(this, page)
        val parts = blocks(text)
        parts.forEachIndexed { i, b ->
            if (i == 0 && b.startsWith("# ")) body.addView(Ui.heading(this, b.removePrefix("# ").trim(), 1))
            else addBlock(this, body, b)
        }
        if (page == "about") body.addView(Ui.text(this, str(R.string.version_line, BuildConfig.VERSION_NAME), 15f))
    }
}
