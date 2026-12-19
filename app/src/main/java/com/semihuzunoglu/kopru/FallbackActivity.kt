package com.semihuzunoglu.kopru

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts

/** The order in which other models take over when one does not answer. */
class FallbackActivity : BaseActivity() {
    private lateinit var listBox: LinearLayout
    private lateinit var addButton: View

    private val pick = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        ModelPickerActivity.result(r.data)?.let { ref ->
            val l = Prefs.fallback.toMutableList()
            if (ref !in l) l.add(ref)
            Prefs.fallback = l
            val pos = l.indexOf(ref)
            render(pos)
            listBox.announce(Providers.label(ref) + " eklendi, sırası " + (pos + 1) + ".")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val b = page("Yedek model sırası")
        b.addV(makeText("Seçtiğiniz model yanıt vermezse, sınıra takılırsa ya da yoğun olursa sıradaki model devreye girer ve bunu size söyler. Sıra yukarıdan aşağıya doğrudur.", 15f), 12)
        listBox = LinearLayout(this)
        listBox.orientation = LinearLayout.VERTICAL
        b.addV(listBox, 4)
        addButton = makeButton("Model ekle") { pick.launch(ModelPickerActivity.intent(this, "Model ekle", false)) }
        b.addV(addButton, 20)
        render(-1)
    }

    /** Draws the list again; the reader's focus goes to the item at [focusAt], if any. */
    private fun render(focusAt: Int) {
        listBox.removeAllViews()
        val list = Prefs.fallback
        if (list.isEmpty()) listBox.addV(makeText("Listede henüz model yok.", 16f), 8)
        var target: View? = null
        list.forEachIndexed { i, ref ->
            val h = makeHeading("${i + 1}. " + Providers.label(ref), 17f)
            listBox.addV(h, 14)
            if (i == focusAt) target = h
            val buttons = mutableListOf<android.widget.Button>()
            if (i > 0) buttons.add(makeButton("Yukarı taşı") { move(i, i - 1) })
            if (i < list.size - 1) buttons.add(makeButton("Aşağı taşı") { move(i, i + 1) })
            buttons.add(makeButton("Kaldır") {
                Prefs.fallback = list.filterIndexed { j, _ -> j != i }
                render(if (i < list.size - 1) i else i - 1)
                if (Prefs.fallback.isEmpty()) focus(addButton)
                listBox.announce(Providers.label(ref) + " listeden kaldırıldı.")
            })
            listBox.addV(buttonRow(*buttons.toTypedArray()), 4)
        }
        focus(target)
    }

    private fun move(from: Int, to: Int) {
        val l = Prefs.fallback.toMutableList()
        val m = l.removeAt(from)
        l.add(to, m)
        Prefs.fallback = l
        render(to)
        listBox.announce(Providers.label(m) + " " + (to + 1) + ". sıraya taşındı.")
    }
}
