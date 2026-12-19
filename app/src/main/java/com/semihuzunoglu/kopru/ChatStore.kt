package com.semihuzunoglu.kopru

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Attachment(
    val name: String,
    /** "text", "image" or "pdf" */
    val kind: String,
    val path: String,
    val mime: String,
    val size: Long,
    var sent: Boolean = true,
) {
    fun file() = File(path)

    /** False for files of chats restored from a backup: backups never hold the files themselves. */
    fun exists() = path.isNotEmpty() && File(path).exists()

    fun toJson() = JSONObject().put("name", name).put("kind", kind).put("path", path)
        .put("mime", mime).put("size", size).put("sent", sent)

    companion object {
        fun from(o: JSONObject) = Attachment(
            o.optString("name"), o.optString("kind"), o.optString("path"),
            o.optString("mime"), o.optLong("size"), o.optBoolean("sent", true)
        )
    }
}

class Message(
    val id: String = UUID.randomUUID().toString(),
    val role: String,
    var text: String,
    var files: MutableList<Attachment> = mutableListOf(),
    var thinking: String = "",
    var model: ModelRef? = null,
    /** "ok", "error", "stopped", "summary" (a user message that carries the summary of an earlier chat) */
    var state: String = "ok",
    var errorDetail: String = "",
    /** The kind of error, e.g. TERMS; empty when there was none. */
    var errorKind: String = "",
    val time: Long = System.currentTimeMillis(),
    var inTokens: Int = 0,
    var outTokens: Int = 0,
    /** Dollars; -1 when unknown. */
    var cost: Double = -1.0,
    /** True when the token counts are our own estimate, not the service's. */
    var estimated: Boolean = false,
) {
    val isUser get() = role == "user"

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("role", role); put("text", text); put("thinking", thinking)
        put("model", model?.encode() ?: ""); put("state", state); put("error", errorDetail); put("ekind", errorKind); put("time", time)
        put("files", JSONArray(files.map { it.toJson() }))
        put("in", inTokens); put("out", outTokens); put("cost", cost); put("est", estimated)
    }

    companion object {
        fun from(o: JSONObject): Message {
            val fa = o.optJSONArray("files") ?: JSONArray()
            return Message(
                o.optString("id"), o.optString("role"), o.optString("text"),
                (0 until fa.length()).map { Attachment.from(fa.getJSONObject(it)) }.toMutableList(),
                o.optString("thinking"), ModelRef.parse(o.optString("model")), o.optString("state", "ok"),
                o.optString("error"), o.optString("ekind"), o.optLong("time"), o.optInt("in"), o.optInt("out"),
                o.optDouble("cost", -1.0), o.optBoolean("est")
            )
        }
    }
}

class Chat(
    val id: String = UUID.randomUUID().toString(),
    var title: String = "",
    var created: Long = System.currentTimeMillis(),
    var updated: Long = System.currentTimeMillis(),
    var pinned: Boolean = false,
    var model: ModelRef? = null,
    var webSearch: Boolean = false,
    var contextWarned: Boolean = false,
    val messages: MutableList<Message> = mutableListOf(),
    /** Instruction profile id; null means the default profile, "" means none. */
    var profile: String? = null,
) {
    fun instructions(): String? = Prefs.profile(profile ?: Prefs.defaultProfile)?.text?.trim()?.ifEmpty { null }

    fun totalIn() = messages.sumOf { it.inTokens }
    fun totalOut() = messages.sumOf { it.outTokens }
    fun totalCost(): Double = messages.filter { it.cost >= 0 }.sumOf { it.cost }
    fun costKnown() = messages.any { it.cost >= 0 }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("title", title); put("created", created); put("updated", updated)
        put("pinned", pinned); put("model", model?.encode() ?: ""); put("web", webSearch)
        put("warned", contextWarned)
        if (profile != null) put("profile", profile)
        put("messages", JSONArray(messages.map { it.toJson() }))
    }

    companion object {
        fun from(o: JSONObject): Chat {
            val ma = o.optJSONArray("messages") ?: JSONArray()
            return Chat(
                o.optString("id"), o.optString("title"), o.optLong("created"), o.optLong("updated"),
                o.optBoolean("pinned"), ModelRef.parse(o.optString("model")), o.optBoolean("web"),
                o.optBoolean("warned"),
                (0 until ma.length()).map { Message.from(ma.getJSONObject(it)) }.toMutableList(),
                if (o.has("profile")) o.optString("profile") else null
            )
        }
    }
}

