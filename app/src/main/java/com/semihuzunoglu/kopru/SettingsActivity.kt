package com.semihuzunoglu.kopru

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings as a list of rows. Choices with several options open a single-choice window, so the
 * page stays short and every option is read with its state.
 */
class SettingsActivity : BaseActivity() {
    private lateinit var adapter: RowsAdapter
    private var advancedOpen = false

    private val pickDefault = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        ModelPickerActivity.result(r.data)?.let {
            Prefs.defaultModel = it
            render()
            Ui.announce(window.decorView, str(R.string.model_selected, Providers.label(it)))
        }
    }

    private val pickVision = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (ModelPickerActivity.isNone(r.data)) {
            Prefs.visionModel = null
            render()
            Ui.announce(window.decorView, str(R.string.vision_cleared))
        } else ModelPickerActivity.result(r.data)?.let {
            Prefs.visionModel = it
            render()
            Ui.announce(window.decorView, str(R.string.model_selected, Providers.label(it)))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        screenTitle(R.string.settings)
        advancedOpen = savedInstanceState?.getBoolean("advanced") ?: false
        adapter = rowsPage()
        render()
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("advanced", advancedOpen)
    }

    private fun name(options: List<Pair<String, Int>>, value: String) = str(options.firstOrNull { it.first == value }?.second ?: options[0].second)

    private val languages = listOf("tr" to R.string.lang_turkish, "en" to R.string.lang_english)
    private val feedbacks = listOf("sound" to R.string.feedback_sound, "vibrate" to R.string.feedback_vibrate, "off" to R.string.feedback_off)
    private val themes = listOf("system" to R.string.theme_system, "light" to R.string.theme_light, "dark" to R.string.theme_dark)
    private val sizes = listOf("normal" to R.string.size_normal, "large" to R.string.size_large, "larger" to R.string.size_larger)
    private val levels = listOf("" to R.string.reasoning_default, "low" to R.string.reasoning_low, "medium" to R.string.reasoning_medium, "high" to R.string.reasoning_high)

    private fun render() {
        val r = mutableListOf<Row>()
        r.add(Row.heading("title", l(R.string.settings), 1))

        r.add(Row.heading("h_lang", l(R.string.language)))
        r.add(Row.button("lang", l(R.string.value_line, str(R.string.app_language), name(languages, Text.uiLang(this)))) {
            choose(R.string.app_language, languages, Text.uiLang(this)) { lang ->
                if (lang != Prefs.language) {
                    Prefs.language = lang
                    AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(lang))
                }
            }
        })

        r.add(Row.heading("h_prov", l(R.string.providers_and_models)))
        r.add(Row.button("providers", l(R.string.providers)) { startActivity(Intent(this, ProvidersActivity::class.java)) })
        r.add(Row.button("default", t(Prefs.defaultModel?.let { str(R.string.default_model_is, Providers.label(it)) } ?: str(R.string.default_model_none))) {
            pickDefault.launch(ModelPickerActivity.intent(this, str(R.string.default_model), false))
        })
        r.add(Row.button("vision", t(Prefs.visionModel?.let { str(R.string.vision_model_is, Providers.label(it)) } ?: str(R.string.vision_model_none))) {
            pickVision.launch(ModelPickerActivity.intent(this, str(R.string.vision_model), true))
        })
        r.add(Row.small("vision_note", l(R.string.vision_model_note)))
        r.add(Row.button("fallback", l(R.string.fallback_order)) { startActivity(Intent(this, FallbackActivity::class.java)) })
        r.add(Row.switch("use_fallback", l(R.string.use_fallback), Prefs.useFallback) { Prefs.useFallback = it })
        r.add(Row.switch("ask_paid", l(R.string.ask_before_paid), Prefs.askBeforePaid) { Prefs.askBeforePaid = it })

        r.add(Row.heading("h_prof", l(R.string.instruction_profiles)))
        r.add(Row.small("prof_note", l(R.string.instructions_note)))
        r.add(Row.button("profiles", t(Prefs.profile(Prefs.defaultProfile)?.let { str(R.string.default_profile_is, it.name) } ?: str(R.string.default_profile_none))) {
            startActivity(Intent(this, ProfilesActivity::class.java))
        })

        r.add(Row.heading("h_rep", l(R.string.replies)))
        r.add(Row.small("rep_note", l(R.string.reply_done_note)))
        r.add(Row.button("feedback", l(R.string.value_line, str(R.string.while_writing), name(feedbacks, Prefs.writingFeedback))) {
            choose(R.string.while_writing, feedbacks, Prefs.writingFeedback) { Prefs.writingFeedback = it; render() }
        })
        r.add(Row.switch("notify", l(R.string.notify_when_done), Prefs.notifyDone) { Prefs.notifyDone = it })

        r.add(Row.heading("h_look", l(R.string.appearance)))
        r.add(Row.button("theme", l(R.string.value_line, str(R.string.theme), name(themes, Prefs.theme))) {
            choose(R.string.theme, themes, Prefs.theme) { Prefs.theme = it; App.applyTheme(); render() }
        })
        r.add(Row.button("size", l(R.string.value_line, str(R.string.text_size), name(sizes, Prefs.textSize))) {
            choose(R.string.text_size, sizes, Prefs.textSize) { Prefs.textSize = it; recreate() }
        })

        r.add(Row.expand("advanced", l(R.string.advanced), advancedOpen) {
            advancedOpen = !advancedOpen
            render()
            if (Build.VERSION.SDK_INT < 30) Ui.announce(window.decorView, str(if (advancedOpen) R.string.state_expanded else R.string.state_collapsed))
        })
        if (advancedOpen) {
            r.add(Row.small("adv_note", l(R.string.advanced_note)))
            r.add(Row.button("temp", l(R.string.value_line, str(R.string.temperature), Prefs.temperature.ifEmpty { str(R.string.reasoning_default) })) {
                askNumber(R.string.temperature, R.string.temperature_hint, Prefs.temperature, true) { v ->
                    val d = v.replace(',', '.').toDoubleOrNull()
                    if (v.isNotEmpty() && (d == null || d < 0 || d > 2)) { Ui.announce(window.decorView, str(R.string.temperature_invalid)); false }
                    else { Prefs.temperature = v.replace(',', '.'); true }
                }
            })
            r.add(Row.button("max", l(R.string.value_line, str(R.string.max_tokens), Prefs.maxTokens.ifEmpty { str(R.string.reasoning_default) })) {
                askNumber(R.string.max_tokens, R.string.max_tokens_hint, Prefs.maxTokens, false) { v ->
                    if (v.isNotEmpty() && (v.toIntOrNull() ?: 0) <= 0) { Ui.announce(window.decorView, str(R.string.max_tokens_invalid)); false }
                    else { Prefs.maxTokens = v; true }
                }
            })
            r.add(Row.button("reasoning", l(R.string.value_line, str(R.string.reasoning), name(levels, Prefs.reasoning))) {
                choose(R.string.reasoning, levels, Prefs.reasoning) { Prefs.reasoning = it; render() }
            })
            r.add(Row.small("reasoning_note", l(R.string.reasoning_note)))
            r.add(Row.button("reset_adv", l(R.string.reset_advanced)) {
                Prefs.temperature = ""; Prefs.maxTokens = ""; Prefs.reasoning = ""
                render()
                Ui.announce(window.decorView, str(R.string.advanced_reset_done))
            })
        }

        r.add(Row.heading("h_backup", l(R.string.backup)))
        r.add(Row.button("backup", l(R.string.backup_and_restore)) { startActivity(Intent(this, BackupActivity::class.java)) })

        r.add(Row.heading("h_upd", l(R.string.updates)))
        r.add(Row.small("upd_note", l(R.string.update_note)))
        r.add(Row.button("update", l(R.string.check_update)) { checkUpdate() })

        r.add(Row.heading("h_data", l(R.string.data)))
        r.add(Row.button("delete_all", l(R.string.delete_all_chats)) {
            Ui.confirm(this, str(R.string.delete_all_chats_q), str(R.string.cannot_undo), str(R.string.delete)) {
                ChatStore.deleteAll()
                Ui.announce(window.decorView, str(R.string.all_chats_deleted))
            }
        })
        // Plain text, not a button: the version number from the build file.
        r.add(Row.text("version", l(R.string.version_line, BuildConfig.VERSION_NAME)))
        adapter.submitList(r)
    }

    /** A window with one option per line; the current one is checked. */
    private fun choose(title: Int, options: List<Pair<String, Int>>, current: String, onPick: (String) -> Unit) {
        val index = options.indexOfFirst { it.first == current }.coerceAtLeast(0)
        Ui.dialog(this).setTitle(l(title))
            .setSingleChoiceItems(Ui.items(this, options.map { it.second }), index) { d, w ->
                d.dismiss()
                val v = options[w].first
                onPick(v)
                render()
                Ui.announce(window.decorView, str(R.string.value_line, str(title), str(options[w].second)))
            }
            .setNegativeButton(l(R.string.cancel), null).show()
    }

    private fun askNumber(title: Int, hint: Int, value: String, decimal: Boolean, accept: (String) -> Boolean) {
        val box = Ui.input(this, str(hint), false).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or if (decimal) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0
            setText(value)
            setSelection(value.length)
        }
        val wrap = Ui.vertical(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(Ui.labelFor(this@SettingsActivity, str(title), box))
            addView(box)
            addView(Ui.text(this@SettingsActivity, str(R.string.empty_is_default), 14f))
        }
        Ui.dialog(this).setTitle(l(title)).setView(wrap)
            .setPositiveButton(l(R.string.save)) { _, _ ->
                if (accept(box.text.toString().trim())) {
                    render()
                    Ui.announce(window.decorView, str(R.string.saved))
                }
            }
            .setNegativeButton(l(R.string.cancel), null).show()
    }

    private fun checkUpdate() {
        Ui.announce(window.decorView, str(R.string.checking_update))
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) { try { Api.latestRelease() } catch (e: Exception) { null } }
            when {
                r == null || r.version.isEmpty() -> Ui.dialog(this@SettingsActivity).setTitle(l(R.string.updates)).setMessage(l(R.string.update_failed))
                    .setPositiveButton(l(R.string.close), null).show()
                Api.newer(r.version, BuildConfig.VERSION_NAME) -> Ui.dialog(this@SettingsActivity).setTitle(l(R.string.updates))
                    .setMessage(t(str(R.string.update_available, r.version, BuildConfig.VERSION_NAME)))
                    .setPositiveButton(l(R.string.download_update)) { _, _ ->
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.apkUrl ?: r.pageUrl)))
                        } catch (e: Exception) {
                            Ui.toast(this@SettingsActivity, str(R.string.no_browser))
                        }
                    }
                    .setNegativeButton(l(R.string.close), null).show()
                else -> Ui.dialog(this@SettingsActivity).setTitle(l(R.string.updates))
                    .setMessage(t(str(R.string.up_to_date, BuildConfig.VERSION_NAME)))
                    .setPositiveButton(l(R.string.close), null).show()
            }
        }
    }
}
