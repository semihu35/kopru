package com.semihuzunoglu.kopru

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** App settings. API keys are not kept here; see [Providers]. */
object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(c: Context) {
        sp = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
    }

    private fun str(k: String, d: String) = sp.getString(k, d) ?: d
    private fun put(k: String, v: String) = sp.edit().putString(k, v).apply()
    private fun bool(k: String, d: Boolean) = sp.getBoolean(k, d)
    private fun putBool(k: String, v: Boolean) = sp.edit().putBoolean(k, v).apply()

    /** "system", "light", "dark" */
    var theme: String
        get() = str("theme", "system")
        set(v) = put("theme", v)

    /** "normal", "large", "larger" */
    var textSize: String
        get() = str("text_size", "normal")
        set(v) = put("text_size", v)

    /** "sound", "vibrate", "off" */
    var writingFeedback: String
        get() = str("writing_feedback", "sound")
        set(v) = put("writing_feedback", v)

    var notifyDone: Boolean
        get() = bool("notify_done", true)
        set(v) = putBool("notify_done", v)

    var askedNotifications: Boolean
        get() = bool("asked_notifications", false)
        set(v) = putBool("asked_notifications", v)

    var askBeforePaid: Boolean
        get() = bool("ask_before_paid", true)
        set(v) = putBool("ask_before_paid", v)

    var useFallback: Boolean
        get() = bool("use_fallback", true)
        set(v) = putBool("use_fallback", v)

    /** Advanced settings; empty means the model's own default. */
    var temperature: String
        get() = str("temperature", "")
        set(v) = put("temperature", v)

    var maxTokens: String
        get() = str("max_tokens", "")
        set(v) = put("max_tokens", v)

    /** "", "low", "medium", "high" */
    var reasoning: String
        get() = str("reasoning", "")
        set(v) = put("reasoning", v)

    var defaultModel: ModelRef?
        get() = ModelRef.parse(str("default_model", ""))
        set(v) = put("default_model", v?.encode() ?: "")

    var visionModel: ModelRef?
        get() = ModelRef.parse(str("vision_model", ""))
        set(v) = put("vision_model", v?.encode() ?: "")

    var fallback: List<ModelRef>
        get() {
            val arr = try { JSONArray(str("fallback", "[]")) } catch (e: Exception) { JSONArray() }
            return (0 until arr.length()).mapNotNull { ModelRef.parse(arr.optString(it)) }
        }
        set(v) = put("fallback", JSONArray(v.map { it.encode() }).toString())

    @Volatile private var profileCache: List<Profile>? = null

    var profiles: List<Profile>
        get() {
            profileCache?.let { return it }
            migrate()
            val arr = try { JSONArray(str("profiles", "[]")) } catch (e: Exception) { JSONArray() }
            return (0 until arr.length()).map { Profile.from(arr.getJSONObject(it)) }.also { profileCache = it }
        }
        set(v) {
            profileCache = v
            put("profiles", JSONArray(v.map { it.toJson() }).toString())
        }

    /** The profile new chats start with; empty means no instructions. */
    var defaultProfile: String
        get() { migrate(); return str("default_profile", "") }
        set(v) = put("default_profile", v)

    fun profile(id: String?): Profile? = if (id.isNullOrEmpty()) null else profiles.firstOrNull { it.id == id }

    /** Version 1.0 had a single instructions box; its text becomes a profile once. */
    private fun migrate() {
        if (bool("profiles_migrated", false)) return
        putBool("profiles_migrated", true)
        val old = str("instructions", "").trim()
        if (old.isNotEmpty()) {
            val p = Profile(name = "Talimatlarım", text = old)
            put("profiles", JSONArray(listOf(p.toJson())).toString())
            profileCache = null
            put("default_profile", p.id)
            sp.edit().remove("instructions").apply()
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("theme", theme)
        put("text_size", textSize)
        put("writing_feedback", writingFeedback)
        put("notify_done", notifyDone)
        put("ask_before_paid", askBeforePaid)
        put("use_fallback", useFallback)
        put("temperature", temperature)
        put("max_tokens", maxTokens)
        put("reasoning", reasoning)
        put("default_model", defaultModel?.encode() ?: "")
        put("vision_model", visionModel?.encode() ?: "")
        put("fallback", JSONArray(fallback.map { it.encode() }))
        put("profiles", JSONArray(profiles.map { it.toJson() }))
        put("default_profile", defaultProfile)
    }

    /**
     * Restores settings from a backup. With [merge] the settings on this phone stay as they are;
     * only instruction profiles the phone does not have yet are added.
     */
    fun fromJson(o: JSONObject, merge: Boolean) {
        val backupProfiles = mutableListOf<Profile>()
        o.optJSONArray("profiles")?.let { a -> for (i in 0 until a.length()) backupProfiles.add(Profile.from(a.getJSONObject(i))) }
        if (!o.has("profiles")) {
            val t = o.optString("instructions").trim()
            if (t.isNotEmpty()) backupProfiles.add(Profile(name = "Talimatlarım", text = t))
        }
        if (merge) {
            val have = profiles.map { it.id }.toSet()
            val add = backupProfiles.filter { it.id !in have }
            if (add.isNotEmpty()) profiles = profiles + add
            return
        }
        if (o.has("theme")) theme = o.optString("theme", "system")
        if (o.has("text_size")) textSize = o.optString("text_size", "normal")
        if (o.has("writing_feedback")) writingFeedback = o.optString("writing_feedback", "sound")
        if (o.has("notify_done")) notifyDone = o.optBoolean("notify_done", true)
        if (o.has("ask_before_paid")) askBeforePaid = o.optBoolean("ask_before_paid", true)
        if (o.has("use_fallback")) useFallback = o.optBoolean("use_fallback", true)
        if (o.has("temperature")) temperature = o.optString("temperature")
        if (o.has("max_tokens")) maxTokens = o.optString("max_tokens")
        if (o.has("reasoning")) reasoning = o.optString("reasoning")
        if (o.has("default_model")) defaultModel = ModelRef.parse(o.optString("default_model"))
        if (o.has("vision_model")) visionModel = ModelRef.parse(o.optString("vision_model"))
        o.optJSONArray("fallback")?.let { a -> fallback = (0 until a.length()).mapNotNull { ModelRef.parse(a.optString(it)) } }
        profiles = backupProfiles
        defaultProfile = o.optString("default_profile").takeIf { id -> backupProfiles.any { it.id == id } } ?: ""
    }
}

/** A provider id plus a model id, e.g. "openrouter" + "deepseek/deepseek-r1:free". */
data class ModelRef(val provider: String, val model: String) {
    fun encode() = "$provider\u0001$model"

    companion object {
        fun parse(s: String?): ModelRef? {
            if (s.isNullOrEmpty()) return null
            val i = s.indexOf('\u0001')
            if (i <= 0 || i == s.length - 1) return null
            return ModelRef(s.substring(0, i), s.substring(i + 1))
        }
    }
}

/** A saved set of instructions, such as "Kodlama" or "Kısa cevap". */
data class Profile(val id: String = java.util.UUID.randomUUID().toString().take(8), val name: String, val text: String) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("text", text)

    companion object {
        fun from(o: JSONObject) = Profile(o.optString("id"), o.optString("name"), o.optString("text"))
    }
}
