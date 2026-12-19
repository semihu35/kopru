package com.semihuzunoglu.kopru

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Runs requests outside of any screen, so a reply keeps coming when the screen is left. */
object Generator {
    interface Listener {
        /** New text arrived for the running reply. */
        fun onProgress(chatId: String) {}
        /** The reply finished, stopped or failed; null when nothing was kept. */
        fun onFinished(chatId: String, reply: Message?) {}
        /** A short notice to be spoken, e.g. another model takes over. */
        fun onNotice(chatId: String, text: String) {}
        /** Some attached files did not fit and were not sent. */
        fun onNotSent(chatId: String, names: List<String>) {}
        /** The chat is close to the model's limit. */
        fun onContextNearlyFull(chatId: String) {}
        /**
         * The next model may cost money while the current one is free. Return true when a question
         * was shown; [answer] must then be called exactly once.
         */
        fun onConfirmPaid(chatId: String, from: ModelRef, to: ModelRef, answer: (Boolean) -> Unit): Boolean = false
    }

    /** The chat that is on screen right now, so no notification is shown for it. */
    @Volatile var visibleChat: String? = null

    private val listeners = mutableSetOf<Listener>()

    @Volatile var runningChat: String? = null
        private set
    @Volatile var runningReply: Message? = null
        private set
    @Volatile private var holder: CallHolder? = null

    const val DEFAULT_CONTEXT = 64000
    private const val OUTPUT_RESERVE = 8192
    private const val IMAGE_TOKENS = 1500

    fun addListener(l: Listener) { listeners.add(l) }
    fun removeListener(l: Listener) { listeners.remove(l) }

    private fun ui(block: (Listener) -> Unit) = Bg.ui { listeners.toList().forEach(block) }

    fun isRunning(chatId: String) = runningChat == chatId

    fun stop() {
        holder?.cancel()
    }

    private fun binary(a: Attachment) = a.kind == "image" || a.kind == "pdf"

    /** Models to try, in order: the vision model when the new message has pictures, the chat's model, then the fallback list. */
    fun candidates(chat: Chat, needsVision: Boolean): List<ModelRef> {
        val list = mutableListOf<ModelRef>()
        if (needsVision) Prefs.visionModel?.let { list.add(it) }
        (chat.model ?: Prefs.defaultModel)?.let { list.add(it) }
        if (Prefs.useFallback) list.addAll(Prefs.fallback)
        return list.distinct().filter { r -> Providers.get(r.provider)?.let { Providers.ready(it) } == true }
    }

    fun newestNeedsVision(chat: Chat): Boolean =
        chat.messages.lastOrNull { it.isUser }?.files?.any { binary(it) && it.exists() } == true

    fun contextOf(ref: ModelRef): Int = Providers.modelInfo(ref)?.context?.takeIf { it > 0 } ?: DEFAULT_CONTEXT

    /** Starts a reply to the chat's last message. Call on the main thread. */
    fun start(chat: Chat) {
        if (runningChat != null) return
        val models = candidates(chat, newestNeedsVision(chat))
        val reply = Message(role = "assistant", text = "")
        chat.messages.add(reply)
        val h = CallHolder()
        holder = h
        runningChat = chat.id
        runningReply = reply
        chat.updated = System.currentTimeMillis()
        Feedback.startWriting()
        ReplyService.begin(App.instance)
        // The messages are copied here, on the main thread, where they change; the request is built from the copy.
        val history = chat.messages.filter { it !== reply }
        Bg.run {
            var state = "ok"
            var text: String? = null
            var detail = ""
            var kind = ""
            try {
                if (models.isEmpty()) throw ApiException(ErrKind.NO_ADDRESS, -1, "no model")
                var index = 0
                while (true) {
                    val ref = models[index]
                    reply.model = ref
                    try {
                        run(chat, history, ref, reply, h)
                        break
                    } catch (e: ApiException) {
                        val next = models.getOrNull(index + 1)
                        if (e.kind == ErrKind.CANCELED || !e.canFallback || next == null || reply.text.isNotEmpty()) throw e
                        if (Prefs.askBeforePaid && Providers.isFree(ref) && !Providers.isFree(next) && !confirmPaid(chat.id, ref, next)) throw e
                        reply.thinking = ""
                        val msg = Errors.short(e.kind) + ". " + Providers.label(next) + " modeline geçiliyor."
                        ui { it.onNotice(chat.id, msg) }
                        index++
                    }
                }
            } catch (e: ApiException) {
                detail = if (e.kind == ErrKind.CANCELED) "" else Errors.describe(e)
                if (e.kind == ErrKind.CANCELED || reply.text.isNotEmpty()) state = "stopped"
                else {
                    state = "error"
                    kind = e.kind.name
                    text = Errors.message(e, models.isEmpty())
                }
            } catch (e: Exception) {
                detail = e.toString()
                if (reply.text.isEmpty()) {
                    state = "error"
                    text = "Beklenmedik bir hata oluştu. Yeniden deneyin."
                } else state = "stopped"
            }
            Bg.ui { finish(chat, reply, state, text, detail, kind) }
        }
    }

