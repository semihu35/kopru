package com.semihuzunoglu.kopru

import android.content.Context
import android.content.res.Configuration

/**
 * Strings for code that runs outside a screen (errors, announcements).
 * Always uses the language the user picked, also on Android versions that do not
 * apply the app language to the whole process.
 */
object Strings {
    private var cachedLang = ""
    private var cached: Context? = null

    fun ctx(): Context {
        val lang = Text.uiLang()
        val c = cached
        if (c != null && lang == cachedLang) return c
        val conf = Configuration(App.instance.resources.configuration)
        conf.setLocale(Text.locale(lang))
        return App.instance.createConfigurationContext(conf).also {
            cached = it
            cachedLang = lang
        }
    }

    fun get(id: Int, vararg args: Any): String = if (args.isEmpty()) ctx().getString(id) else ctx().getString(id, *args)

    fun plural(id: Int, n: Int, vararg args: Any): String = ctx().resources.getQuantityString(id, n, *args)
}
