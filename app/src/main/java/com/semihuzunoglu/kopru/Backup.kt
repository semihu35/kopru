package com.semihuzunoglu.kopru

import org.json.JSONArray
import org.json.JSONObject

/**
 * One file with settings, providers and chats. Keys are only included when the user types a
 * password; they are then encrypted with that password. Attached files are not included.
 */
object Backup {
    fun create(password: String?): String {
        val o = JSONObject()
        o.put("app", "kopru")
        o.put("format", 1)
        o.put("created", System.currentTimeMillis())
        o.put("settings", Prefs.toJson())
        o.put("providers", Providers.toJson(password))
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
        o.put("chats", chats)
        return o.toString()
    }

    class Parsed(val json: JSONObject, val hasKeys: Boolean)

    fun parse(text: String): Parsed? = try {
        val o = JSONObject(text)
        if (o.optString("app") != "kopru") null
        else Parsed(o, Providers.backupHasKeys(o.optJSONObject("providers") ?: JSONObject()))
    } catch (e: Exception) {
        null
    }

    /** Returns false only when the password is wrong. */
    fun restore(p: Parsed, password: String?): Boolean {
        val prov = p.json.optJSONObject("providers") ?: JSONObject()
        if (!Providers.fromJson(prov, password)) return false
        p.json.optJSONObject("settings")?.let { Prefs.fromJson(it) }
        val arr = p.json.optJSONArray("chats") ?: JSONArray()
        val chats = (0 until arr.length()).mapNotNull { try { Chat.from(arr.getJSONObject(it)) } catch (e: Exception) { null } }
        ChatStore.replaceAll(chats)
        return true
    }
}