    /** Waits for the user's answer; no answer within two minutes counts as no. */
    private fun confirmPaid(chatId: String, from: ModelRef, to: ModelRef): Boolean {
        val answered = CountDownLatch(1)
        val shown = CountDownLatch(1)
        var result = false
        var asked = false
        Bg.ui {
            for (l in listeners.toList()) {
                if (l.onConfirmPaid(chatId, from, to) { ok -> result = ok; answered.countDown() }) { asked = true; break }
            }
            shown.countDown()
        }
        shown.await()
        if (!asked) return false
        answered.await(120, TimeUnit.SECONDS)
        return result
    }

    /** Runs on the main thread, where the chat's messages may change. */
    private fun finish(chat: Chat, reply: Message, state: String, text: String?, detail: String, kind: String) {
        Feedback.stopWriting()
        reply.state = state
        reply.errorDetail = detail
        reply.errorKind = kind
        if (text != null) reply.text = text
        if (state == "stopped" && reply.text.isEmpty() && reply.thinking.isEmpty()) chat.messages.remove(reply)
        chat.updated = System.currentTimeMillis()
        val notSent = chat.messages.lastOrNull { it.isUser }?.files?.filter { !it.sent }?.map { it.name } ?: emptyList()
        var nearlyFull = false
        reply.model?.let { ref ->
            if (state != "error" && !chat.contextWarned && estimate(chat) > contextOf(ref) * 0.8) {
                chat.contextWarned = true
                nearlyFull = true
            }
        }
        // A chat deleted while its reply was running stays deleted.
        if (ChatStore.get(chat.id) != null) ChatStore.save(chat)
        runningChat = null
        runningReply = null
        holder = null
        ReplyService.end(App.instance, chat, reply)
        val kept = chat.messages.contains(reply)
        listeners.toList().forEach {
            if (reply.inTokens >= 100_000 && state != "error") {
                it.onNotice(chat.id, "Bu yanıt için yaklaşık ${reply.inTokens} token gönderildi. Uzun sohbetler ve büyük dosyalar daha çok harcar. Sohbeti özetleyip yeni sohbette devam edebilirsiniz.")
            }
            it.onFinished(chat.id, if (kept) reply else null)
            if (notSent.isNotEmpty() && state != "error") it.onNotSent(chat.id, notSent)
            if (nearlyFull) it.onContextNearlyFull(chat.id)
        }
    }

    private fun estimate(chat: Chat): Int =
        Text.tokens(chat.instructions() ?: "") + chat.messages.sumOf { m ->
            Text.tokens(m.text) + m.files.filter { it.kind == "text" && it.sent }.sumOf { (it.size / 3.2).toInt() }
        }

    private fun run(chat: Chat, history: List<Message>, ref: ModelRef, reply: Message, h: CallHolder) {
        val p = Providers.get(ref.provider) ?: throw ApiException(ErrKind.NO_ADDRESS)
        var req = buildRequest(chat, history, ref, p)
        try {
            stream(p, ref, req, reply, h)
        } catch (e: ApiException) {
            // Some models refuse a setting such as temperature or thinking level. Try once more without them.
            if ((e.kind == ErrKind.PARAM || e.kind == ErrKind.BAD_REQUEST) && req.hasAdvanced && reply.text.isEmpty()) {
                ui { it.onNotice(chat.id, "Model, gelişmiş ayarlardan birini kabul etmedi. Ayarlar olmadan yeniden deneniyor.") }
                req = req.withoutAdvanced()
                stream(p, ref, req, reply, h)
            } else throw e
        }
    }

