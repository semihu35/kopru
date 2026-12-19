package com.semihuzunoglu.kopru

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout

/**
 * About, Privacy and each Help topic. The page is built in one piece: every heading, paragraph
 * and list item is its own line for the screen reader, and all of them exist from the start, so
 * moving through the page never waits.
 */
class TextActivity : BaseActivity() {
    companion object {
        const val ABOUT = "hakkinda.txt"
        const val PRIVACY = "gizlilik.txt"
        const val HELP = "yardim.txt"
        private const val EXTRA_FILE = "file"
        private const val EXTRA_SECTION = "section"

        fun intent(c: Context, file: String, section: String? = null): Intent =
            Intent(c, TextActivity::class.java).putExtra(EXTRA_FILE, file).putExtra(EXTRA_SECTION, section)

        fun load(c: Context, file: String): String = try {
            c.assets.open(file).bufferedReader(Charsets.UTF_8).use { it.readText() }
                .replace("{surum}", BuildConfig.VERSION_NAME)
        } catch (e: Exception) {
            ""
        }

        /** Adds the text's lines to a page: "#" and "##" lines become headings, "- " lines list items. */
        fun fill(c: Context, box: LinearLayout, lines: List<String>) {
            for (raw in lines) {
                val l = raw.trim()
                when {
                    l.isEmpty() -> {}
                    l.startsWith("## ") -> box.addV(c.makeHeading(l.substring(3), 19f), 18)
                    l.startsWith("# ") -> box.addV(c.makeHeading(l.substring(2), 22f), 18)
                    l.startsWith("- ") -> {
                        val t = l.substring(2)
                        val v = c.makeText("•  $t", 16f)
                        v.contentDescription = t
                        v.setPadding(c.dp(12), 0, 0, 0)
                        box.addV(v, 6)
                    }
                    else -> box.addV(c.makeText(l, 16f), 10)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val file = intent.getStringExtra(EXTRA_FILE) ?: ABOUT
        val section = intent.getStringExtra(EXTRA_SECTION)
        val title = when {
            section != null -> section
            file == PRIVACY -> "Gizlilik politikası"
            file == HELP -> "Yardım"
            else -> "Hakkında"
        }
        val b = page(title)
        val text = load(this, file)
        if (text.isEmpty()) {
            b.addV(makeText("Metin yüklenemedi.", 16f), 16)
            return
        }
        val lines = text.lines()
        if (section == null) {
            // The first line is the page's own title, which the window title already says.
            fill(this, b, lines.dropWhile { it.isBlank() }.drop(1))
        } else {
            val start = lines.indexOfFirst { it.trim() == "# $section" }
            if (start < 0) {
                b.addV(makeText("Metin yüklenemedi.", 16f), 16)
                return
            }
            val rest = lines.drop(start + 1)
            val end = rest.indexOfFirst { it.trim().startsWith("# ") }
            fill(this, b, if (end < 0) rest else rest.take(end))
        }
    }
}
