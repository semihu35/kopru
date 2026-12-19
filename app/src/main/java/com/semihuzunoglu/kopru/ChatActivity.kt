package com.semihuzunoglu.kopru

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.Editable
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** One pending group of files chosen for the next message, e.g. one zip with many files inside. */
class PendingGroup(val label: String, val files: List<Attachment>)

/**
 * The main screen: the open chat, with the navigation menu (chat history and the other screens)
 * on the left. Chats open in place, so the message box stays the same box the whole time.
 */
class ChatActivity : BaseActivity(), Generator.Listener {
    companion object {
        const val EXTRA_ID = "chat_id"
        const val EXTRA_SHARED = "shared"
        private const val STATE_CHAT = "open_chat"
    }

    private lateinit var chat: Chat
    private lateinit var drawer: DrawerLayout
    private lateinit var drawerPanel: LinearLayout
    private lateinit var menuButton: ImageButton
    private lateinit var titleView: TextView
    private lateinit var list: RecyclerView
    private lateinit var adapter: MessagesAdapter
    private lateinit var input: EditText
    private lateinit var sendButton: MaterialButton
    private lateinit var modelButton: MaterialButton
    private lateinit var webSwitch: MaterialSwitch
    private lateinit var pendingBox: LinearLayout
    private lateinit var editBanner: LinearLayout
    private lateinit var contextBanner: LinearLayout
    private lateinit var setupBanner: LinearLayout
    private lateinit var drawerNew: MaterialButton
    private lateinit var search: EditText
    private lateinit var searchInfo: TextView
    private lateinit var history: RecyclerView
    private val historyAdapter = HistoryAdapter()

    private val pending = mutableListOf<PendingGroup>()
    private var editing: Message? = null
    private val expandedThinking = mutableSetOf<String>()
    private var saveText: String = ""
    private var resumed = false

    /** The text size the screen was built with; a change in Settings rebuilds the screen once. */
    private var builtScale = 0f

    /** Unsent text and files of chats the user moved away from, kept while the app runs. */
    private val drafts = HashMap<String, Pair<String, List<PendingGroup>>>()

    /** Parsed reply text, kept per message so a refresh does not parse the same text again. */
    private val parsed = HashMap<String, Pair<Int, List<Block>>>()

    private var buildJob: Job? = null
    private var searchJob: Job? = null

    /** Where the reader's focus goes when the menu closes. */
    private var focusAfterClose: View? = null

