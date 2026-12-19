package com.semihuzunoglu.kopru

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class ApiKind { OPENAI, ANTHROPIC, GEMINI }

data class ProviderDef(
    val id: String,
    val name: String,
    val kind: ApiKind,
    val defaultUrl: String,
    val webSearch: Boolean = false,
    val custom: Boolean = false,
    val keyRequired: Boolean = true,
    /** True when every model of the service reads pictures. */
    val allVision: Boolean = false,
)

/** Prices are in US dollars per token; -1 when the service does not tell. */
data class ModelInfo(
    val id: String,
    val name: String = id,
    val context: Int = 0,
    val vision: Boolean? = null,
    val priceIn: Double = -1.0,
    val priceOut: Double = -1.0,
)

object Providers {
    val builtIn = listOf(
        ProviderDef("evren", "EVREN", ApiKind.OPENAI, "https://evren-llmapi.ssyz.org.tr/v1"),
        ProviderDef("openrouter", "OpenRouter", ApiKind.OPENAI, "https://openrouter.ai/api/v1", webSearch = true),
        ProviderDef("anthropic", "Claude (Anthropic)", ApiKind.ANTHROPIC, "https://api.anthropic.com/v1", webSearch = true, allVision = true),
        ProviderDef("gemini", "Gemini (Google)", ApiKind.GEMINI, "https://generativelanguage.googleapis.com/v1beta", webSearch = true, allVision = true),
        ProviderDef("openai", "ChatGPT (OpenAI)", ApiKind.OPENAI, "https://api.openai.com/v1"),
        ProviderDef("deepseek", "DeepSeek", ApiKind.OPENAI, "https://api.deepseek.com/v1"),
        ProviderDef("mistral", "Mistral", ApiKind.OPENAI, "https://api.mistral.ai/v1"),
        ProviderDef("groq", "Groq", ApiKind.OPENAI, "https://api.groq.com/openai/v1"),
        ProviderDef("xai", "Grok (xAI)", ApiKind.OPENAI, "https://api.x.ai/v1"),
        ProviderDef("cerebras", "Cerebras", ApiKind.OPENAI, "https://api.cerebras.ai/v1"),
    )

    private val sp: SharedPreferences by lazy {
        App.instance.getSharedPreferences("providers", Context.MODE_PRIVATE)
    }

    /** Model lists live in their own file, so reading the provider settings stays quick. */
    private val modelsSp: SharedPreferences by lazy {
        App.instance.getSharedPreferences("models", Context.MODE_PRIVATE)
    }

    @Volatile private var customCache: List<ProviderDef>? = null
    private val modelCache = ConcurrentHashMap<String, List<ModelInfo>>()
    private val modelIndex = ConcurrentHashMap<String, Map<String, ModelInfo>>()

    fun all(): List<ProviderDef> = builtIn + customs()

    fun get(id: String): ProviderDef? = all().firstOrNull { it.id == id }

    private fun customArray(): JSONArray = try { JSONArray(sp.getString("customs", "[]")) } catch (e: Exception) { JSONArray() }

    fun customs(): List<ProviderDef> {
        customCache?.let { return it }
        val arr = customArray()
        val list = (0 until arr.length()).mapNotNull {
            val o = arr.optJSONObject(it) ?: return@mapNotNull null
            ProviderDef(o.optString("id"), o.optString("name"), ApiKind.OPENAI, "", custom = true, keyRequired = false)
        }.filter { it.id.isNotEmpty() }
        customCache = list
        return list
    }

    fun addCustom(name: String): ProviderDef {
        val id = "custom_" + UUID.randomUUID().toString().take(8)
        val arr = customArray()
        arr.put(JSONObject().put("id", id).put("name", name))
        sp.edit().putString("customs", arr.toString()).apply()
        customCache = null
        return get(id)!!
    }

    fun renameCustom(id: String, name: String) {
        val arr = customArray()
        for (i in 0 until arr.length()) if (arr.getJSONObject(i).optString("id") == id) arr.getJSONObject(i).put("name", name)
        sp.edit().putString("customs", arr.toString()).apply()
        customCache = null
    }

    fun removeCustom(id: String) {
        val arr = customArray()
        val out = JSONArray()
        for (i in 0 until arr.length()) if (arr.getJSONObject(i).optString("id") != id) out.put(arr.getJSONObject(i))
        sp.edit().putString("customs", out.toString()).remove("url_$id").remove("key_$id").apply()
        modelsSp.edit().remove(id).apply()
        customCache = null
        modelCache.remove(id)
        modelIndex.remove(id)
    }

    fun url(p: ProviderDef): String = (sp.getString("url_${p.id}", null)?.takeIf { it.isNotBlank() } ?: p.defaultUrl).trim().trimEnd('/')

    fun setUrl(p: ProviderDef, url: String) {
        sp.edit().putString("url_${p.id}", url.trim()).apply()
    }

    fun hasKey(p: ProviderDef) = !sp.getString("key_${p.id}", null).isNullOrEmpty()

    fun key(p: ProviderDef): String? = sp.getString("key_${p.id}", null)?.let { Crypto.decrypt(it) }

    /** Encrypting uses the Android Keystore; call it off the main thread. */
    fun setKey(p: ProviderDef, key: String?) {
        if (key.isNullOrBlank()) sp.edit().remove("key_${p.id}").apply()
        else sp.edit().putString("key_${p.id}", Crypto.encrypt(key.trim())).apply()
    }

