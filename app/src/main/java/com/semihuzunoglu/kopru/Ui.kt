package com.semihuzunoglu.kopru

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.text.InputType
import android.text.method.LinkMovementMethod
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun Context.str(id: Int, vararg args: Any): String = if (args.isEmpty()) getString(id) else getString(id, *args)

/** Text with the interface language marked on it. */
fun Context.l(id: Int, vararg args: Any): CharSequence = Text.span(str(id, *args), c = this)

object Ui {
    fun textScale(): Float = when (Prefs.textSize) {
        "large" -> 1.2f
        "larger" -> 1.45f
        else -> 1f
    }

    fun vertical(c: Context): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    fun row(c: Context): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    /**
     * Cheaper text layout: no hyphenation and simple line breaking. Hyphenation and the
     * "high quality" break strategy are the slowest parts of laying out long text on older phones.
     */
    fun light(t: TextView) {
        t.hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NONE
        t.breakStrategy = android.text.Layout.BREAK_STRATEGY_SIMPLE
        t.includeFontPadding = true
    }

    fun text(c: Context, cs: CharSequence, sizeSp: Float = 16f, auto: Boolean = false): TextView = TextView(c).apply {
        light(this)
        text = if (auto) Text.spanAuto(cs) else Text.span(cs, c = c)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp * textScale())
        setTextIsSelectable(false)
        val p = c.dp(6)
        setPadding(c.dp(4), p, c.dp(4), p)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    fun heading(c: Context, cs: CharSequence, level: Int = 1, auto: Boolean = false): TextView =
        text(c, cs, when (level) { 1 -> 24f; 2 -> 21f; 3 -> 19f; else -> 17f }, auto).apply {
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            ViewCompat.setAccessibilityHeading(this, true)
        }