    private val closeDrawerOnBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            drawer.closeDrawer(GravityCompat.START)
        }
    }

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
        val id = savedInstanceState?.getString(STATE_CHAT) ?: intent.getStringExtra(EXTRA_ID)
        chat = id?.let { ChatStore.get(it) } ?: freshChat()
        builtScale = Ui.textScale()
        buildUi()
        onBackPressedDispatcher.addCallback(this, closeDrawerOnBack)
        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_SHARED, false)) takeShared()
        showChat(scroll = true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (drawer.isDrawerOpen(GravityCompat.START)) drawer.closeDrawer(GravityCompat.START, false)
        val id = intent.getStringExtra(EXTRA_ID)
        if (id != null && id != chat.id) ChatStore.get(id)?.let { openChat(it) }
        if (intent.getBooleanExtra(EXTRA_SHARED, false) && SharePayload.pending) {
            intent.removeExtra(EXTRA_SHARED)
            if (chat.messages.isNotEmpty()) openChat(null)
            takeShared()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_CHAT, chat.id)
    }

    private fun freshChat() = Chat(model = Prefs.defaultModel, profile = Prefs.defaultProfile)

    private fun titleText() = chat.title.ifBlank { str(R.string.new_chat) }

    // ---------- layout ----------

    private fun buildUi() {
        drawer = DrawerLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val root = Ui.vertical(this)
        drawer.addView(root, DrawerLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Top bar: menu, chat title, new chat.
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        menuButton = iconButton(R.drawable.ic_menu, R.string.open_navigation) { openDrawer() }
        bar.addView(menuButton)
        titleView = Ui.text(this, "", 18f).apply {
            setTypeface(null, Typeface.BOLD)
            maxLines = 2
            ViewCompat.setAccessibilityHeading(this, true)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(4); marginEnd = dp(4)
            }
        }
        bar.addView(titleView)
        bar.addView(iconButton(R.drawable.ic_new_chat, R.string.new_chat) { newChat() })
        root.addView(bar)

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

        setupBanner = Ui.vertical(this).apply {
            visibility = View.GONE
            addView(Ui.text(this@ChatActivity, str(R.string.setup_needed)))
            addView(Ui.button(this@ChatActivity, str(R.string.open_providers)) {
                startActivity(Intent(this@ChatActivity, ProvidersActivity::class.java))
            })
        }
        root.addView(setupBanner)

        contextBanner = Ui.vertical(this).apply {
            visibility = View.GONE
            addView(Ui.text(this@ChatActivity, str(R.string.context_nearly_full)))
            addView(Ui.button(this@ChatActivity, str(R.string.summarize_new_chat)) { summarize() })
        }
        root.addView(contextBanner)

        adapter = MessagesAdapter()
        list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@ChatActivity)
            this.adapter = this@ChatActivity.adapter
            // No animations: parts of a message never fade or move, so the reader's focus stays put.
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
        // so the keyboard's voice typing is not interrupted. Opening another chat only changes its text.
        input = Ui.input(this, str(R.string.message_hint), true).apply {
            id = R.id.chat_input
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

        buildDrawer()
        setContentView(drawer)
    }

    private fun iconButton(icon: Int, label: Int, onClick: () -> Unit): ImageButton = ImageButton(this).apply {
        setImageResource(icon)
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = l(label)
        val tv = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
        setBackgroundResource(tv.resourceId)
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        setOnClickListener { onClick() }
    }

    private fun buildDrawer() {
        drawerPanel = Ui.vertical(this).apply {
            setBackgroundColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurface))
            isClickable = true
        }
        // Both the chat and the menu need room for the system bars and the keyboard. On older Android
        // versions only the first child would get them, so the menu layout hands them to both itself.
        ViewCompat.setOnApplyWindowInsetsListener(drawer) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val pad = dp(12)
            val bottom = maxOf(bars.bottom, ime.bottom) + pad
            drawer.getChildAt(0).setPadding(bars.left + pad, bars.top + pad, bars.right + pad, bottom)
            drawerPanel.setPadding(bars.left + pad, bars.top + pad, pad, bottom)
            WindowInsetsCompat.CONSUMED
        }
        val width = minOf(dp(340), resources.displayMetrics.widthPixels - dp(56))
        drawer.addView(drawerPanel, DrawerLayout.LayoutParams(width, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START))
        drawer.setDrawerTitle(GravityCompat.START, l(R.string.navigation_menu))

        drawerNew = Ui.button(this, str(R.string.new_chat)) { newChat() }
        drawerPanel.addView(drawerNew)

        search = Ui.input(this, str(R.string.search_chats), false).apply {
            id = R.id.drawer_search
            inputType = InputType.TYPE_CLASS_TEXT
            contentDescription = null
        }
        drawerPanel.addView(Ui.labelFor(this, str(R.string.search_chats_label), search))
        drawerPanel.addView(search)
        searchInfo = Ui.text(this, "").apply { visibility = View.GONE }
        drawerPanel.addView(searchInfo)

        drawerPanel.addView(Ui.heading(this, str(R.string.chats_heading), 2))
        history = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@ChatActivity)
            adapter = historyAdapter
            itemAnimator = null
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        drawerPanel.addView(history)

        fun pair(a: Int, aClick: () -> Unit, b: Int, bClick: () -> Unit) = Ui.row(this).apply {
            addView(Ui.smallButton(this@ChatActivity, str(a)) { aClick() })
            addView(Ui.smallButton(this@ChatActivity, str(b)) { bClick() })
        }
        drawerPanel.addView(pair(
            R.string.settings, { openScreen(Intent(this, SettingsActivity::class.java)) },
            R.string.instruction_profiles, { openScreen(Intent(this, ProfilesActivity::class.java)) }
        ))
        drawerPanel.addView(pair(
            R.string.backup_and_restore, { openScreen(Intent(this, BackupActivity::class.java)) },
            R.string.help, { openScreen(Intent(this, HelpActivity::class.java)) }
        ))
        drawerPanel.addView(pair(
            R.string.about, { openScreen(TextPageActivity.intent(this, "about")) },
            R.string.privacy, { openScreen(TextPageActivity.intent(this, "privacy")) }
        ))

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { refreshHistory(fromSearch = true) }
        })

        drawer.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
            override fun onDrawerStateChanged(newState: Int) {
                // Swiping the menu open fills the list before it shows.
                if (newState == DrawerLayout.STATE_DRAGGING && !drawer.isDrawerOpen(GravityCompat.START)) refreshHistory(false)
            }

            override fun onDrawerOpened(drawerView: View) {
                closeDrawerOnBack.isEnabled = true
                focusAfterClose = null
                // DrawerLayout hides the chat from screen readers and says the menu's name; the reader then starts at the first item.
                drawerNew.post { drawerNew.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }
            }

            override fun onDrawerClosed(drawerView: View) {
                closeDrawerOnBack.isEnabled = false
                val target = focusAfterClose ?: menuButton
                focusAfterClose = null
                target.post { target.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }
            }
        })
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // The screen keeps running when the phone turns, so the menu only needs a new width.
        drawerPanel.layoutParams = (drawerPanel.layoutParams as DrawerLayout.LayoutParams).apply {
            width = minOf(dp(340), resources.displayMetrics.widthPixels - dp(56))
        }
    }

    private fun openDrawer() {
        refreshHistory(false)
        drawer.openDrawer(GravityCompat.START)
    }

    private fun openScreen(i: Intent) {
        drawer.closeDrawer(GravityCompat.START, false)
        startActivity(i)
    }

    override fun onResume() {
        super.onResume()
        if (Ui.textScale() != builtScale) {
            recreate()
            return
        }
        resumed = true
        Generator.visibleChat = chat.id
        Generator.addListener(this)
        updateTop()
        updateSend()
        rebuild()
        if (drawer.isDrawerOpen(GravityCompat.START)) refreshHistory(false)
    }

    override fun onPause() {
        resumed = false
        if (Generator.visibleChat == chat.id) Generator.visibleChat = null
        Generator.removeListener(this)
        super.onPause()
    }

    // ---------- opening chats ----------

    /** Shows the current chat: title, buttons and messages. */
    private fun showChat(scroll: Boolean) {
        title = Text.span(titleText(), c = this)
        titleView.text = Text.span(titleText(), c = this)
        updateTop()
        updateSend()
        rebuild(scrollToEnd = scroll)
    }

    /** Opens another chat in this screen; null starts a new one. The message box keeps each chat's unsent text. */
    private fun openChat(target: Chat?) {
        if (target != null && target.id == chat.id) return
        drafts[chat.id] = input.text.toString() to pending.toList()
        if (editing != null) {
            editing = null
            editBanner.visibility = View.GONE
        }
        chat = target ?: freshChat()
        if (resumed) Generator.visibleChat = chat.id
        expandedThinking.clear()
        pending.clear()
        val d = drafts.remove(chat.id)
        if (d != null) {
            input.setText(d.first)
            input.setSelection(input.text.length)
            pending.addAll(d.second)
        } else input.text?.clear()
        renderPending()
        adapter.submitList(emptyList())
        showChat(scroll = true)
    }

    private fun newChat() {
        val fromMenu = drawer.isDrawerOpen(GravityCompat.START)
        if (chat.messages.isNotEmpty()) openChat(null)
        if (fromMenu) {
            focusAfterClose = titleView
            drawer.closeDrawer(GravityCompat.START)
        } else {
            titleView.post { titleView.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }
        }
    }

    private fun updateTop() {
        val ref = chat.model ?: Prefs.defaultModel
        Ui.setLabel(modelButton, if (ref == null) str(R.string.choose_model) else str(R.string.model_is, Providers.label(ref)))
        val p = ref?.let { Providers.get(it.provider) }
        webSwitch.visibility = if (p?.webSearch == true) View.VISIBLE else View.GONE
        if (webSwitch.isChecked != chat.webSearch) webSwitch.isChecked = chat.webSearch
        contextBanner.visibility = if (chat.contextWarned && chat.messages.isNotEmpty()) View.VISIBLE else View.GONE
        setupBanner.visibility = if (Providers.readyList().isEmpty()) View.VISIBLE else View.GONE
    }

    private fun updateSend() {
        val running = Generator.isRunning(chat.id)
        Ui.setLabel(sendButton, str(if (running) R.string.stop else R.string.send))
    }

    private fun openPicker() {
        pickModel.launch(ModelPickerActivity.intent(this, str(R.string.choose_model_for_chat), false))
    }

    // ---------- chat history in the menu ----------

    class ChatRow(val id: String, val label: String, val pinned: Boolean, val selected: Boolean)

    private fun refreshHistory(fromSearch: Boolean) {
        searchJob?.cancel()
        val q = search.text.toString()
        val currentId = chat.id
        val fmt = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Text.locale(Text.uiLang(this)))
        searchJob = lifecycleScope.launch {
            // Typing waits a moment, so the list is not searched again for every letter.
            if (fromSearch) delay(250)
            val (rows, total) = withContext(Dispatchers.Default) {
                val found = ChatStore.search(q)
                found.map { c ->
                    val parts = mutableListOf(c.title.ifBlank { str(R.string.untitled_chat) })
                    if (c.pinned) parts.add(str(R.string.pinned))
                    parts.add(fmt.format(Date(c.updated)))
                    ChatRow(c.id, parts.joinToString(", "), c.pinned, c.id == currentId)
                } to ChatStore.all().size
            }
            historyAdapter.submitList(rows)
            val msg = when {
                total == 0 -> str(R.string.no_chats)
                rows.isEmpty() -> str(R.string.no_results)
                q.isNotBlank() -> resources.getQuantityString(R.plurals.results_found, rows.size, rows.size)
                else -> ""
            }
            Ui.setLabel(searchInfo, msg)
            searchInfo.visibility = if (msg.isEmpty()) View.GONE else View.VISIBLE
            if (fromSearch && q.isNotBlank()) Ui.announce(searchInfo, msg)
        }
    }

    private fun chatActions(c: Chat): List<Int> = listOf(if (c.pinned) R.string.unpin else R.string.pin, R.string.rename, R.string.delete_chat)

    private fun runChatAction(c: Chat, action: Int) {
        when (action) {
            R.string.pin, R.string.unpin -> {
                c.pinned = !c.pinned
                ChatStore.save(c)
                refreshHistory(false)
                Ui.announce(history, str(if (c.pinned) R.string.pinned_done else R.string.unpinned_done))
            }
            R.string.rename -> Ui.ask(this, str(R.string.rename), c.title, str(R.string.chat_name), str(R.string.save)) {
                if (it.isNotBlank()) {
                    c.title = it.trim()
                    ChatStore.save(c)
                    refreshHistory(false)
                    if (c.id == chat.id) showTitle()
                    Ui.announce(history, str(R.string.renamed))
                }
            }
            R.string.delete_chat -> Ui.confirm(this, str(R.string.delete_chat_q), str(R.string.cannot_undo), str(R.string.delete)) {
                deleteChat(c)
                refreshHistory(false)
                Ui.announce(history, str(R.string.chat_deleted))
            }
        }
    }

    private fun chatMenu(c: Chat) {
        val items = chatActions(c)
        Ui.dialog(this).setTitle(Text.span(c.title.ifBlank { str(R.string.untitled_chat) }, c = this))
            .setItems(Ui.items(this, items)) { _, w -> runChatAction(c, items[w]) }
            .setNegativeButton(l(R.string.close), null)
            .show()
    }

    private fun deleteChat(c: Chat) {
        if (Generator.isRunning(c.id)) Generator.stop()
        drafts.remove(c.id)
        parsed.clear()
        ChatStore.delete(c)
        if (c.id == chat.id) {
            chat = freshChat()
            if (resumed) Generator.visibleChat = chat.id
            input.text?.clear()
            pending.clear()
            renderPending()
            adapter.submitList(emptyList())
            showChat(scroll = true)
        }
    }

    private fun showTitle() {
        title = Text.span(titleText(), c = this)
        titleView.text = Text.span(titleText(), c = this)
    }

    inner class HistoryAdapter : ListAdapter<ChatRow, HistoryAdapter.H>(object : DiffUtil.ItemCallback<ChatRow>() {
        override fun areItemsTheSame(a: ChatRow, b: ChatRow) = a.id == b.id
        override fun areContentsTheSame(a: ChatRow, b: ChatRow) = a.label == b.label && a.selected == b.selected && a.pinned == b.pinned
    }) {
        inner class H(val t: TextView) : RecyclerView.ViewHolder(t)

        init {
            setHasStableIds(true)
        }

        override fun getItemId(position: Int): Long = getItem(position).id.hashCode().toLong()

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): H {
            val c = parent.context
            val t = Ui.text(c, "").apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                minHeight = c.dp(48)
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                isFocusable = true
                isLongClickable = true
                setPadding(c.dp(8), c.dp(6), c.dp(8), c.dp(6))
                val tv = TypedValue()
                c.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                setBackgroundResource(tv.resourceId)
            }
            return H(t)
        }

        override fun onBindViewHolder(h: H, position: Int) {
            val row = getItem(position)
            Ui.setLabel(h.t, row.label)
            h.t.isSelected = row.selected
            h.t.setTypeface(null, if (row.selected) Typeface.BOLD else Typeface.NORMAL)
            h.t.setOnClickListener {
                val c = ChatStore.get(row.id) ?: return@setOnClickListener
                focusAfterClose = titleView
                openChat(c)
                drawer.closeDrawer(GravityCompat.START)
            }
            h.t.setOnLongClickListener {
                ChatStore.get(row.id)?.let { chatMenu(it) }
                true
            }
            // Pin, rename and delete also sit in the screen reader's actions menu.
            @Suppress("UNCHECKED_CAST")
            (h.t.getTag(R.id.tag_actions) as? List<Int>)?.forEach { ViewCompat.removeAccessibilityAction(h.t, it) }
            val actions = listOf(if (row.pinned) R.string.unpin else R.string.pin, R.string.rename, R.string.delete_chat)
            val ids = actions.map { a ->
                ViewCompat.addAccessibilityAction(h.t, l(a)) { _, _ ->
                    ChatStore.get(row.id)?.let { runChatAction(it, a) }
                    true
                }
            }
            h.t.setTag(R.id.tag_actions, ids)
        }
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
            showTitle()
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
        rebuild(scrollToEnd = true)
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
        val pos = adapter.currentList.indexOfFirst { it.type == T_STREAM }
        if (pos >= 0) {
            adapter.notifyItemChanged(pos, "text")
            if (isNearEnd()) scrollToEnd()
        } else rebuild(scrollToEnd = isNearEnd())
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
        rebuild(scrollToEnd = true)
        if (reply == null) {
            Ui.announce(input, str(R.string.reply_stopped))
            return
        }
        // The reply itself is never read out; the user moves through it in the list or uses Read last reply.
        when (reply.state) {
            "error" -> Ui.announce(input, reply.text)
            "stopped" -> Ui.announce(input, str(R.string.reply_stopped))
            else -> Ui.announce(input, str(R.string.reply_ready))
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
        val forChat = chat.id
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
                if (isDestroyed) return@post
                if (forChat == chat.id) {
                    pending.addAll(groups)
                    renderPending()
                } else {
                    // The user opened another chat meanwhile; the files wait in the first chat's draft.
                    val d = drafts[forChat]
                    drafts[forChat] = (d?.first ?: "") to ((d?.second ?: emptyList()) + groups)
                }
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

    private fun blocksOf(m: Message, text: String): List<Block> {
        val key = m.id + if (text === m.text) "" else ":part"
        val h = text.hashCode()
        synchronized(parsed) {
            parsed[key]?.let { if (it.first == h) return it.second }
        }
        val b = Markdown.parse(text)
        synchronized(parsed) { parsed[key] = h to b }
        return b
    }

    private fun plainOf(m: Message): String = blocksOf(m, m.text).joinToString("\n\n") { Markdown.plainBlock(it) }

    private fun readLast() {
        val m = lastReply()
        if (m == null) Ui.announce(input, str(R.string.no_reply_yet)) else Ui.announceLong(input, plainOf(m))
    }

    private fun saveAs(name: String, text: String) {
        saveText = text
        saveFile.launch(name)
    }

    private fun writeTo(uri: Uri, text: String) {
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null
                } catch (e: Exception) {
                    false
                }
            }
            if (ok) Ui.announce(input, str(R.string.file_saved)) else Ui.toast(this@ChatActivity, str(R.string.file_not_saved))
        }
    }

    private fun safeName(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\n\\r]"), " ").trim().take(50).ifEmpty { "kopru" }

    /** The actions of one message, in the order they are offered. Used by the Options button and the reader's actions menu. */
    private fun actionsFor(m: Message, last: Message?, running: Boolean): List<Int> {
        val list = mutableListOf<Int>()
        if (m.isUser) {
            if (m.text.isNotEmpty() && !running) list.add(R.string.edit_resend)
            if (m.text.isNotEmpty()) list.addAll(listOf(R.string.copy, R.string.share))
        } else if (m.state != "error") {
            list.addAll(listOf(R.string.copy, R.string.share, R.string.read_aloud, R.string.save_as_text, R.string.save_as_markdown))
            if (m.thinking.isNotBlank()) list.add(R.string.copy_thinking)
            if (last === m && !running) list.add(R.string.regenerate)
        }
        if (!running) list.addAll(listOf(R.string.delete_message, R.string.fork_here))
        return list
    }

    private fun actionsFor(m: Message) = actionsFor(m, chat.messages.lastOrNull(), Generator.runningChat != null)

    private fun runAction(m: Message, action: Int) {
        // The list may show a moment-old state; only actions that are still possible run.
        if (action !in actionsFor(m)) return
        when (action) {
            R.string.edit_resend -> editMessage(m)
            R.string.copy -> { Ui.copy(this, m.text); Ui.announce(input, str(R.string.copied)) }
            R.string.share -> Ui.share(this, m.text)
            R.string.read_aloud -> Ui.announceLong(input, plainOf(m))
            R.string.save_as_text -> saveAs(safeName(chat.title) + ".txt", plainOf(m))
            R.string.save_as_markdown -> saveAs(safeName(chat.title) + ".md", m.text)
            R.string.copy_thinking -> { Ui.copy(this, m.thinking); Ui.announce(input, str(R.string.copied)) }
            R.string.regenerate -> regenerate(m)
            R.string.delete_message -> Ui.confirm(this, str(R.string.delete_message_q), str(R.string.cannot_undo), str(R.string.delete)) {
                if (Generator.runningChat != null) return@confirm
                chat.messages.remove(m)
                val others = chat.messages.flatMap { it.files }.map { it.path }.toSet()
                val gone = m.files.filter { it.path !in others }.map { it.file() }
                if (gone.isNotEmpty()) Generator.io { gone.forEach { it.delete() } }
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

    /** A new chat that holds a copy of this chat up to the chosen message. Files are copied in the background. */
    private fun fork(m: Message) {
        val idx = chat.messages.indexOf(m)
        if (idx < 0) return
        val n = Chat(title = str(R.string.fork_title, titleText()), model = chat.model, webSearch = chat.webSearch, profile = chat.profile)
        val source = chat.messages.subList(0, idx + 1).filter { it.state != "error" }.map { it.toJson() }
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                source.forEach { json ->
                    val copy = Message.from(json)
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
            }
            if (isDestroyed) return@launch
            ChatStore.save(n)
            openChat(n)
            Ui.announce(input, str(R.string.fork_done))
            titleView.post { titleView.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }
        }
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
                            showTitle()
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
                        deleteChat(chat)
                        Ui.announce(input, str(R.string.chat_deleted))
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
            if (isDestroyed) return@summarize
            if (n != null) {
                openChat(n)
                Ui.announce(input, str(R.string.summary_ready))
                titleView.post { titleView.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null) }
            } else Ui.dialog(this).setTitle(l(R.string.summary_failed)).setMessage(Text.span(err ?: "", c = this))
                .setPositiveButton(l(R.string.close), null).show()
        }
    }

    // ---------- message list ----------

    private fun isNearEnd(): Boolean {
        val lm = list.layoutManager as LinearLayoutManager
        return lm.findLastVisibleItemPosition() >= adapter.itemCount - 3
    }

    private fun scrollToEnd() {
        if (adapter.itemCount > 0) list.scrollToPosition(adapter.itemCount - 1)
    }

    /**
     * Builds the list in the background and hands it to the adapter, which only changes the rows
     * that really changed. Markdown is parsed once per message and kept.
     */
    private fun rebuild(scrollToEnd: Boolean = false) {
        buildJob?.cancel()
        val snapshot = Snapshot(
            chat = chat,
            messages = chat.messages.toList(),
            running = Generator.runningReply,
            busy = Generator.runningChat != null,
            open = expandedThinking.toSet()
        )
        buildJob = lifecycleScope.launch {
            val items = withContext(Dispatchers.Default) { buildItems(snapshot) }
            if (snapshot.chat !== chat) return@launch
            adapter.submitList(items) { if (scrollToEnd) scrollToEnd() }
        }
    }

    private class Snapshot(val chat: Chat, val messages: List<Message>, val running: Message?, val busy: Boolean, val open: Set<String>)

    /**
     * One row of the message list. [text] is ready to show, with language marks already in place.
     * [sig] holds everything else a row's look depends on, so the list can tell when to redraw it.
     */
    class Item(val type: Int, val msg: Message?, val text: CharSequence = "", val extra: String = "", val sig: String = "") {
        var key: String = ""
        val plain: String by lazy { text.toString() }
    }

    private fun buildItems(s: Snapshot): List<Item> {
        val out = mutableListOf<Item>()
        if (s.messages.isEmpty()) {
            out.add(Item(T_TEXT, null, Text.span(str(R.string.chat_empty), c = this)))
        } else {
            val last = s.messages.lastOrNull()
            s.messages.forEach { m ->
                val acts = actionsFor(m, last, s.busy).joinToString(",")
                if (m.isUser) {
                    val head = if (m.state == "summary") str(R.string.summary_heading) else str(R.string.you)
                    out.add(Item(T_HEADER, m, Text.span(head, c = this), sig = acts))
                    if (m.state == "summary") {
                        addBlocks(out, m, m.text.substringAfter("\n\n", m.text), acts)
                    } else {
                        m.text.split(paragraphBreak).filter { it.isNotBlank() }.forEach {
                            out.add(Item(T_TEXT, m, Text.spanAuto(it.trim()), sig = acts))
                        }
                    }
                    if (m.files.isNotEmpty()) {
                        out.add(Item(T_TEXT, m, Text.span(str(R.string.attachments_list, m.files.joinToString(", ") { it.name }), c = this), sig = acts))
                        val unsent = m.files.filter { !it.sent }
                        if (unsent.isNotEmpty()) out.add(Item(T_NOTE, m, Text.span(resources.getQuantityString(R.plurals.files_not_sent, unsent.size, unsent.size), c = this), sig = acts))
                    }
                    out.add(Item(T_OPTIONS, m, sig = acts))
                } else {
                    val label = if (m.model != null) str(R.string.reply_with_model, Providers.label(m.model)) else str(R.string.reply)
                    out.add(Item(T_HEADER, m, Text.span(label, c = this), sig = acts))
                    if (m === s.running) {
                        out.add(Item(T_STREAM, m))
                        return@forEach
                    }
                    if (m.thinking.isNotBlank()) {
                        val open = m.id in s.open
                        out.add(Item(T_THINKING, m, extra = if (open) "open" else "closed", sig = acts))
                        if (open) {
                            m.thinking.split(paragraphBreak).filter { it.isNotBlank() }.forEach {
                                out.add(Item(T_TEXT, m, Text.spanAuto(it.trim()), extra = "thinking", sig = acts))
                            }
                        }
                    }
                    if (m.state == "error") {
                        out.add(Item(T_ERROR, m, Text.span(m.text, c = this), sig = acts + "|" + m.errorDetail.isNotBlank()))
                        return@forEach
                    }
                    addBlocks(out, m, m.text, acts)
                    if (m.state == "stopped") out.add(Item(T_NOTE, m, Text.span(str(R.string.reply_cut), c = this), sig = acts))
                    if (m.inTokens > 0 || m.outTokens > 0) out.add(Item(T_NOTE, m, Text.span(usageText(m), c = this), "usage", acts))
                    out.add(Item(T_OPTIONS, m, sig = acts))
                }
            }
        }
        val seen = HashMap<String, Int>()
        out.forEach { item ->
            // The thinking header keeps one key whether it is open or closed, so its row stays put and keeps focus.
            val base = (item.msg?.id ?: "chat") + ":" + item.type + if (item.type == T_THINKING) "" else ":" + item.extra
            val n = seen.getOrDefault(base, 0)
            seen[base] = n + 1
            item.key = "$base:$n"
        }
        return out
    }

    private val paragraphBreak = Regex("\n\\s*\n")

    private fun addBlocks(out: MutableList<Item>, m: Message, text: String, acts: String) {
        blocksOf(m, text).forEach { b ->
            when (b) {
                is Block.Heading -> out.add(Item(T_MD_HEADING, m, Text.spanAuto(b.text), b.level.toString(), acts))
                is Block.Paragraph -> out.add(Item(T_TEXT, m, Text.spanAuto(b.text), sig = acts))
                is Block.Item -> {
                    val shown = SpannableStringBuilder(if (b.marker == "•") "•  " else "${b.marker}  ").append(b.text)
                    out.add(Item(T_LIST, m, Text.spanAuto(shown), b.marker + "|" + b.depth, acts))
                }
                is Block.Quote -> out.add(Item(T_QUOTE, m, Text.spanAuto(b.text), sig = acts))
                is Block.Code -> out.add(Item(T_CODE, m, b.code, b.lang, acts))
                is Block.Table -> {
                    out.add(Item(T_NOTE, m, Text.span(resources.getQuantityString(R.plurals.table_rows, b.rows.size, b.header.size, b.rows.size), c = this), sig = acts))
                    b.rows.forEachIndexed { i, r ->
                        val sb = SpannableStringBuilder()
                        sb.append(str(R.string.table_row_n, i + 1)).append("\n")
                        r.forEachIndexed { ci, cell ->
                            val h = b.header.getOrNull(ci)
                            if (h != null && h.isNotBlank()) sb.append(h).append(": ")
                            sb.append(cell)
                            if (ci < r.size - 1) sb.append("\n")
                        }
                        out.add(Item(T_TABLE_ROW, m, Text.spanAuto(sb), sig = acts))
                    }
                }
            }
        }
    }

    inner class MessagesAdapter : ListAdapter<Item, RecyclerView.ViewHolder>(object : DiffUtil.ItemCallback<Item>() {
        override fun areItemsTheSame(a: Item, b: Item) = a.key == b.key && a.type == b.type
        override fun areContentsTheSame(a: Item, b: Item) =
            a.type != T_STREAM && a.msg === b.msg && a.extra == b.extra && a.sig == b.sig && a.plain == b.plain
    }) {
        init {
            setHasStableIds(true)
        }

        override fun getItemId(position: Int): Long = getItem(position).key.hashCode().toLong() * 31 + getItem(position).type

        inner class H(v: View) : RecyclerView.ViewHolder(v)

        override fun getItemViewType(position: Int) = getItem(position).type

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val c = parent.context
            val v: View = when (viewType) {
                T_OPTIONS -> Ui.smallButton(c, "") {}
                T_CODE, T_ERROR -> Ui.vertical(c)
                else -> Ui.text(c, "")
            }
            v.layoutParams = if (viewType == T_OPTIONS) RecyclerView.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            else RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            return H(v)
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int, payloads: MutableList<Any>) {
            val it = getItem(position)
            if (payloads.isNotEmpty() && it.type == T_STREAM) {
                bindStream(holder.itemView as TextView, it.msg!!)
                return
            }
            onBindViewHolder(holder, position)
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val it = getItem(position)
            val v = holder.itemView
            val c = v.context
            when (it.type) {
                T_HEADER -> (v as TextView).apply {
                    reset(this)
                    text = it.text
                    setTypeface(null, Typeface.BOLD)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f * Ui.textScale())
                    setTextColor(ContextCompat.getColor(c, R.color.brand))
                    setPadding(c.dp(4), c.dp(16), c.dp(4), c.dp(2))
                    ViewCompat.setAccessibilityHeading(this, true)
                }
                T_MD_HEADING -> (v as TextView).apply {
                    reset(this)
                    text = it.text
                    setTypeface(null, Typeface.BOLD)
                    val level = it.extra.toIntOrNull() ?: 2
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, (if (level <= 1) 21f else if (level == 2) 19f else 17f) * Ui.textScale())
                    setPadding(c.dp(4), c.dp(10), c.dp(4), c.dp(4))
                    ViewCompat.setAccessibilityHeading(this, true)
                }
                T_TEXT, T_QUOTE, T_TABLE_ROW, T_NOTE -> (v as TextView).apply {
                    reset(this)
                    text = it.text
                    if (it.type == T_NOTE) setTypeface(null, Typeface.ITALIC)
                    if (it.type == T_QUOTE) {
                        setPadding(c.dp(16), c.dp(6), c.dp(4), c.dp(6))
                        setTypeface(null, Typeface.ITALIC)
                        contentDescription = Text.span(str(R.string.quote_prefix, it.plain), c = c)
                    }
                    if (it.type == T_TABLE_ROW) setBackgroundColor(ContextCompat.getColor(c, R.color.card_bg))
                    Ui.links(this)
                }
                T_LIST -> (v as TextView).apply {
                    reset(this)
                    val parts = it.extra.split("|")
                    val marker = parts[0]
                    val depth = parts.getOrNull(1)?.toIntOrNull() ?: 0
                    text = it.text
                    setPadding(c.dp(12 + depth * 16), c.dp(3), c.dp(4), c.dp(3))
                    // A bullet sign is not read out; numbers are.
                    if (marker == "•") contentDescription = Text.spanAuto(it.plain.removePrefix("•").trim())
                    Ui.links(this)
                }
                T_STREAM -> bindStream(v as TextView, it.msg!!)
                T_THINKING -> (v as TextView).apply {
                    reset(this)
                    val m = it.msg!!
                    val open = it.extra == "open"
                    setTypeface(null, Typeface.BOLD)
                    minHeight = c.dp(48)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        val nowOpen = m.id !in expandedThinking
                        if (nowOpen) expandedThinking.add(m.id) else expandedThinking.remove(m.id)
                        rebuild()
                        if (android.os.Build.VERSION.SDK_INT < 30) Ui.announce(input, str(if (nowOpen) R.string.state_expanded else R.string.state_collapsed))
                    }
                    Ui.expandable(this, str(R.string.thinking_section), open)
                }
                T_CODE -> bindCode(v as LinearLayout, it)
                T_ERROR -> bindError(v as LinearLayout, it)
                T_OPTIONS -> {
                    val b = v as MaterialButton
                    val m = it.msg!!
                    Ui.setLabel(b, str(if (m.isUser) R.string.message_options else R.string.reply_options))
                    b.setOnClickListener { messageOptions(m) }
                }
            }
            val m = it.msg
            if (m != null && it.type != T_OPTIONS && it.type != T_STREAM) bindActions(v, m, it.sig)
            else clearActions(v)
        }

        private fun clearActions(v: View) {
            @Suppress("UNCHECKED_CAST")
            (v.getTag(R.id.tag_actions) as? List<Int>)?.forEach { ViewCompat.removeAccessibilityAction(v, it) }
            v.setTag(R.id.tag_actions, null)
        }

        /** The message's actions also go into the screen reader's actions menu on every part of the message. */
        private fun bindActions(v: View, m: Message, sig: String) {
            clearActions(v)
            val acts = sig.substringBefore("|").split(",").mapNotNull { it.toIntOrNull() }
            val ids = acts.map { a -> ViewCompat.addAccessibilityAction(v, l(a)) { _, _ -> runAction(m, a); true } }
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
            if (t.getTag(R.id.tag_stream) != true) {
                reset(t)
                t.setTag(R.id.tag_stream, true)
            }
            val shown = when {
                m.text.isNotEmpty() -> m.text
                m.thinking.isNotEmpty() -> str(R.string.thinking_now)
                else -> str(R.string.writing_now)
            }
            // No live region here: nothing is read while the reply is being written.
            t.text = if (m.text.isNotEmpty()) shown else Text.span(shown, c = t.context)
        }

        override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
            holder.itemView.setTag(R.id.tag_stream, null)
            super.onViewRecycled(holder)
        }

        private fun bindCode(box: LinearLayout, it: Item) {
            val c = box.context
            box.removeAllViews()
            box.setBackgroundColor(ContextCompat.getColor(c, R.color.code_bg))
            box.setPadding(c.dp(8), c.dp(8), c.dp(8), c.dp(8))
            (box.layoutParams as? ViewGroup.MarginLayoutParams)?.setMargins(0, c.dp(6), 0, c.dp(6))
            val lang = it.extra
            box.addView(Ui.text(c, if (lang.isEmpty()) str(R.string.code_block) else str(R.string.code_block_lang, lang), 14f).apply {
                setTypeface(null, Typeface.BOLD)
            })
            val codeText = it.plain
            val code = TextView(c).apply {
                Ui.light(this)
                text = codeText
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
            val label = if (lang.isEmpty()) str(R.string.code_generic) else lang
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
