package com.semihuzunoglu.kopru

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout

/**
 * Shown every time the app is opened, also from a notification or from sharing. One plain text
 * in the middle and an empty window title, so screen readers read only that text, once.
 */
class SplashActivity : BaseActivity() {
    companion object {
        private const val EXTRA_CHAT = "chat"

        /** The way into the app from outside: a notification or something shared. */
        fun intent(c: Context, chatId: String?, shared: Boolean = false): Intent {
            val i = Intent(c, SplashActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (chatId != null) i.putExtra(EXTRA_CHAT, chatId)
            if (shared) i.putExtra(ChatActivity.EXTRA_SHARED, true)
            return i
        }
    }

    private val h = Handler(Looper.getMainLooper())

    private val goOn = Runnable {
        val i = Intent(this, ChatActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        intent.getStringExtra(EXTRA_CHAT)?.let { i.putExtra(ChatActivity.EXTRA_ID, it) }
        if (intent.getBooleanExtra(ChatActivity.EXTRA_SHARED, false)) i.putExtra(ChatActivity.EXTRA_SHARED, true)
        startActivity(i)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // An empty window title: the screen reader does not read a window name first.
        title = ""
        val msg = "Semih Uzunoğlu tarafından kodlanmış ve geliştirilmiştir."
        val more = "Ayrıntılı bilgi için Yardım bölümüne bakabilirsiniz."
        val sp = SpannableString(msg + "\n\n" + more)
        sp.setSpan(RelativeSizeSpan(0.65f), msg.length, sp.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        sp.setSpan(ForegroundColorSpan(clr(R.color.text2)), msg.length, sp.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        val root = FrameLayout(this)
        root.setBackgroundColor(clr(R.color.bg))
        val label = makeText("", 24f)
        label.text = sp
        label.gravity = Gravity.CENTER
        label.setPadding(dp(32), dp(32), dp(32), dp(32))
        label.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        root.addView(label, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        fit(root)
        h.postDelayed(goOn, 5000)
    }

    override fun onDestroy() {
        h.removeCallbacks(goOn)
        super.onDestroy()
    }
}
