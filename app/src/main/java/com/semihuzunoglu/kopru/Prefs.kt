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

    var instructions: String
        get() = str("instructions", "")
        set(v) = put("instructions", v)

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
        put("instructions", instructions)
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
        if (o.has("instructions")) instructions = o.optString("instructions")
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
