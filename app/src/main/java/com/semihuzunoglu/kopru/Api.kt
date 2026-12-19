package com.semihuzunoglu.kopru

import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

enum class ErrKind { NO_INTERNET, NO_ADDRESS, KEY, BALANCE, NOT_FOUND, LIMIT, BUSY, TOO_LONG, IMAGE, BAD_REQUEST, TIMEOUT, BLOCKED, CANCELED, UNKNOWN }

class ApiException(val kind: ErrKind, val code: Int = 0, val raw: String = "") : Exception(raw) {
    /** Errors where trying another model makes sense. */
    val canFallback get() = kind in setOf(ErrKind.KEY, ErrKind.BALANCE, ErrKind.NOT_FOUND, ErrKind.LIMIT, ErrKind.BUSY, ErrKind.TIMEOUT, ErrKind.IMAGE, ErrKind.UNKNOWN, ErrKind.BAD_REQUEST)
}

class Img(val mime: String, val base64: String)

class ReqMsg(val role: String, val text: String, val images: List<Img> = emptyList(), val pdfs: List<String> = emptyList())

class ChatRequest(val system: String?, val messages: List<ReqMsg>, val webSearch: Boolean)

/** Receives a reply piece by piece. */
interface StreamSink {
    fun onText(t: String)
    fun onThinking(t: String)
}

/** One running request. Calling [cancel] stops the network call at once. */
class CallHolder {
    @Volatile var call: Call? = null
    @Volatile var canceled = false
    fun cancel() {
        canceled = true
        call?.cancel()
    }
}

object Api {
    private val json = "application/json; charset=utf-8".toMediaType()

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    // ---------- models ----------

    fun listModels(p: ProviderDef): List<ModelInfo> {
        val base = Providers.url(p)
        if (base.isEmpty()) throw ApiException(ErrKind.NO_ADDRESS)
        val key = Providers.key(p) ?: ""
        val list = when (p.kind) {
            ApiKind.OPENAI -> {
                val o = JSONObject(get("$base/models", openAiHeaders(p, key)))
                val arr = o.optJSONArray("data") ?: o.optJSONArray("models") ?: JSONArray()
                (0 until arr.length()).map { i ->
                    val m = arr.getJSONObject(i)
                    val id = m.optString("id").ifEmpty { m.optString("name") }
                    val ctx = m.optInt("context_length", m.optInt("context_window", m.optInt("max_context_length", 0)))
                    val mods = m.optJSONObject("architecture")?.optJSONArray("input_modalities")
                    val vis: Boolean? = when {
                        mods != null -> (0 until mods.length()).any { mods.optString(it) == "image" }
                        m.optJSONObject("capabilities")?.has("vision") == true -> m.getJSONObject("capabilities").optBoolean("vision")
                        else -> null
                    }
                    ModelInfo(id, m.optString("name").ifEmpty { id }, ctx, vis)
                }.filter { usableModel(it.id) }
            }
            ApiKind.ANTHROPIC -> {
                val o = JSONObject(get("$base/models?limit=1000", anthropicHeaders(key)))
                val arr = o.optJSONArray("data") ?: JSONArray()
                (0 until arr.length()).map { i ->
                    val m = arr.getJSONObject(i)
                    ModelInfo(m.optString("id"), m.optString("display_name").ifEmpty { m.optString("id") }, 200000, true)
                }
            }
            ApiKind.GEMINI -> {
                val o = JSONObject(get("$base/models?pageSize=1000", mapOf("x-goog-api-key" to key)))
                val arr = o.optJSONArray("models") ?: JSONArray()
                (0 until arr.length()).mapNotNull { i ->
                    val m = arr.getJSONObject(i)
                    val methods = m.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                    if ((0 until methods.length()).none { methods.optString(it) == "generateContent" }) return@mapNotNull null
                    val id = m.optString("name").removePrefix("models/")
                    if (!usableModel(id)) return@mapNotNull null
                    ModelInfo(id, m.optString("displayName").ifEmpty { id }, m.optInt("inputTokenLimit", 0), true)
                }
            }
        }
        return list.distinctBy { it.id }.sortedBy { it.name.lowercase() }
    }

