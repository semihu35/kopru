package com.semihuzunoglu.kopru

import android.content.Intent
import android.os.Bundle
import android.widget.Button

/** All providers with their state. Opening one shows its address and key. */
class ProvidersActivity : BaseActivity() {
    private val buttons = LinkedHashMap<String, Button>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        build()
    }

    override fun onResume() {
        super.onResume()
        // A custom provider may have been added or deleted meanwhile.
        if (buttons.keys.toList() != Providers.all().map { it.id }) build() else refresh()
    }

    private fun build() {
        val b = page("Sağlayıcılar")
        b.addV(makeText("Kullanmak istediğiniz sağlayıcıyı açın, adresini ve API anahtarınızı girin. Anahtarlar telefonda şifreli olarak saklanır. Ücretsiz başlamak isterseniz Yardım'daki Başlarken bölümüne bakın.", 15f), 12)
        buttons.clear()
        Providers.all().forEach { p ->
            val btn = makeButton("") {
                startActivity(Intent(this, ProviderActivity::class.java).putExtra(ProviderActivity.EXTRA_ID, p.id))
            }
            buttons[p.id] = btn
            b.addV(btn)
        }
        b.addV(makeButton("Özel sağlayıcı ekle") {
            promptText("Özel sağlayıcı ekle", "Sağlayıcının adı", "", "Ekle") { name ->
                if (name.isNotBlank()) {
                    val p = Providers.addCustom(name)
                    startActivity(Intent(this, ProviderActivity::class.java).putExtra(ProviderActivity.EXTRA_ID, p.id))
                }
            }
        }, 16)
        refresh()
    }

    private fun refresh() {
        Providers.all().forEach { p ->
            val state = when {
                Providers.ready(p) -> "hazır"
                Providers.url(p).isEmpty() -> "adres girilmedi"
                else -> "anahtar girilmedi"
            }
            buttons[p.id]?.text = p.name + ", " + state
        }
    }
}
