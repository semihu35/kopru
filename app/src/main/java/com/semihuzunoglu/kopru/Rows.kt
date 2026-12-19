package com.semihuzunoglu.kopru

import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * One line of a simple screen: a heading, a paragraph, a list item, a button, a switch or a
 * section title that opens and closes. Screens are lists of these, shown in a RecyclerView, so
 * only the visible lines exist as views and nothing is rebuilt when nothing changed.
 */
class Row(
    val key: String,
    val type: Int,
    val text: CharSequence,
    val level: Int = 0,
    val checked: Boolean = false,
    val onClick: (() -> Unit)? = null,
    val onToggle: ((Boolean) -> Unit)? = null,
    /** Text the screen reader says instead of [text], e.g. a list item without its bullet. */
    val spoken: CharSequence? = null,
) {
    companion object {
        const val HEADING = 1
        const val TEXT = 2
        const val SMALL = 3
        const val BULLET = 4
        const val BUTTON = 5
        const val SWITCH = 6
        const val EXPAND = 7

        fun heading(key: String, text: CharSequence, level: Int = 2) = Row(key, HEADING, text, level)
        fun text(key: String, text: CharSequence) = Row(key, TEXT, text)
        fun small(key: String, text: CharSequence) = Row(key, SMALL, text)
        fun bullet(key: String, text: CharSequence, spoken: CharSequence) = Row(key, BULLET, text, spoken = spoken)
        fun button(key: String, text: CharSequence, onClick: () -> Unit) = Row(key, BUTTON, text, onClick = onClick)
        fun switch(key: String, text: CharSequence, checked: Boolean, onToggle: (Boolean) -> Unit) =
            Row(key, SWITCH, text, checked = checked, onToggle = onToggle)
        fun expand(key: String, text: CharSequence, open: Boolean, onClick: () -> Unit) =
            Row(key, EXPAND, text, checked = open, onClick = onClick)
    }

    fun sameContent(o: Row) = type == o.type && level == o.level && checked == o.checked &&
        text.toString() == o.text.toString() && spoken?.toString() == o.spoken?.toString()
}

class RowsAdapter : ListAdapter<Row, RecyclerView.ViewHolder>(object : DiffUtil.ItemCallback<Row>() {
    override fun areItemsTheSame(a: Row, b: Row) = a.key == b.key
    override fun areContentsTheSame(a: Row, b: Row) = a.sameContent(b)
}) {
    init {
        setHasStableIds(true)
    }

    override fun getItemId(position: Int): Long = getItem(position).key.hashCode().toLong()
    override fun getItemViewType(position: Int) = getItem(position).type

    class H(v: View) : RecyclerView.ViewHolder(v)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val c = parent.context
        val v: View = when (viewType) {
            Row.BUTTON -> Ui.button(c, "") {}
            Row.SWITCH -> MaterialSwitch(c).apply {
                Ui.light(this)
                minHeight = c.dp(52)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f * Ui.textScale())
                setPadding(c.dp(4), 0, c.dp(4), 0)
            }
            else -> Ui.text(c, "")
        }
        v.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            if (viewType == Row.BUTTON) { topMargin = c.dp(3); bottomMargin = c.dp(3) }
        }
        if (v is TextView && viewType != Row.BUTTON && viewType != Row.SWITCH) setupText(v, viewType)
        return H(v)
    }

    private fun setupText(t: TextView, type: Int) {
        val c = t.context
        when (type) {
            Row.HEADING -> {
                t.setTypeface(null, Typeface.BOLD)
                t.setPadding(c.dp(4), c.dp(14), c.dp(4), c.dp(4))
                ViewCompat.setAccessibilityHeading(t, true)
            }
            Row.SMALL -> t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f * Ui.textScale())
            Row.BULLET -> t.setPadding(c.dp(16), c.dp(3), c.dp(4), c.dp(3))
            Row.EXPAND -> {
                t.setTypeface(null, Typeface.BOLD)
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f * Ui.textScale())
                t.minHeight = c.dp(52)
                t.gravity = android.view.Gravity.CENTER_VERTICAL
                t.isClickable = true
                t.isFocusable = true
                t.setBackgroundResource(android.R.drawable.list_selector_background)
            }
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val r = getItem(position)
        val v = holder.itemView
        when (r.type) {
            Row.BUTTON -> (v as MaterialButton).apply {
                text = r.text
                setOnClickListener { r.onClick?.invoke() }
            }
            Row.SWITCH -> (v as MaterialSwitch).apply {
                setOnCheckedChangeListener(null)
                text = r.text
                isChecked = r.checked
                setOnCheckedChangeListener { _, on -> r.onToggle?.invoke(on) }
            }
            Row.EXPAND -> (v as TextView).apply {
                setOnClickListener { r.onClick?.invoke() }
                Ui.expandable(this, r.text, r.checked)
            }
            else -> (v as TextView).apply {
                text = r.text
                contentDescription = r.spoken
                if (r.type == Row.HEADING) {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, (if (r.level <= 1) 24f else if (r.level == 2) 21f else 18f) * Ui.textScale())
                }
            }
        }
    }

    companion object {
        /** A list view set up for these rows: no animations, so focus never jumps. */
        fun list(c: android.content.Context, adapter: RowsAdapter): RecyclerView = RecyclerView(c).apply {
            layoutManager = LinearLayoutManager(c)
            itemAnimator = null
            this.adapter = adapter
            setHasFixedSize(false)
        }
    }
}
