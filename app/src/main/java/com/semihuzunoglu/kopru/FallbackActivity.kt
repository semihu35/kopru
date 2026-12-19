package com.semihuzunoglu.kopru

import android.os.Bundle
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts

/** The order in which other models take over when one does not answer. */
class FallbackActivity : BaseActivity() {
    private lateinit var body: LinearLayout

    private val pick = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        ModelPickerActivity.result(r.data)?.let { ref ->
            val l = Prefs.fallback.toMutableList()
            if (ref !in l) l.add(ref)
            Prefs.fallback = l
            render()
            Ui.announce(body, str(R.string.fallback_added, Providers.label(ref), l.indexOf(ref) + 1))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        screenTitle(R.string.fallback_order)
        body = scrollPage().second
        render()
    }

    private fun render() {
        body.removeAllViews()
        pageHeading(body, R.string.fallback_order)
        body.addView(Ui.text(this, str(R.string.fallback_intro)))
        val list = Prefs.fallback
        if (list.isEmpty()) body.addView(Ui.text(this, str(R.string.fallback_empty)))
        list.forEachIndexed { i, ref ->
            body.addView(Ui.heading(this, str(R.string.fallback_item, i + 1, Providers.label(ref)), 3))
            val row = Ui.row(this)
            if (i > 0) row.addView(Ui.smallButton(this, str(R.string.move_up)) { move(i, i - 1) })
            if (i < list.size - 1) row.addView(Ui.smallButton(this, str(R.string.move_down)) { move(i, i + 1) })
            row.addView(Ui.smallButton(this, str(R.string.remove)) {
                Prefs.fallback = list.filterIndexed { j, _ -> j != i }
                render()
                Ui.announce(body, str(R.string.fallback_removed, Providers.label(ref)))
            })
            body.addView(row)
        }
        body.addView(Ui.spacer(this))
        body.addView(Ui.button(this, str(R.string.add_model)) {
            pick.launch(ModelPickerActivity.intent(this, str(R.string.add_model), false))
        })
    }

    private fun move(from: Int, to: Int) {
        val l = Prefs.fallback.toMutableList()
        val m = l.removeAt(from)
        l.add(to, m)
        Prefs.fallback = l
        render()
        Ui.announce(body, str(R.string.fallback_moved, Providers.label(m), to + 1))
    }
}
