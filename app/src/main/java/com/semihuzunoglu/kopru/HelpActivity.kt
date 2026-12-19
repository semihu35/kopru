package com.semihuzunoglu.kopru

import android.os.Build
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Help, in sections that open and close. Each section title is a heading and a button;
 * screen readers say whether it is expanded or collapsed. The text is prepared in the
 * background once; opening a section only adds its rows below the title.
 */
class HelpActivity : BaseActivity() {
    private class Section(val title: CharSequence, val rows: List<Row>)

    private var intro: List<Row> = emptyList()
    private var sections: List<Section> = emptyList()
    private val open = mutableSetOf<Int>()
    private lateinit var adapter: RowsAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        screenTitle(R.string.help)
        adapter = rowsPage()
        savedInstanceState?.getIntegerArrayList("open")?.let { open.addAll(it) }
        lifecycleScope.launch {
            withContext(Dispatchers.Default) { parse() }
            render()
        }
    }

    private fun parse() {
        val introRows = mutableListOf<Row>()
        val secs = mutableListOf<Pair<CharSequence, MutableList<Row>>>()
        TextPageActivity.blocks(TextPageActivity.load(this, "help")).forEachIndexed { i, b ->
            if (b.startsWith("## ")) {
                secs.add(Text.span(b.removePrefix("## ").trim(), c = this) to mutableListOf())
            } else {
                val target = secs.lastOrNull()?.second ?: introRows
                val block = if (secs.isEmpty()) b else b.replaceFirst("### ", "## ")
                target.addAll(TextPageActivity.rows(this, "help", i, block))
            }
        }
        intro = introRows
        sections = secs.map { Section(it.first, it.second) }
    }

    private fun render() {
        val list = mutableListOf<Row>()
        list.addAll(intro)
        sections.forEachIndexed { i, s ->
            list.add(Row.expand("sec:$i", s.title, i in open) { toggle(i) })
            if (i in open) list.addAll(s.rows)
        }
        adapter.submitList(list)
    }

    private fun toggle(i: Int) {
        if (!open.remove(i)) open.add(i)
        render()
        // Android 11 and later report the new state by themselves.
        if (Build.VERSION.SDK_INT < 30) {
            window.decorView.let { Ui.announce(it, str(if (i in open) R.string.state_expanded else R.string.state_collapsed)) }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putIntegerArrayList("open", ArrayList(open))
    }
}
