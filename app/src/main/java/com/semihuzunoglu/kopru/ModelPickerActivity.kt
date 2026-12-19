package com.semihuzunoglu.kopru

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/** First the provider, then its model. The list can be searched and refreshed. */
class ModelPickerActivity : BaseActivity() {
    companion object {
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_ALLOW_NONE = "allow_none"
        private const val RESULT = "model"
        const val NONE = "\u0002none"

        fun intent(c: Context, title: String, allowNone: Boolean): Intent =
            Intent(c, ModelPickerActivity::class.java).putExtra(EXTRA_TITLE, title).putExtra(EXTRA_ALLOW_NONE, allowNone)

        fun result(data: Intent?): ModelRef? = ModelRef.parse(data?.getStringExtra(RESULT))

        fun isNone(data: Intent?) = data?.getStringExtra(RESULT) == NONE
    }

    private lateinit var root: LinearLayout
    private var provider: ProviderDef? = null
    private var models: List<ModelInfo> = emptyList()
    private var shown: List<ModelInfo> = emptyList()
    /** Each model with its name and id prepared for searching, made once per list. */
    private var index: List<Pair<ModelInfo, String>> = emptyList()
    private var indexOf: List<ModelInfo>? = null
    private var filterJob: Job? = null
    private lateinit var status: TextView
    private lateinit var search: EditText
    private lateinit var list: RecyclerView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = Text.span(intent.getStringExtra(EXTRA_TITLE) ?: str(R.string.choose_model), c = this)
        root = Ui.vertical(this).apply { layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT) }
        fit(root)
        setContentView(root)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (provider != null) showProviders() else finish()
            }
        })
        showProviders()
    }

    override fun onResume() {
        super.onResume()
        if (provider == null) showProviders()
    }

    private fun showProviders() {
        provider = null
        root.removeAllViews()
        root.addView(Ui.heading(this, str(R.string.choose_provider), 1))
        val ready = Providers.readyList()
        val scroll = android.widget.ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val body = Ui.vertical(this)
        scroll.addView(body)
        if (ready.isEmpty()) {
            body.addView(Ui.text(this, str(R.string.no_ready_providers)))
        }
        ready.forEach { p -> body.addView(Ui.button(this, p.name) { showModels(p) }) }
        if (intent.getBooleanExtra(EXTRA_ALLOW_NONE, false)) {
            body.addView(Ui.button(this, str(R.string.no_separate_model)) {
                setResult(Activity.RESULT_OK, Intent().putExtra(RESULT, NONE))
                finish()
            })
        }
        body.addView(Ui.button(this, str(R.string.open_providers)) { startActivity(Intent(this, ProvidersActivity::class.java)) })
        root.addView(scroll)
    }

    private fun showModels(p: ProviderDef) {
        provider = p
        root.removeAllViews()
        root.addView(Ui.heading(this, str(R.string.models_of, p.name), 1))
        search = Ui.input(this, str(R.string.search_models), false).apply { inputType = InputType.TYPE_CLASS_TEXT }
        root.addView(Ui.labelFor(this, str(R.string.search_models_label), search))
        root.addView(search)
        val r = Ui.row(this)
        r.addView(Ui.smallButton(this, str(R.string.refresh_models)) { load(p) })
        r.addView(Ui.smallButton(this, str(R.string.type_model)) { typeModel(p) })
        root.addView(r)
        status = Ui.text(this, "")
        root.addView(status)
        list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@ModelPickerActivity)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            adapter = ModelsAdapter()
        }
        root.addView(list)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { filter(true) }
        })
        Ui.setLabel(status, str(R.string.loading_models))
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.Default) { Providers.models(p) }
            if (provider != p) return@launch
            models = saved
            if (models.isEmpty()) load(p) else filter(false)
        }
    }

    private fun load(p: ProviderDef) {
        Ui.setLabel(status, str(R.string.loading_models))
        Ui.announce(status, str(R.string.loading_models))
        Generator.testProvider(p) { list, err ->
            if (provider != p) return@testProvider
            if (list != null) {
                models = list
                filter(announce = true, wait = false)
            } else {
                val msg = str(R.string.models_failed, Errors.message(err!!))
                Ui.setLabel(status, msg)
                Ui.announce(status, msg)
            }
        }
    }

    /** Searching runs in the background and waits for a short pause in typing; OpenRouter alone lists hundreds of models. */
    private fun filter(announce: Boolean, wait: Boolean = announce) {
        filterJob?.cancel()
        val q = Text.fold(search.text.toString())
        val all = models
        filterJob = lifecycleScope.launch {
            if (wait) delay(200)
            val found = withContext(Dispatchers.Default) {
                if (indexOf !== all) {
                    index = all.map { it to (Text.fold(it.name) + "\n" + Text.fold(it.id)) }
                    indexOf = all
                }
                if (q.isBlank()) all else index.filter { it.second.contains(q) }.map { it.first }
            }
            shown = found
            @Suppress("NotifyDataSetChanged")
            list.adapter?.notifyDataSetChanged()
            val msg = if (all.isEmpty()) str(R.string.no_models) else resources.getQuantityString(R.plurals.models_count, found.size, found.size)
            Ui.setLabel(status, msg)
            if (announce) Ui.announce(status, msg)
        }
    }

    private fun typeModel(p: ProviderDef) {
        Ui.ask(this, str(R.string.type_model), "", str(R.string.model_id_hint), str(R.string.choose)) {
            if (it.isNotBlank()) pick(ModelRef(p.id, it.trim()))
        }
    }

    private fun pick(ref: ModelRef) {
        setResult(Activity.RESULT_OK, Intent().putExtra(RESULT, ref.encode()))
        finish()
    }

    private fun describe(m: ModelInfo): String {
        val parts = mutableListOf(m.name)
        if (m.name != m.id) parts.add(m.id)
        if (m.context > 0) parts.add(str(R.string.context_size, m.context / 1000))
        if (m.vision == true) parts.add(str(R.string.reads_images))
        return parts.joinToString(", ")
    }

    inner class ModelsAdapter : RecyclerView.Adapter<ModelsAdapter.H>() {
        inner class H(val t: TextView) : RecyclerView.ViewHolder(t)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): H {
            val t = Ui.text(parent.context, "").apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                minHeight = parent.context.dp(48)
                isClickable = true
                isFocusable = true
                setBackgroundResource(android.R.drawable.list_selector_background)
            }
            return H(t)
        }

        override fun getItemCount() = shown.size

        override fun onBindViewHolder(h: H, position: Int) {
            val m = shown[position]
            Ui.setLabel(h.t, describe(m))
            h.t.setOnClickListener { provider?.let { p -> pick(ModelRef(p.id, m.id)) } }
        }
    }
}
