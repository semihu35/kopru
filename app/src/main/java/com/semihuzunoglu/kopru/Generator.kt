package com.semihuzunoglu.kopru

import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Runs requests outside of any screen, so a reply keeps coming when the screen is rotated or left. */
object Generator {
    interface Listener {
        /** New text arrived for the running reply. */
        fun onProgress(chatId: String) {}
        /** The reply finished, stopped or failed. */
        fun onFinished(chatId: String, reply: Message?) {}
        /** Another model takes over; [text] is ready to be spoken. */
        fun onSwitch(chatId: String, text: String) {}
        /** Some attached files did not fit and were not sent. */
        fun onNotSent(chatId: String, names: List<String>) {}
        /** The chat is close to the model's limit. */
        fun onContextNearlyFull(chatId: String) {}
        /** A short notice to be spoken, e.g. about high usage. */
        fun onNotice(chatId: String, text: String) {}
        /**
         * The next model costs money while the current one is free. Return true when a question
         * was shown; [answer] must then be called exactly once.
         */
        fun onConfirmPaid(chatId: String, from: ModelRef, to: ModelRef, answer: (Boolean) -> Unit): Boolean = false
    }

    /** The chat that is on screen right now, so no notification is shown for it. */
    @Volatile var visibleChat: String? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<Listener>()

    @Volatile var runningChat: String? = null
        private set
    @Volatile private var holder: CallHolder? = null
    @Volatile var runningReply: Message? = null
        private set

    const val DEFAULT_CONTEXT = 64000
    private const val OUTPUT_RESERVE = 8192

    fun addListener(l: Listener) { listeners.add(l) }
    fun removeListener(l: Listener) { listeners.remove(l) }

    private fun ui(block: (Listener) -> Unit) = main.post { listeners.toList().forEach(block) }

    fun isRunning(chatId: String) = runningChat == chatId

    fun stop() {
        holder?.cancel()
    }

    /** Models to try, in order: the chat's own model, then the fallback list. */
    fun candidates(chat: Chat, needsVision: Boolean): List<ModelRef> {
        val list = mutableListOf<ModelRef>()
        if (needsVision) Prefs.visionModel?.let { list.add(it) }
        (chat.model ?: Prefs.defaultModel)?.let { list.add(it) }
        if (Prefs.useFallback) list.addAll(Prefs.fallback)
        return list.distinct().filter { r -> Providers.get(r.provider)?.let { Providers.ready(it) } == true }
    }

    fun contextOf(ref: ModelRef): Int = Providers.modelInfo(ref)?.context?.takeIf { it > 0 } ?: DEFAULT_CONTEXT

    fun start(chat: Chat) {
        if (runningChat != null) return
        val last = chat.messages.lastOrNull { it.isUser }
        val needsVision = last?.files?.any { it.kind == "image" || it.kind == "pdf" } == true
        val models = candidates(chat, needsVision)
        val reply = Message(role = "assistant", text = "")
        chat.messages.add(reply)
        val h = CallHolder()
        holder = h
        runningChat = chat.id
        runningReply = reply
        chat.updated = System.currentTimeMillis()
        Feedback.startWriting()
        ReplyService.begin(App.instance)
        scope.launch {
            try {
                if (models.isEmpty()) throw ApiException(ErrKind.NO_ADDRESS, -1, "no model")
                var index = 0
                while (true) {
                    val ref = models[index]
                    reply.model = ref
                    try {
                        run(chat, ref, reply, h)
                        break
                    } catch (e: ApiException) {
                        val next = models.getOrNull(index + 1)
                        if (e.kind == ErrKind.CANCELED || !e.canFallback || next == null || reply.text.isNotEmpty()) throw e
                        if (Prefs.askBeforePaid && Providers.isFree(ref) && Providers.isPaid(next) && !confirmPaid(chat.id, ref, next)) throw e
                        reply.thinking = ""
                        val msg = Strings.get(R.string.switching_model, Errors.short(e.kind), Providers.label(next))
                        ui { it.onSwitch(chat.id, msg) }
                        index++
                    }
                }
                reply.state = "ok"
            } catch (e: ApiException) {
                if (e.kind == ErrKind.CANCELED) {
                    reply.state = "stopped"
                } else if (reply.text.isNotEmpty()) {
                    reply.state = "stopped"
                    reply.errorDetail = Errors.describe(e)
                } else {
                    reply.state = "error"
                    reply.errorDetail = Errors.describe(e)
                    reply.text = Errors.message(e, models.isEmpty())
                }
            } catch (e: Exception) {
                if (reply.text.isEmpty()) {
                    reply.state = "error"
                    reply.text = Strings.get(R.string.err_unknown)
                } else reply.state = "stopped"
                reply.errorDetail = e.toString()
            }
            finish(chat, reply)
        }
    }

