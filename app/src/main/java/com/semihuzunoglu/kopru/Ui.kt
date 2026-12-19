package com.semihuzunoglu.kopru

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.recyclerview.widget.RecyclerView

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

fun Context.clr(id: Int): Int = ContextCompat.getColor(this, id)

/** A size scaled by the text size setting. */
fun ts(size: Float): Float = size * when (Prefs.textSize) {
    "large" -> 1.25f
    "larger" -> 1.5f
    else -> 1f
}

fun Context.makeText(text: CharSequence, size: Float = 16f): TextView {
    val t = TextView(this)
    t.text = text
    t.textSize = ts(size)
    t.setTextColor(clr(R.color.text))
    t.setLineSpacing(0f, 1.15f)
    return t
}

fun Context.makeHeading(text: CharSequence, size: Float = 21f): TextView {
    val t = makeText(text, size)
    t.setTypeface(null, Typeface.BOLD)
    ViewCompat.setAccessibilityHeading(t, true)
    return t
}

fun Context.makeButton(text: CharSequence, onClick: () -> Unit): Button {
    val b = Button(this)
    b.text = text
    b.isAllCaps = false
    b.textSize = ts(17f)
    b.setTextColor(clr(R.color.onAccent))
    b.minHeight = dp(52)
    b.minimumHeight = dp(52)
    val bg = GradientDrawable()
    bg.cornerRadius = dp(12).toFloat()
    bg.setColor(clr(R.color.accent))
    b.background = bg
    b.setPadding(dp(14), dp(6), dp(14), dp(6))
    b.setOnClickListener { onClick() }
    return b
}

/** A plain multi-line or one-line box. The hint is the box's name for screen readers. */
fun Context.makeInput(hint: String, multiLine: Boolean = false): EditText {
    val e = EditText(this)
    e.id = View.generateViewId()
    e.inputType = if (multiLine) {
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    } else InputType.TYPE_CLASS_TEXT
    e.hint = hint
    e.setTextColor(clr(R.color.text))
    e.setHintTextColor(clr(R.color.text2))
    e.textSize = ts(17f)
    e.minHeight = dp(52)
    return e
}

fun LinearLayout.addV(v: View, top: Int = 8) {
    val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    lp.topMargin = context.dp(top)
    addView(v, lp)
}

/** Buttons side by side, sharing the width. */
fun Context.buttonRow(vararg buttons: Button): LinearLayout {
    val row = LinearLayout(this)
    row.orientation = LinearLayout.HORIZONTAL
    buttons.forEachIndexed { i, b ->
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        if (i > 0) lp.marginStart = dp(6)
        row.addView(b, lp)
    }
    return row
}

private var lastToast: Toast? = null

/** A short message that stays when the screen closes. Screen readers read it. */
fun say(msg: String) {
    lastToast?.cancel()
    val t = Toast.makeText(App.instance, msg, Toast.LENGTH_LONG)
    lastToast = t
    t.show()
}

/** Says something without moving the reader's focus. */
@Suppress("DEPRECATION")
fun View.announce(msg: CharSequence) {
    if (msg.isNotEmpty()) announceForAccessibility(msg)
}

fun Context.choose(title: String, items: List<String>, pick: (Int) -> Unit) {
    AlertDialog.Builder(this)
        .setTitle(title)
        .setItems(items.toTypedArray()) { d, i ->
            d.dismiss()
            pick(i)
        }
        .setNegativeButton("Vazgeç", null)
        .show()
}

/** A list where the current value is marked. */
fun Context.chooseOne(title: String, items: List<String>, current: Int, pick: (Int) -> Unit) {
    AlertDialog.Builder(this)
        .setTitle(title)
        .setSingleChoiceItems(items.toTypedArray(), current) { d, i ->
            d.dismiss()
            pick(i)
        }
        .setNegativeButton("Vazgeç", null)
        .show()
}

fun Context.confirm(title: String, msg: String?, ok: String, f: () -> Unit) {
    val b = AlertDialog.Builder(this).setTitle(title)
    if (msg != null) b.setMessage(msg)
    b.setPositiveButton(ok) { _, _ -> f() }
        .setNegativeButton("Vazgeç", null)
        .show()
}

fun Context.info(title: String, msg: String) {
    AlertDialog.Builder(this)
        .setTitle(title)
        .setMessage(msg)
        .setPositiveButton("Tamam", null)
        .show()
}

fun Context.promptText(
    title: String,
    label: String,
    initial: String,
    ok: String,
    type: Int = InputType.TYPE_CLASS_TEXT,
    f: (String) -> Unit
) {
    val wrap = LinearLayout(this)
    wrap.orientation = LinearLayout.VERTICAL
    wrap.setPadding(dp(20), dp(8), dp(20), dp(8))
    val l = makeText(label, 15f)
    val e = EditText(this)
    e.id = View.generateViewId()
    l.labelFor = e.id
    e.inputType = type
    e.setText(initial)
    e.setSelection(initial.length)
    e.setTextColor(clr(R.color.text))
    wrap.addView(l)
    wrap.addView(e)
    AlertDialog.Builder(this)
        .setTitle(title)
        .setView(wrap)
        .setPositiveButton(ok) { _, _ -> f(e.text.toString().trim()) }
        .setNegativeButton("Vazgeç", null)
        .show()
}