    private fun stream(p: ProviderDef, ref: ModelRef, req: ChatRequest, reply: Message, h: CallHolder) {
        reply.inTokens = 0
        reply.outTokens = 0
        reply.cost = -1.0
        reply.thinking = ""
        var reported = false
        var reportedCost: Double? = null
        var lastUi = 0L
        val chatId = runningChat ?: ""
        Api.stream(p, ref.model, req, object : StreamSink {
            override fun onText(t: String) {
                reply.text += t
                Feedback.pulse()
                val now = System.currentTimeMillis()
                if (now - lastUi > 1000) {
                    lastUi = now
                    ui { it.onProgress(chatId) }
                }
            }

            override fun onThinking(t: String) {
                reply.thinking += t
                val now = System.currentTimeMillis()
                if (now - lastUi > 1000) {
                    lastUi = now
                    ui { it.onProgress(chatId) }
                }
            }

            override fun onUsage(input: Int, output: Int, cost: Double?) {
                if (input > 0) reply.inTokens = input
                if (output > 0) reply.outTokens = output
                if (cost != null) reportedCost = cost
                reported = true
            }
        }, h)
        if (!reported || reply.inTokens == 0) {
            reply.inTokens = Text.tokens(req.system ?: "") + req.messages.sumOf { Text.tokens(it.text) + it.images.size * IMAGE_TOKENS }
            reply.estimated = true
        } else reply.estimated = false
        if (reply.outTokens == 0) reply.outTokens = Text.tokens(reply.text) + Text.tokens(reply.thinking)
        val info = Providers.modelInfo(ref)
        reply.cost = reportedCost ?: if (info != null && info.priceIn >= 0 && info.priceOut >= 0) {
            reply.inTokens * info.priceIn + reply.outTokens * info.priceOut
        } else if (Providers.isFree(ref)) 0.0 else -1.0
        if (reply.text.isEmpty() && !h.canceled) throw ApiException(ErrKind.BUSY, 0, "empty reply")
    }

    /** True when the model is known to read pictures and PDF files. */
    private fun reads(ref: ModelRef) = ref == Prefs.visionModel || Providers.vision(ref) == true

    /**
     * Builds the request from [history].
     *
     * Pictures and PDF files go with the newest message. Earlier ones are sent again only to a
     * model that is known to read them, and only from the latest message that had any, so a long
     * chat does not send the same pictures every time. Otherwise the model gets a short note with
     * the file's name. Text files of the newest message are added while they fit.
     */
    fun buildRequest(chat: Chat, history: List<Message>, ref: ModelRef, p: ProviderDef, mark: Boolean = true): ChatRequest {
        val msgs0 = history.filter { it.state != "error" && (it.text.isNotEmpty() || it.files.isNotEmpty()) }
        val newestUser = msgs0.lastOrNull { it.isUser }
        val userMsgs = msgs0.filter { it.isUser }
        val lastWithBinary = userMsgs.lastOrNull { u -> u !== newestUser && u.files.any { binary(it) && it.exists() } }
        val resend = lastWithBinary != null && reads(ref) && userMsgs.takeLast(4).contains(lastWithBinary)
        val budget = (contextOf(ref) * 0.9).toInt() - OUTPUT_RESERVE
        val system = chat.instructions()
        var used = Text.tokens(system ?: "")
        msgs0.forEach { m ->
            used += Text.tokens(m.text) + 50
            if (m !== newestUser) used += m.files.filter { it.kind == "text" && it.sent && it.exists() }.sumOf { (it.size / 3.2).toInt() }
            if (m === newestUser || (resend && m === lastWithBinary)) used += m.files.count { binary(it) } * IMAGE_TOKENS
        }
        // Which text files of the newest message go along. Only a real reply records this on the files.
        val fits: MutableSet<Attachment> = java.util.Collections.newSetFromMap(java.util.IdentityHashMap())
        newestUser?.files?.filter { it.kind == "text" }?.forEach { f ->
            val cost = (f.size / 3.2).toInt() + 30
            val ok = !f.exists() || used + cost <= budget
            if (ok) {
                fits.add(f)
                if (f.exists()) used += cost
            }
            if (mark) f.sent = ok
        }
        fun goes(m: Message, f: Attachment) = if (m === newestUser) f in fits else f.sent
        val out = mutableListOf<ReqMsg>()
        msgs0.forEach { m ->
            val role = if (m.isUser) "user" else "assistant"
            val sb = StringBuilder(m.text)
            val images = mutableListOf<Img>()
            val pdfs = mutableListOf<String>()
            val sendBinary = m === newestUser || (resend && m === lastWithBinary)
            m.files.forEach file@{ f ->
                if (!f.exists()) {
                    if (f.kind != "text" || goes(m, f)) sb.append("\n\n[Ek: ").append(f.name).append(". Dosya bu telefonda yok.]")
                    return@file
                }
                when (f.kind) {
                    "text" -> if (goes(m, f)) {
                        val content = Attachments.text(f)
                        if (content == null) sb.append("\n\n[Ek: ").append(f.name).append(". Dosya okunamadı.]")
                        else sb.append("\n\n--- ").append(f.name).append(" ---\n```\n").append(content).append("\n```")
                    }
                    "image" -> if (sendBinary) images.add(Img(f.mime, Attachments.base64(f))) else sb.append("\n\n[Ek resim: ").append(f.name).append("]")
                    "pdf" -> if (sendBinary) {
                        if (p.kind == ApiKind.OPENAI) images.addAll(Attachments.pdfPages(f)) else pdfs.add(Attachments.base64(f))
                    } else sb.append("\n\n[Ek PDF: ").append(f.name).append("]")
                }
            }
            val prev = out.lastOrNull()
            if (prev != null && prev.role == role) {
                out[out.size - 1] = ReqMsg(role, prev.text + "\n\n" + sb, prev.images + images, prev.pdfs + pdfs)
            } else out.add(ReqMsg(role, sb.toString(), images, pdfs))
        }
        while (out.isNotEmpty() && out.first().role != "user") out.removeAt(0)
        return ChatRequest(
            system, out, chat.webSearch && p.webSearch,
            Prefs.temperature.replace(',', '.').toDoubleOrNull()?.coerceIn(0.0, 2.0),
            Prefs.maxTokens.toIntOrNull()?.takeIf { it > 0 },
            Prefs.reasoning
        )
    }

