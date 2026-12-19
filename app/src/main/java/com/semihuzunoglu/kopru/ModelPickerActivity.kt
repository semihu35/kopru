package com.semihuzunoglu.kopru

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Choosing a model: first the provider, then, on its own screen, the provider's models.
 * The model list can be searched and refreshed, and a model's id can be typed by hand.
 */
class ModelPickerActivity : BaseActivity() {
    companion object {
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_ALLOW_NONE = "allow_none"
        private const val EXTRA_PROVIDER = "provider"
        private const val RESULT = "model"
        private const val NONE = "\u0002none"

        fun intent(c: Context, title: String, allowNone: Boolean): Intent =
            Intent(c, ModelPickerActivity::class.java).putExtra(EXTRA_TITLE, title).putExtra(EXTRA_ALLOW_NONE, allowNone)

        fun result(data: Intent?): ModelRef? = ModelRef.parse(data?.getStringExtra(RESULT))

        fun isNone(data: Intent?) = data?.getStringExtra(RESULT) == NONE
    }

    private var shownProviders: List<String> = emptyList()

    // The models screen hands its pick back through this screen.
    private val pickFromProvider = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK && r.data != null) {
            setResult(Activity.RESULT_OK, r.data)
            finish()
        }
    }

    // Models screen state.
    private var provider: ProviderDef? = null
    private val adapter = RowAdapter()
    private var models: List<ModelInfo> = emptyList()
    private var index: List<Pair<ModelInfo, String>> = emptyList()
    private lateinit var search: EditText
    private lateinit var status: TextView
    private var token = 0
    private val typed = Runnable { filter(true) }
    private var termsButton: Button? = null

    // After the terms are accepted, the models are loaded again.
    private val openTerms = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            termsButton?.visibility = View.GONE
            provider?.let { load(it) }
        } else if (::status.isInitialized) status.announce(status.text)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pid = intent.getStringExtra(EXTRA_PROVIDER)
        if (pid != null) {
            val p = Providers.get(pid)
            if (p == null) { finish(); return }
            showModels(p)
        } else showProviders()
    }

    override fun onResume() {
        super.onResume()
        // Coming back from the providers screen: show providers that became ready.
        if (provider == null && shownProviders != Providers.readyList().map { it.id }) showProviders()
    }

    override fun onDestroy() {
        Bg.cancel(typed)
        super.onDestroy()
    }

    private fun showProviders() {
        val b = page(intent.getStringExtra(EXTRA_TITLE) ?: "Model seç")
        b.addV(makeHeading("Sağlayıcı seçin"), 16)
        val ready = Providers.readyList()
        shownProviders = ready.map { it.id }
        if (ready.isEmpty()) b.addV(makeText("Henüz anahtarı girilmiş bir sağlayıcı yok.", 16f))
        ready.forEach { p ->
            b.addV(makeButton(p.name) {
                pickFromProvider.launch(Intent(this, ModelPickerActivity::class.java).putExtra(EXTRA_PROVIDER, p.id))
            })
        }
        if (intent.getBooleanExtra(EXTRA_ALLOW_NONE, false)) {
            b.addV(makeButton("Ayrı model kullanma") {
                setResult(Activity.RESULT_OK, Intent().putExtra(RESULT, NONE))
                finish()
            }, 16)
        }
        b.addV(makeButton("Sağlayıcıları aç") { startActivity(Intent(this, ProvidersActivity::class.java)) }, 16)
    }

    private fun showModels(p: ProviderDef) {
        provider = p
        listPage(p.name + " modelleri", adapter)
        search = makeInput("Modellerde arayın, örneğin free")
        box.addV(search, 8)
        box.addV(buttonRow(makeButton("Modelleri yenile") { load(p) }, makeButton("Model adını elle yaz") { typeModel(p) }), 6)
        status = makeText("Modeller yükleniyor.", 15f)
        box.addV(status, 6)
        termsButton = makeButton("Kullanım koşullarını aç") { openTerms.launch(TermsActivity.intent(this, p.id)) }.also {
            it.visibility = View.GONE
            box.addV(it, 6)
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                Bg.cancel(typed)
                Bg.later(250, typed)
            }
        })
        Bg.run {
            val saved = Providers.models(p)
            Bg.ui {
                if (isDestroyed) return@ui
                setModels(saved)
                if (saved.isEmpty()) load(p) else filter(false)
            }
        }
    }

    private fun setModels(list: List<ModelInfo>) {
        models = list
        index = list.map { it to (Text.fold(it.name) + "\n" + Text.fold(it.id)) }
    }

    private fun load(p: ProviderDef) {
        status.text = "Modeller yükleniyor."
        status.announce("Modeller yükleniyor.")
        Generator.testProvider(p) { list, err ->
            if (isDestroyed) return@testProvider
            if (list != null) {
                termsButton?.visibility = View.GONE
                setModels(list)
                filter(true)
            } else {
                val msg = "Modeller alınamadı. " + Errors.message(err!!)
                status.text = msg
                if (TermsActivity.needed(err)) {
                    termsButton?.visibility = View.VISIBLE
                    openTerms.launch(TermsActivity.intent(this, p.id))
                } else status.announce(msg)
            }
        }
    }

    /** OpenRouter alone lists hundreds of models, so searching runs in the background. */
    private fun filter(announce: Boolean) {
        val q = Text.fold(search.text.toString().trim())
        val all = models
        val idx = index
        val t = ++token
        Bg.run {
            val found = if (q.isEmpty()) all else idx.filter { it.second.contains(q) }.map { it.first }
            Bg.ui {
                if (t != token || isDestroyed) return@ui
                val p = provider ?: return@ui
                adapter.submit(found.map { m -> Row(describe(m), onClick = { pick(ModelRef(p.id, m.id)) }) })
                val msg = if (all.isEmpty()) "Model listesi boş. Modelleri yenileyin ya da model adını elle yazın." else "${found.size} model"
                status.text = msg
                if (announce) status.announce(msg)
            }
        }
    }

    private fun typeModel(p: ProviderDef) {
        promptText("Model adını elle yaz", "Model adı", "", "Seç") {
            if (it.isNotBlank()) pick(ModelRef(p.id, it))
        }
    }

    private fun pick(ref: ModelRef) {
        setResult(Activity.RESULT_OK, Intent().putExtra(RESULT, ref.encode()))
        finish()
    }

    private fun describe(m: ModelInfo): String {
        val parts = mutableListOf(m.name)
        if (m.name != m.id) parts.add(m.id)
        if (m.context > 0) parts.add("bağlam ${m.context / 1000} bin token")
        if (m.vision == true) parts.add("resim okur")
        if (m.priceIn == 0.0 && m.priceOut == 0.0 || m.id.endsWith(":free")) parts.add("ücretsiz")
        return parts.joinToString(", ")
    }
}
