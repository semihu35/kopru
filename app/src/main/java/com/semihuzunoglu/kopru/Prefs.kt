package com.semihuzunoglu.kopru

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Simple app settings. API keys are not kept here in plain text; see [Keys]. */
object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(c: Context) {
        sp = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
    }

    private fun str(k: String, d: String) = sp.getString(k, d) ?: d
    private fun put(k: String, v: String) = sp.edit().putString(k, v).apply()
    private fun bool(k: String, d: Boolean) = sp.getBoolean(k, d)
    private fun putBool(k: String, v: Boolean) = sp.edit().putBoolean(k, v).apply()

    /** "tr", "en" or "" when the user has not chosen yet. */
    var language: String
        get() = str("language", "")
        set(v) = put("language", v)

    /** "system", "light", "dark" */
    var theme: String
        get() = str("theme", "system")
        set(v) = put("theme", v)

    var autoRead: Boolean
        get() = bool("auto_read", true)
        set(v) = putBool("auto_read", v)

    /** "sound", "vibrate", "off" */
    var writingFeedback: String
        get() = str("writing_feedback", "sound")
        set(v) = put("writing_feedback", v)

    /** Kept only to move the single instructions box of version 1.0 into a profile. */
    private var legacyInstructions: String
        get() = str("instructions", "")
        set(v) = put("instructions", v)

    var profiles: List<Profile>
        get() {
            migrate()
            val arr = try { JSONArray(str("profiles", "[]")) } catch (e: Exception) { JSONArray() }
            return (0 until arr.length()).map { Profile.from(arr.getJSONObject(it)) }
        }
        set(v) = put("profiles", JSONArray(v.map { it.toJson() }).toString())

    /** The profile new chats start with; empty means no instructions. */
    var defaultProfile: String
        get() { migrate(); return str("default_profile", "") }
        set(v) = put("default_profile", v)

    private fun migrate() {
        if (bool("profiles_migrated", false)) return
        putBool("profiles_migrated", true)
        val old = legacyInstructions.trim()
        if (old.isNotEmpty()) {
            val p = Profile(name = Strings.get(R.string.my_instructions), text = old)
            put("profiles", JSONArray(listOf(p.toJson())).toString())
            put("default_profile", p.id)
            legacyInstructions = ""
        }
    }

    fun profile(id: String?): Profile? = if (id.isNullOrEmpty()) null else profiles.firstOrNull { it.id == id }

    var askBeforePaid: Boolean
        get() = bool("ask_before_paid", true)
        set(v) = putBool("ask_before_paid", v)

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

    var notifyDone: Boolean
        get() = bool("notify_done", true)
        set(v) = putBool("notify_done", v)

    var textSize: String
        get() = str("text_size", "normal")
        set(v) = put("text_size", v)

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

    var useFallback: Boolean
        get() = bool("use_fallback", true)
        set(v) = putBool("use_fallback", v)

    fun toJson(): JSONObject = JSONObject().apply {
        put("language", language)
        put("theme", theme)
        put("auto_read", autoRead)
        put("writing_feedback", writingFeedback)
        put("profiles", JSONArray(profiles.map { it.toJson() }))
        put("default_profile", defaultProfile)
        put("ask_before_paid", askBeforePaid)
        put("temperature", temperature)
        put("max_tokens", maxTokens)
        put("reasoning", reasoning)
        put("notify_done", notifyDone)
        put("text_size", textSize)
        put("default_model", defaultModel?.encode() ?: "")
        put("vision_model", visionModel?.encode() ?: "")
        put("fallback", JSONArray(fallback.map { it.encode() }))
        put("use_fallback", useFallback)
    }

    fun fromJson(o: JSONObject) {
        if (o.has("language")) language = o.optString("language")
        if (o.has("theme")) theme = o.optString("theme", "system")
        if (o.has("auto_read")) autoRead = o.optBoolean("auto_read", true)
        if (o.has("writing_feedback")) writingFeedback = o.optString("writing_feedback", "sound")
        if (o.has("instructions") && !o.has("profiles")) {
            val t = o.optString("instructions").trim()
            if (t.isNotEmpty()) {
                val p = Profile(name = Strings.get(R.string.my_instructions), text = t)
                profiles = profiles + p
                defaultProfile = p.id
            }
        }
        o.optJSONArray("profiles")?.let { a -> profiles = (0 until a.length()).map { Profile.from(a.getJSONObject(it)) } }
        if (o.has("default_profile")) defaultProfile = o.optString("default_profile")
        if (o.has("ask_before_paid")) askBeforePaid = o.optBoolean("ask_before_paid", true)
        if (o.has("temperature")) temperature = o.optString("temperature")
        if (o.has("max_tokens")) maxTokens = o.optString("max_tokens")
        if (o.has("reasoning")) reasoning = o.optString("reasoning")
        if (o.has("notify_done")) notifyDone = o.optBoolean("notify_done", true)
        if (o.has("text_size")) textSize = o.optString("text_size", "normal")
        if (o.has("default_model")) defaultModel = ModelRef.parse(o.optString("default_model"))
        if (o.has("vision_model")) visionModel = ModelRef.parse(o.optString("vision_model"))
        o.optJSONArray("fallback")?.let { a -> fallback = (0 until a.length()).mapNotNull { ModelRef.parse(a.optString(it)) } }
        if (o.has("use_fallback")) useFallback = o.optBoolean("use_fallback", true)
    }
}

/** A provider id plus a model id, e.g. "openrouter" + "meta-llama/llama-3.3-70b-instruct:free". */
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

/** A saved set of instructions, such as "Coding" or "Short answers". */
data class Profile(val id: String = java.util.UUID.randomUUID().toString().take(8), val name: String, val text: String) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("text", text)

    companion object {
        fun from(o: JSONObject) = Profile(o.optString("id"), o.optString("name"), o.optString("text"))
    }
}
