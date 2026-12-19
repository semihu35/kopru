package com.semihuzunoglu.kopru

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/** Asked once, on the first launch. Can be changed later in Settings. */
class LanguageActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Prefs.language.isNotEmpty()) {
            goOn()
            return
        }
        // Both languages on purpose: the user has not picked one yet.
        title = android.text.SpannableStringBuilder(Text.span("Dil seçimi", "tr")).append(", ").append(Text.span("Language", "en"))
        val (_, body) = scrollPage()
        body.addView(Ui.heading(this, Text.span("Dil seçin", "tr"), 1).apply { text = Text.span("Dil seçin", "tr") })
        body.addView(Ui.text(this, "").apply { text = Text.span("Uygulama hangi dilde olsun? Sonra Ayarlar'dan değiştirebilirsiniz.", "tr") })
        body.addView(Ui.button(this, "") { choose("tr") }.apply { text = Text.span("Türkçe", "tr") })
        body.addView(Ui.spacer(this, 20))
        body.addView(Ui.heading(this, "", 1).apply { text = Text.span("Choose your language", "en") })
        body.addView(Ui.text(this, "").apply { text = Text.span("Which language should the app use? You can change it later in Settings.", "en") })
        body.addView(Ui.button(this, "") { choose("en") }.apply { text = Text.span("English", "en") })
    }

    private fun choose(lang: String) {
        Prefs.language = lang
        val current = resources.configuration.locales[0].language
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(lang))
        // When the language really changes, this screen is rebuilt and onCreate continues from there.
        if (current == lang) goOn()
    }

    private fun goOn() {
        val i = Intent(this, ChatActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (intent.getBooleanExtra(ShareActivity.EXTRA_SHARED, false)) i.putExtra(ShareActivity.EXTRA_SHARED, true)
        startActivity(i)
        finish()
    }
}