    /** Waits for the user's answer; no answer within two minutes counts as no. */
    private fun confirmPaid(chatId: String, from: ModelRef, to: ModelRef): Boolean {
        val latch = java.util.concurrent.CountDownLatch(1)
        var result = false
        var asked = false
        val ready = java.util.concurrent.CountDownLatch(1)
        main.post {
            for (l in listeners.toList()) {
                if (l.onConfirmPaid(chatId, from, to) { ok -> result = ok; latch.countDown() }) { asked = true; break }
            }
            ready.countDown()
        }
        ready.await()
        if (!asked) return false
        latch.await(120, java.util.concurrent.TimeUnit.SECONDS)
        return result
    }

    private fun finish(chat: Chat, reply: Message) {
        Feedback.stopWriting()
        if (reply.state == "stopped" && reply.text.isEmpty() && reply.thinking.isEmpty()) {
            chat.messages.remove(reply)
        }
        chat.updated = System.currentTimeMillis()
        ChatStore.save(chat)
        val notSent = chat.messages.lastOrNull { it.isUser }?.files?.filter { !it.sent }?.map { it.name } ?: emptyList()
        var nearlyFull = false
        reply.model?.let { ref ->
            val used = estimate(chat)
            if (!chat.contextWarned && used > contextOf(ref) * 0.8) {
                chat.contextWarned = true
                ChatStore.save(chat)
                nearlyFull = true
            }
        }
        val highUsage = reply.inTokens >= 100_000
        main.post {
            runningChat = null
            runningReply = null
            holder = null
            ReplyService.end(App.instance, chat, reply)
            if (highUsage) {
                val t = Strings.get(R.string.high_usage, reply.inTokens)
                listeners.toList().forEach { it.onNotice(chat.id, t) }
            }
            val shown = chat.messages.contains(reply)
            listeners.toList().forEach {
                it.onFinished(chat.id, if (shown) reply else null)
                if (notSent.isNotEmpty() && reply.state != "error") it.onNotSent(chat.id, notSent)
                if (nearlyFull) it.onContextNearlyFull(chat.id)
            }
        }
    }

    private fun estimate(chat: Chat): Int =
        Text.tokens(chat.instructions() ?: "") + chat.messages.sumOf { m ->
            Text.tokens(m.text) + m.files.filter { it.kind == "text" && it.sent }.sumOf { (it.size / 3.2).toInt() } +
                m.files.count { it.kind != "text" } * 1500
        }