    private fun usableModel(id: String): Boolean {
        val l = id.lowercase()
        return listOf("embed", "whisper", "tts", "dall-e", "moderation", "rerank", "transcribe", "realtime", "aqa", "imagen", "veo")
            .none { l.contains(it) }
    }

    private fun openAiHeaders(p: ProviderDef, key: String): Map<String, String> {
        val h = mutableMapOf<String, String>()
        if (key.isNotEmpty()) h["Authorization"] = "Bearer $key"
        if (p.id == "openrouter") h["X-Title"] = "Kopru"
        return h
    }

    private fun anthropicHeaders(key: String) = mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01")

    private fun get(url: String, headers: Map<String, String>): String {
        val b = Request.Builder().url(safeUrl(url)).get()
        headers.forEach { (k, v) -> b.header(k, v) }
        val r = execute(b.build(), null)
        r.use { resp ->
            val body = resp.body?.string() ?: ""
            if (!resp.isSuccessful) throw httpError(resp.code, body)
            return body
        }
    }

    private fun safeUrl(url: String): String {
        if (!url.startsWith("http://") && !url.startsWith("https://")) throw ApiException(ErrKind.NO_ADDRESS)
        return url
    }

    private fun execute(req: Request, holder: CallHolder?): Response {
        val call = client.newCall(req)
        holder?.call = call
        if (holder?.canceled == true) call.cancel()
        try {
            return call.execute()
        } catch (e: IOException) {
            throw ioError(e, holder)
        } catch (e: IllegalArgumentException) {
            throw ApiException(ErrKind.NO_ADDRESS, 0, e.message ?: "")
        }
    }

    private fun ioError(e: IOException, holder: CallHolder?): ApiException = when {
        holder?.canceled == true || e.message?.contains("Canceled", true) == true -> ApiException(ErrKind.CANCELED)
        e is UnknownHostException || e is ConnectException -> ApiException(ErrKind.NO_INTERNET, 0, e.toString())
        e is SocketTimeoutException -> ApiException(ErrKind.TIMEOUT, 0, e.toString())
        e is SSLException -> ApiException(ErrKind.NO_INTERNET, 0, e.toString())
        else -> ApiException(ErrKind.UNKNOWN, 0, e.toString())
    }

    fun httpError(code: Int, body: String): ApiException {
        val msg = extractMessage(body)
        val l = msg.lowercase()
        val kind = when {
            l.contains("context") && (l.contains("length") || l.contains("window") || l.contains("exceed")) -> ErrKind.TOO_LONG
            l.contains("too many tokens") || l.contains("maximum number of tokens") || l.contains("prompt is too long") || l.contains("too large") -> ErrKind.TOO_LONG
            code == 413 -> ErrKind.TOO_LONG
            code == 402 || l.contains("insufficient") || l.contains("credit") || l.contains("balance") || l.contains("quota") && code != 429 -> ErrKind.BALANCE
            code == 401 || code == 403 && (l.contains("key") || l.contains("auth") || l.contains("permission")) -> ErrKind.KEY
            code == 403 -> ErrKind.BLOCKED
            code == 429 -> if (l.contains("insufficient_quota")) ErrKind.BALANCE else ErrKind.LIMIT
            code == 404 -> ErrKind.NOT_FOUND
            code == 408 || code == 504 -> ErrKind.TIMEOUT
            code in 500..599 -> ErrKind.BUSY
            l.contains("image") || l.contains("vision") || l.contains("multimodal") || l.contains("modality") -> ErrKind.IMAGE
            l.contains("model") && (l.contains("not found") || l.contains("does not exist") || l.contains("invalid model") || l.contains("not available")) -> ErrKind.NOT_FOUND
            l.contains("safety") || l.contains("blocked") -> ErrKind.BLOCKED
            code == 400 || code == 422 -> ErrKind.BAD_REQUEST
            else -> ErrKind.UNKNOWN
        }
        return ApiException(kind, code, if (msg.isNotBlank()) msg else body.take(500))
    }

    private fun extractMessage(body: String): String = try {
        val o = JSONObject(body)
        val e = o.opt("error")
        when (e) {
            is JSONObject -> e.optString("message").ifEmpty { e.toString() }
            is String -> e
            else -> o.optString("message").ifEmpty { o.optString("detail") }
        }
    } catch (x: Exception) {
        try {
            val a = JSONArray(body)
            a.optJSONObject(0)?.optJSONObject("error")?.optString("message") ?: body.take(500)
        } catch (y: Exception) {
            body.take(500)
        }
    }

