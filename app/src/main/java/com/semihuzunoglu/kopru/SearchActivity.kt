package com.semihuzunoglu.kopru

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.TextView

/** Searches chat titles and messages. Picking a result opens that chat. */
class SearchActivity : BaseActivity() {
    companion object {
        private const val RESULT = "chat"

        fun result(data: Intent?): String? = data?.getStringExtra(RESULT)
    }

    private val adapter = RowAdapter()
    private lateinit var status: TextView
    private var token = 0
    private val typed = Runnable { search(true) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        listPage("Sohbetlerde ara", adapter)
        val q = makeInput("Başlıkta ya da mesajlarda arayın")
        box.addV(q, 8)
        status = makeText("", 15f)
        box.addV(status, 6)
        q.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                // Waits for a short pause in typing, so the chats are not searched for every letter.
                Bg.cancel(typed)
                Bg.later(350, typed)
            }
        })
        query = q
        search(false)
        q.requestFocus()
    }

    private lateinit var query: android.widget.EditText

    override fun onDestroy() {
        Bg.cancel(typed)
        super.onDestroy()
    }

    private fun search(announce: Boolean) {
        val q = query.text.toString()
        val t = ++token
        Bg.run {
            val found = ChatStore.search(q)
            val total = ChatStore.count()
            Bg.ui {
                if (t != token || isDestroyed) return@ui
                adapter.submit(found.map { c ->
                    Row(c.title.ifBlank { "Adsız sohbet" } + if (c.pinned) ", sabitli" else "", onClick = {
                        setResult(Activity.RESULT_OK, Intent().putExtra(RESULT, c.id))
                        finish()
                    })
                })
                val msg = when {
                    total == 0 -> "Henüz sohbet yok."
                    found.isEmpty() -> "Aramanızla eşleşen sohbet bulunamadı."
                    q.isBlank() -> "$total sohbet var."
                    else -> "${found.size} sohbet bulundu."
                }
                status.text = msg
                if (announce) status.announce(msg)
            }
        }
    }
}
