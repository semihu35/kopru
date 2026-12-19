package com.semihuzunoglu.kopru

import android.content.Context
import android.text.SpannableString
import android.text.Spanned
import android.text.style.LocaleSpan
import java.util.Locale

object Text {
    private val trLocale = Locale("tr", "TR")

    /** The language the interface is shown in right now. */
    fun uiLang(c: Context? = null): String {
        val chosen = Prefs.language
        if (chosen.isNotEmpty()) return chosen
        val ctx = c ?: App.instance
        val l = ctx.resources.configuration.locales[0].language
        return if (l == "tr") "tr" else "en"
    }

    fun locale(lang: String): Locale = if (lang == "tr") trLocale else Locale.US

    /**
     * The phone's own language. Screen readers speak in this language by default, so text in this
     * language needs no mark. Marking every text forces the speech engine to switch voices on each
     * item, which makes screen readers respond slowly.
     */
    val systemLang: String
        get() = android.content.res.Resources.getSystem().configuration.locales[0].language.let { if (it == "tr") "tr" else "en" }

    /** True when text in [lang] must carry a language mark to be spoken with the right voice. */
    fun needsMark(lang: String) = lang != systemLang

    /**
     * Marks text with a language so screen readers pick the right voice.
     * Without this, some readers speak Turkish words with an English voice or the other way round.
     */
    fun span(cs: CharSequence?, lang: String? = null, c: Context? = null): CharSequence {
        if (cs.isNullOrEmpty()) return cs ?: ""
        val target = lang ?: uiLang(c)
        if (!needsMark(target)) return cs
        val l = locale(target)
        val s = if (cs is SpannableString) cs else SpannableString(cs)
        s.getSpans(0, s.length, LocaleSpan::class.java).forEach { s.removeSpan(it) }
        s.setSpan(LocaleSpan(l), 0, s.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        return s
    }

    /** For model replies: mark only when the language is clear, otherwise let the reader decide. */
    fun spanAuto(cs: CharSequence): CharSequence {
        val lang = detect(cs.toString()) ?: return cs
        return span(cs, lang)
    }

    private val trWords = setOf(
        "ve", "bir", "bu", "için", "ile", "da", "de", "ne", "çok", "daha", "gibi", "olarak", "ama",
        "var", "yok", "şu", "ben", "sen", "biz", "siz", "olan", "kadar", "değil", "nasıl", "neden", "evet"
    )
    private val enWords = setOf(
        "the", "and", "is", "of", "to", "you", "for", "with", "that", "this", "are", "it", "in",
        "on", "be", "can", "your", "not", "or", "as", "have", "will", "from", "what", "how", "yes"
    )

    private val wordRegex = Regex("[\\p{L}]+")

    fun detect(s: String): String? {
        val sample = if (s.length > 4000) s.substring(0, 4000) else s
        var tr = 0
        var en = 0
        sample.forEach { if (it in "ğĞışŞİçÇöÖüÜ") tr += 2 }
        wordRegex.findAll(sample.lowercase(trLocale)).forEach {
            val w = it.value
            if (w in trWords) tr += 3
            if (w in enWords) en += 3
        }
        if (tr == 0 && en == 0) return null
        return when {
            tr > en * 1.5 -> "tr"
            en > tr * 1.5 -> "en"
            else -> null
        }
    }

    /** Lowercase without accents, so "Iş" and "is" both match "ış" style searches. */
    fun fold(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            sb.append(
                when (ch) {
                    'I', 'ı', 'İ', 'i' -> 'i'
                    'Ş', 'ş' -> 's'
                    'Ğ', 'ğ' -> 'g'
                    'Ü', 'ü' -> 'u'
                    'Ö', 'ö' -> 'o'
                    'Ç', 'ç' -> 'c'
                    else -> ch.lowercaseChar()
                }
            )
        }
        return sb.toString()
    }

    /** Rough token count. Good enough to decide what fits. */
    fun tokens(s: String): Int = (s.length / 3.2).toInt() + 1
}
