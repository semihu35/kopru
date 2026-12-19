package com.semihuzunoglu.kopru

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/** Common screen setup: title for screen readers, room for system bars and the keyboard. */
open class BaseActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
    }

    /** The window title is what screen readers announce when the screen opens. */
    fun screenTitle(id: Int) {
        title = l(id)
    }

    fun fit(root: View) {
        val pad = dp(12)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left + pad, bars.top + pad, bars.right + pad, maxOf(bars.bottom, ime.bottom) + pad)
            WindowInsetsCompat.CONSUMED
        }
    }

    /** A scrolling page; each child stays its own item for screen readers. */
    fun scrollPage(): Pair<ScrollView, LinearLayout> {
        val body = Ui.vertical(this)
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(body, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        fit(scroll)
        setContentView(scroll)
        return scroll to body
    }

    /** A page made of rows in a RecyclerView; only the visible rows exist as views. */
    fun rowsPage(): RowsAdapter {
        val adapter = RowsAdapter()
        val list = RowsAdapter.list(this, adapter)
        list.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        list.clipToPadding = false
        fit(list)
        setContentView(list)
        return adapter
    }

    /** Text with the interface language marked when needed. */
    fun t(s: CharSequence): CharSequence = Text.span(s, c = this)

    /** Adds a visible title that is also a heading. */
    fun pageHeading(body: LinearLayout, id: Int) {
        body.addView(Ui.heading(this, str(id), 1))
    }
}
