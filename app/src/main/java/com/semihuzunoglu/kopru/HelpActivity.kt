package com.semihuzunoglu.kopru

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Help, in sections that open and close. Each section title is a heading and a button;
 * screen readers say whether it is open or closed.
 */
class HelpActivity : BaseActivity() {
    private class Section(val title: String, val header: TextView, val content: LinearLayout, var open: Boolean = false)

    private val sections = mutableListOf<Section>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        screenTitle(R.string.help)
        val body = scrollPage().second
        val text = TextPageActivity.load(this, "help")
        var current: LinearLayout = body
        var first = true
        TextPageActivity.blocks(text).forEach { b ->
            when {
                first && b.startsWith("# ") && !b.startsWith("## ") -> {
                    body.addView(Ui.heading(this, b.removePrefix("# ").trim(), 1))
                    first = false
                }
                b.startsWith("## ") -> {
                    first = false
                    val title = b.removePrefix("## ").trim()
                    val header = Ui.text(this, title, 18f).apply {
                        minHeight = dp(52)
                        isClickable = true
                        isFocusable = true
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                        setBackgroundResource(android.R.drawable.list_selector_background)
                    }
                    val content = Ui.vertical(this).apply {
                        visibility = View.GONE
                        setPadding(dp(8), 0, 0, dp(8))
                    }
                    val s = Section(title, header, content)
                    header.setOnClickListener { toggle(s) }
                    Ui.expandable(header, title, false)
                    sections.add(s)
                    body.addView(header)
                    body.addView(content)
                    current = content
                }
                else -> {
                    first = false
                    TextPageActivity.addBlock(this, current, b.replaceFirst("### ", "## "))
                }
            }
        }
        if (savedInstanceState != null) {
            val open = savedInstanceState.getIntegerArrayList("open") ?: arrayListOf()
            open.forEach { i -> sections.getOrNull(i)?.let { set(it, true) } }
        }
    }

    private fun set(s: Section, open: Boolean) {
        s.open = open
        s.content.visibility = if (open) View.VISIBLE else View.GONE
        Ui.expandable(s.header, s.title, open)
    }

    private fun toggle(s: Section) {
        set(s, !s.open)
        // Android 11 and later report the new state by themselves; older versions get a short announcement.
        if (android.os.Build.VERSION.SDK_INT < 30) {
            Ui.announce(s.header, str(if (s.open) R.string.state_expanded else R.string.state_collapsed))
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putIntegerArrayList("open", ArrayList(sections.indices.filter { sections[it].open }))
    }
}