    private fun run(chat: Chat, ref: ModelRef, reply: Message, h: CallHolder) {
        val p = Providers.get(ref.provider) ?: throw ApiException(ErrKind.NO_ADDRESS)
        val req = buildRequest(chat, ref, p, reply)
        reply.inTokens = 0
        reply.outTokens = 0
        reply.cost = -1.0
        var reported = false
        var reportedCost: Double? = null
        var lastUi = 0L
        Api.stream(p, ref.model, req, object : StreamSink {
            override fun onText(t: String) {
                reply.text += t
                Feedback.pulse()
                val now = System.currentTimeMillis()
                if (now - lastUi > 350) {
                    lastUi = now
                    ui { it.onProgress(chat.id) }
                }
            }

            override fun onThinking(t: String) {
                reply.thinking += t
                val now = System.currentTimeMillis()
                if (now - lastUi > 700) {
                    lastUi = now
                    ui { it.onProgress(chat.id) }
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
            reply.inTokens = Text.tokens(req.system ?: "") + req.messages.sumOf { Text.tokens(it.text) + it.images.size * 1500 }
            reply.estimated = true
        } else reply.estimated = false
        if (reply.outTokens == 0) reply.outTokens = Text.tokens(reply.text) + Text.tokens(reply.thinking)
        val info = Providers.modelInfo(ref)
        reply.cost = reportedCost ?: if (info != null && info.priceIn >= 0 && info.priceOut >= 0) {
            reply.inTokens * info.priceIn + reply.outTokens * info.priceOut
        } else if (Providers.isFree(ref)) 0.0 else -1.0
        if (reply.text.isEmpty() && !h.canceled) {
            throw ApiException(ErrKind.BUSY, 0, "empty reply")
        }
    }

    /** Builds the request; text files of the newest message are added while they fit. */
    fun buildRequest(chat: Chat, ref: ModelRef, p: ProviderDef, exclude: Message?): ChatRequest {
        val history = chat.messages.filter { it !== exclude && it.state != "error" && (it.text.isNotEmpty() || it.files.isNotEmpty()) }
        val newestUser = history.lastOrNull { it.isUser }
        val budget = (contextOf(ref) * 0.9).toInt() - OUTPUT_RESERVE
        val system = chat.instructions()
        var used = Text.tokens(system ?: "")
        history.forEach { m ->
            used += Text.tokens(m.text) + 50
            if (m !== newestUser) used += m.files.filter { it.kind == "text" && it.sent }.sumOf { (it.size / 3.2).toInt() }
            used += m.files.count { it.kind != "text" } * 1500
        }
        newestUser?.files?.filter { it.kind == "text" }?.forEach { f ->
            val cost = (f.size / 3.2).toInt() + 30
            if (used + cost <= budget) {
                f.sent = true
                used += cost
            } else f.sent = false
        }
        val msgs = mutableListOf<ReqMsg>()
        history.forEach { m ->
            val role = if (m.isUser) "user" else "assistant"
            val sb = StringBuilder(m.text)
            m.files.filter { it.kind == "text" && it.sent }.forEach { f ->
                sb.append("\n\n--- ").append(f.name).append(" ---\n```\n").append(Attachments.text(f)).append("\n```")
            }
            val images = mutableListOf<Img>()
            val pdfs = mutableListOf<String>()
            m.files.forEach { f ->
                when (f.kind) {
                    "image" -> images.add(Img(f.mime, Attachments.base64(f)))
                    "pdf" -> if (p.kind == ApiKind.OPENAI) images.addAll(Attachments.pdfPages(f)) else pdfs.add(Attachments.base64(f))
                }
            }
            val prev = msgs.lastOrNull()
            if (prev != null && prev.role == role) {
                msgs[msgs.size - 1] = ReqMsg(role, prev.text + "\n\n" + sb, prev.images + images, prev.pdfs + pdfs)
            } else msgs.add(ReqMsg(role, sb.toString(), images, pdfs))
        }
        while (msgs.isNotEmpty() && msgs.first().role != "user") msgs.removeAt(0)
        return ChatRequest(
            system, msgs, chat.webSearch && p.webSearch,
            Prefs.temperature.replace(',', '.').toDoubleOrNull()?.coerceIn(0.0, 2.0),
            Prefs.maxTokens.toIntOrNull()?.takeIf { it > 0 },
            Prefs.reasoning
        )
    }

    /** Asks the chat's model for a summary, then opens a new chat that starts from it. */
    fun summarize(chat: Chat, done: (Chat?, String?) -> Unit) {
        val models = candidates(chat, false)
        if (models.isEmpty()) {
            done(null, Strings.get(R.string.err_no_model))
            return
        }
        scope.launch {
            var lastError: ApiException? = null
            for (ref in models) {
                val p = Providers.get(ref.provider) ?: continue
                try {
                    val base = buildRequest(chat, ref, p, null)
                    val ask = ReqMsg("user", Strings.get(R.string.summary_request))
                    val msgs = base.messages.toMutableList()
                    if (msgs.lastOrNull()?.role == "user") {
                        val l = msgs.removeAt(msgs.size - 1)
                        msgs.add(ReqMsg("user", l.text + "\n\n" + ask.text, l.images, l.pdfs))
                    } else msgs.add(ask)
                    val text = Api.complete(p, ref.model, ChatRequest(base.system, msgs, false, base.temperature, null, ""))
                    if (text.isBlank()) throw ApiException(ErrKind.BUSY)
                    val n = Chat(title = Strings.get(R.string.summary_chat_title, chat.title), model = chat.model, webSearch = chat.webSearch, profile = chat.profile)
                    n.messages.add(Message(role = "user", text = Strings.get(R.string.summary_intro) + "\n\n" + text.trim(), state = "summary"))
                    ChatStore.save(n)
                    main.post { done(n, null) }
                    return@launch
                } catch (e: ApiException) {
                    lastError = e
                    if (!e.canFallback) break
                } catch (e: Exception) {
                    lastError = ApiException(ErrKind.UNKNOWN, 0, e.toString())
                    break
                }
            }
            val msg = lastError?.let { Errors.message(it, false) } ?: Strings.get(R.string.err_unknown)
            main.post { done(null, msg) }
        }
    }

    /** Tries the provider: lists its models and keeps them for the model picker. */
    fun testProvider(p: ProviderDef, done: (List<ModelInfo>?, ApiException?) -> Unit) {
        scope.launch {
            try {
                val list = Api.listModels(p)
                Providers.setModels(p, list)
                main.post { done(list, null) }
            } catch (e: ApiException) {
                main.post { done(null, e) }
            } catch (e: Exception) {
                main.post { done(null, ApiException(ErrKind.UNKNOWN, 0, e.toString())) }
            }
        }
    }

    fun io(block: () -> Unit) {
        scope.launch { block() }
    }

    fun post(block: () -> Unit) {
        main.post(block)
    }
}