    // ---------- chat ----------

    fun stream(p: ProviderDef, model: String, r: ChatRequest, sink: StreamSink, holder: CallHolder) {
        val base = Providers.url(p)
        if (base.isEmpty()) throw ApiException(ErrKind.NO_ADDRESS)
        val key = Providers.key(p) ?: ""
        when (p.kind) {
            ApiKind.OPENAI -> streamOpenAi(p, base, key, model, r, sink, holder)
            ApiKind.ANTHROPIC -> streamAnthropic(base, key, model, r, sink, holder, 8192)
            ApiKind.GEMINI -> streamGemini(base, key, model, r, sink, holder)
        }
    }

    private fun post(url: String, headers: Map<String, String>, body: JSONObject, holder: CallHolder): Response {
        val b = Request.Builder().url(safeUrl(url)).post(body.toString().toRequestBody(json))
            .header("Accept", "text/event-stream")
        headers.forEach { (k, v) -> b.header(k, v) }
        val resp = execute(b.build(), holder)
        if (!resp.isSuccessful) {
            val text = try { resp.body?.string() ?: "" } catch (e: IOException) { "" }
            resp.close()
            throw httpError(resp.code, text)
        }
        return resp
    }

    /** Reads "data:" lines of a server-sent event stream. */
    private fun readEvents(resp: Response, holder: CallHolder, onData: (String) -> Boolean) {
        resp.use {
            val src = it.body?.source() ?: return
            try {
                while (!holder.canceled) {
                    val line = src.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.substring(5).trim()
                    if (data.isEmpty()) continue
                    if (!onData(data)) break
                }
            } catch (e: IOException) {
                throw ioError(e, holder)
            }
        }
        if (holder.canceled) throw ApiException(ErrKind.CANCELED)
    }

    private fun streamOpenAi(p: ProviderDef, base: String, key: String, model: String, r: ChatRequest, sink: StreamSink, holder: CallHolder) {
        val msgs = JSONArray()
        if (!r.system.isNullOrBlank()) msgs.put(JSONObject().put("role", "system").put("content", r.system))
        r.messages.forEach { m ->
            val o = JSONObject().put("role", m.role)
            if (m.images.isEmpty()) {
                o.put("content", m.text)
            } else {
                val parts = JSONArray()
                if (m.text.isNotEmpty()) parts.put(JSONObject().put("type", "text").put("text", m.text))
                m.images.forEach { img ->
                    parts.put(
                        JSONObject().put("type", "image_url")
                            .put("image_url", JSONObject().put("url", "data:${img.mime};base64,${img.base64}"))
                    )
                }
                o.put("content", parts)
            }
            msgs.put(o)
        }
        val body = JSONObject().put("model", model).put("messages", msgs).put("stream", true)
        if (p.id == "openrouter" && r.webSearch) body.put("plugins", JSONArray().put(JSONObject().put("id", "web")))
        val resp = post("$base/chat/completions", openAiHeaders(p, key), body, holder)
        readEvents(resp, holder) { data ->
            if (data == "[DONE]") return@readEvents false
            val o = try { JSONObject(data) } catch (e: Exception) { return@readEvents true }
            o.optJSONObject("error")?.let { throw httpError(it.optInt("code", 500), o.toString()) }
            val ch = o.optJSONArray("choices")?.optJSONObject(0) ?: return@readEvents true
            val d = ch.optJSONObject("delta") ?: ch.optJSONObject("message") ?: return@readEvents true
            val think = d.optString("reasoning_content").ifEmpty { d.optString("reasoning") }
            if (think.isNotEmpty() && think != "null") sink.onThinking(think)
            val c = d.opt("content")
            if (c is String && c.isNotEmpty()) sink.onText(c)
            true
        }
    }