    /** Asks the chat's model for a summary, then makes a new chat that starts from it. Call on the main thread. */
    fun summarize(chat: Chat, done: (Chat?, String?) -> Unit) {
        val models = candidates(chat, false)
        if (models.isEmpty()) {
            done(null, Errors.NO_MODEL)
            return
        }
        val history = chat.messages.toList()
        Bg.run task@{
            var lastError: ApiException? = null
            for (ref in models) {
                val p = Providers.get(ref.provider) ?: continue
                try {
                    val base = buildRequest(chat, history, ref, p, mark = false).withoutAdvanced()
                    val ask = "Bu sohbeti, yeni bir sohbette kaldığımız yerden devam edebilmem için ayrıntılı biçimde özetle. " +
                        "Konuşulan konuları, verilen kararları, önemli bilgileri, kod ve dosya adlarını ve yarım kalan işleri yaz. Sadece özeti yaz."
                    val msgs = base.messages.toMutableList()
                    if (msgs.lastOrNull()?.role == "user") {
                        val l = msgs.removeAt(msgs.size - 1)
                        msgs.add(ReqMsg("user", l.text + "\n\n" + ask, l.images, l.pdfs))
                    } else msgs.add(ReqMsg("user", ask))
                    val text = Api.complete(p, ref.model, ChatRequest(base.system, msgs, false))
                    if (text.isBlank()) throw ApiException(ErrKind.BUSY)
                    Bg.ui {
                        val n = Chat(title = (chat.title.ifBlank { "Sohbet" } + " (devamı)").take(80), model = chat.model, webSearch = chat.webSearch, profile = chat.profile)
                        n.messages.add(Message(role = "user", text = "Önceki sohbetimizin özeti aşağıda. Buradan devam edelim.\n\n" + text.trim(), state = "summary"))
                        ChatStore.save(n)
                        done(n, null)
                    }
                    return@task
                } catch (e: ApiException) {
                    lastError = e
                    if (!e.canFallback) break
                } catch (e: Exception) {
                    lastError = ApiException(ErrKind.UNKNOWN, 0, e.toString())
                    break
                }
            }
            val msg = lastError?.let { Errors.message(it) } ?: "Beklenmedik bir hata oluştu. Yeniden deneyin."
            Bg.ui { done(null, msg) }
        }
    }

    /** Tries the provider: lists its models and keeps them for the model picker. */
    fun testProvider(p: ProviderDef, done: (List<ModelInfo>?, ApiException?) -> Unit) {
        Bg.run {
            try {
                val list = Api.listModels(p)
                Providers.setModels(p, list)
                Bg.ui { done(list, null) }
            } catch (e: ApiException) {
                Bg.ui { done(null, e) }
            } catch (e: Exception) {
                Bg.ui { done(null, ApiException(ErrKind.UNKNOWN, 0, e.toString())) }
            }
        }
    }
}
