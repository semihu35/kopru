package com.semihuzunoglu.kopru

import org.json.JSONArray
import org.json.JSONObject

/**
 * One file with settings, providers and chats.
 *
 * With a password, the whole content (chats, settings and API keys) is encrypted with a key
 * derived from that password (PBKDF2, AES-256-GCM). There is no fixed key in the app, so the
 * file cannot be opened without the password. Without a password, the file is plain and holds
 * no API keys. Attached files are never included.
 */
object Backup {
    const val FORMAT = 2

    fun create(password: String?): String {
        val inner = JSONObject()
        inner.put("settings", Prefs.toJson())
        inner.put("providers", Providers.toJson(!password.isNullOrEmpty()))
        val chats = JSONArray()
        ChatStore.all().forEach { c ->
            val j = c.toJson()
            val msgs = j.optJSONArray("messages") ?: JSONArray()
            for (i in 0 until msgs.length()) {
                val files = msgs.getJSONObject(i).optJSONArray("files") ?: continue
                for (k in 0 until files.length()) files.getJSONObject(k).put("path", "")
            }
            chats.put(j)
        }
        inner.put("chats", chats)
        val o = JSONObject().put("app", "kopru").put("format", FORMAT).put("created", System.currentTimeMillis())
            .put("version", BuildConfig.VERSION_NAME)
        if (password.isNullOrEmpty()) {
            o.put("encrypted", false)
            inner.keys().forEach { o.put(it, inner.get(it)) }
        } else {
            o.put("encrypted", true)
            o.put("data", Crypto.encryptWithPassword(inner.toString(), password))
        }
        return o.toString()
    }

    class Parsed(val json: JSONObject) {
        val encrypted get() = json.optBoolean("encrypted", false)
        /** Version 1.0 files: plain chats, keys encrypted separately. */
        val oldKeys get() = !encrypted && json.optJSONObject("providers")?.has("keys") == true
        val needsPassword get() = encrypted || oldKeys
        val tooNew get() = json.optInt("format", 1) > FORMAT
    }

    fun parse(text: String): Parsed? = try {
        val o = JSONObject(text)
        if (o.optString("app") != "kopru") null else Parsed(o)
    } catch (e: Exception) {
        null
    }

    /** Returns false only when the password is wrong. */
    fun restore(p: Parsed, password: String?, merge: Boolean): Boolean {
        val content: JSONObject = if (p.encrypted) {
            if (password.isNullOrEmpty()) return false
            val plain = Crypto.decryptWithPassword(p.json.optString("data"), password) ?: return false
            try { JSONObject(plain) } catch (e: Exception) { return false }
        } else p.json
        val prov = content.optJSONObject("providers") ?: JSONObject()
        if (!Providers.fromJson(prov, if (p.oldKeys) password else null)) return false
        content.optJSONObject("settings")?.let { Prefs.fromJson(it) }
        val arr = content.optJSONArray("chats") ?: JSONArray()
        val chats = (0 until arr.length()).mapNotNull { try { Chat.from(arr.getJSONObject(it)) } catch (e: Exception) { null } }
        if (!merge) ChatStore.deleteAll()
        ChatStore.replaceAll(chats)
        return true
    }
}
