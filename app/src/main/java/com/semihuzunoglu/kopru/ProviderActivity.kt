package com.semihuzunoglu.kopru

import android.app.Activity
import android.content.ClipboardManager
import android.view.View
import android.widget.Button
import androidx.activity.result.contract.ActivityResultContracts
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat

/** Address, key, connection test and model list of one provider. */
class ProviderActivity : BaseActivity() {
    companion object {
        const val EXTRA_ID = "provider"
    }

    private lateinit var p: ProviderDef
    private lateinit var url: EditText
    private lateinit var key: EditText
    private var name: EditText? = null
    private lateinit var keyState: TextView
    private lateinit var status: TextView
    private var deleted = false
    private lateinit var termsButton: Button

    // After the terms are accepted, the connection is tried again.
    private val openTerms = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            termsButton.visibility = View.GONE
            test()
        } else status.announce(status.text)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val found = Providers.get(intent.getStringExtra(EXTRA_ID) ?: "")
        if (found == null) {
            finish()
            return
        }
        p = found
        val b = page(p.name)
        if (p.id == "evren") b.addV(makeText("EVREN'in adresi hazır yazılı gelir. API anahtarını EVREN sitesine e-Devlet ile girip oluşturursunuz; anahtar evren_llm_ ile başlar. Anahtarla ilk bağlantıda EVREN kullanım koşullarını bir kez de buradan onaylamanızı ister; sitedeki onay bunun yerine geçmez. Bağlantıyı dene düğmesine bastığınızda koşullar sayfası kendiliğinden açılır. EVREN panelinde başka bir adres görürseniz adres kutusuna onu yazın.", 15f), 12)
        if (p.custom) {
            b.addV(makeText("OpenAI ile uyumlu çalışan herhangi bir servisi buradan ekleyebilirsiniz. Adres genellikle v1 ile biter. Ollama ya da LM Studio gibi ev ağınızdaki bir sunucu için http ile başlayan yerel adres de yazabilirsiniz.", 15f), 12)
            name = addField("Sağlayıcının adı", InputType.TYPE_CLASS_TEXT, p.name)
        }
        url = addField("Adres", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI, Providers.url(p))
        if (p.defaultUrl.isNotEmpty()) {
            b.addV(makeButton("Varsayılan adrese dön") {
                url.setText(p.defaultUrl)
                url.announce("Varsayılan adres yazıldı. Kaydetmeyi unutmayın.")
            })
        }
        key = addField("API anahtarı. Yeni anahtarı buraya yazın ya da yapıştırın", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        keyState = makeText("", 15f)
        b.addV(keyState)
        val show = SwitchCompat(this)
        show.text = "Yazdığım anahtarı göster"
        show.textSize = ts(17f)
        show.setTextColor(clr(R.color.text))
        show.minHeight = dp(52)
        show.setOnCheckedChangeListener { _, on ->
            val sel = key.selectionEnd
            key.inputType = InputType.TYPE_CLASS_TEXT or if (on) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else InputType.TYPE_TEXT_VARIATION_PASSWORD
            key.setSelection(sel.coerceIn(0, key.text.length))
        }
        b.addV(show)
        b.addV(makeButton("Anahtarı panodan yapıştır") {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            val t = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
            if (t.isNullOrEmpty()) key.announce("Panoda metin yok.")
            else {
                key.setText(t)
                key.announce("Anahtar yapıştırıldı. Kaydetmek için Kaydet düğmesine basın.")
            }
        })
        b.addV(makeButton("Kaydet") { save(true) }, 16)
        b.addV(makeButton("Bağlantıyı dene") { test() })
        status = makeText("", 15f)
        b.addV(status)
        termsButton = makeButton("Kullanım koşullarını aç") { openTerms.launch(TermsActivity.intent(this, p.id)) }
        termsButton.visibility = View.GONE
        b.addV(termsButton)
        b.addV(makeButton("Anahtarı sil") {
            confirm("Bu sağlayıcının anahtarı silinsin mi?", null, "Sil") {
                Providers.setKey(p, null)
                updateKeyState()
                keyState.announce("Anahtar silindi.")
            }
        }, 16)
        if (p.custom) {
            b.addV(makeButton("Sağlayıcıyı sil") {
                confirm("Bu özel sağlayıcı silinsin mi?", null, "Sil") {
                    deleted = true
                    Providers.removeCustom(p.id)
                    say(p.name + " silindi.")
                    finish()
                }
            })
        }
        updateKeyState()
        val count = Providers.models(p).size
        if (count > 0) status.text = "Kayıtlı $count model var."
    }

    private fun updateKeyState() {
        keyState.text = if (Providers.hasKey(p)) "Kayıtlı bir anahtar var. Değiştirmek için yenisini yazıp kaydedin." else "Henüz anahtar kaydedilmedi."
    }

    /** Saves the address and the key. Encrypting the key uses the Android Keystore, so it runs in the background. */
    private fun save(announce: Boolean, then: (() -> Unit)? = null) {
        val u = url.text.toString().trim().trimEnd('/')
        if (u.isNotEmpty() && !u.startsWith("https://") && !u.startsWith("http://")) {
            status.text = "Adres http ya da https ile başlamalı."
            status.announce(status.text)
            return
        }
        Providers.setUrl(p, u)
        name?.text?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != p.name }?.let {
            Providers.renameCustom(p.id, it)
            p = Providers.get(p.id) ?: p
            title = p.name
        }
        val k = key.text.toString().trim()
        if (k.isNotEmpty()) key.text?.clear()
        val target = p
        Bg.run {
            if (k.isNotEmpty()) Providers.setKey(target, k)
            Bg.ui {
                if (isDestroyed) return@ui
                updateKeyState()
                if (announce) {
                    status.text = "Kaydedildi."
                    status.announce("Kaydedildi.")
                }
                then?.invoke()
            }
        }
    }

    private fun test() {
        save(false) {
            if (Providers.url(p).isEmpty()) {
                status.text = Errors.message(ApiException(ErrKind.NO_ADDRESS))
                status.announce(status.text)
                return@save
            }
            status.text = "Bağlantı deneniyor."
            status.announce("Bağlantı deneniyor.")
            Generator.testProvider(p) { list, err ->
                if (isDestroyed) return@testProvider
                val msg = if (list != null) "Bağlantı başarılı. ${list.size} model bulundu." else "Bağlantı kurulamadı. " + Errors.message(err!!)
                status.text = msg
                if (TermsActivity.needed(err)) {
                    // EVREN wants its terms accepted with this key; the terms page opens at once.
                    termsButton.visibility = View.VISIBLE
                    openTerms.launch(TermsActivity.intent(this, p.id))
                } else {
                    termsButton.visibility = View.GONE
                    status.announce(msg)
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        // Leaving the screen keeps what was typed.
        if (!::url.isInitialized || deleted || Providers.get(p.id) == null) return
        val u = url.text.toString().trim()
        if (u.isEmpty() || u.startsWith("http")) Providers.setUrl(p, u.trimEnd('/'))
        name?.text?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != p.name }?.let { Providers.renameCustom(p.id, it) }
        val k = key.text.toString().trim()
        if (k.isNotEmpty()) {
            key.text?.clear()
            val target = p
            Bg.run { Providers.setKey(target, k) }
        }
    }
}
