package com.semihuzunoglu.kopru

import android.content.Intent
import android.os.Bundle

/** All providers with their state. Opening one shows its address and key. */
class ProvidersActivity : BaseActivity() {
    private lateinit var adapter: RowsAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        screenTitle(R.string.providers)
        adapter = rowsPage()
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun open(id: String) {
        startActivity(Intent(this, ProviderActivity::class.java).putExtra(ProviderActivity.EXTRA_ID, id))
    }

    private fun render() {
        val rows = mutableListOf(
            Row.heading("title", l(R.string.providers), 1),
            Row.text("intro", l(R.string.providers_intro)),
        )
        Providers.all().forEach { p ->
            val state = when {
                Providers.ready(p) -> str(R.string.state_ready)
                Providers.url(p).isEmpty() -> str(R.string.state_no_address)
                else -> str(R.string.state_no_key)
            }
            rows.add(Row.button("p:${p.id}", t(str(R.string.provider_with_state, p.name, state))) { open(p.id) })
        }
        rows.add(Row.button("add", l(R.string.add_custom)) {
            Ui.ask(this, str(R.string.add_custom), "", str(R.string.custom_name_hint), str(R.string.add)) { name ->
                if (name.isNotBlank()) open(Providers.addCustom(name.trim()).id)
            }
        })
        adapter.submitList(rows)
    }
}