    fun button(c: Context, cs: CharSequence, onClick: (View) -> Unit): MaterialButton = MaterialButton(c).apply {
        light(this)
        text = Text.span(cs, c = c)
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f * textScale())
        minHeight = c.dp(48)
        setOnClickListener { onClick(it) }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = c.dp(2); bottomMargin = c.dp(2)
        }
    }

    fun smallButton(c: Context, cs: CharSequence, onClick: (View) -> Unit): MaterialButton =
        MaterialButton(c, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            light(this)
            text = Text.span(cs, c = c)
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f * textScale())
            minHeight = c.dp(48)
            setOnClickListener { onClick(it) }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = c.dp(2); marginEnd = c.dp(2)
            }
        }

    fun setLabel(v: TextView, cs: CharSequence) {
        v.text = Text.span(cs, c = v.context)
    }

    /** A multi-line box that keeps keyboard voice typing working. */
    fun input(c: Context, hint: CharSequence, multiLine: Boolean = true): EditText = EditText(c).apply {
        light(this)
        inputType = if (multiLine) {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        } else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        this.hint = Text.span(hint, c = c)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f * textScale())
        minHeight = c.dp(52)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    /** A field label that screen readers connect to its box. */
    fun labelFor(c: Context, cs: CharSequence, field: View): TextView = text(c, cs, 15f).apply {
        if (field.id == View.NO_ID) field.id = View.generateViewId()
        labelFor = field.id
    }

    /** Makes links usable only when the text has links, so plain paragraphs are not announced as buttons. */
    fun links(v: TextView) {
        val t = v.text
        val has = t is android.text.Spanned && t.getSpans(0, t.length, android.text.style.URLSpan::class.java).isNotEmpty()
        if (has) {
            v.movementMethod = LinkMovementMethod.getInstance()
        } else {
            v.movementMethod = null
            v.isFocusable = false
            v.isClickable = false
            v.isLongClickable = false
        }
    }

    /** Says something without moving the reader's focus. */
    fun announce(v: View?, cs: CharSequence) {
        if (v == null || cs.isEmpty()) return
        @Suppress("DEPRECATION")
        v.announceForAccessibility(Text.span(cs, c = v.context))
    }

    fun announceAuto(v: View?, cs: CharSequence) {
        if (v == null || cs.isEmpty()) return
        @Suppress("DEPRECATION")
        v.announceForAccessibility(Text.spanAuto(cs))
    }

    /**
     * Reads a long text in one announcement made of several parts, so very long replies are not
     * cut off and the parts do not interrupt each other. Focus does not move.
     */
    fun announceLong(v: View?, text: String) {
        if (v == null || text.isBlank()) return
        val am = v.context.getSystemService(Context.ACCESSIBILITY_SERVICE) as android.view.accessibility.AccessibilityManager
        if (!am.isEnabled) return
        val lang = Text.detect(text)
        val parts = chunks(text, 2500)
        @Suppress("DEPRECATION")
        val ev = if (Build.VERSION.SDK_INT >= 30) android.view.accessibility.AccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_ANNOUNCEMENT)
        else android.view.accessibility.AccessibilityEvent.obtain(android.view.accessibility.AccessibilityEvent.TYPE_ANNOUNCEMENT)
        v.onInitializeAccessibilityEvent(ev)
        ev.text.clear()
        parts.forEach { ev.text.add(if (lang != null) Text.span(it, lang) else it) }
        ev.contentDescription = null
        val parent = v.parent
        if (parent != null) parent.requestSendAccessibilityEvent(v, ev) else am.sendAccessibilityEvent(ev)
    }

    /** Splits at paragraph or sentence ends, never in the middle of a word. */
    fun chunks(text: String, size: Int): List<String> {
        val out = mutableListOf<String>()
        var rest = text.trim()
        while (rest.length > size) {
            var cut = rest.lastIndexOf("\n\n", size)
            if (cut < size / 2) cut = rest.lastIndexOf(". ", size).let { if (it > 0) it + 1 else -1 }
            if (cut < size / 2) cut = rest.lastIndexOf(' ', size)
            if (cut <= 0) cut = size
            out.add(rest.substring(0, cut).trim())
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) out.add(rest)
        return out
    }

    fun toast(c: Context, cs: CharSequence) {
        Toast.makeText(c, Text.span(cs, c = c), Toast.LENGTH_LONG).show()
    }

    /**
     * Marks a heading that opens and closes its section. Readers hear the title and
     * "collapsed" or "expanded" in the interface language.
     */
    fun expandable(v: TextView, title: CharSequence, expanded: Boolean) {
        val c = v.context
        val state = c.str(if (expanded) R.string.state_expanded else R.string.state_collapsed)
        v.text = Text.span(title, c = c)
        if (Build.VERSION.SDK_INT >= 30) {
            v.contentDescription = null
            ViewCompat.setStateDescription(v, Text.span(state, c = c))
        } else {
            v.contentDescription = Text.span("$title, $state", c = c)
        }
        ViewCompat.setAccessibilityHeading(v, true)
        ViewCompat.setAccessibilityDelegate(v, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Button::class.java.name
                info.isHeading = true
                info.addAction(if (expanded) AccessibilityActionCompat.ACTION_COLLAPSE else AccessibilityActionCompat.ACTION_EXPAND)
            }

            override fun performAccessibilityAction(host: View, action: Int, args: android.os.Bundle?): Boolean {
                if (action == AccessibilityNodeInfo.ACTION_EXPAND || action == AccessibilityNodeInfo.ACTION_COLLAPSE) {
                    host.performClick()
                    return true
                }
                return super.performAccessibilityAction(host, action, args)
            }
        })
    }

    fun dialog(c: Context): MaterialAlertDialogBuilder = MaterialAlertDialogBuilder(c)

    fun items(c: Context, ids: List<Int>): Array<CharSequence> = ids.map { c.l(it) }.toTypedArray()

    fun spans(c: Context, list: List<String>): Array<CharSequence> = list.map { Text.span(it, c = c) }.toTypedArray()

    fun confirm(c: Context, title: CharSequence, message: CharSequence?, yes: CharSequence, onYes: () -> Unit) {
        val b = dialog(c).setTitle(Text.span(title, c = c))
        if (message != null) b.setMessage(Text.span(message, c = c))
        b.setPositiveButton(Text.span(yes, c = c)) { _, _ -> onYes() }
            .setNegativeButton(c.l(R.string.cancel), null)
            .show()
    }

    fun ask(c: Context, title: CharSequence, value: String, hint: CharSequence, ok: CharSequence, onOk: (String) -> Unit): AlertDialog {
        val box = input(c, hint, false).apply { setText(value); setSelection(value.length) }
        val wrap = vertical(c).apply { setPadding(c.dp(20), c.dp(8), c.dp(20), 0); addView(box) }
        return dialog(c).setTitle(Text.span(title, c = c)).setView(wrap)
            .setPositiveButton(Text.span(ok, c = c)) { _, _ -> onOk(box.text.toString()) }
            .setNegativeButton(c.l(R.string.cancel), null)
            .show()
    }

    fun copy(c: Context, text: String) {
        val cm = c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(c.str(R.string.app_name), text))
    }

    fun share(c: Context, text: String) {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        c.startActivity(Intent.createChooser(i, c.l(R.string.share_with)))
    }

    fun spacer(c: Context, h: Int = 12): View = View(c).apply {
        layoutParams = LinearLayout.LayoutParams(1, c.dp(h))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
}
