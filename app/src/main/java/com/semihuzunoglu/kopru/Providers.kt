package com.semihuzunoglu.kopru

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class ApiKind { OPENAI, ANTHROPIC, GEMINI }

data class ProviderDef(
    val id: String,
    val name: String,
    val kind: ApiKind,
    val defaultUrl: String,
    val webSearch: Boolean = false,
    val custom: Boolean = false,
    val keyRequired: Boolean = true,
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
        ProviderDef("anthropic", "Claude (Anthropic)", ApiKind.ANTHROPIC, "https://api.anthropic.com/v1", webSearch = true),
        ProviderDef("gemini", "Gemini (Google)", ApiKind.GEMINI, "https://generativelanguage.googleapis.com/v1beta", webSearch = true),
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

    fun all(): List<ProviderDef> = builtIn + customs()

    fun get(id: String): ProviderDef? = all().firstOrNull { it.id == id }

    // In-memory copies, so screens never parse the same JSON again and again.
    @Volatile private var customCache: List<ProviderDef>? = null
    private val modelCache = java.util.concurrent.ConcurrentHashMap<String, List<ModelInfo>>()
    private val modelIndex = java.util.concurrent.ConcurrentHashMap<String, Map<String, ModelInfo>>()

    private fun invalidate() {
        customCache = null
    }

    fun customs(): List<ProviderDef> {
        customCache?.let { return it }
        val arr = try { JSONArray(sp.getString("customs", "[]")) } catch (e: Exception) { JSONArray() }
        val list = (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            ProviderDef(o.getString("id"), o.optString("name"), ApiKind.OPENAI, "", custom = true, keyRequired = false)
        }
        customCache = list
        return list
    }

    fun addCustom(name: String): ProviderDef {
        val id = "custom_" + UUID.randomUUID().toString().take(8)
        val arr = try { JSONArray(sp.getString("customs", "[]")) } catch (e: Exception) { JSONArray() }
        arr.put(JSONObject().put("id", id).put("name", name))
        sp.edit().putString("customs", arr.toString()).apply()
        invalidate()
        return get(id)!!
    }

    fun renameCustom(id: String, name: String) {
        val arr = try { JSONArray(sp.getString("customs", "[]")) } catch (e: Exception) { JSONArray() }
        for (i in 0 until arr.length()) if (arr.getJSONObject(i).getString("id") == id) arr.getJSONObject(i).put("name", name)
        sp.edit().putString("customs", arr.toString()).apply()
        invalidate()
    }

    fun removeCustom(id: String) {
        val arr = try { JSONArray(sp.getString("customs", "[]")) } catch (e: Exception) { JSONArray() }
        val out = JSONArray()
        for (i in 0 until arr.length()) if (arr.getJSONObject(i).getString("id") != id) out.put(arr.getJSONObject(i))
        sp.edit().putString("customs", out.toString()).remove("url_$id").remove("key_$id").remove("models_$id").apply()
        invalidate()
        modelCache.remove(id); modelIndex.remove(id)
    }

    fun url(p: ProviderDef): String = (sp.getString("url_${p.id}", null)?.takeIf { it.isNotBlank() } ?: p.defaultUrl).trim().trimEnd('/')

    fun setUrl(p: ProviderDef, url: String) {
        sp.edit().putString("url_${p.id}", url.trim()).apply()
    }

    fun hasKey(p: ProviderDef) = !sp.getString("key_${p.id}", null).isNullOrEmpty()

    fun key(p: ProviderDef): String? = sp.getString("key_${p.id}", null)?.let { Crypto.decrypt(it) }

    fun setKey(p: ProviderDef, key: String?) {
        if (key.isNullOrBlank()) sp.edit().remove("key_${p.id}").apply()
        else sp.edit().putString("key_${p.id}", Crypto.encrypt(key.trim())).apply()
    }

    /** A provider can be used when it has an address and, if needed, a key. */
    fun ready(p: ProviderDef) = url(p).isNotEmpty() && (hasKey(p) || !p.keyRequired)

    fun readyList() = all().filter { ready(it) }

    fun models(p: ProviderDef): List<ModelInfo> {
        modelCache[p.id]?.let { return it }
        val list = readModels(p)
        modelCache[p.id] = list
        return list
    }

    private fun readModels(p: ProviderDef): List<ModelInfo> {
        val arr = try { JSONArray(sp.getString("models_${p.id}", "[]")) } catch (e: Exception) { JSONArray() }
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            ModelInfo(
                o.getString("id"), o.optString("name", o.getString("id")), o.optInt("ctx", 0),
                if (o.has("vision")) o.optBoolean("vision") else null,
                o.optDouble("pin", -1.0), o.optDouble("pout", -1.0)
            )
        }
    }

    fun setModels(p: ProviderDef, list: List<ModelInfo>) {
        val arr = JSONArray()
        list.forEach { m ->
            val o = JSONObject().put("id", m.id).put("name", m.name).put("ctx", m.context)
                .put("pin", m.priceIn).put("pout", m.priceOut)
            if (m.vision != null) o.put("vision", m.vision)
            arr.put(o)
        }
        sp.edit().putString("models_${p.id}", arr.toString()).apply()
        modelCache[p.id] = list
        modelIndex.remove(p.id)
    }

    fun modelInfo(ref: ModelRef): ModelInfo? {
        val p = get(ref.provider) ?: return null
        val idx = modelIndex[p.id] ?: models(p).associateBy { it.id }.also { modelIndex[p.id] = it }
        return idx[ref.model]
    }

    /** Readable label such as "OpenRouter, deepseek/deepseek-r1:free". */
    fun label(ref: ModelRef?): String {
        if (ref == null) return ""
        val p = get(ref.provider) ?: return ref.model
        val m = modelInfo(ref)
        val name = if (m != null && m.name.isNotBlank()) m.name else ref.model
        return "${p.name}, $name"
    }

    /** True when the model is known to cost nothing, or the service is free to use. */
    fun isFree(ref: ModelRef): Boolean {
        val m = modelInfo(ref)
        if (m != null && m.priceIn == 0.0 && m.priceOut == 0.0) return true
        if (ref.model.endsWith(":free")) return true
        return ref.provider in setOf("evren", "groq", "cerebras", "gemini")
    }

    /** True when using the model is known to cost money. */
    fun isPaid(ref: ModelRef): Boolean {
        if (isFree(ref)) return false
        val m = modelInfo(ref)
        if (m != null && (m.priceIn > 0 || m.priceOut > 0)) return true
        return ref.provider in setOf("anthropic", "openai", "xai", "deepseek", "openrouter")
    }

    // ---- backup ----

    /** Keys are only included when the whole backup is encrypted with the user's password. */
    fun toJson(includeKeys: Boolean): JSONObject {
        val o = JSONObject()
        o.put("customs", JSONArray(sp.getString("customs", "[]")))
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

    fun backupHasKeys(o: JSONObject) = o.has("keys")

    /** Returns false when the password does not open the keys. */
    fun fromJson(o: JSONObject, password: String?): Boolean {
        val e = sp.edit()
        o.optJSONArray("customs")?.let { e.putString("customs", it.toString()) }
        o.optJSONObject("urls")?.let { u -> u.keys().forEach { id -> e.putString("url_$id", u.getString(id)) } }
        e.apply()
        invalidate()
        // Backups made by version 1.0 kept only the keys encrypted.
        if (o.has("keys") && !password.isNullOrEmpty()) {
            val plain = Crypto.decryptWithPassword(o.getString("keys"), password) ?: return false
            val k = JSONObject(plain)
            k.keys().forEach { id -> get(id)?.let { setKey(it, k.getString(id)) } }
        }
        o.optJSONObject("plain_keys")?.let { k -> k.keys().forEach { id -> get(id)?.let { setKey(it, k.getString(id)) } } }
        return true
    }
}
