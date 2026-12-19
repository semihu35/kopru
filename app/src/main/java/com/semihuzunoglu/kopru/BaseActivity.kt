package com.semihuzunoglu.kopru

import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * Common screen setup. The window title is what screen readers say when a screen opens, so
 * pages do not repeat it as a heading.
 */
open class BaseActivity : AppCompatActivity() {
    private var look = ""

    private fun lookKey() = Prefs.textSize

    lateinit var box: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        look = lookKey()
    }

    override fun onResume() {
        super.onResume()
        // A new text size is applied by building the screen again.
        if (look != lookKey()) {
            look = lookKey()
            recreate()
        }
    }

    /** Room for the system bars, the screen's cutout and the keyboard. */
    fun fit(v: View) {
        ViewCompat.setOnApplyWindowInsetsListener(v) { view, insets ->
            val b = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            view.setPadding(b.left, b.top, b.right, b.bottom)
            WindowInsetsCompat.CONSUMED
        }
        barsLook(v)
    }

    /** Dark icons on the system bars in the light theme, light icons in the dark theme. */
    fun barsLook(v: View) {
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val c = WindowCompat.getInsetsController(window, v)
        c.isAppearanceLightStatusBars = !night
        c.isAppearanceLightNavigationBars = !night
    }

    /** A scrolling page built in one piece, with a Back button on top. */
    fun page(title: String, back: Boolean = true): LinearLayout {
        this.title = title
        val sv = ScrollView(this)
        sv.setBackgroundColor(clr(R.color.bg))
        sv.isFillViewport = true
        box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(16), dp(12), dp(16), dp(24))
        sv.addView(box)
        setContentView(sv)
        fit(sv)
        if (back) box.addV(makeButton("Geri") { finish() }, 0)
        return box
    }

    /** A Back button, some fixed views and a list below them. */
    fun listPage(title: String, adapter: RecyclerView.Adapter<*>): RecyclerView {
        this.title = title
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(clr(R.color.bg))
        box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(16), dp(12), dp(16), dp(4))
        root.addView(box)
        box.addV(makeButton("Geri") { finish() }, 0)
        val rv = RecyclerView(this)
        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = adapter
        rv.itemAnimator = null
        rv.clipToPadding = false
        rv.setPadding(0, 0, 0, dp(16))
        root.addView(rv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        fit(root)
        return rv
    }

    /** A labelled text box on a page. */
    fun addField(label: String, type: Int, text: String = ""): android.widget.EditText {
        val l = makeText(label, 16f)
        val e = makeInput("")
        e.hint = null
        l.labelFor = e.id
        e.inputType = type
        e.setText(text)
        box.addV(l, 16)
        box.addV(e, 4)
        return e
    }

    /** Moves the screen reader's focus to [v] once it is laid out. */
    fun focus(v: View?) {
        v ?: return
        v.post { v.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }
    }
}