fun copyText(text: String) {
    val cm = App.instance.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("Köprü", text))
}

fun Context.shareText(text: String) {
    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    try {
        startActivity(Intent.createChooser(i, "Şununla paylaş"))
    } catch (e: Exception) {
        say("Paylaşacak bir uygulama bulunamadı.")
    }
}

object Speech {
    /**
     * Reads a long text in one announcement made of several parts, so very long replies are not
     * cut off and the parts do not interrupt each other. Focus does not move.
     */
    fun readLong(v: View, text: String) {
        if (text.isBlank()) return
        val am = v.context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        if (!am.isEnabled) return
        @Suppress("DEPRECATION")
        val ev = if (Build.VERSION.SDK_INT >= 30) AccessibilityEvent(AccessibilityEvent.TYPE_ANNOUNCEMENT)
        else AccessibilityEvent.obtain(AccessibilityEvent.TYPE_ANNOUNCEMENT)
        v.onInitializeAccessibilityEvent(ev)
        ev.text.clear()
        chunks(text, 2500).forEach { ev.text.add(it) }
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
}

/** One line of a list screen: a heading, a plain text or something to press. */
class Row(
    val text: String,
    val heading: Boolean = false,
    val bold: Boolean = false,
    val onClick: (() -> Unit)? = null,
    val actions: (() -> List<Pair<String, () -> Unit>>)? = null,
)

private const val ACTION_BASE = 0x7F200000

/**
 * Rows in a RecyclerView. Extra actions of a row are offered in the screen reader's actions menu
 * and on a long press. They are read only when the reader asks for them, so nothing changes on
 * screen while the list is used.
 */
class RowAdapter : RecyclerView.Adapter<RowAdapter.VH>() {
    private var items: List<Row> = emptyList()

    class VH(val label: TextView) : RecyclerView.ViewHolder(label)

    @Suppress("NotifyDataSetChanged")
    fun submit(l: List<Row>) {
        items = ArrayList(l)
        notifyDataSetChanged()
    }

    fun row(i: Int): Row? = items.getOrNull(i)

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(p: ViewGroup, t: Int): VH {
        val c = p.context
        val label = c.makeText("", 17f)
        label.minHeight = c.dp(52)
        label.gravity = Gravity.CENTER_VERTICAL
        label.setPadding(c.dp(16), c.dp(10), c.dp(12), c.dp(10))
        val lp = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.setMargins(c.dp(8), c.dp(3), c.dp(8), c.dp(3))
        label.layoutParams = lp
        ViewCompat.setAccessibilityDelegate(label, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(v: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(v, info)
                val row = v.tag as? Row ?: return
                if (row.onClick != null) info.className = Button::class.java.name
                row.actions?.invoke()?.forEachIndexed { i, a ->
                    info.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat(ACTION_BASE + i, a.first))
                }
            }

            override fun performAccessibilityAction(v: View, action: Int, args: Bundle?): Boolean {
                val row = v.tag as? Row
                if (row != null && action >= ACTION_BASE && action < ACTION_BASE + 64) {
                    row.actions?.invoke()?.getOrNull(action - ACTION_BASE)?.let { it.second(); return true }
                }
                return super.performAccessibilityAction(v, action, args)
            }
        })
        return VH(label)
    }

    override fun onBindViewHolder(h: VH, pos: Int) {
        val r = items[pos]
        val v = h.label
        val c = v.context
        v.tag = r
        v.text = r.text
        if (r.heading) {
            v.textSize = ts(20f)
            v.setTypeface(null, Typeface.BOLD)
            v.background = null
            ViewCompat.setAccessibilityHeading(v, true)
        } else {
            v.textSize = ts(17f)
            v.setTypeface(null, if (r.bold) Typeface.BOLD else Typeface.NORMAL)
            ViewCompat.setAccessibilityHeading(v, false)
            if (r.onClick != null) {
                val card = GradientDrawable()
                card.cornerRadius = c.dp(12).toFloat()
                card.setColor(c.clr(R.color.surface))
                v.background = card
            } else v.background = null
        }
        val oc = r.onClick
        if (oc != null) {
            v.setOnClickListener { oc() }
        } else {
            v.setOnClickListener(null)
            v.isClickable = false
        }
        v.isFocusable = oc != null
        val acts = r.actions
        if (acts != null) {
            v.setOnLongClickListener {
                val l = acts()
                if (l.isNotEmpty()) c.choose(r.text, l.map { it.first }) { l[it].second() }
                true
            }
        } else {
            v.setOnLongClickListener(null)
            v.isLongClickable = false
        }
    }
}