    private fun streamAnthropic(base: String, key: String, model: String, r: ChatRequest, sink: StreamSink, holder: CallHolder, maxTokens: Int) {
        val msgs = JSONArray()
        r.messages.forEach { m ->
            val parts = JSONArray()
            m.pdfs.forEach { pdf ->
                parts.put(
                    JSONObject().put("type", "document").put(
                        "source", JSONObject().put("type", "base64").put("media_type", "application/pdf").put("data", pdf)
                    )
                )
            }
            m.images.forEach { img ->
                parts.put(
                    JSONObject().put("type", "image").put(
                        "source", JSONObject().put("type", "base64").put("media_type", img.mime).put("data", img.base64)
                    )
                )
            }
            if (m.text.isNotEmpty() || parts.length() == 0) parts.put(JSONObject().put("type", "text").put("text", m.text.ifEmpty { " " }))
            msgs.put(JSONObject().put("role", m.role).put("content", parts))
        }
        val body = JSONObject().put("model", model).put("max_tokens", maxTokens).put("messages", msgs).put("stream", true)
        if (!r.system.isNullOrBlank()) body.put("system", r.system)
        if (r.webSearch) body.put("tools", JSONArray().put(JSONObject().put("type", "web_search_20250305").put("name", "web_search").put("max_uses", 5)))
        val resp = try {
            post("$base/messages", anthropicHeaders(key), body, holder)
        } catch (e: ApiException) {
            if (e.kind == ErrKind.BAD_REQUEST && e.raw.contains("max_tokens") && maxTokens > 4096) {
                return streamAnthropic(base, key, model, r, sink, holder, 4096)
            }
            throw e
        }
        readEvents(resp, holder) { data ->
            val o = try { JSONObject(data) } catch (e: Exception) { return@readEvents true }
            when (o.optString("type")) {
                "content_block_delta" -> {
                    val d = o.optJSONObject("delta")
                    when (d?.optString("type")) {
                        "text_delta" -> sink.onText(d.optString("text"))
                        "thinking_delta" -> sink.onThinking(d.optString("thinking"))
                    }
                }
                "error" -> {
                    val t = o.optJSONObject("error")?.optString("type") ?: ""
                    throw if (t.contains("overloaded")) ApiException(ErrKind.BUSY, 529, o.toString()) else httpError(500, o.toString())
                }
                "message_stop" -> return@readEvents false
            }
            true
        }
    }

    private fun streamGemini(base: String, key: String, model: String, r: ChatRequest, sink: StreamSink, holder: CallHolder) {
        val contents = JSONArray()
        r.messages.forEach { m ->
            val parts = JSONArray()
            m.pdfs.forEach { parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", "application/pdf").put("data", it))) }
            m.images.forEach { parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", it.mime).put("data", it.base64))) }
            if (m.text.isNotEmpty() || parts.length() == 0) parts.put(JSONObject().put("text", m.text.ifEmpty { " " }))
            contents.put(JSONObject().put("role", if (m.role == "assistant") "model" else "user").put("parts", parts))
        }
        val body = JSONObject().put("contents", contents)
        if (!r.system.isNullOrBlank()) body.put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", r.system))))
        if (r.webSearch) body.put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
        if (model.contains("2.5") || model.contains("thinking") || model.contains("-3")) {
            body.put("generationConfig", JSONObject().put("thinkingConfig", JSONObject().put("includeThoughts", true)))
        }
        val resp = post("$base/models/$model:streamGenerateContent?alt=sse", mapOf("x-goog-api-key" to key), body, holder)
        readEvents(resp, holder) { data ->
            val o = try { JSONObject(data) } catch (e: Exception) { return@readEvents true }
            o.optJSONObject("error")?.let { throw httpError(it.optInt("code", 500), o.toString()) }
            o.optJSONObject("promptFeedback")?.optString("blockReason")?.takeIf { it.isNotEmpty() }?.let {
                throw ApiException(ErrKind.BLOCKED, 400, it)
            }
            val parts = o.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            if (parts != null) for (i in 0 until parts.length()) {
                val part = parts.getJSONObject(i)
                val t = part.optString("text")
                if (t.isEmpty()) continue
                if (part.optBoolean("thought")) sink.onThinking(t) else sink.onText(t)
            }
            true
        }
    }

    /** A short, non-streaming question; used for summaries and the connection test. */
    fun complete(p: ProviderDef, model: String, r: ChatRequest, holder: CallHolder = CallHolder()): String {
        val sb = StringBuilder()
        stream(p, model, r, object : StreamSink {
            override fun onText(t: String) { sb.append(t) }
            override fun onThinking(t: String) {}
        }, holder)
        return sb.toString()
    }
}
