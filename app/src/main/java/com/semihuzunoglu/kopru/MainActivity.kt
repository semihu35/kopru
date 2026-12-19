package com.semihuzunoglu.kopru

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.text.DateFormat
import java.util.Date

/** The chat list: new chat, search, and the menus. */
class MainActivity : BaseActivity() {
    private lateinit var list: RecyclerView
    private lateinit var search: android.widget.EditText
    private lateinit var info: TextView
    private lateinit var setup: View
    private var shown: List<Chat> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        screenTitle(R.string.app_name)
        val root = Ui.vertical(this).apply { layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT) }
        fit(root)
        root.addView(Ui.heading(this, str(R.string.chats_heading), 1))
        root.addView(Ui.button(this, str(R.string.new_chat)) { openChat(null) })
        val r1 = Ui.row(this)
        r1.addView(Ui.smallButton(this, str(R.string.settings)) { startActivity(Intent(this, SettingsActivity::class.java)) })
        r1.addView(Ui.smallButton(this, str(R.string.help)) { startActivity(Intent(this, HelpActivity::class.java)) })
        root.addView(r1)
        val r2 = Ui.row(this)
        r2.addView(Ui.smallButton(this, str(R.string.about)) { TextPageActivity.open(this, "about") })
        r2.addView(Ui.smallButton(this, str(R.string.privacy)) { TextPageActivity.open(this, "privacy") })
        root.addView(r2)

        setup = Ui.vertical(this).apply {
            addView(Ui.text(this@MainActivity, str(R.string.setup_needed)))
            addView(Ui.button(this@MainActivity, str(R.string.open_providers)) {
                startActivity(Intent(this@MainActivity, ProvidersActivity::class.java))
            })
        }
        root.addView(setup)

        search = Ui.input(this, str(R.string.search_chats), false).apply {
            inputType = InputType.TYPE_CLASS_TEXT
            contentDescription = null
        }
        root.addView(Ui.labelFor(this, str(R.string.search_chats_label), search))
        root.addView(search)
        info = Ui.text(this, "")
        root.addView(info)

        list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            adapter = ChatsAdapter()
        }
        root.addView(list)
        setContentView(root)

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { refresh(true) }
        })
        handleShare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    private fun handleShare(i: Intent?) {
        if (i?.getBooleanExtra(ShareActivity.EXTRA_SHARED, false) == true && SharePayload.pending) {
            i.removeExtra(ShareActivity.EXTRA_SHARED)
            startActivity(Intent(this, ChatActivity::class.java).putExtra(ChatActivity.EXTRA_SHARED, true))
        }
    }

    override fun onResume() {
        super.onResume()
        refresh(false)
    }

    private fun refresh(fromSearch: Boolean) {
        setup.visibility = if (Providers.readyList().isEmpty()) View.VISIBLE else View.GONE
        val q = search.text.toString()
        shown = ChatStore.search(q)
        list.adapter?.notifyDataSetChanged()
        val msg = when {
            ChatStore.all().isEmpty() -> str(R.string.no_chats)
            shown.isEmpty() -> str(R.string.no_results)
            q.isNotBlank() -> resources.getQuantityString(R.plurals.results_found, shown.size, shown.size)
            else -> ""
        }
        Ui.setLabel(info, msg)
        info.visibility = if (msg.isEmpty()) View.GONE else View.VISIBLE
        if (fromSearch && q.isNotBlank()) Ui.announce(info, msg)
    }

    private fun openChat(c: Chat?) {
        val i = Intent(this, ChatActivity::class.java)
        if (c != null) i.putExtra(ChatActivity.EXTRA_ID, c.id)
        startActivity(i)
    }

    private fun describe(c: Chat): String {
        val parts = mutableListOf(c.title.ifBlank { str(R.string.untitled_chat) })
        if (c.pinned) parts.add(str(R.string.pinned))
        parts.add(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Text.locale(Text.uiLang(this))).format(Date(c.updated)))
        return parts.joinToString(", ")
    }

    private fun options(c: Chat) {
        val items = listOf(
            if (c.pinned) R.string.unpin else R.string.pin,
            R.string.rename,
            R.string.delete_chat
        )
        Ui.dialog(this).setTitle(Text.span(c.title.ifBlank { str(R.string.untitled_chat) }, c = this))
            .setItems(Ui.items(this, items)) { _, w ->
                when (items[w]) {
                    R.string.pin, R.string.unpin -> {
                        c.pinned = !c.pinned
                        ChatStore.save(c)
                        refresh(false)
                        Ui.announce(list, str(if (c.pinned) R.string.pinned_done else R.string.unpinned_done))
                    }
                    R.string.rename -> Ui.ask(this, str(R.string.rename), c.title, str(R.string.chat_name), str(R.string.save)) {
                        if (it.isNotBlank()) {
                            c.title = it.trim()
                            ChatStore.save(c)
                            refresh(false)
                        }
                    }
                    R.string.delete_chat -> Ui.confirm(this, str(R.string.delete_chat_q), str(R.string.cannot_undo), str(R.string.delete)) {
                        ChatStore.delete(c)
                        refresh(false)
                        Ui.announce(list, str(R.string.chat_deleted))
                    }
                }
            }
            .setNegativeButton(l(R.string.close), null)
            .show()
    }

    inner class ChatsAdapter : RecyclerView.Adapter<ChatsAdapter.H>() {
        inner class H(val row: LinearLayout, val title: TextView, val more: View) : RecyclerView.ViewHolder(row)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): H {
            val c = parent.context
            val row = Ui.row(c).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                setPadding(0, c.dp(4), 0, c.dp(4))
            }
            val title = Ui.text(c, "").apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                minHeight = c.dp(48)
                isClickable = true
                isFocusable = true
                setBackgroundResource(android.R.drawable.list_selector_background)
            }
            val more = Ui.smallButton(c, str(R.string.more_options)) {}.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            row.addView(title)
            row.addView(more)
            return H(row, title, more)
        }

        override fun getItemCount() = shown.size

        override fun onBindViewHolder(h: H, position: Int) {
            val c = shown[position]
            Ui.setLabel(h.title, describe(c))
            h.title.setOnClickListener { openChat(c) }
            h.title.setOnLongClickListener { options(c); true }
            h.more.setOnClickListener { options(c) }
        }
    }
}