/**
 * Chats are kept as one JSON file each, only on this phone.
 *
 * Messages of a chat are only added or removed on the main thread, and a chat is turned into
 * JSON on the main thread too, so the list never changes while it is being written. The file
 * itself is written on a background thread, one write at a time.
 */
object ChatStore {
    private val dir by lazy { File(App.instance.filesDir, "chats").apply { mkdirs() } }
    val attachDir by lazy { File(App.instance.filesDir, "attachments").apply { mkdirs() } }
    private var cache: MutableList<Chat>? = null
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor()
    @Volatile private var lastWarn = 0L

    @Synchronized
    private fun loaded(): MutableList<Chat> {
        cache?.let { return it }
        val list = dir.listFiles { f -> f.name.endsWith(".json") }?.mapNotNull {
            try { Chat.from(JSONObject(it.readText())) } catch (e: Exception) { null }
        }?.toMutableList() ?: mutableListOf()
        cache = list
        return list
    }

    /** Pinned chats first, then the most recently used. */
    @Synchronized
    fun all(): List<Chat> = loaded().sortedWith(compareByDescending<Chat> { it.pinned }.thenByDescending { it.updated })

    @Synchronized
    fun get(id: String): Chat? = loaded().firstOrNull { it.id == id }

    @Synchronized
    fun count(): Int = loaded().size

    /** Reads all chats in the background when the app starts, so the first screen does not wait. */
    fun preload() {
        writer.execute { loaded() }
    }

    fun save(c: Chat) {
        if (!Bg.isMain) {
            Bg.ui { save(c) }
            return
        }
        synchronized(this) {
            val l = loaded()
            if (l.none { it.id == c.id }) l.add(c)
        }
        val json = try { c.toJson().toString() } catch (e: Exception) { null }
        if (json == null) { warn(); return }
        val id = c.id
        writer.execute { write(id, json) }
    }

    private fun write(id: String, json: String) {
        val f = File(dir, "$id.json")
        val tmp = File(dir, "$id.tmp")
        try {
            tmp.writeText(json)
            if (!tmp.renameTo(f)) {
                f.delete()
                if (!tmp.renameTo(f)) throw java.io.IOException("rename")
            }
        } catch (e: Exception) {
            warn()
        }
    }

    /** Says once in a while that saving failed, for example when the phone's storage is full. */
    private fun warn() {
        val now = System.currentTimeMillis()
        if (now - lastWarn < 30_000) return
        lastWarn = now
        Bg.ui { say("Sohbet kaydedilemedi. Telefonun depolama alanı dolmuş olabilir.") }
    }

    fun delete(c: Chat) {
        synchronized(this) { loaded().removeAll { it.id == c.id } }
        val files = c.messages.toList().flatMap { it.files }.map { it.file() }
        writer.execute {
            File(dir, c.id + ".json").delete()
            files.forEach { it.delete() }
        }
    }

    fun deleteAll() {
        val list = synchronized(this) { loaded().toList().also { cache?.clear() } }
        writer.execute {
            list.forEach { File(dir, it.id + ".json").delete() }
            attachDir.listFiles()?.forEach { it.delete() }
        }
    }

    /** Runs in the background. A chat that changes meanwhile is read from a copy of its list. */
    fun search(q: String): List<Chat> {
        val n = Text.fold(q.trim())
        val list = all()
        if (n.isEmpty()) return list
        return list.filter { c ->
            if (Text.fold(c.title).contains(n)) return@filter true
            val msgs = try { ArrayList(c.messages) } catch (e: Exception) { return@filter false }
            msgs.any { m -> m != null && Text.fold(m.text).contains(n) }
        }
    }

    /** Adds restored chats; a chat with the same id is replaced. Call on the main thread. */
    fun putAll(list: List<Chat>) {
        synchronized(this) {
            val l = loaded()
            list.forEach { n -> l.removeAll { it.id == n.id }; l.add(n) }
        }
        list.forEach { save(it) }
    }
}
