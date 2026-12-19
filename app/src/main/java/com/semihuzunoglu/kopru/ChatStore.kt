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
    /** "ok", "error", "stopped", "summary" */
    var state: String = "ok",
    var errorDetail: String = "",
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
        put("model", model?.encode() ?: ""); put("state", state); put("error", errorDetail); put("time", time)
        put("files", JSONArray(files.map { it.toJson() }))
        put("in", inTokens); put("out", outTokens); put("cost", cost); put("est", estimated)
    }

    fun copyFull(): Message = from(toJson()).let { m ->
        Message(
            role = m.role, text = m.text, files = m.files, thinking = m.thinking, model = m.model, state = m.state,
            errorDetail = m.errorDetail, time = m.time, inTokens = m.inTokens, outTokens = m.outTokens,
            cost = m.cost, estimated = m.estimated
        )
    }

    companion object {
        fun from(o: JSONObject): Message {
            val fa = o.optJSONArray("files") ?: JSONArray()
            return Message(
                o.optString("id"), o.optString("role"), o.optString("text"),
                (0 until fa.length()).map { Attachment.from(fa.getJSONObject(it)) }.toMutableList(),
                o.optString("thinking"), ModelRef.parse(o.optString("model")), o.optString("state", "ok"),
                o.optString("error"), o.optLong("time"), o.optInt("in"), o.optInt("out"),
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

/** Chats are kept as one JSON file each, only on this phone. */
object ChatStore {
    private val dir by lazy { File(App.instance.filesDir, "chats").apply { mkdirs() } }
    val attachDir by lazy { File(App.instance.filesDir, "attachments").apply { mkdirs() } }
    private var cache: MutableList<Chat>? = null

    @Synchronized
    fun all(): List<Chat> {
        // The first call reads every file; later calls only sort the copy in memory.
        if (cache == null) {
            cache = dir.listFiles { f -> f.name.endsWith(".json") }?.mapNotNull {
                try { Chat.from(JSONObject(it.readText())) } catch (e: Exception) { null }
            }?.toMutableList() ?: mutableListOf()
        }
        return cache!!.sortedWith(compareByDescending<Chat> { it.pinned }.thenByDescending { it.updated })
    }

    fun get(id: String): Chat? = all().firstOrNull { it.id == id }

    /** Writes happen one at a time on a background thread, so the screen never waits for the disk. */
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor()

    /** Loads all chats in the background when the app starts. */
    fun preload() {
        writer.execute { all() }
    }

    fun save(c: Chat) {
        synchronized(this) {
            all()
            if (cache!!.none { it.id == c.id }) cache!!.add(c)
        }
        writer.execute { write(c) }
    }

    /** For code that already runs in the background and needs the file written before going on. */
    fun saveNow(c: Chat) {
        synchronized(this) {
            all()
            if (cache!!.none { it.id == c.id }) cache!!.add(c)
        }
        write(c)
    }

    private fun write(c: Chat) {
        // The screen may add a message while the file is being prepared; then the copy is simply taken again.
        var json: String? = null
        for (attempt in 0 until 3) {
            try {
                json = synchronized(c) { c.toJson().toString() }
                break
            } catch (e: ConcurrentModificationException) {
                Thread.sleep(20)
            } catch (e: Exception) {
                return
            }
        }
        if (json == null) return
        val f = File(dir, c.id + ".json")
        val tmp = File(dir, c.id + ".tmp")
        try {
            tmp.writeText(json)
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        } catch (e: Exception) { }
    }

    fun delete(c: Chat) {
        synchronized(this) {
            all()
            cache!!.removeAll { it.id == c.id }
        }
        val files = c.messages.flatMap { it.files }.map { it.file() }
        writer.execute {
            File(dir, c.id + ".json").delete()
            files.forEach { it.delete() }
        }
    }

    fun deleteAll() {
        val list = all().toList()
        synchronized(this) { cache!!.clear() }
        writer.execute {
            list.forEach { File(dir, it.id + ".json").delete() }
            attachDir.listFiles()?.forEach { it.delete() }
        }
    }

    fun search(q: String): List<Chat> {
        val n = Text.fold(q)
        if (n.isBlank()) return all()
        return all().filter { c ->
            Text.fold(c.title).contains(n) || c.messages.any { Text.fold(it.text).contains(n) }
        }
    }

    fun replaceAll(list: List<Chat>) {
        synchronized(this) {
            all()
            list.forEach { n -> cache!!.removeAll { it.id == n.id }; cache!!.add(n) }
        }
        list.forEach { c -> writer.execute { write(c) } }
    }
}
