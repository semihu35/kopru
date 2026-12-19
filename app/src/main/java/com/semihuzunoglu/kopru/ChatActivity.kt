package com.semihuzunoglu.kopru

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch

/** One pending group of files chosen for the next message, e.g. one zip with many files inside. */
class PendingGroup(val label: String, val files: List<Attachment>)

class ChatActivity : BaseActivity(), Generator.Listener {
    companion object {
        const val EXTRA_ID = "chat_id"
        const val EXTRA_SHARED = "shared"
    }

    private lateinit var chat: Chat
    private lateinit var list: RecyclerView
    private lateinit var adapter: MessagesAdapter
    private lateinit var input: EditText
    private lateinit var sendButton: MaterialButton
    private lateinit var modelButton: MaterialButton
    private lateinit var webSwitch: MaterialSwitch
    private lateinit var pendingBox: LinearLayout
    private lateinit var editBanner: LinearLayout
    private lateinit var contextBanner: LinearLayout
    private val pending = mutableListOf<PendingGroup>()
    private var editing: Message? = null
    private val expandedThinking = mutableSetOf<String>()
    private var saveText: String = ""

    private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) addFiles(uris)
    }

    private val pickModel = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        ModelPickerActivity.result(r.data)?.let { ref ->
            chat.model = ref
            if (chat.messages.isNotEmpty()) ChatStore.save(chat)
            updateTop()
            Ui.announce(modelButton, str(R.string.model_selected, Providers.label(ref)))
        }
    }

    private val dictation = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val text = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (r.resultCode == RESULT_OK && !text.isNullOrBlank()) insertText(text)
        input.requestFocus()
    }

    private val saveFile = registerForActivityResult(SaveFileContract()) { uri ->
        if (uri != null) writeTo(uri, saveText)
    }

    private val notifyPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val pickProfile = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        ProfilesActivity.result(r.data)?.let { id ->
            chat.profile = id
            if (chat.messages.isNotEmpty()) ChatStore.save(chat)
            val name = Prefs.profile(id)?.name ?: str(R.string.no_profile)
            Ui.announce(input, str(R.string.profile_selected, name))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra(EXTRA_ID)
        chat = id?.let { ChatStore.get(it) } ?: Chat(model = Prefs.defaultModel, profile = Prefs.defaultProfile)
        buildUi()
        if (intent.getBooleanExtra(EXTRA_SHARED, false)) takeShared()
        rebuild()
        list.post { scrollToEnd() }
    }

    private fun titleText() = chat.title.ifBlank { str(R.string.new_chat) }

    private fun buildUi() {
        title = Text.span(titleText(), c = this)
        val root = Ui.vertical(this).apply { layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT) }
        fit(root)

        val top = Ui.row(this)
        modelButton = Ui.smallButton(this, "") { openPicker() }
        top.addView(modelButton)
        top.addView(Ui.smallButton(this, str(R.string.chat_options)) { chatOptions() })
        root.addView(top)
        webSwitch = MaterialSwitch(this).apply {
            text = l(R.string.web_search)
            minHeight = dp(48)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f * Ui.textScale())
            setOnCheckedChangeListener { _, on ->
                if (chat.webSearch != on) {
                    chat.webSearch = on
                    if (chat.messages.isNotEmpty()) ChatStore.save(chat)
                }
            }
        }
        root.addView(webSwitch)

        contextBanner = Ui.vertical(this).apply {
            visibility = View.GONE
            addView(Ui.text(this@ChatActivity, str(R.string.context_nearly_full)))
            addView(Ui.button(this@ChatActivity, str(R.string.summarize_new_chat)) { summarize() })
        }
        root.addView(contextBanner)

        adapter = MessagesAdapter()
        list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@ChatActivity).apply { stackFromEnd = false }
            this.adapter = this@ChatActivity.adapter
            itemAnimator = null
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        root.addView(list)

        editBanner = Ui.row(this).apply {
            visibility = View.GONE
            addView(Ui.text(this@ChatActivity, str(R.string.editing_message)).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(Ui.smallButton(this@ChatActivity, str(R.string.cancel_edit)) { cancelEdit() }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            })
        }
        root.addView(editBanner)

        pendingBox = Ui.vertical(this)
        root.addView(pendingBox)

        // The message box is created once and never replaced, disabled or given a new input type,
        // so the keyboard's voice typing is not interrupted.
        input = Ui.input(this, str(R.string.message_hint), true).apply {
            maxLines = 8
            isVerticalScrollBarEnabled = true
            contentDescription = null
        }
        root.addView(Ui.labelFor(this, str(R.string.message_label), input))
        root.addView(input)

        val bottom = Ui.row(this)
        bottom.addView(Ui.smallButton(this, str(R.string.attach)) { pickFiles.launch(arrayOf("*/*")) })
        bottom.addView(Ui.smallButton(this, str(R.string.dictate)) { dictate() })
        sendButton = Ui.smallButton(this, str(R.string.send)) { if (Generator.isRunning(chat.id)) stop() else send() }
        bottom.addView(sendButton)
        root.addView(bottom)
        root.addView(Ui.button(this, str(R.string.read_last)) { readLast() })
        setContentView(root)
        updateTop()
    }

    override fun onResume() {
        super.onResume()
        Generator.visibleChat = chat.id
        Generator.addListener(this)
        updateTop()
        updateSend()
        rebuild()
    }

    override fun onPause() {
        if (Generator.visibleChat == chat.id) Generator.visibleChat = null
        Generator.removeListener(this)
        super.onPause()
    }

    private fun updateTop() {
        val ref = chat.model ?: Prefs.defaultModel
        Ui.setLabel(modelButton, if (ref == null) str(R.string.choose_model) else str(R.string.model_is, Providers.label(ref)))
        val p = ref?.let { Providers.get(it.provider) }
        webSwitch.visibility = if (p?.webSearch == true) View.VISIBLE else View.GONE
        if (webSwitch.isChecked != chat.webSearch) webSwitch.isChecked = chat.webSearch
        contextBanner.visibility = if (chat.contextWarned && chat.messages.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun updateSend() {
        val running = Generator.isRunning(chat.id)
        Ui.setLabel(sendButton, str(if (running) R.string.stop else R.string.send))
    }

    private fun openPicker() {
        pickModel.launch(ModelPickerActivity.intent(this, str(R.string.choose_model_for_chat), false))
    }

    // ---------- sending ----------

    private fun send() {
        if (Generator.runningChat != null) {
            Ui.announce(input, str(R.string.wait_running))
            return
        }
        val text = input.text.toString().trim()
        val files = pending.flatMap { it.files }
        if (text.isEmpty() && files.isEmpty()) {
            Ui.announce(input, str(R.string.empty_message))
            return
        }
        if (Generator.candidates(chat, files.any { it.kind != "text" }).isEmpty()) {
            Ui.dialog(this).setTitle(l(R.string.no_model_title)).setMessage(l(R.string.err_no_model))
                .setPositiveButton(l(R.string.choose_model)) { _, _ -> openPicker() }
                .setNeutralButton(l(R.string.open_providers)) { _, _ -> startActivity(Intent(this, ProvidersActivity::class.java)) }
                .setNegativeButton(l(R.string.close), null).show()
            return
        }
        editing?.let { e ->
            val idx = chat.messages.indexOf(e)
            if (idx >= 0) while (chat.messages.size > idx) chat.messages.removeAt(chat.messages.size - 1)
        }
        editing = null
        editBanner.visibility = View.GONE
        val m = Message(role = "user", text = text, files = files.map { it.copy() }.toMutableList())
        chat.messages.add(m)
        if (chat.title.isBlank()) {
            chat.title = (text.lineSequence().firstOrNull { it.isNotBlank() } ?: files.firstOrNull()?.name ?: "").take(60)
            title = Text.span(titleText(), c = this)
        }
        pending.clear()
        renderPending()
        input.text?.clear()
        ChatStore.save(chat)
        startReply()
    }

    private fun startReply() {
        askNotifications()
        Generator.start(chat)
        updateSend()
        rebuild()
        scrollToEnd()
        Ui.announce(input, str(R.string.sent_waiting))
    }

    private fun stop() {
        Generator.stop()
    }

    /** Asked once, so a finished reply can be reported while the app is in the background. */
    private fun askNotifications() {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        val sp = getSharedPreferences("settings", MODE_PRIVATE)
        if (sp.getBoolean("asked_notifications", false)) return
        sp.edit().putBoolean("asked_notifications", true).apply()
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            notifyPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun regenerate(m: Message) {
        if (Generator.runningChat != null) return
        val idx = chat.messages.indexOf(m)
        if (idx < 0) return
        while (chat.messages.size > idx) chat.messages.removeAt(chat.messages.size - 1)
        ChatStore.save(chat)
        startReply()
    }

    private fun editMessage(m: Message) {
        if (Generator.runningChat != null) return
        editing = m
        input.setText(m.text)
        input.setSelection(input.text.length)
        pending.clear()
        if (m.files.isNotEmpty()) pending.add(PendingGroup(m.files.joinToString(", ") { it.name }, m.files.map { it.copy(sent = true) }))
        renderPending()
        editBanner.visibility = View.VISIBLE
        input.requestFocus()
        Ui.announce(input, str(R.string.editing_message))
    }

    private fun cancelEdit() {
        editing = null
        input.text?.clear()
        pending.clear()
        renderPending()
        editBanner.visibility = View.GONE
        Ui.announce(input, str(R.string.edit_canceled))
    }

    // ---------- generator events ----------

    override fun onProgress(chatId: String) {
        if (chatId != chat.id) return
        val pos = adapter.items.indexOfFirst { it.type == T_STREAM }
        if (pos >= 0) adapter.notifyItemChanged(pos, "text") else rebuild()
        if (isNearEnd()) scrollToEnd()
    }

    override fun onSwitch(chatId: String, text: String) {
        if (chatId != chat.id) return
        Ui.announce(input, text)
        updateTop()
    }

    override fun onFinished(chatId: String, reply: Message?) {
        if (chatId != chat.id) return
        updateSend()
        updateTop()
        rebuild()
        scrollToEnd()
        if (reply == null) {
            Ui.announce(input, str(R.string.reply_stopped))
            return
        }
        when (reply.state) {
            "error" -> Ui.announce(input, reply.text)
            "stopped" -> Ui.announce(input, str(R.string.reply_stopped))
            else -> if (Prefs.autoRead) Ui.announceLong(input, Markdown.plain(reply.text)) else Ui.announce(input, str(R.string.reply_ready))
        }
    }

    override fun onNotSent(chatId: String, names: List<String>) {
        if (chatId != chat.id) return
        val msg = resources.getQuantityString(R.plurals.files_not_sent, names.size, names.size)
        Ui.dialog(this).setTitle(l(R.string.files_not_sent_title))
            .setMessage(Text.span(msg + "\n\n" + str(R.string.files_not_sent_body), c = this))
            .setPositiveButton(l(R.string.choose_and_send)) { _, _ -> chooseUnsent() }
            .setNegativeButton(l(R.string.close), null).show()
    }

    override fun onNotice(chatId: String, text: String) {
        if (chatId != chat.id) return
        rebuild()
        Ui.announce(input, text)
    }

    override fun onConfirmPaid(chatId: String, from: ModelRef, to: ModelRef, answer: (Boolean) -> Unit): Boolean {
        if (chatId != chat.id || isFinishing) return false
        var done = false
        val reply = { ok: Boolean -> if (!done) { done = true; answer(ok) } }
        Ui.dialog(this).setTitle(l(R.string.paid_switch_title))
            .setMessage(Text.span(str(R.string.paid_switch_body, Providers.label(from), Providers.label(to)), c = this))
            .setPositiveButton(Text.span(str(R.string.paid_switch_yes, Providers.label(to)), c = this)) { _, _ -> reply(true) }
            .setNegativeButton(l(R.string.paid_switch_no)) { _, _ -> reply(false) }
            .setOnDismissListener { reply(false) }
            .show()
        return true
    }

    override fun onContextNearlyFull(chatId: String) {
        if (chatId != chat.id) return
        updateTop()
        Ui.announce(input, str(R.string.context_nearly_full))
    }

    private fun chooseUnsent() {
        val last = chat.messages.lastOrNull { it.isUser } ?: return
        val unsent = last.files.filter { !it.sent }
        if (unsent.isEmpty()) return
        val checked = BooleanArray(unsent.size)
        Ui.dialog(this).setTitle(l(R.string.choose_files))
            .setMultiChoiceItems(Ui.spans(this, unsent.map { it.name }), checked) { _, w, on -> checked[w] = on }
            .setPositiveButton(l(R.string.send)) { _, _ ->
                val chosen = unsent.filterIndexed { i, _ -> checked[i] }
                if (chosen.isEmpty()) return@setPositiveButton
                if (Generator.runningChat != null) {
                    Ui.announce(input, str(R.string.wait_running))
                    return@setPositiveButton
                }
                chat.messages.add(Message(role = "user", text = "", files = chosen.map { it.copy(sent = true) }.toMutableList()))
                ChatStore.save(chat)
                startReply()
            }
            .setNegativeButton(l(R.string.cancel), null).show()
    }

    // ---------- files, dictation, sharing ----------

    private fun addFiles(uris: List<Uri>) {
        Ui.announce(input, str(R.string.reading_files))
        Generator.io {
            val groups = mutableListOf<PendingGroup>()
            val skipped = mutableListOf<String>()
            uris.forEach { u ->
                try {
                    val name = Attachments.displayName(this, u)
                    val r = Attachments.read(this, u)
                    if (r.added.isNotEmpty()) groups.add(PendingGroup(name, r.added))
                    skipped.addAll(r.skipped)
                } catch (e: Exception) {
                    skipped.add(Attachments.displayName(this, u))
                }
            }
            Generator.post {
                pending.addAll(groups)
                renderPending()
                val total = groups.sumOf { it.files.size }
                val parts = mutableListOf<String>()
                if (total > 0) parts.add(resources.getQuantityString(R.plurals.files_added, total, total))
                if (skipped.isNotEmpty()) parts.add(resources.getQuantityString(R.plurals.files_skipped, skipped.size, skipped.size, skipped.take(5).joinToString(", ")))
                Ui.announce(input, parts.joinToString(" "))
            }
        }
    }

    private fun renderPending() {
        pendingBox.removeAllViews()
        pending.forEach { g ->
            val row = Ui.row(this)
            val label = if (g.files.size == 1) g.files[0].name else resources.getQuantityString(R.plurals.group_label, g.files.size, g.label, g.files.size)
            row.addView(Ui.text(this, str(R.string.attached_file, label)).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(Ui.smallButton(this, str(R.string.remove_file, label)) {
                pending.remove(g)
                renderPending()
                Ui.announce(input, str(R.string.file_removed, label))
                input.requestFocus()
            }.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT) })
            pendingBox.addView(row)
        }
    }

    private fun takeShared() {
        val s = SharePayload.take() ?: return
        if (s.first.isNotBlank()) insertText(s.first)
        if (s.second.isNotEmpty()) pending.add(PendingGroup(str(R.string.shared_files), s.second))
        renderPending()
        if (s.third.isNotEmpty()) Ui.toast(this, resources.getQuantityString(R.plurals.files_skipped, s.third.size, s.third.size, s.third.take(5).joinToString(", ")))
    }

    private fun dictate() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (Text.uiLang(this) == "tr") "tr-TR" else "en-US")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, str(R.string.dictate_prompt))
        try {
            dictation.launch(i)
        } catch (e: ActivityNotFoundException) {
            Ui.toast(this, str(R.string.no_speech))
        }
    }

    /** Puts text where the cursor is, without replacing what is already written. */
    private fun insertText(t: String) {
        val e = input.text ?: return
        var start = input.selectionStart.coerceAtLeast(0)
        val end = input.selectionEnd.coerceAtLeast(start)
        if (end > start) e.delete(start, end)
        val piece = if (start > 0 && !e[start - 1].isWhitespace()) " $t" else t
        e.insert(start, piece)
        start += piece.length
        input.setSelection(start.coerceAtMost(e.length))
        input.requestFocus()
        Ui.announce(input, str(R.string.dictation_added, t))
    }

    // ---------- reading, copying, saving ----------

    private fun lastReply() = chat.messages.lastOrNull { !it.isUser && it.state != "error" && it.text.isNotBlank() }

    private fun readLast() {
        val m = lastReply()
        if (m == null) Ui.announce(input, str(R.string.no_reply_yet)) else Ui.announceLong(input, Markdown.plain(m.text))
    }

    private fun saveAs(name: String, text: String) {
        saveText = text
        saveFile.launch(name)
    }

    private fun writeTo(uri: Uri, text: String) {
        try {
            contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            Ui.announce(input, str(R.string.file_saved))
        } catch (e: Exception) {
            Ui.toast(this, str(R.string.file_not_saved))
        }
    }

    private fun safeName(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\n\\r]"), " ").trim().take(50).ifEmpty { "kopru" }

    /** The actions of one message, in the order they are offered. Used by the Options button and the reader's actions menu. */
    private fun actionsFor(m: Message): List<Int> {
        val list = mutableListOf<Int>()
        val running = Generator.runningChat != null
        if (m.isUser) {
            if (m.text.isNotEmpty() && !running) list.add(R.string.edit_resend)
            if (m.text.isNotEmpty()) list.addAll(listOf(R.string.copy, R.string.share))
        } else if (m.state != "error") {
            list.addAll(listOf(R.string.copy, R.string.share, R.string.read_aloud, R.string.save_as_text, R.string.save_as_markdown))
            if (m.thinking.isNotBlank()) list.add(R.string.copy_thinking)
            if (chat.messages.lastOrNull() === m && !running) list.add(R.string.regenerate)
        }
        if (!running) list.addAll(listOf(R.string.delete_message, R.string.fork_here))
        return list
    }

    private fun runAction(m: Message, action: Int) {
        when (action) {
            R.string.edit_resend -> editMessage(m)
            R.string.copy -> { Ui.copy(this, if (m.isUser) m.text else m.text); Ui.announce(input, str(R.string.copied)) }
            R.string.share -> Ui.share(this, m.text)
            R.string.read_aloud -> Ui.announceLong(input, Markdown.plain(m.text))
            R.string.save_as_text -> saveAs(safeName(chat.title) + ".txt", Markdown.plain(m.text))
            R.string.save_as_markdown -> saveAs(safeName(chat.title) + ".md", m.text)
            R.string.copy_thinking -> { Ui.copy(this, m.thinking); Ui.announce(input, str(R.string.copied)) }
            R.string.regenerate -> regenerate(m)
            R.string.delete_message -> Ui.confirm(this, str(R.string.delete_message_q), str(R.string.cannot_undo), str(R.string.delete)) {
                if (Generator.runningChat != null) return@confirm
                chat.messages.remove(m)
                m.files.forEach { f -> if (chat.messages.none { o -> o.files.any { it.path == f.path } }) f.file().delete() }
                ChatStore.save(chat)
                rebuild()
                Ui.announce(input, str(R.string.message_deleted))
            }
            R.string.fork_here -> fork(m)
        }
    }

    private fun messageOptions(m: Message) {
        val items = actionsFor(m)
        Ui.dialog(this).setTitle(l(if (m.isUser) R.string.message_options else R.string.reply_options))
            .setItems(Ui.items(this, items)) { _, w -> runAction(m, items[w]) }
            .setNegativeButton(l(R.string.close), null).show()
    }

    /** A new chat that holds a copy of this chat up to the chosen message. */
    private fun fork(m: Message) {
        val idx = chat.messages.indexOf(m)
        if (idx < 0) return
        val n = Chat(title = str(R.string.fork_title, titleText()), model = chat.model, webSearch = chat.webSearch, profile = chat.profile)
        chat.messages.subList(0, idx + 1).filter { it.state != "error" }.forEach { old ->
            val copy = Message.from(old.toJson())
            val files = copy.files.map { f ->
                val src = f.file()
                if (src.exists()) {
                    val dst = java.io.File(ChatStore.attachDir, java.util.UUID.randomUUID().toString() + "." + src.extension)
                    try { src.copyTo(dst); f.copy(path = dst.path) } catch (e: Exception) { f }
                } else f
            }
            n.messages.add(
                Message(
                    role = copy.role, text = copy.text, files = files.toMutableList(), thinking = copy.thinking, model = copy.model,
                    state = if (copy.state == "summary") "summary" else "ok", inTokens = copy.inTokens, outTokens = copy.outTokens,
                    cost = copy.cost, estimated = copy.estimated
                )
            )
        }
        ChatStore.save(n)
        Ui.toast(this, str(R.string.fork_done))
        startActivity(Intent(this, ChatActivity::class.java).putExtra(EXTRA_ID, n.id))
    }

    private fun usageText(m: Message): String {
        val tokens = str(if (m.estimated) R.string.usage_tokens_estimated else R.string.usage_tokens, m.inTokens, m.outTokens)
        return when {
            m.cost == 0.0 -> tokens + " " + str(R.string.usage_free)
            m.cost > 0 -> tokens + " " + str(R.string.usage_cost, money(m.cost))
            else -> tokens
        }
    }

    private fun money(d: Double): String {
        val f = java.text.NumberFormat.getNumberInstance(Text.locale(Text.uiLang(this)))
        f.maximumFractionDigits = if (d < 0.01) 5 else if (d < 1) 4 else 2
        f.minimumFractionDigits = 2
        return f.format(d)
    }

    private fun showUsage() {
        val parts = mutableListOf(str(R.string.usage_chat_tokens, chat.totalIn(), chat.totalOut()))
        if (chat.costKnown()) parts.add(str(R.string.usage_chat_cost, money(chat.totalCost())))
        if (chat.messages.any { it.estimated }) parts.add(str(R.string.usage_estimated_note))
        Ui.dialog(this).setTitle(l(R.string.usage_info)).setMessage(Text.span(parts.joinToString("\n\n"), c = this))
            .setPositiveButton(l(R.string.close), null).show()
    }

    private fun chatOptions() {
        val items = mutableListOf(R.string.rename, R.string.change_model, R.string.instruction_profile)
        if (chat.messages.isNotEmpty()) items.addAll(
            listOf(R.string.usage_info, R.string.summarize_new_chat, R.string.save_chat_file, R.string.save_chat_text, R.string.share_chat, R.string.delete_chat)
        )
        Ui.dialog(this).setTitle(l(R.string.chat_options))
            .setItems(Ui.items(this, items)) { _, w ->
                when (items[w]) {
                    R.string.rename -> Ui.ask(this, str(R.string.rename), chat.title, str(R.string.chat_name), str(R.string.save)) {
                        if (it.isNotBlank()) {
                            chat.title = it.trim()
                            if (chat.messages.isNotEmpty()) ChatStore.save(chat)
                            title = Text.span(titleText(), c = this)
                            Ui.announce(input, str(R.string.renamed))
                        }
                    }
                    R.string.change_model -> openPicker()
                    R.string.instruction_profile -> pickProfile.launch(ProfilesActivity.pickIntent(this, chat.profile ?: Prefs.defaultProfile))
                    R.string.usage_info -> showUsage()
                    R.string.summarize_new_chat -> summarize()
                    R.string.save_chat_file -> saveAs(safeName(chat.title) + ".md", exportChat())
                    R.string.save_chat_text -> saveAs(safeName(chat.title) + ".txt", Markdown.plain(exportChat()))
                    R.string.share_chat -> Ui.share(this, Markdown.plain(exportChat()))
                    R.string.delete_chat -> Ui.confirm(this, str(R.string.delete_chat_q), str(R.string.cannot_undo), str(R.string.delete)) {
                        if (Generator.isRunning(chat.id)) Generator.stop()
                        ChatStore.delete(chat)
                        finish()
                    }
                }
            }
            .setNegativeButton(l(R.string.close), null).show()
    }

    private fun exportChat(): String {
        val sb = StringBuilder("# ").append(titleText()).append("\n\n")
        chat.messages.filter { it.state != "error" }.forEach { m ->
            sb.append("## ").append(if (m.isUser) str(R.string.you) else str(R.string.reply_with_model, Providers.label(m.model))).append("\n\n")
            sb.append(m.text).append("\n\n")
            if (m.files.isNotEmpty()) sb.append(str(R.string.attachments_list, m.files.joinToString(", ") { it.name })).append("\n\n")
        }
        return sb.toString()
    }

    private fun summarize() {
        if (Generator.runningChat != null) {
            Ui.announce(input, str(R.string.wait_running))
            return
        }
        Ui.announce(input, str(R.string.summarizing))
        Generator.summarize(chat) { n, err ->
            if (n != null) {
                Ui.toast(this, str(R.string.summary_ready))
                startActivity(Intent(this, ChatActivity::class.java).putExtra(EXTRA_ID, n.id))
                finish()
            } else Ui.dialog(this).setTitle(l(R.string.summary_failed)).setMessage(Text.span(err ?: "", c = this))
                .setPositiveButton(l(R.string.close), null).show()
        }
    }

    // ---------- list ----------

    private fun isNearEnd(): Boolean {
        val lm = list.layoutManager as LinearLayoutManager
        return lm.findLastVisibleItemPosition() >= adapter.itemCount - 3
    }

    private fun scrollToEnd() {
        if (adapter.itemCount > 0) list.scrollToPosition(adapter.itemCount - 1)
    }

    private fun rebuild() {
        val list = buildItems()
        val seen = HashMap<String, Int>()
        list.forEach { item ->
            val base = (item.msg?.id ?: "chat") + ":" + item.type
            val n = seen.getOrDefault(base, 0)
            seen[base] = n + 1
            item.key = "$base:$n"
        }
        adapter.items = list
        adapter.notifyDataSetChanged()
    }

    class Item(val type: Int, val msg: Message? = null, val text: CharSequence = "", val extra: String = "", val auto: Boolean = false) {
        /** Set after the list is built: message id plus place inside the message, so the list keeps focus steady. */
        var key: String = ""
    }

    private fun buildItems(): List<Item> {
        val out = mutableListOf<Item>()
        if (chat.messages.isEmpty()) {
            out.add(Item(T_TEXT, text = str(R.string.chat_empty)))
            return out
        }
        val running = Generator.runningReply
        chat.messages.forEach { m ->
            if (m.isUser) {
                val head = if (m.state == "summary") str(R.string.summary_heading) else str(R.string.you)
                out.add(Item(T_HEADER, m, head))
                if (m.state == "summary") {
                    addBlocks(out, m, m.text.substringAfter("\n\n", m.text))
                } else {
                    m.text.split(Regex("\n\\s*\n")).filter { it.isNotBlank() }.forEach { out.add(Item(T_TEXT, m, it.trim(), auto = true)) }
                }
                if (m.files.isNotEmpty()) {
                    out.add(Item(T_TEXT, m, str(R.string.attachments_list, m.files.joinToString(", ") { it.name })))
                    val unsent = m.files.filter { !it.sent }
                    if (unsent.isNotEmpty()) out.add(Item(T_NOTE, m, resources.getQuantityString(R.plurals.files_not_sent, unsent.size, unsent.size)))
                }
                out.add(Item(T_OPTIONS, m))
            } else {
                val label = if (m.model != null) str(R.string.reply_with_model, Providers.label(m.model)) else str(R.string.reply)
                out.add(Item(T_HEADER, m, label))
                if (m === running) {
                    out.add(Item(T_STREAM, m))
                    return@forEach
                }
                if (m.thinking.isNotBlank()) {
                    out.add(Item(T_THINKING, m))
                    if (m.id in expandedThinking) {
                        m.thinking.split(Regex("\n\\s*\n")).filter { it.isNotBlank() }.forEach { out.add(Item(T_TEXT, m, it.trim(), auto = true)) }
                    }
                }
                if (m.state == "error") {
                    out.add(Item(T_ERROR, m, m.text))
                    return@forEach
                }
                addBlocks(out, m, m.text)
                if (m.state == "stopped") out.add(Item(T_NOTE, m, str(R.string.reply_cut)))
                if (m.inTokens > 0 || m.outTokens > 0) out.add(Item(T_NOTE, m, usageText(m), "usage"))
                out.add(Item(T_OPTIONS, m))
            }
        }
        return out
    }

    private fun addBlocks(out: MutableList<Item>, m: Message, text: String) {
        Markdown.parse(text).forEach { b ->
            when (b) {
                is Block.Heading -> out.add(Item(T_MD_HEADING, m, b.text, b.level.toString(), true))
                is Block.Paragraph -> out.add(Item(T_TEXT, m, b.text, auto = true))
                is Block.Item -> out.add(Item(T_LIST, m, b.text, b.marker + "|" + b.depth, true))
                is Block.Quote -> out.add(Item(T_QUOTE, m, b.text, auto = true))
                is Block.Code -> out.add(Item(T_CODE, m, b.code, b.lang))
                is Block.Table -> {
                    out.add(Item(T_NOTE, m, resources.getQuantityString(R.plurals.table_rows, b.rows.size, b.header.size, b.rows.size)))
                    b.rows.forEachIndexed { i, r ->
                        val sb = android.text.SpannableStringBuilder()
                        sb.append(str(R.string.table_row_n, i + 1)).append("\n")
                        r.forEachIndexed { ci, cell ->
                            val h = b.header.getOrNull(ci)
                            if (h != null && h.isNotBlank()) sb.append(h).append(": ")
                            sb.append(cell)
                            if (ci < r.size - 1) sb.append("\n")
                        }
                        out.add(Item(T_TABLE_ROW, m, sb, auto = true))
                    }
                }
            }
        }
    }

    inner class MessagesAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var items: List<Item> = emptyList()

        init {
            setHasStableIds(true)
        }

        override fun getItemId(position: Int): Long = items[position].key.hashCode().toLong() * 31 + items[position].type

        inner class H(v: View) : RecyclerView.ViewHolder(v)

        override fun getItemCount() = items.size
        override fun getItemViewType(position: Int) = items[position].type

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val c = parent.context
            val v: View = when (viewType) {
                T_OPTIONS -> Ui.smallButton(c, "") {}
                T_CODE, T_ERROR -> Ui.vertical(c)
                else -> Ui.text(c, "")
            }
            v.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            return H(v)
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int, payloads: MutableList<Any>) {
            val it = items[position]
            if (payloads.isNotEmpty() && it.type == T_STREAM) {
                bindStream(holder.itemView as TextView, it.msg!!)
                return
            }
            onBindViewHolder(holder, position)
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val it = items[position]
            val v = holder.itemView
            val c = v.context
            when (it.type) {
                T_HEADER -> (v as TextView).apply {
                    text = Text.span(it.text, c = c)
                    setTypeface(null, Typeface.BOLD)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f * Ui.textScale())
                    setTextColor(ContextCompat.getColor(c, R.color.brand))
                    setPadding(c.dp(4), c.dp(16), c.dp(4), c.dp(2))
                    ViewCompat.setAccessibilityHeading(this, true)
                }
                T_MD_HEADING -> (v as TextView).apply {
                    text = Text.spanAuto(it.text)
                    setTypeface(null, Typeface.BOLD)
                    val level = it.extra.toIntOrNull() ?: 2
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, (if (level <= 1) 21f else if (level == 2) 19f else 17f) * Ui.textScale())
                    setPadding(c.dp(4), c.dp(10), c.dp(4), c.dp(4))
                    ViewCompat.setAccessibilityHeading(this, true)
                }
                T_TEXT, T_QUOTE, T_TABLE_ROW, T_NOTE -> (v as TextView).apply {
                    reset(this)
                    text = if (it.auto) Text.spanAuto(it.text) else Text.span(it.text, c = c)
                    if (it.type == T_NOTE) setTypeface(null, Typeface.ITALIC)
                    if (it.type == T_QUOTE) {
                        setPadding(c.dp(16), c.dp(6), c.dp(4), c.dp(6))
                        setTypeface(null, Typeface.ITALIC)
                        contentDescription = Text.span(str(R.string.quote_prefix, it.text.toString()), c = c)
                    }
                    if (it.type == T_TABLE_ROW) setBackgroundColor(ContextCompat.getColor(c, R.color.card_bg))
                    Ui.links(this)
                }
                T_LIST -> (v as TextView).apply {
                    reset(this)
                    val parts = it.extra.split("|")
                    val marker = parts[0]
                    val depth = parts.getOrNull(1)?.toIntOrNull() ?: 0
                    val sb = android.text.SpannableStringBuilder(if (marker == "•") "•  " else "$marker  ").append(it.text)
                    text = Text.spanAuto(sb)
                    setPadding(c.dp(12 + depth * 16), c.dp(3), c.dp(4), c.dp(3))
                    if (marker == "•") contentDescription = Text.spanAuto(android.text.SpannableStringBuilder(it.text))
                    Ui.links(this)
                }
                T_STREAM -> bindStream(v as TextView, it.msg!!)
                T_THINKING -> (v as TextView).apply {
                    reset(this)
                    val m = it.msg!!
                    val open = m.id in expandedThinking
                    setTypeface(null, Typeface.BOLD)
                    minHeight = c.dp(48)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        if (m.id in expandedThinking) expandedThinking.remove(m.id) else expandedThinking.add(m.id)
                        rebuild()
                        Ui.announce(input, str(if (m.id in expandedThinking) R.string.state_expanded else R.string.state_collapsed))
                    }
                    Ui.expandable(this, str(R.string.thinking_section), open)
                }
                T_CODE -> bindCode(v as LinearLayout, it)
                T_ERROR -> bindError(v as LinearLayout, it)
                T_OPTIONS -> {
                    val b = v as MaterialButton
                    val m = it.msg!!
                    b.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    Ui.setLabel(b, str(if (m.isUser) R.string.message_options else R.string.reply_options))
                    b.setOnClickListener { messageOptions(m) }
                }
            }
            it.msg?.let { m -> if (it.type != T_OPTIONS && it.type != T_STREAM) bindActions(v, m) }
        }

        /** The message's actions also go into the screen reader's actions menu on every part of the message. */
        private fun bindActions(v: View, m: Message) {
            @Suppress("UNCHECKED_CAST")
            (v.getTag(R.id.tag_actions) as? List<Int>)?.forEach { ViewCompat.removeAccessibilityAction(v, it) }
            val ids = actionsFor(m).map { a -> ViewCompat.addAccessibilityAction(v, l(a)) { _, _ -> runAction(m, a); true } }
            v.setTag(R.id.tag_actions, ids)
        }

        private fun reset(t: TextView) {
            t.contentDescription = null
            t.setTypeface(null, Typeface.NORMAL)
            t.setBackgroundColor(0)
            t.isClickable = false
            t.setOnClickListener(null)
            t.movementMethod = null
            t.isFocusable = false
            t.isLongClickable = false
            t.minHeight = 0
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f * Ui.textScale())
            t.setPadding(t.context.dp(4), t.context.dp(6), t.context.dp(4), t.context.dp(6))
            ViewCompat.setAccessibilityHeading(t, false)
            ViewCompat.setStateDescription(t, null)
            ViewCompat.setAccessibilityDelegate(t, null)
        }

        private fun bindStream(t: TextView, m: Message) {
            reset(t)
            val shown = when {
                m.text.isNotEmpty() -> m.text
                m.thinking.isNotEmpty() -> str(R.string.thinking_now)
                else -> str(R.string.writing_now)
            }
            // No live region here: the reply is read once, when it is complete.
            t.text = if (m.text.isNotEmpty()) shown else Text.span(shown, c = t.context)
        }

        private fun bindCode(box: LinearLayout, it: Item) {
            val c = box.context
            box.removeAllViews()
            box.setBackgroundColor(ContextCompat.getColor(c, R.color.code_bg))
            box.setPadding(c.dp(8), c.dp(8), c.dp(8), c.dp(8))
            (box.layoutParams as? ViewGroup.MarginLayoutParams)?.setMargins(0, c.dp(6), 0, c.dp(6))
            val lang = it.extra
            val langName = if (lang.isBlank()) "" else lang
            box.addView(Ui.text(c, if (langName.isEmpty()) str(R.string.code_block) else str(R.string.code_block_lang, langName), 14f).apply {
                setTypeface(null, Typeface.BOLD)
            })
            val code = TextView(c).apply {
                text = it.text.toString()
                typeface = Typeface.MONOSPACE
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f * Ui.textScale())
                setTextIsSelectable(false)
                isFocusable = true
                setPadding(c.dp(4), c.dp(4), c.dp(4), c.dp(4))
                setHorizontallyScrolling(true)
            }
            val hs = HorizontalScrollView(c).apply {
                addView(code)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            box.addView(hs)
            val row = Ui.row(c)
            val codeText = it.text.toString()
            val label = if (langName.isEmpty()) str(R.string.code_generic) else langName
            row.addView(Ui.smallButton(c, str(R.string.copy_code, label)) {
                Ui.copy(c, codeText); Ui.announce(input, str(R.string.code_copied))
            })
            row.addView(Ui.smallButton(c, str(R.string.save_code, label)) {
                val name = if (Markdown.extension(lang) == "Dockerfile") "Dockerfile" else str(R.string.code_file_name) + "." + Markdown.extension(lang)
                saveAs(name, codeText)
            })
            box.addView(row)
        }

        private fun bindError(box: LinearLayout, it: Item) {
            val c = box.context
            box.removeAllViews()
            val m = it.msg!!
            box.addView(Ui.text(c, it.text))
            val row = Ui.row(c)
            row.addView(Ui.smallButton(c, str(R.string.try_again)) {
                if (Generator.runningChat == null) {
                    chat.messages.remove(m)
                    ChatStore.save(chat)
                    startReply()
                }
            })
            if (m.errorDetail.isNotBlank()) row.addView(Ui.smallButton(c, str(R.string.error_details)) {
                Ui.dialog(c).setTitle(l(R.string.error_details))
                    .setMessage(Text.spanAuto(m.errorDetail))
                    .setPositiveButton(l(R.string.copy)) { _, _ -> Ui.copy(c, m.errorDetail) }
                    .setNegativeButton(l(R.string.close), null).show()
            })
            row.addView(Ui.smallButton(c, str(R.string.change_model)) { openPicker() })
            box.addView(row)
        }
    }
}

const val T_HEADER = 1
const val T_TEXT = 2
const val T_MD_HEADING = 3
const val T_LIST = 4
const val T_QUOTE = 5
const val T_CODE = 6
const val T_TABLE_ROW = 7
const val T_NOTE = 8
const val T_STREAM = 9
const val T_THINKING = 10
const val T_ERROR = 11
const val T_OPTIONS = 12
