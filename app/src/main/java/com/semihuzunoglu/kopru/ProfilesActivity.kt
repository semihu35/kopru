package com.semihuzunoglu.kopru

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog

/**
 * Saved instruction profiles. Opened from Settings to manage them, or from a chat to pick one.
 * There are none at first; without a profile no instructions are sent to the model.
 */
class ProfilesActivity : BaseActivity() {
    companion object {
        private const val EXTRA_PICK = "pick"
        private const val EXTRA_CURRENT = "current"
        private const val RESULT = "profile"

        fun pickIntent(c: Context, current: String): Intent =
            Intent(c, ProfilesActivity::class.java).putExtra(EXTRA_PICK, true).putExtra(EXTRA_CURRENT, current)

        /** Null when nothing was picked; "" when "Talimat yok" was picked. */
        fun result(data: Intent?): String? = data?.getStringExtra(RESULT)
    }

    private lateinit var listBox: LinearLayout
    private lateinit var addButton: View
    private val picking get() = intent.getBooleanExtra(EXTRA_PICK, false)
    private var shown = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val b = page(if (picking) "Talimat profili seç" else "Talimat profilleri")
        b.addV(makeText("Profil, modele sohbet boyunca iletilen talimattır. Birden çok profil kaydedip her sohbet için birini seçebilirsiniz. Varsayılan profil yeni sohbetlerde kendiliğinden seçilir.", 15f), 12)
        listBox = LinearLayout(this)
        listBox.orientation = LinearLayout.VERTICAL
        b.addV(listBox, 4)
        addButton = if (picking) makeButton("Profilleri düzenle") { startActivity(Intent(this, ProfilesActivity::class.java)) }
        else makeButton("Profil ekle") { edit(null) }
        b.addV(addButton, 20)
    }

    override fun onResume() {
        super.onResume()
        // Profiles may have been edited on another screen.
        val key = Prefs.profiles.toString() + Prefs.defaultProfile
        if (key != shown) render(null)
    }

    private fun render(focusId: String?) {
        shown = Prefs.profiles.toString() + Prefs.defaultProfile
        listBox.removeAllViews()
        val list = Prefs.profiles
        var target: View? = null
        if (picking) {
            val current = intent.getStringExtra(EXTRA_CURRENT) ?: ""
            listBox.addV(makeButton(mark("Talimat yok", current.isEmpty())) { pick("") })
            list.forEach { p -> listBox.addV(makeButton(mark(p.name, p.id == current)) { pick(p.id) }) }
            return
        }
        val def = Prefs.defaultProfile
        if (list.isEmpty()) listBox.addV(makeText("Henüz profil yok. Profil olmadan modele hiçbir talimat gönderilmez.", 16f), 8)
        list.forEach { p ->
            val h = makeHeading(if (p.id == def) p.name + ", varsayılan" else p.name, 17f)
            listBox.addV(h, 16)
            if (p.id == focusId) target = h
            listBox.addV(makeText(p.text.take(300), 15f), 4)
            listBox.addV(makeButton("Düzenle") { edit(p) }, 6)
            listBox.addV(makeButton(if (p.id == def) "Varsayılandan çıkar" else "Varsayılan yap") {
                Prefs.defaultProfile = if (p.id == def) "" else p.id
                render(p.id)
                listBox.announce(if (Prefs.defaultProfile.isEmpty()) "Varsayılan profil kaldırıldı. Yeni sohbetler talimatsız başlar." else p.name + " artık varsayılan profil.")
            }, 4)
            listBox.addV(makeButton("Sil") {
                confirm(p.name + " profili silinsin mi?", null, "Sil") {
                    val idx = Prefs.profiles.indexOfFirst { it.id == p.id }
                    Prefs.profiles = Prefs.profiles.filter { it.id != p.id }
                    if (Prefs.defaultProfile == p.id) Prefs.defaultProfile = ""
                    val next = Prefs.profiles.getOrNull(idx) ?: Prefs.profiles.getOrNull(idx - 1)
                    render(next?.id)
                    if (next == null) focus(addButton)
                    listBox.announce(p.name + " silindi.")
                }
            }, 4)
        }
        focus(target)
    }

    private fun mark(name: String, selected: Boolean) = if (selected) "$name, seçili" else name

    private fun pick(id: String) {
        setResult(Activity.RESULT_OK, Intent().putExtra(RESULT, id))
        finish()
    }

    private fun edit(p: Profile?) {
        val name = makeInput("Profilin adı, örneğin Kodlama")
        name.setText(p?.name ?: "")
        val text = makeInput("Talimat, örneğin: Kısa ve madde madde yanıt ver.", multiLine = true)
        text.setText(p?.text ?: "")
        text.minLines = 4
        text.maxLines = 10
        val wrap = LinearLayout(this)
        wrap.orientation = LinearLayout.VERTICAL
        wrap.setPadding(dp(20), dp(8), dp(20), 0)
        wrap.addView(name)
        wrap.addV(text, 8)
        val scroll = android.widget.ScrollView(this)
        scroll.addView(wrap)
        AlertDialog.Builder(this).setTitle(if (p == null) "Profil ekle" else "Profili düzenle").setView(scroll)
            .setPositiveButton("Kaydet") { _, _ ->
                val n = name.text.toString().trim()
                val t = text.text.toString().trim()
                if (n.isEmpty() || t.isEmpty()) {
                    say("Profilin adı ve talimatı boş olamaz.")
                    return@setPositiveButton
                }
                val saved = p?.copy(name = n, text = t) ?: Profile(name = n, text = t)
                Prefs.profiles = if (p == null) Prefs.profiles + saved else Prefs.profiles.map { if (it.id == p.id) saved else it }
                render(saved.id)
                listBox.announce(n + " kaydedildi.")
            }
            .setNegativeButton("Vazgeç", null).show()
    }
}
