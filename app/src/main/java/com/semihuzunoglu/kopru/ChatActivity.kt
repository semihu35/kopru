package com.semihuzunoglu.kopru

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.SpannableStringBuilder
import android.text.method.LinkMovementMethod
import android.text.style.URLSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import java.util.Calendar

/** Files chosen for the next message; one zip can bring many files. */
class PendingGroup(val label: String, val files: List<Attachment>)

/**
 * The main screen. On top only the Menü button and the chat's name; the messages in the middle;
 * below them the model, the message box and the Ekle, Dikte and Gönder buttons. The menu opens
 * from the right side and holds the chats and the other screens.
 *
 * The message box is created once and never replaced, so the keyboard's voice typing is never
 * interrupted. Opening another chat only changes its text.
 */
class ChatActivity : BaseActivity(), Generator.Listener {
    companion object {
        const val EXTRA_ID = "chat_id"
        const val EXTRA_SHARED = "shared"
        private const val STATE_CHAT = "open_chat"
        private const val ACTION_BASE = 0x7F300000
    }

    private lateinit var chat: Chat
    private lateinit var drawer: DrawerLayout
    private lateinit var content: LinearLayout
    private lateinit var panel: LinearLayout
    private lateinit var menuButton: Button
    private lateinit var titleView: TextView
    private lateinit var list: RecyclerView
    private val adapter = MessagesAdapter()
    private lateinit var menuList: RecyclerView
    private val menuAdapter = RowAdapter()
    private lateinit var modelButton: Button
    private lateinit var input: EditText
    private lateinit var sendButton: Button
    private lateinit var pendingBox: LinearLayout
    private lateinit var editBanner: LinearLayout

    private val pending = mutableListOf<PendingGroup>()
    private var editing: Message? = null
    private val openThinking = mutableSetOf<String>()
    private var saveText = ""
    private var resumed = false
    private var buildToken = 0

    /** Unsent text and files of chats the user moved away from, kept while the app runs. */
    private val drafts = HashMap<String, Pair<String, List<PendingGroup>>>()

    /** Parsed replies, so a refresh does not parse the same text again. */
    private val parsed = HashMap<String, Pair<Int, List<Block>>>()

    /** Where the reader's focus goes when the menu closes. */
    private var focusAfterClose: View? = null

