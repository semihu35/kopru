package com.semihuzunoglu.kopru

import android.content.ClipboardManager
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.materialswitch.MaterialSwitch

/** Address, key, connection test and model list for one provider. */
class ProviderActivity : BaseActivity() {
    companion object {
        const val EXTRA_ID = "provider"
    }

    private lateinit var p: ProviderDef
    private lateinit var body: LinearLayout
    private lateinit var url: EditText
    private lateinit var key: EditText
    private var name: EditText? = null
    private lateinit var keyState: TextView
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val found = Providers.get(intent.getStringExtra(EXTRA_ID) ?: "")
        if (found == null) { finish(); return }
        p = found
        title = Text.span(p.name, c = this)
        body = scrollPage().second
        body.addView(Ui.heading(this, p.name, 1))
        if (p.id == "evren") body.addView(Ui.text(this, str(R.string.evren_note)))
        if (p.custom) body.addView(Ui.text(this, str(R.string.custom_note)))

        if (p.custom) {
            val n = Ui.input(this, str(R.string.custom_name_hint), false).apply { setText(p.name) }
            body.addView(Ui.labelFor(this, str(R.string.provider_name), n))
            body.addView(n)
            name = n
        }

        url = Ui.input(this, str(R.string.address_hint), false).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(Providers.url(p))
        }
        body.addView(Ui.labelFor(this, str(R.string.address), url))
        body.addView(url)
        if (p.defaultUrl.isNotEmpty()) {
            body.addView(Ui.button(this, str(R.string.reset_address)) {
                url.setText(p.defaultUrl)
                Ui.announce(url, str(R.string.address_reset_done))
            })
        }

        key = Ui.input(this, str(R.string.key_hint), false).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        body.addView(Ui.labelFor(this, str(R.string.api_key), key))
        body.addView(key)
        keyState = Ui.text(this, "")
        body.addView(keyState)
        body.addView(MaterialSwitch(this).apply {
            text = l(R.string.show_key)
            minHeight = dp(48)
            setOnCheckedChangeListener { _, on ->
                val sel = key.selectionEnd
                key.inputType = InputType.TYPE_CLASS_TEXT or if (on) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else InputType.TYPE_TEXT_VARIATION_PASSWORD
                key.setSelection(sel.coerceIn(0, key.text.length))
            }
        })
        body.addView(Ui.button(this, str(R.string.paste_key)) {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            val t = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
            if (t.isNullOrEmpty()) Ui.announce(key, str(R.string.clipboard_empty))
            else {
                key.setText(t)
                Ui.announce(key, str(R.string.key_pasted))
            }
        })

        body.addView(Ui.button(this, str(R.string.save)) { save(true) })
        body.addView(Ui.button(this, str(R.string.test_connection)) { test() })
        status = Ui.text(this, "")
        body.addView(status)
        body.addView(Ui.button(this, str(R.string.delete_key)) {
            Ui.confirm(this, str(R.string.delete_key_q), null, str(R.string.delete)) {
                Providers.setKey(p, null)
                updateKeyState()
                Ui.announce(keyState, str(R.string.key_deleted))
            }
        })
        if (p.custom) {
            body.addView(Ui.button(this, str(R.string.delete_provider)) {
                Ui.confirm(this, str(R.string.delete_provider_q), null, str(R.string.delete)) {
                    Providers.removeCustom(p.id)
                    finish()
                }
            })
        }
        updateKeyState()
        val count = Providers.models(p).size
        if (count > 0) Ui.setLabel(status, resources.getQuantityString(R.plurals.models_saved, count, count))
    }

    private fun updateKeyState() {
        Ui.setLabel(keyState, str(if (Providers.hasKey(p)) R.string.key_saved else R.string.key_missing))
    }

    /** Saves the address and the key. Encrypting the key uses the Android Keystore, so it runs in the background. */
    private fun save(announce: Boolean, then: (() -> Unit)? = null) {
        val u = url.text.toString().trim().trimEnd('/')
        if (u.isNotEmpty() && !u.startsWith("https://") && !u.startsWith("http://")) {
            Ui.announce(url, str(R.string.address_invalid))
            Ui.setLabel(status, str(R.string.address_invalid))
            return
        }
        Providers.setUrl(p, u)
        name?.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            Providers.renameCustom(p.id, it)
            p = Providers.get(p.id) ?: p
            title = Text.span(p.name, c = this)
        }
        val k = key.text.toString().trim()
        if (k.isNotEmpty()) key.text?.clear()
        lifecycleScope.launch {
            if (k.isNotEmpty()) withContext(Dispatchers.IO) { Providers.setKey(p, k) }
            updateKeyState()
            if (announce) {
                Ui.setLabel(status, str(R.string.saved))
                Ui.announce(status, str(R.string.saved))
            }
            then?.invoke()
        }
    }

    private fun test() {
        save(false) {
            if (Providers.url(p).isEmpty()) {
                Ui.setLabel(status, str(R.string.err_no_address))
                Ui.announce(status, str(R.string.err_no_address))
                return@save
            }
            Ui.setLabel(status, str(R.string.testing))
            Ui.announce(status, str(R.string.testing))
            Generator.testProvider(p) { list, err ->
                val msg = if (list != null) {
                    resources.getQuantityString(R.plurals.test_ok, list.size, list.size)
                } else str(R.string.test_failed, Errors.message(err!!))
                Ui.setLabel(status, msg)
                Ui.announce(status, msg)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        if (::url.isInitialized && Providers.get(p.id) != null) {
            val u = url.text.toString().trim()
            if (u.isEmpty() || u.startsWith("http")) Providers.setUrl(p, u.trimEnd('/'))
            val k = key.text.toString().trim()
            if (k.isNotEmpty()) {
                key.text?.clear()
                val target = p
                Generator.io { Providers.setKey(target, k) }
            }
        }
    }
}
