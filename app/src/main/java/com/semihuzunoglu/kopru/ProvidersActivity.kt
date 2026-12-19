package com.semihuzunoglu.kopru

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout

/** All providers with their state. Opening one shows its address and key. */
class ProvidersActivity : BaseActivity() {
    private lateinit var body: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        screenTitle(R.string.providers)
        body = scrollPage().second
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        body.removeAllViews()
        pageHeading(body, R.string.providers)
        body.addView(Ui.text(this, str(R.string.providers_intro)))
        Providers.all().forEach { p ->
            val state = when {
                Providers.ready(p) -> str(R.string.state_ready)
                Providers.url(p).isEmpty() -> str(R.string.state_no_address)
                else -> str(R.string.state_no_key)
            }
            body.addView(Ui.button(this, str(R.string.provider_with_state, p.name, state)) {
                startActivity(Intent(this, ProviderActivity::class.java).putExtra(ProviderActivity.EXTRA_ID, p.id))
            })
        }
        body.addView(Ui.spacer(this))
        body.addView(Ui.button(this, str(R.string.add_custom)) {
            Ui.ask(this, str(R.string.add_custom), "", str(R.string.custom_name_hint), str(R.string.add)) { name ->
                if (name.isNotBlank()) {
                    val p = Providers.addCustom(name.trim())
                    startActivity(Intent(this, ProviderActivity::class.java).putExtra(ProviderActivity.EXTRA_ID, p.id))
                }
            }
        })
    }
}
