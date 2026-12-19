package com.semihuzunoglu.kopru

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat

/**
 * Shown on every launch for a few seconds. One plain line of text in the middle,
 * an empty window title so screen readers do not read a window name, and focus
 * placed straight on the text.
 */
class SplashActivity : AppCompatActivity() {
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        syncLanguage()
        title = ""
        window.setTitle("")

        val line1 = str(R.string.splash_line1)
        val line2 = str(R.string.splash_line2)
        val sb = SpannableStringBuilder(line1).append("\n\n")
        val start = sb.length
        sb.append(line2)
        sb.setSpan(RelativeSizeSpan(0.72f), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

        val tv = TextView(this).apply {
            text = Text.span(sb, c = this@SplashActivity)
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(this@SplashActivity, R.color.splash_text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setPadding(dp(28), dp(28), dp(28), dp(28))
            isFocusable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@SplashActivity, R.color.splash_bg))
            addView(tv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }
        window.statusBarColor = Color.TRANSPARENT
        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = finishAffinity()
        })

        val focus = Runnable {
            tv.requestFocus()
            tv.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
        }
        handler.postDelayed(focus, 250)
        handler.postDelayed(focus, 700)
        handler.postDelayed({ next() }, 5000)
    }

    /** Keeps our saved choice and Android's per-app language setting the same. */
    private fun syncLanguage() {
        val sys = AppCompatDelegate.getApplicationLocales()
        val sysLang = if (sys.isEmpty) "" else (sys[0]?.language ?: "")
        val chosen = Prefs.language
        if (sysLang == "tr" || sysLang == "en") {
            if (chosen != sysLang && chosen.isNotEmpty()) Prefs.language = sysLang
        } else if (chosen.isNotEmpty()) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(chosen))
        }
    }

    private fun next() {
        if (isFinishing) return
        val target = if (Prefs.language.isEmpty()) LanguageActivity::class.java else ChatActivity::class.java
        val i = Intent(this, target).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (intent.getBooleanExtra(ShareActivity.EXTRA_SHARED, false)) i.putExtra(ShareActivity.EXTRA_SHARED, true)
        startActivity(i)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