    /** A provider can be used when it has an address and, if needed, a key. */
    fun ready(p: ProviderDef) = url(p).isNotEmpty() && (hasKey(p) || !p.keyRequired)

    fun readyList() = all().filter { ready(it) }

    fun models(p: ProviderDef): List<ModelInfo> {
        modelCache[p.id]?.let { return it }
        val arr = try { JSONArray(modelsSp.getString(p.id, null) ?: sp.getString("models_${p.id}", "[]")) } catch (e: Exception) { JSONArray() }
        val list = (0 until arr.length()).mapNotNull {
            val o = arr.optJSONObject(it) ?: return@mapNotNull null
            val id = o.optString("id")
            if (id.isEmpty()) return@mapNotNull null
            ModelInfo(
                id, o.optString("name", id), o.optInt("ctx", 0),
                if (o.has("vision")) o.optBoolean("vision") else null,
                o.optDouble("pin", -1.0), o.optDouble("pout", -1.0)
            )
        }
        modelCache[p.id] = list
        return list
    }

    fun setModels(p: ProviderDef, list: List<ModelInfo>) {
        val arr = JSONArray()
        list.forEach { m ->
            val o = JSONObject().put("id", m.id).put("name", m.name).put("ctx", m.context)
                .put("pin", m.priceIn).put("pout", m.priceOut)
            if (m.vision != null) o.put("vision", m.vision)
            arr.put(o)
        }
        modelsSp.edit().putString(p.id, arr.toString()).apply()
        sp.edit().remove("models_${p.id}").apply()
        modelCache[p.id] = list
        modelIndex.remove(p.id)
    }

    fun modelInfo(ref: ModelRef): ModelInfo? {
        val p = get(ref.provider) ?: return null
        val idx = modelIndex[p.id] ?: models(p).associateBy { it.id }.also { modelIndex[p.id] = it }
        return idx[ref.model]
    }

    /** The model's own name, e.g. "DeepSeek R1". */
    fun modelName(ref: ModelRef?): String {
        if (ref == null) return ""
        val m = modelInfo(ref)
        return if (m != null && m.name.isNotBlank()) m.name else ref.model
    }

    /** Model and service, e.g. "DeepSeek R1, OpenRouter". */
    fun label(ref: ModelRef?): String {
        if (ref == null) return ""
        val p = get(ref.provider) ?: return ref.model
        return modelName(ref) + ", " + p.name
    }

    /**
     * True only when the model is known to cost nothing: the service reports a price of zero,
     * the model id is marked free, or the service itself is free (EVREN).
     */
    fun isFree(ref: ModelRef): Boolean {
        if (ref.provider == "evren") return true
        if (ref.model.endsWith(":free")) return true
        val m = modelInfo(ref) ?: return false
        return m.priceIn == 0.0 && m.priceOut == 0.0
    }

    /**
     * Whether the model reads pictures: true, false, or null when unknown.
     */
    fun vision(ref: ModelRef): Boolean? {
        val p = get(ref.provider) ?: return null
        if (p.allVision) return true
        return modelInfo(ref)?.vision
    }

    // ---- backup ----

    /** Keys are only included when the whole backup is encrypted with the user's password. */
    fun toJson(includeKeys: Boolean): JSONObject {
        val o = JSONObject()
        o.put("customs", customArray())
        val urls = JSONObject()
        all().forEach { p -> sp.getString("url_${p.id}", null)?.let { urls.put(p.id, it) } }
        o.put("urls", urls)
        if (includeKeys) {
            val keys = JSONObject()
            all().forEach { p -> key(p)?.let { keys.put(p.id, it) } }
            o.put("plain_keys", keys)
        }
        return o
    }

    /**
     * Restores providers. With [merge], custom providers, addresses and keys the phone already
     * has stay as they are; only missing ones are added. Returns false when the password does
     * not open the keys of an old backup.
     */
    fun fromJson(o: JSONObject, password: String?, merge: Boolean): Boolean {
        // Backups made by version 1.0 kept only the keys encrypted; check the password first.
        var oldKeys: JSONObject? = null
        if (o.has("keys") && !password.isNullOrEmpty()) {
            val plain = Crypto.decryptWithPassword(o.getString("keys"), password) ?: return false
            oldKeys = try { JSONObject(plain) } catch (e: Exception) { return false }
        }
        val e = sp.edit()
        val incoming = o.optJSONArray("customs") ?: JSONArray()
        if (merge) {
            val arr = customArray()
            val have = (0 until arr.length()).map { arr.getJSONObject(it).optString("id") }.toSet()
            for (i in 0 until incoming.length()) {
                val c = incoming.optJSONObject(i) ?: continue
                if (c.optString("id") !in have) arr.put(c)
            }
            e.putString("customs", arr.toString())
        } else {
            e.putString("customs", incoming.toString())
        }
        o.optJSONObject("urls")?.let { u ->
            u.keys().forEach { id ->
                if (!merge || sp.getString("url_$id", null).isNullOrBlank()) e.putString("url_$id", u.getString(id))
            }
        }
        e.apply()
        customCache = null
        val keys = o.optJSONObject("plain_keys") ?: oldKeys
        keys?.keys()?.forEach { id ->
            val p = get(id) ?: return@forEach
            if (!merge || !hasKey(p)) setKey(p, keys.getString(id))
        }
        return true
    }
}
