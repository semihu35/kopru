package com.semihuzunoglu.kopru

import android.app.Application
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatDelegate
import java.util.concurrent.Executors

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        Prefs.init(this)
        applyTheme()
        ChatStore.preload()
    }

    companion object {
        lateinit var instance: App
            private set

        fun applyTheme() {
            AppCompatDelegate.setDefaultNightMode(
                when (Prefs.theme) {
                    "light" -> AppCompatDelegate.MODE_NIGHT_NO
                    "dark" -> AppCompatDelegate.MODE_NIGHT_YES
                    else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                }
            )
        }
    }
}

/** Background work and the way back to the screen. */
object Bg {
    private val pool = Executors.newCachedThreadPool()
    private val main = Handler(Looper.getMainLooper())

    fun run(block: () -> Unit) {
        pool.execute(block)
    }

    fun ui(block: () -> Unit) {
        main.post(block)
    }

    fun later(ms: Long, block: Runnable) {
        main.postDelayed(block, ms)
    }

    fun cancel(block: Runnable) {
        main.removeCallbacks(block)
    }

    val isMain: Boolean get() = Looper.myLooper() == Looper.getMainLooper()
}