    private val closeMenuOnBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            drawer.closeDrawer(Gravity.END)
        }
    }

    private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) addFiles(uris)
    }

    private val pickModel = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        ModelPickerActivity.result(r.data)?.let { ref ->
            chat.model = ref
            if (chat.messages.isNotEmpty()) ChatStore.save(chat)
            updateModel()
            input.announce("Bu sohbetin modeli: " + Providers.label(ref))
        }
    }

    private val pickProfile = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        ProfilesActivity.result(r.data)?.let { id ->
            chat.profile = id
            if (chat.messages.isNotEmpty()) ChatStore.save(chat)
            input.announce("Bu sohbetin talimat profili: " + (Prefs.profile(id)?.name ?: "Talimat yok"))
        }
    }

    private val openSearch = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        SearchActivity.result(r.data)?.let { id -> ChatStore.get(id)?.let { openChat(it); focus(titleView) } }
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

    // Once EVREN's terms are accepted, the failed reply is asked for again.
    private val openTerms = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == RESULT_OK) retryLast()
        else input.announce("Kullanım koşulları kabul edilmedi. Yanıtın altındaki Kullanım koşullarını aç düğmesiyle yeniden açabilirsiniz.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = savedInstanceState?.getString(STATE_CHAT) ?: intent.getStringExtra(EXTRA_ID)
        chat = id?.let { ChatStore.get(it) } ?: freshChat()
        buildUi()
        onBackPressedDispatcher.addCallback(this, closeMenuOnBack)
        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_SHARED, false)) takeShared()
        showChat()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (drawer.isDrawerOpen(Gravity.END)) drawer.closeDrawer(Gravity.END, false)
        val id = intent.getStringExtra(EXTRA_ID)
        if (id != null && id != chat.id) ChatStore.get(id)?.let { openChat(it) }
        if (intent.getBooleanExtra(EXTRA_SHARED, false) && SharePayload.pending) {
            if (chat.messages.isNotEmpty()) openChat(null)
            takeShared()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_CHAT, chat.id)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        Generator.visibleChat = chat.id
        Generator.addListener(this)
        ReplyService.clearDone(this, chat.id)
        // The chat may have been deleted from another screen, e.g. by deleting all chats.
        if (chat.messages.isNotEmpty() && ChatStore.get(chat.id) == null && !Generator.isRunning(chat.id)) openChat(null)
        updateModel()
        updateSend()
        rebuild()
        if (drawer.isDrawerOpen(Gravity.END)) fillMenu()
        askNotifications()
    }

    override fun onPause() {
        resumed = false
        if (Generator.visibleChat == chat.id) Generator.visibleChat = null
        Generator.removeListener(this)
        super.onPause()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        panel.layoutParams = (panel.layoutParams as DrawerLayout.LayoutParams).apply { width = menuWidth() }
    }

    private fun freshChat() = Chat(model = Prefs.defaultModel, profile = Prefs.defaultProfile)

    private fun titleText() = chat.title.ifBlank { "Yeni sohbet" }

    // ---------- layout ----------

    private fun menuWidth() = minOf(dp(360), resources.displayMetrics.widthPixels - dp(48))

    private fun buildUi() {
        drawer = DrawerLayout(this)
        drawer.setBackgroundColor(clr(R.color.bg))

        content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        drawer.addView(content, DrawerLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(12), dp(8), dp(12), dp(4))
        menuButton = makeButton("Menü") { openMenu() }
        bar.addView(menuButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        titleView = makeHeading("", 19f)
        titleView.maxLines = 2
        val tlp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        tlp.marginStart = dp(12)
        bar.addView(titleView, tlp)
        content.addView(bar)

        list = RecyclerView(this)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        // No animations: parts of a message never fade or move, so the reader's focus stays put.
        list.itemAnimator = null
        list.clipToPadding = false
        list.setPadding(dp(12), dp(4), dp(12), dp(8))
        content.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.VERTICAL
        bottom.setPadding(dp(12), dp(4), dp(12), dp(8))
        content.addView(bottom)

        editBanner = LinearLayout(this)
        editBanner.orientation = LinearLayout.VERTICAL
        editBanner.visibility = View.GONE
        editBanner.addV(makeText("Mesajınızı düzenliyorsunuz. Gönderdiğinizde bu mesajdan sonraki yanıtlar silinir.", 15f), 0)
        editBanner.addV(makeButton("Düzenlemeden vazgeç") { cancelEdit() }, 4)
        bottom.addV(editBanner, 0)

        pendingBox = LinearLayout(this)
        pendingBox.orientation = LinearLayout.VERTICAL
        bottom.addV(pendingBox, 0)

        modelButton = makeButton("") { openPicker() }
        bottom.addV(modelButton, 4)

        input = makeInput("Mesajınızı yazın", multiLine = true)
        input.maxLines = 6
        input.isVerticalScrollBarEnabled = true
        bottom.addV(input, 4)

        sendButton = makeButton("Gönder") { if (Generator.isRunning(chat.id)) Generator.stop() else send() }
        bottom.addV(buttonRow(
            makeButton("Ekle") { pickFiles.launch(arrayOf("*/*")) },
            makeButton("Dikte") { dictate() },
            sendButton
        ), 6)

        buildMenu()

        setContentView(drawer)
        barsLook(drawer)
        // Room for the system bars and the keyboard, for the chat and the menu alike.
        ViewCompat.setOnApplyWindowInsetsListener(drawer) { _, insets ->
            val b = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime()
            )
            content.setPadding(b.left, b.top, b.right, b.bottom)
            panel.setPadding(0, b.top, b.right, b.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    // ---------- the menu ----------

    private fun buildMenu() {
        panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.setBackgroundColor(clr(R.color.bg))
        panel.isClickable = true
        menuList = RecyclerView(this)
        menuList.layoutManager = LinearLayoutManager(this)
        menuList.adapter = menuAdapter
        menuList.itemAnimator = null
        menuList.setPadding(0, dp(8), 0, dp(8))
        menuList.clipToPadding = false
        panel.addView(menuList, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        drawer.addView(panel, DrawerLayout.LayoutParams(menuWidth(), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END))
        // Screen readers say this name when the menu opens.
        drawer.setDrawerTitle(Gravity.END, "Menü")
        drawer.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
            override fun onDrawerStateChanged(newState: Int) {
                // Swiping the menu open fills it before it shows.
                if (newState == DrawerLayout.STATE_DRAGGING && !drawer.isDrawerOpen(Gravity.END)) fillMenu()
            }

            override fun onDrawerOpened(drawerView: View) {
                closeMenuOnBack.isEnabled = true
                focusAfterClose = null
                menuList.scrollToPosition(0)
                menuList.post {
                    menuList.findViewHolderForAdapterPosition(0)?.itemView
                        ?.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
                }
            }

            override fun onDrawerClosed(drawerView: View) {
                closeMenuOnBack.isEnabled = false
                val target = focusAfterClose ?: menuButton
                focusAfterClose = null
                focus(target)
            }
        })
    }

    private fun openMenu() {
        fillMenu()
        drawer.openDrawer(Gravity.END)
    }

    /** Closes the menu; the reader's focus then goes to [then], or back to the Menü button. */
    private fun closeMenu(then: View? = null) {
        focusAfterClose = then
        drawer.closeDrawer(Gravity.END)
    }

    private fun fillMenu() {
        val rows = mutableListOf<Row>()
        rows.add(Row("Yeni sohbet", onClick = { newChat() }))
        rows.add(Row("Sohbet seçenekleri", onClick = { closeMenu(); chatOptions() }))
        rows.add(Row("Sohbetlerde ara", onClick = { closeMenu(); openSearch.launch(Intent(this, SearchActivity::class.java)) }))
        rows.add(Row("Ayarlar", onClick = { openScreen(Intent(this, SettingsActivity::class.java)) }))
        rows.add(Row("Yardım", onClick = { openScreen(Intent(this, HelpActivity::class.java)) }))
        rows.add(Row("Hakkında", onClick = { openScreen(TextActivity.intent(this, TextActivity.ABOUT)) }))
        rows.add(Row("Gizlilik politikası", onClick = { openScreen(TextActivity.intent(this, TextActivity.PRIVACY)) }))
        rows.add(Row("Sohbetler", heading = true))
        val chats = ChatStore.all()
        if (chats.isEmpty()) rows.add(Row("Henüz sohbet yok."))
        chats.forEach { c -> rows.add(chatRow(c)) }
        menuAdapter.submit(rows)
    }

    private fun chatRow(c: Chat): Row {
        val parts = mutableListOf(c.title.ifBlank { "Adsız sohbet" })
        if (c.id == chat.id) parts.add("açık")
        if (c.pinned) parts.add("sabitli")
        parts.add(shortDate(c.updated))
        return Row(
            parts.joinToString(", "),
            bold = c.id == chat.id,
            onClick = {
                val target = ChatStore.get(c.id)
                if (target != null) {
                    openChat(target)
                    closeMenu(titleView)
                }
            },
            actions = { chatActions(c) }
        )
    }

    /** "bugün 14:30", "dün 09:05", "12 Aralık" or "12 Aralık 2025". */
    private fun shortDate(t: Long): String {
        val now = Calendar.getInstance()
        val d = Calendar.getInstance().apply { timeInMillis = t }
        val time = String.format(java.util.Locale.ROOT, "%02d:%02d", d.get(Calendar.HOUR_OF_DAY), d.get(Calendar.MINUTE))
        val days = ((startOfDay(now) - startOfDay(d)) / 86_400_000L).toInt()
        val months = listOf("Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran", "Temmuz", "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık")
        return when {
            days == 0 -> "bugün $time"
            days == 1 -> "dün $time"
            d.get(Calendar.YEAR) == now.get(Calendar.YEAR) -> "${d.get(Calendar.DAY_OF_MONTH)} ${months[d.get(Calendar.MONTH)]}"
            else -> "${d.get(Calendar.DAY_OF_MONTH)} ${months[d.get(Calendar.MONTH)]} ${d.get(Calendar.YEAR)}"
        }
    }

    private fun startOfDay(c: Calendar): Long {
        val x = c.clone() as Calendar
        x.set(Calendar.HOUR_OF_DAY, 0); x.set(Calendar.MINUTE, 0); x.set(Calendar.SECOND, 0); x.set(Calendar.MILLISECOND, 0)
        return x.timeInMillis
    }

    private fun chatActions(c: Chat): List<Pair<String, () -> Unit>> = listOf(
        (if (c.pinned) "Sabitlemeyi kaldır" else "Sabitle") to {
            c.pinned = !c.pinned
            ChatStore.save(c)
            fillMenu()
            menuList.announce(if (c.pinned) "Sohbet en üste sabitlendi." else "Sabitleme kaldırıldı.")
        },
        "Yeniden adlandır" to { rename(c) },
        "Sohbeti sil" to {
            confirm("Bu sohbet silinsin mi?", "Bu işlem geri alınamaz.", "Sil") {
                deleteChat(c)
                if (drawer.isDrawerOpen(Gravity.END)) fillMenu()
                input.announce("Sohbet silindi.")
            }
        },
    )

    private fun openScreen(i: Intent) {
        drawer.closeDrawer(Gravity.END, false)
        closeMenuOnBack.isEnabled = false
        startActivity(i)
    }

    // ---------- opening chats ----------

    private fun showTitle() {
        title = titleText()
        titleView.text = titleText()
    }

    private fun showChat() {
        showTitle()
        updateModel()
        updateSend()
        rebuild(scrollToEnd = true)
    }

    /** Opens another chat in this screen; null starts a new one. Each chat keeps its unsent text. */
    private fun openChat(target: Chat?) {
        if (target != null && target.id == chat.id) return
        if (input.text.isNotEmpty() || pending.isNotEmpty()) drafts[chat.id] = input.text.toString() to pending.toList()
        if (editing != null) {
            editing = null
            editBanner.visibility = View.GONE
        }
        chat = target ?: freshChat()
        if (resumed) {
            Generator.visibleChat = chat.id
            ReplyService.clearDone(this, chat.id)
        }
        openThinking.clear()
        pending.clear()
        val d = drafts.remove(chat.id)
        if (d != null) {
            input.setText(d.first)
            input.setSelection(input.text.length)
            pending.addAll(d.second)
        } else input.text?.clear()
        renderPending()
        adapter.submitList(emptyList())
        showChat()
    }

    private fun newChat() {
        val fromMenu = drawer.isDrawerOpen(Gravity.END)
        if (chat.messages.isNotEmpty()) openChat(null)
        if (fromMenu) closeMenu(titleView) else focus(titleView)
        input.announce("Yeni sohbet açıldı.")
    }

    private fun rename(c: Chat) {
        promptText("Yeniden adlandır", "Sohbetin adı", c.title, "Kaydet") {
            if (it.isNotBlank()) {
                c.title = it.take(80)
                if (c.messages.isNotEmpty()) ChatStore.save(c)
                if (c.id == chat.id) showTitle()
                if (drawer.isDrawerOpen(Gravity.END)) fillMenu()
                input.announce("Sohbetin adı değiştirildi.")
            }
        }
    }

    private fun deleteChat(c: Chat) {
        if (Generator.isRunning(c.id)) Generator.stop()
        drafts.remove(c.id)
        ChatStore.delete(c)
        if (c.id == chat.id) {
            chat = freshChat()
            if (resumed) Generator.visibleChat = chat.id
            input.text?.clear()
            pending.clear()
            renderPending()
            if (editing != null) cancelEdit(false)
            adapter.submitList(emptyList())
            showChat()
        }
    }

    private fun updateModel() {
        val ref = chat.model ?: Prefs.defaultModel
        val sb = StringBuilder(if (ref == null) "Model seç" else "Model: " + Providers.modelName(ref))
        if (ref != null && chat.webSearch && Providers.get(ref.provider)?.webSearch == true) sb.append(", web araması açık")
        modelButton.text = sb.toString()
    }

    private fun updateSend() {
        sendButton.text = if (Generator.isRunning(chat.id)) "Durdur" else "Gönder"
    }

    private fun openPicker() {
        pickModel.launch(ModelPickerActivity.intent(this, "Bu sohbetin modeli", false))
    }

    // ---------- chat options ----------

    private fun chatOptions() {
        val items = mutableListOf<Pair<String, () -> Unit>>()
        items.add("Yeniden adlandır" to { rename(chat) })
        items.add("Modeli değiştir" to { openPicker() })
        items.add("Talimat profili" to { pickProfile.launch(ProfilesActivity.pickIntent(this, chat.profile ?: Prefs.defaultProfile)) })
        val ref = chat.model ?: Prefs.defaultModel
        if (ref != null && Providers.get(ref.provider)?.webSearch == true) {
            items.add((if (chat.webSearch) "Web aramasını kapat" else "Web aramasını aç") to {
                chat.webSearch = !chat.webSearch
                if (chat.messages.isNotEmpty()) ChatStore.save(chat)
                updateModel()
                input.announce(if (chat.webSearch) "Web araması açıldı." else "Web araması kapatıldı.")
            })
        }
        if (chat.messages.isNotEmpty()) {
            items.add("Son yanıtı sesli oku" to { readLast() })
            items.add("Kullanım bilgisi" to { showUsage() })
            items.add("Özetleyip yeni sohbet aç" to { summarize() })
            items.add("Sohbeti Markdown dosyası olarak kaydet" to { saveAs(safeName(titleText()) + ".md", exportChat()) })
            items.add("Sohbeti metin dosyası olarak kaydet" to { saveAs(safeName(titleText()) + ".txt", Markdown.plain(exportChat())) })
            items.add("Sohbeti paylaş" to { shareText(Markdown.plain(exportChat())) })
            items.add("Sohbeti sil" to {
                confirm("Bu sohbet silinsin mi?", "Bu işlem geri alınamaz.", "Sil") {
                    deleteChat(chat)
                    input.announce("Sohbet silindi.")
                }
            })
        }
        choose("Sohbet seçenekleri", items.map { it.first }) { items[it].second() }
    }

    private fun exportChat(): String {
        val sb = StringBuilder("# ").append(titleText()).append("\n\n")
        chat.messages.filter { it.state != "error" && it !== Generator.runningReply }.forEach { m ->
            val head = when {
                m.state == "summary" -> "Önceki sohbetin özeti"
                m.isUser -> "Sen"
                else -> "Yanıt (" + Providers.label(m.model) + ")"
            }
            sb.append("## ").append(head).append("\n\n")
            sb.append(if (m.state == "summary") summaryText(m) else m.text).append("\n\n")
            if (m.files.isNotEmpty()) sb.append("Ekler: ").append(m.files.joinToString(", ") { it.name }).append("\n\n")
        }
        return sb.toString()
    }

    private fun summaryText(m: Message) = m.text.substringAfter("\n\n", m.text)

    private fun showUsage() {
        val tin = chat.messages.sumOf { it.inTokens }
        val tout = chat.messages.sumOf { it.outTokens }
        val parts = mutableListOf("Bu sohbette toplam girdi $tin, çıktı $tout token.")
        val priced = chat.messages.filter { it.cost >= 0 }
        if (priced.isNotEmpty()) parts.add("Fiyatı bilinen yanıtların toplam ücreti yaklaşık " + money(priced.sumOf { it.cost }) + " dolar.")
        if (chat.messages.any { it.estimated }) parts.add("Servisin sayı bildirmediği yanıtlar için sayılar tahminidir. Kesin tutarı servisin kendi sitesinden görebilirsiniz.")
        info("Kullanım bilgisi", parts.joinToString("\n\n"))
    }

    private fun money(d: Double): String {
        val f = java.text.NumberFormat.getNumberInstance(java.util.Locale("tr", "TR"))
        f.maximumFractionDigits = if (d < 0.01) 5 else if (d < 1) 4 else 2
        f.minimumFractionDigits = 2
        return f.format(d)
    }

    private fun summarize() {
        if (Generator.runningChat != null) {
            input.announce("Bir yanıt hâlâ yazılıyor. Bitmesini bekleyin ya da Durdur düğmesine basın.")
            return
        }
        input.announce("Sohbet özetleniyor.")
        Generator.summarize(chat) done@{ n, err ->
            if (isDestroyed) return@done
            if (n != null) {
                openChat(n)
                input.announce("Özet hazır, yeni sohbet açıldı.")
                focus(titleView)
            } else info("Özet çıkarılamadı", err ?: "")
        }
    }

    // ---------- sending ----------

    private fun send() {
        if (Generator.runningChat != null) {
            input.announce("Bir yanıt hâlâ yazılıyor. Bitmesini bekleyin ya da Durdur düğmesine basın.")
            return
        }
        val text = input.text.toString().trim()
        val files = pending.flatMap { it.files }
        if (text.isEmpty() && files.isEmpty()) {
            input.announce("Mesaj boş. Bir şey yazın ya da dosya ekleyin.")
            return
        }
        if (Generator.candidates(chat, files.any { it.kind != "text" }).isEmpty()) {
            AlertDialog.Builder(this).setTitle("Model seçilmedi").setMessage(Errors.NO_MODEL)
                .setPositiveButton("Model seç") { _, _ -> openPicker() }
                .setNeutralButton("Sağlayıcıları aç") { _, _ -> startActivity(Intent(this, ProvidersActivity::class.java)) }
                .setNegativeButton("Kapat", null).show()
            return
        }
        editing?.let { e ->
            val idx = chat.messages.indexOf(e)
            if (idx >= 0) while (chat.messages.size > idx) chat.messages.removeAt(chat.messages.size - 1)
        }
        editing = null
        editBanner.visibility = View.GONE
        chat.messages.add(Message(role = "user", text = text, files = files.map { it.copy(sent = true) }.toMutableList()))
        if (chat.title.isBlank()) {
            chat.title = (text.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: files.firstOrNull()?.name ?: "").take(60)
            showTitle()
        }
        pending.clear()
        renderPending()
        input.text?.clear()
        ChatStore.save(chat)
        startReply()
    }

    private fun startReply() {
        Generator.start(chat)
        updateSend()
        rebuild(scrollToEnd = true)
        input.announce("Gönderildi, yanıt bekleniyor.")
    }

    /** Asked once, on the first visit, so it never interrupts sending. */
    private fun askNotifications() {
        if (Build.VERSION.SDK_INT < 33 || Prefs.askedNotifications) return
        Prefs.askedNotifications = true
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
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
        val kept = m.files.filter { it.exists() }
        if (kept.isNotEmpty()) pending.add(PendingGroup(kept.joinToString(", ") { it.name }, kept.map { it.copy(sent = true) }))
        renderPending()
        editBanner.visibility = View.VISIBLE
        input.requestFocus()
        input.announce("Mesajınızı düzenliyorsunuz.")
    }

    private fun cancelEdit(say: Boolean = true) {
        editing = null
        input.text?.clear()
        pending.clear()
        renderPending()
        editBanner.visibility = View.GONE
        if (say) {
            input.announce("Düzenleme iptal edildi.")
            input.requestFocus()
        }
    }

    // ---------- reply events ----------

    override fun onProgress(chatId: String) {
        if (chatId != chat.id) return
        val pos = adapter.currentList.indexOfFirst { it.type == T_STREAM }
        if (pos >= 0) {
            adapter.notifyItemChanged(pos, "p")
            if (nearEnd()) list.scrollToPosition(adapter.itemCount - 1)
        } else rebuild(scrollToEnd = nearEnd())
    }

    override fun onNotice(chatId: String, text: String) {
        if (chatId != chat.id) return
        input.announce(text)
        updateModel()
    }

    override fun onFinished(chatId: String, reply: Message?) {
        if (chatId != chat.id) return
        updateSend()
        updateModel()
        rebuild(scrollToEnd = true)
        // EVREN refused because its terms are not accepted yet: the terms page opens at once.
        if (reply != null && reply.state == "error" && reply.errorKind == ErrKind.TERMS.name && resumed) {
            reply.model?.provider?.let { openTerms.launch(TermsActivity.intent(this, it)); return }
        }
        // The reply itself is never read out. The user moves through it, or uses Sesli oku.
        input.announce(
            when {
                reply == null || reply.state == "stopped" -> "Yanıt durduruldu."
                reply.state == "error" -> "Yanıt alınamadı. " + reply.text
                else -> "Yanıt tamamlandı."
            }
        )
    }

    override fun onNotSent(chatId: String, names: List<String>) {
        if (chatId != chat.id) return
        AlertDialog.Builder(this).setTitle("Bazı dosyalar gönderilemedi")
            .setMessage("${names.size} dosya sığmadığı için gönderilmedi. Bu dosyalar, modelin bir seferde okuyabileceği sınırı aşıyordu. İçlerinden seçip ayrı bir mesajla gönderebilirsiniz.")
            .setPositiveButton("Seç ve gönder") { _, _ -> chooseUnsent() }
            .setNegativeButton("Kapat", null).show()
    }

    override fun onConfirmPaid(chatId: String, from: ModelRef, to: ModelRef, answer: (Boolean) -> Unit): Boolean {
        if (chatId != chat.id || isFinishing || !resumed) return false
        var done = false
        val reply = { ok: Boolean -> if (!done) { done = true; answer(ok) } }
        AlertDialog.Builder(this).setTitle("Ücretli olabilecek modele geçilsin mi?")
            .setMessage(Providers.label(from) + " yanıt vermedi. Sıradaki model " + Providers.label(to) + " ücretli olabilir ve hesabınızdan ücret düşebilir.")
            .setPositiveButton(Providers.modelName(to) + " ile devam et") { _, _ -> reply(true) }
            .setNegativeButton("Geçme, burada dur") { _, _ -> reply(false) }
            .setOnDismissListener { reply(false) }
            .show()
        return true
    }

    override fun onContextNearlyFull(chatId: String) {
        if (chatId != chat.id) return
        rebuild()
        input.announce("Bu sohbet, modelin bir seferde okuyabileceği sınıra yaklaştı. Sohbetin sonundaki düğmeyle özetleyip yeni sohbette devam edebilirsiniz.")
    }

    private fun chooseUnsent() {
        val last = chat.messages.lastOrNull { it.isUser } ?: return
        val unsent = last.files.filter { !it.sent }
        if (unsent.isEmpty()) return
        val checked = BooleanArray(unsent.size)
        AlertDialog.Builder(this).setTitle("Gönderilecek dosyaları seçin")
            .setMultiChoiceItems(unsent.map { it.name }.toTypedArray(), checked) { _, w, on -> checked[w] = on }
            .setPositiveButton("Gönder") { _, _ ->
                val chosen = unsent.filterIndexed { i, _ -> checked[i] }
                if (chosen.isEmpty()) return@setPositiveButton
                if (Generator.runningChat != null) {
                    input.announce("Bir yanıt hâlâ yazılıyor. Bitmesini bekleyin.")
                    return@setPositiveButton
                }
                chat.messages.add(Message(role = "user", text = "", files = chosen.map { it.copy(sent = true) }.toMutableList()))
                ChatStore.save(chat)
                startReply()
            }
            .setNegativeButton("Vazgeç", null).show()
    }

    // ---------- files, dictation, sharing ----------

    private fun addFiles(uris: List<Uri>) {
        input.announce("Dosyalar okunuyor.")
        val forChat = chat.id
        Bg.run {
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
            Bg.ui {
                if (isDestroyed) return@ui
                if (forChat == chat.id) {
                    pending.addAll(groups)
                    renderPending()
                } else {
                    // Another chat was opened meanwhile; the files wait in the first chat's draft.
                    val d = drafts[forChat]
                    drafts[forChat] = (d?.first ?: "") to ((d?.second ?: emptyList()) + groups)
                }
                val total = groups.sumOf { it.files.size }
                val parts = mutableListOf<String>()
                if (total > 0) parts.add("$total dosya eklendi.")
                if (skipped.isNotEmpty()) parts.add("${skipped.size} dosya okunamadı: " + skipped.take(5).joinToString(", "))
                input.announce(parts.joinToString(" "))
            }
        }
    }

    private fun renderPending() {
        pendingBox.removeAllViews()
        pending.toList().forEach { g ->
            val label = if (g.files.size == 1) g.files[0].name else g.label + ", " + g.files.size + " dosya"
            pendingBox.addV(makeText("Ek: $label", 15f), 4)
            pendingBox.addV(makeButton("$label ekini kaldır") {
                pending.remove(g)
                renderPending()
                input.announce("$label kaldırıldı.")
                input.requestFocus()
            }, 2)
        }
    }

    private fun takeShared() {
        val s = SharePayload.take() ?: return
        if (s.first.isNotBlank()) insertText(s.first, announce = false)
        if (s.second.isNotEmpty()) pending.add(PendingGroup("Paylaşılan dosyalar", s.second))
        renderPending()
        val parts = mutableListOf<String>()
        if (s.first.isNotBlank()) parts.add("Paylaşılan metin mesaj kutusuna eklendi.")
        if (s.second.isNotEmpty()) parts.add("${s.second.size} dosya eklendi.")
        if (s.third.isNotEmpty()) parts.add("${s.third.size} dosya okunamadı: " + s.third.take(5).joinToString(", "))
        if (parts.isNotEmpty()) say(parts.joinToString(" "))
    }

    private fun dictate() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Konuşun, söyledikleriniz mesaj kutusuna yazılacak.")
        try {
            dictation.launch(i)
        } catch (e: ActivityNotFoundException) {
            say("Bu telefonda ses tanıma hizmeti bulunamadı. Klavyenizdeki mikrofon düğmesini kullanabilirsiniz.")
        }
    }

    /** Puts text where the cursor is, without replacing what is already written. */
    private fun insertText(t: String, announce: Boolean = true) {
        val e = input.text ?: return
        var start = input.selectionStart.coerceAtLeast(0)
        val end = input.selectionEnd.coerceAtLeast(start)
        if (end > start) e.delete(start, end)
        val piece = if (start > 0 && !e[start - 1].isWhitespace()) " $t" else t
        e.insert(start, piece)
        start += piece.length
        input.setSelection(start.coerceAtMost(e.length))
        input.requestFocus()
        if (announce) input.announce("Mesaj kutusuna eklendi: $t")
    }

    // ---------- reading, copying, saving ----------

    private fun lastReply() = chat.messages.lastOrNull { !it.isUser && it.state != "error" && it.text.isNotBlank() && it !== Generator.runningReply }

    private fun blocksOf(m: Message, text: String): List<Block> {
        val key = m.id + if (text === m.text) "" else ":part"
        val h = text.hashCode()
        synchronized(parsed) { parsed[key]?.let { if (it.first == h) return it.second } }
        val b = Markdown.parse(text)
        synchronized(parsed) { parsed[key] = h to b }
        return b
    }

    private fun plainOf(m: Message): String = blocksOf(m, m.text).joinToString("\n\n") { Markdown.plainBlock(it) }

    private fun readLast() {
        val m = lastReply()
        if (m == null) input.announce("Bu sohbette henüz yanıt yok.") else Speech.readLong(input, plainOf(m))
    }

    private fun saveAs(name: String, text: String) {
        saveText = text
        try {
            saveFile.launch(name)
        } catch (e: ActivityNotFoundException) {
            say("Dosya kaydetme ekranı açılamadı.")
        }
    }

    private fun writeTo(uri: Uri, text: String) {
        Bg.run {
            val ok = try {
                contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null
            } catch (e: Exception) {
                false
            }
            Bg.ui { say(if (ok) "Dosya kaydedildi." else "Dosya kaydedilemedi.") }
        }
    }

    private fun safeName(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\n\\r]"), " ").trim().take(50).ifEmpty { "kopru" }

    /** The actions of one message. Used by its options button, a long press and the reader's actions menu. */
    private fun actionsFor(m: Message): List<Pair<String, () -> Unit>> {
        val running = Generator.runningChat != null
        if (m === Generator.runningReply) return emptyList()
        val l = mutableListOf<Pair<String, () -> Unit>>()
        if (m.isUser) {
            if (m.text.isNotEmpty() && !running && m.state != "summary") l.add("Düzenle ve yeniden gönder" to { editMessage(m) })
            val shown = if (m.state == "summary") summaryText(m) else m.text
            if (shown.isNotEmpty()) {
                l.add("Kopyala" to { copyText(shown); input.announce("Kopyalandı.") })
                l.add("Paylaş" to { shareText(shown) })
            }
        } else if (m.state != "error") {
            l.add("Kopyala" to { copyText(m.text); input.announce("Kopyalandı.") })
            l.add("Paylaş" to { shareText(m.text) })
            l.add("Sesli oku" to { Speech.readLong(input, plainOf(m)) })
            l.add("Metin dosyası olarak kaydet" to { saveAs(safeName(titleText()) + ".txt", plainOf(m)) })
            l.add("Markdown dosyası olarak kaydet" to { saveAs(safeName(titleText()) + ".md", m.text) })
            if (m.thinking.isNotBlank()) l.add("Düşünme sürecini kopyala" to { copyText(m.thinking); input.announce("Kopyalandı.") })
            l.add("Yanıt bilgisi" to { replyInfo(m) })
            if (chat.messages.lastOrNull() === m && !running) l.add("Yeniden üret" to { regenerate(m) })
        }
        if (!running) {
            l.add("Bu mesajı sil" to { deleteMessage(m) })
            l.add("Buradan yeni sohbet aç" to { fork(m) })
        }
        return l
    }

    private fun messageOptions(m: Message) {
        val l = actionsFor(m)
        if (l.isEmpty()) return
        choose(if (m.isUser) "Mesaj seçenekleri" else "Yanıt seçenekleri", l.map { it.first }) { l[it].second() }
    }

    private fun replyInfo(m: Message) {
        val parts = mutableListOf("Model: " + (if (m.model != null) Providers.label(m.model) else "bilinmiyor") + ".")
        if (m.inTokens > 0 || m.outTokens > 0) {
            parts.add((if (m.estimated) "Tahmini girdi " else "Girdi ") + m.inTokens + ", çıktı " + m.outTokens + " token.")
        }
        when {
            m.cost == 0.0 -> parts.add("Ücretsiz.")
            m.cost > 0 -> parts.add("Yaklaşık ücret " + money(m.cost) + " dolar.")
        }
        info("Yanıt bilgisi", parts.joinToString("\n"))
    }

    private fun deleteMessage(m: Message) {
        confirm("Bu mesaj silinsin mi?", "Bu işlem geri alınamaz.", "Sil") {
            if (Generator.runningChat != null) return@confirm
            chat.messages.remove(m)
            val others = chat.messages.flatMap { it.files }.map { it.path }.toSet()
            val gone = m.files.filter { it.path.isNotEmpty() && it.path !in others }.map { it.file() }
            if (gone.isNotEmpty()) Bg.run { gone.forEach { it.delete() } }
            ChatStore.save(chat)
            rebuild()
            input.announce("Mesaj silindi.")
        }
    }

    /** A new chat that holds a copy of this chat up to the chosen message. Files are copied in the background. */
    private fun fork(m: Message) {
        val idx = chat.messages.indexOf(m)
        if (idx < 0) return
        val n = Chat(title = (titleText() + " (dal)").take(80), model = chat.model, webSearch = chat.webSearch, profile = chat.profile)
        val source = chat.messages.subList(0, idx + 1).filter { it.state != "error" }.map { it.toJson() }
        Bg.run {
            val copies = source.map { json ->
                val copy = Message.from(json)
                val files = copy.files.map { f ->
                    val src = f.file()
                    if (f.exists()) {
                        val dst = java.io.File(ChatStore.attachDir, java.util.UUID.randomUUID().toString() + "." + src.extension)
                        try { src.copyTo(dst); f.copy(path = dst.path) } catch (e: Exception) { f.copy(path = "") }
                    } else f
                }
                Message(
                    role = copy.role, text = copy.text, files = files.toMutableList(), thinking = copy.thinking, model = copy.model,
                    state = if (copy.state == "summary") "summary" else "ok", inTokens = copy.inTokens, outTokens = copy.outTokens,
                    cost = copy.cost, estimated = copy.estimated
                )
            }
            Bg.ui {
                if (isDestroyed) return@ui
                n.messages.addAll(copies)
                ChatStore.save(n)
                openChat(n)
                input.announce("Bu noktaya kadarki mesajlarla yeni sohbet açıldı.")
                focus(titleView)
            }
        }
    }

    /** Asks again for a reply that failed; only the chat's last reply can be retried. */
    private fun retry(m: Message) {
        when {
            Generator.runningChat != null -> input.announce("Bir yanıt hâlâ yazılıyor. Bitmesini bekleyin.")
            chat.messages.lastOrNull() !== m -> input.announce("Yalnızca sohbetteki son yanıt yeniden denenebilir.")
            else -> {
                chat.messages.remove(m)
                ChatStore.save(chat)
                startReply()
            }
        }
    }

    private fun retryLast() {
        val m = chat.messages.lastOrNull() ?: return
        if (!m.isUser && m.state == "error") retry(m)
    }

    // ---------- the message list ----------

    private fun nearEnd(): Boolean {
        val lm = list.layoutManager as LinearLayoutManager
        return lm.findLastVisibleItemPosition() >= adapter.itemCount - 3
    }

    /**
     * Builds the rows in the background and hands them to the list, which only redraws the rows
     * that really changed.
     */
    private fun rebuild(scrollToEnd: Boolean = false) {
        val token = ++buildToken
        val snap = Snapshot(
            chat = chat,
            messages = chat.messages.toList(),
            running = Generator.runningReply,
            open = openThinking.toSet(),
            ready = Providers.readyList().isNotEmpty(),
            warned = chat.contextWarned
        )
        Bg.run {
            val items = buildItems(snap)
            Bg.ui {
                if (token != buildToken || snap.chat !== chat || isDestroyed) return@ui
                adapter.submitList(items) { if (scrollToEnd && adapter.itemCount > 0) list.scrollToPosition(adapter.itemCount - 1) }
            }
        }
    }

    private class Snapshot(
        val chat: Chat,
        val messages: List<Message>,
        val running: Message?,
        val open: Set<String>,
        val ready: Boolean,
        val warned: Boolean,
    )

    /** One row of the message list. [extra] holds what else the row's look depends on. */
    class Item(val type: Int, val msg: Message?, val text: CharSequence = "", val extra: String = "") {
        var key: String = ""
        val plain: String by lazy { text.toString() }
    }

    private val paragraphBreak = Regex("\n\\s*\n")

    private fun buildItems(s: Snapshot): List<Item> {
        val out = mutableListOf<Item>()
        if (s.messages.isEmpty()) {
            if (s.ready) {
                out.add(Item(T_NOTE, null, "Mesajınızı aşağıdaki kutuya yazıp Gönder düğmesine basın.", "empty"))
            } else {
                out.add(Item(T_NOTE, null, "Sohbete başlamak için bir sağlayıcıya API anahtarınızı girin. Ücretsiz başlamak isterseniz Yardım'daki Başlarken bölümüne bakın.", "empty"))
                out.add(Item(T_BUTTON, null, "Sağlayıcıları aç", "providers"))
            }
        }
        s.messages.forEach { m ->
            if (m.isUser) {
                val summary = m.state == "summary"
                out.add(Item(T_HEADER, m, if (summary) "Önceki sohbetin özeti" else "Sen"))
                if (summary) addBlocks(out, m, summaryText(m))
                else m.text.split(paragraphBreak).filter { it.isNotBlank() }.forEach { out.add(Item(T_TEXT, m, it.trim())) }
                if (m.files.isNotEmpty()) {
                    val names = m.files.joinToString(", ") { if (it.exists()) it.name else it.name + " (bu telefonda yok)" }
                    out.add(Item(T_NOTE, m, "Ekler: $names"))
                    val unsent = m.files.count { !it.sent }
                    if (unsent > 0) out.add(Item(T_NOTE, m, "$unsent dosya sığmadığı için gönderilmedi.", "unsent"))
                }
                out.add(Item(T_OPTIONS, m, "Mesaj seçenekleri"))
            } else {
                out.add(Item(T_HEADER, m, "Yanıt"))
                if (m === s.running) {
                    out.add(Item(T_STREAM, m))
                    return@forEach
                }
                if (m.thinking.isNotBlank()) {
                    val open = m.id in s.open
                    out.add(Item(T_THINKING, m, if (open) "Düşünme sürecini gizle" else "Düşünme sürecini göster"))
                    if (open) m.thinking.split(paragraphBreak).filter { it.isNotBlank() }.forEach {
                        out.add(Item(T_TEXT, m, it.trim(), "thinking"))
                    }
                }
                if (m.state == "error") {
                    out.add(Item(T_ERROR, m, m.text, m.errorDetail.isNotBlank().toString()))
                    return@forEach
                }
                addBlocks(out, m, m.text)
                if (m.state == "stopped") out.add(Item(T_NOTE, m, "Yanıt yarıda kesildi."))
                out.add(Item(T_OPTIONS, m, "Yanıt seçenekleri"))
            }
        }
        if (s.warned && s.messages.isNotEmpty()) {
            out.add(Item(T_NOTE, null, "Bu sohbet, modelin bir seferde okuyabileceği sınıra yaklaştı. Sohbeti özetleyip yeni bir sohbette devam edebilirsiniz.", "full"))
            out.add(Item(T_BUTTON, null, "Özetleyip yeni sohbet aç", "summarize"))
        }
        val seen = HashMap<String, Int>()
        out.forEach { item ->
            val base = (item.msg?.id ?: "chat") + ":" + item.type + ":" + (if (item.type == T_THINKING) "" else item.extra)
            val n = seen.getOrDefault(base, 0)
            seen[base] = n + 1
            item.key = "$base:$n"
        }
        return out
    }

    private fun addBlocks(out: MutableList<Item>, m: Message, text: String) {
        blocksOf(m, text).forEach { b ->
            when (b) {
                is Block.Heading -> out.add(Item(T_MD_HEADING, m, b.text, b.level.toString()))
                is Block.Paragraph -> out.add(Item(T_TEXT, m, b.text))
                is Block.Item -> {
                    val shown = SpannableStringBuilder(if (b.marker == "•") "•  " else "${b.marker}  ").append(b.text)
                    out.add(Item(T_LIST, m, shown, b.marker + "|" + b.depth))
                }
                is Block.Quote -> out.add(Item(T_QUOTE, m, b.text))
                is Block.Code -> out.add(Item(T_CODE, m, b.code, b.lang))
                is Block.Table -> {
                    out.add(Item(T_NOTE, m, "Tablo, ${b.header.size} sütun, ${b.rows.size} satır"))
                    b.rows.forEachIndexed { i, r ->
                        val sb = SpannableStringBuilder("Satır ${i + 1}\n")
                        r.forEachIndexed { ci, cell ->
                            val h = b.header.getOrNull(ci)
                            if (h != null && h.isNotBlank()) sb.append(h).append(": ")
                            sb.append(cell)
                            if (ci < r.size - 1) sb.append("\n")
                        }
                        out.add(Item(T_TABLE_ROW, m, sb))
                    }
                }
            }
        }
    }

    /** The reply as it arrives, without Markdown marks. Only seen on screen; readers hear a short state. */
    private fun streamText(m: Message): String {
        val t = m.text
        if (t.isEmpty()) return if (m.thinking.isNotEmpty()) "Model düşünüyor." else "Yanıt yazılıyor."
        return t.replace("**", "").replace("__", "").replace("`", "").replace(Regex("(?m)^#{1,6}\\s+"), "")
    }

    private fun codeName(lang: String): String = if (lang.isBlank()) "" else lang.replaceFirstChar { it.uppercase() }

    inner class MessagesAdapter : ListAdapter<Item, RecyclerView.ViewHolder>(object : DiffUtil.ItemCallback<Item>() {
        override fun areItemsTheSame(a: Item, b: Item) = a.key == b.key
        override fun areContentsTheSame(a: Item, b: Item) =
            a.type != T_STREAM && a.type != T_CODE && a.type != T_ERROR && a.msg === b.msg && a.extra == b.extra && a.plain == b.plain
    }) {
        init {
            setHasStableIds(true)
        }

        override fun getItemId(position: Int): Long = getItem(position).key.hashCode().toLong()

        override fun getItemViewType(position: Int) = getItem(position).type

        inner class H(v: View) : RecyclerView.ViewHolder(v)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val c = parent.context
            val v: View = when (viewType) {
                T_OPTIONS, T_THINKING, T_BUTTON -> makeButton("") {}
                T_CODE, T_ERROR -> LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
                else -> makeText("", 16f)
            }
            val lp = RecyclerView.LayoutParams(
                if (viewType == T_OPTIONS || viewType == T_THINKING) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(if (viewType == T_HEADER) 14 else 3)
            lp.bottomMargin = dp(3)
            v.layoutParams = lp
            // A message's actions are offered in the screen reader's actions menu on each of its parts.
            // They are read only when the reader asks, so nothing is added or removed while the list is used.
            if (viewType != T_OPTIONS && viewType != T_STREAM && viewType != T_BUTTON) {
                ViewCompat.setAccessibilityDelegate(v, object : AccessibilityDelegateCompat() {
                    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                        super.onInitializeAccessibilityNodeInfo(host, info)
                        val m = (host.tag as? Item)?.msg ?: return
                        actionsFor(m).forEachIndexed { i, a ->
                            info.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat(ACTION_BASE + i, a.first))
                        }
                    }

                    override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                        val m = (host.tag as? Item)?.msg
                        if (m != null && action >= ACTION_BASE && action < ACTION_BASE + 64) {
                            actionsFor(m).getOrNull(action - ACTION_BASE)?.let { it.second(); return true }
                        }
                        return super.performAccessibilityAction(host, action, args)
                    }
                })
            }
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
            v.tag = it
            when (it.type) {
                T_HEADER -> (v as TextView).apply {
                    text = it.text
                    textSize = ts(15f)
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(clr(R.color.accent))
                    ViewCompat.setAccessibilityHeading(this, true)
                }
                T_MD_HEADING -> (v as TextView).apply {
                    text = it.text
                    val level = it.extra.toIntOrNull() ?: 2
                    textSize = ts(if (level <= 1) 21f else if (level == 2) 19f else 17f)
                    setTypeface(null, Typeface.BOLD)
                    ViewCompat.setAccessibilityHeading(this, true)
                    links(this)
                }
                T_TEXT, T_QUOTE, T_TABLE_ROW, T_NOTE -> (v as TextView).apply {
                    plain(this)
                    text = it.text
                    if (it.type == T_NOTE) setTypeface(null, Typeface.ITALIC)
                    if (it.type == T_QUOTE) {
                        setPadding(dp(16), dp(4), dp(4), dp(4))
                        setTypeface(null, Typeface.ITALIC)
                        contentDescription = "Alıntı: " + it.plain
                    }
                    if (it.type == T_TABLE_ROW) background = card()
                    links(this)
                }
                T_LIST -> (v as TextView).apply {
                    plain(this)
                    val parts = it.extra.split("|")
                    val depth = parts.getOrNull(1)?.toIntOrNull() ?: 0
                    text = it.text
                    setPadding(dp(8 + depth * 16), dp(2), dp(4), dp(2))
                    // The bullet sign is not read out; numbers are.
                    if (parts[0] == "•") contentDescription = it.plain.removePrefix("•").trim()
                    links(this)
                }
                T_STREAM -> bindStream(v as TextView, it.msg!!)
                T_THINKING -> (v as Button).apply {
                    text = it.text
                    val m = it.msg!!
                    setOnClickListener {
                        val nowOpen = m.id !in openThinking
                        if (nowOpen) openThinking.add(m.id) else openThinking.remove(m.id)
                        rebuild()
                        input.announce(if (nowOpen) "Düşünme süreci açıldı." else "Düşünme süreci kapandı.")
                    }
                }
                T_OPTIONS -> (v as Button).apply {
                    text = it.text
                    val m = it.msg!!
                    setOnClickListener { messageOptions(m) }
                }
                T_BUTTON -> (v as Button).apply {
                    text = it.text
                    val what = it.extra
                    setOnClickListener {
                        when (what) {
                            "providers" -> startActivity(Intent(this@ChatActivity, ProvidersActivity::class.java))
                            "summarize" -> summarize()
                        }
                    }
                }
                T_CODE -> bindCode(v as LinearLayout, it)
                T_ERROR -> bindError(v as LinearLayout, it)
            }
        }

        private fun card(): GradientDrawable {
            val g = GradientDrawable()
            g.cornerRadius = dp(8).toFloat()
            g.setColor(clr(R.color.surface))
            return g
        }

        /** Back to a plain text row; rows are reused for other kinds of text. */
        private fun plain(t: TextView) {
            t.contentDescription = null
            t.textSize = ts(16f)
            t.setTypeface(null, Typeface.NORMAL)
            t.background = null
            t.setPadding(dp(4), dp(2), dp(4), dp(2))
            ViewCompat.setAccessibilityHeading(t, false)
        }

        /** Links work only where the text has links, so plain paragraphs are not announced as buttons. */
        private fun links(t: TextView) {
            val s = t.text
            val has = s is android.text.Spanned && s.getSpans(0, s.length, URLSpan::class.java).isNotEmpty()
            if (has) {
                t.movementMethod = LinkMovementMethod.getInstance()
            } else {
                t.movementMethod = null
                t.isFocusable = false
                t.isClickable = false
                t.isLongClickable = false
            }
        }

        private fun bindStream(t: TextView, m: Message) {
            plain(t)
            t.text = streamText(m)
            // Readers hear only the state; the text is read once the reply is complete.
            t.contentDescription = if (m.text.isEmpty() && m.thinking.isNotEmpty()) "Model düşünüyor." else "Yanıt yazılıyor."
        }

        private fun bindCode(box: LinearLayout, it: Item) {
            box.removeAllViews()
            box.background = card()
            box.setPadding(dp(8), dp(8), dp(8), dp(8))
            val name = codeName(it.extra)
            box.addView(makeText(if (name.isEmpty()) "Kod" else "Kod, $name", 14f).apply { setTypeface(null, Typeface.BOLD) })
            val codeText = it.plain
            val code = makeText(codeText, 14f).apply {
                typeface = Typeface.MONOSPACE
                setHorizontallyScrolling(true)
                isFocusable = true
                setPadding(dp(4), dp(4), dp(4), dp(4))
            }
            val hs = HorizontalScrollView(this@ChatActivity)
            hs.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            hs.addView(code)
            box.addView(hs)
            val what = if (name.isEmpty()) "Kodu" else "$name kodunu"
            box.addV(makeButton("$what kopyala") { copyText(codeText); input.announce("Kod kopyalandı.") }, 6)
            box.addV(makeButton("$what dosya olarak kaydet") {
                val ext = Markdown.extension(it.extra)
                saveAs(if (ext == "Dockerfile") "Dockerfile" else "kod.$ext", codeText)
            }, 4)
        }

        private fun bindError(box: LinearLayout, it: Item) {
            box.removeAllViews()
            val m = it.msg!!
            box.addView(makeText(it.text, 16f))
            box.addV(makeButton("Yeniden dene") {
                retry(m)
            }, 6)
            val termsOf = m.model?.provider
            if (m.errorKind == ErrKind.TERMS.name && termsOf != null) box.addV(makeButton("Kullanım koşullarını aç") {
                openTerms.launch(TermsActivity.intent(this@ChatActivity, termsOf))
            }, 4)
            if (m.errorDetail.isNotBlank()) box.addV(makeButton("Teknik ayrıntı") {
                AlertDialog.Builder(this@ChatActivity).setTitle("Teknik ayrıntı").setMessage(m.errorDetail)
                    .setPositiveButton("Kopyala") { _, _ -> copyText(m.errorDetail); say("Kopyalandı.") }
                    .setNegativeButton("Kapat", null).show()
            }, 4)
            box.addV(makeButton("Modeli değiştir") { openPicker() }, 4)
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
const val T_BUTTON = 13
