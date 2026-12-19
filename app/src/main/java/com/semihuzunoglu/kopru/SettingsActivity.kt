package com.semihuzunoglu.kopru

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SettingsActivity : BaseActivity() {
    private lateinit var body: LinearLayout
    private lateinit var defaultButton: MaterialButton
    private lateinit var visionButton: MaterialButton
    private var backupText = ""

    private val pickDefault = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        ModelPickerActivity.result(r.data)?.let {
            Prefs.defaultModel = it
            updateButtons()
            Ui.announce(body, str(R.string.model_selected, Providers.label(it)))
        }
    }

    private val pickVision = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (ModelPickerActivity.isNone(r.data)) {
            Prefs.visionModel = null
            updateButtons()
            Ui.announce(body, str(R.string.vision_cleared))
        } else ModelPickerActivity.result(r.data)?.let {
            Prefs.visionModel = it
            updateButtons()
            Ui.announce(body, str(R.string.model_selected, Providers.label(it)))
        }
    }

    private val saveBackup = registerForActivityResult(SaveFileContract()) { uri -> if (uri != null) writeBackup(uri) }

    private val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) readBackup(uri) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        screenTitle(R.string.settings)
        body = scrollPage().second
        build()
    }

    override fun onResume() {
        super.onResume()
        updateButtons()
    }

    private fun section(id: Int) {
        body.addView(Ui.spacer(this, 8))
        body.addView(Ui.heading(this, str(id), 2))
    }

    private fun radios(label: Int, options: List<Pair<String, Int>>, current: String, onPick: (String) -> Unit) {
        body.addView(Ui.text(this, str(label), 15f))
        val g = RadioGroup(this)
        g.contentDescription = l(label)
        options.forEach { (value, textId) ->
            g.addView(RadioButton(this).apply {
                id = View.generateViewId()
                text = l(textId)
                minHeight = dp(48)
                tag = value
                isChecked = value == current
            })
        }
        g.setOnCheckedChangeListener { group, checkedId ->
            val v = group.findViewById<RadioButton>(checkedId)?.tag as? String ?: return@setOnCheckedChangeListener
            onPick(v)
        }
        body.addView(g)
    }

    private fun switch(textId: Int, value: Boolean, onChange: (Boolean) -> Unit) {
        body.addView(MaterialSwitch(this).apply {
            text = l(textId)
            minHeight = dp(48)
            isChecked = value
            setOnCheckedChangeListener { _, on -> onChange(on) }
        })
    }

    private fun build() {
        pageHeading(body, R.string.settings)

        section(R.string.language)
        radios(R.string.app_language, listOf("tr" to R.string.lang_turkish, "en" to R.string.lang_english), Text.uiLang(this)) { lang ->
            if (lang != Prefs.language) {
                Prefs.language = lang
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(lang))
            }
        }

        section(R.string.providers_and_models)
        body.addView(Ui.button(this, str(R.string.providers)) { startActivity(Intent(this, ProvidersActivity::class.java)) })
        defaultButton = Ui.button(this, "") {
            pickDefault.launch(ModelPickerActivity.intent(this, str(R.string.default_model), false))
        }
        body.addView(defaultButton)
        visionButton = Ui.button(this, "") {
            pickVision.launch(ModelPickerActivity.intent(this, str(R.string.vision_model), true))
        }
        body.addView(visionButton)
        body.addView(Ui.text(this, str(R.string.vision_model_note), 14f))
        body.addView(Ui.button(this, str(R.string.fallback_order)) { startActivity(Intent(this, FallbackActivity::class.java)) })
        switch(R.string.use_fallback, Prefs.useFallback) { Prefs.useFallback = it }

        section(R.string.my_instructions)
        body.addView(Ui.text(this, str(R.string.instructions_note), 14f))
        val box = Ui.input(this, str(R.string.instructions_hint), true).apply {
            setText(Prefs.instructions)
            minLines = 3
            maxLines = 10
        }
        body.addView(Ui.labelFor(this, str(R.string.my_instructions), box))
        body.addView(box)
        body.addView(Ui.button(this, str(R.string.save_instructions)) {
            Prefs.instructions = box.text.toString().trim()
            Ui.announce(box, str(if (Prefs.instructions.isEmpty()) R.string.instructions_cleared else R.string.instructions_saved))
        })

        section(R.string.replies)
        switch(R.string.auto_read, Prefs.autoRead) { Prefs.autoRead = it }
        radios(R.string.while_writing, listOf(
            "sound" to R.string.feedback_sound, "vibrate" to R.string.feedback_vibrate, "off" to R.string.feedback_off
        ), Prefs.writingFeedback) { Prefs.writingFeedback = it }

        section(R.string.appearance)
        radios(R.string.theme, listOf(
            "system" to R.string.theme_system, "light" to R.string.theme_light, "dark" to R.string.theme_dark
        ), Prefs.theme) {
            Prefs.theme = it
            App.applyTheme()
        }
        radios(R.string.text_size, listOf(
            "normal" to R.string.size_normal, "large" to R.string.size_large, "larger" to R.string.size_larger
        ), Prefs.textSize) {
            Prefs.textSize = it
            recreate()
        }

        section(R.string.backup)
        body.addView(Ui.text(this, str(R.string.backup_note), 14f))
        body.addView(Ui.button(this, str(R.string.create_backup)) { askBackupPassword() })
        body.addView(Ui.button(this, str(R.string.restore_backup)) { openBackup.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*")) })

        section(R.string.data)
        body.addView(Ui.button(this, str(R.string.delete_all_chats)) {
            Ui.confirm(this, str(R.string.delete_all_chats_q), str(R.string.cannot_undo), str(R.string.delete)) {
                ChatStore.deleteAll()
                Ui.announce(body, str(R.string.all_chats_deleted))
            }
        })

        body.addView(Ui.spacer(this, 24))
        // Plain text, not a button: the version number from the build file.
        body.addView(Ui.text(this, str(R.string.version_line, BuildConfig.VERSION_NAME), 15f))
        updateButtons()
    }

    private fun updateButtons() {
        if (!::defaultButton.isInitialized) return
        Ui.setLabel(defaultButton, Prefs.defaultModel?.let { str(R.string.default_model_is, Providers.label(it)) } ?: str(R.string.default_model_none))
        Ui.setLabel(visionButton, Prefs.visionModel?.let { str(R.string.vision_model_is, Providers.label(it)) } ?: str(R.string.vision_model_none))
    }

    private fun askBackupPassword() {
        val box = Ui.input(this, str(R.string.backup_password_hint), false).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val wrap = Ui.vertical(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(Ui.text(this@SettingsActivity, str(R.string.backup_password_note), 14f))
            addView(Ui.labelFor(this@SettingsActivity, str(R.string.backup_password), box))
            addView(box)
        }
        Ui.dialog(this).setTitle(l(R.string.create_backup)).setView(wrap)
            .setPositiveButton(l(R.string.continue_)) { _, _ ->
                val pw = box.text.toString()
                Ui.announce(body, str(R.string.preparing_backup))
                Generator.io {
                    backupText = Backup.create(pw.ifEmpty { null })
                    Generator.post {
                        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                        saveBackup.launch("kopru-yedek-$date.json".let { if (Text.uiLang(this) == "en") "kopru-backup-$date.json" else it })
                    }
                }
            }
            .setNegativeButton(l(R.string.cancel), null).show()
    }

    private fun writeBackup(uri: Uri) {
        try {
            contentResolver.openOutputStream(uri, "wt")?.use { it.write(backupText.toByteArray(Charsets.UTF_8)) }
            Ui.announce(body, str(R.string.backup_saved))
        } catch (e: Exception) {
            Ui.toast(this, str(R.string.file_not_saved))
        }
        backupText = ""
    }

    private fun readBackup(uri: Uri) {
        val text = try { contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } } catch (e: Exception) { null }
        val parsed = text?.let { Backup.parse(it) }
        if (parsed == null) {
            Ui.dialog(this).setTitle(l(R.string.restore_backup)).setMessage(l(R.string.backup_invalid))
                .setPositiveButton(l(R.string.close), null).show()
            return
        }
        if (!parsed.hasKeys) {
            confirmRestore(parsed, null)
            return
        }
        val box = Ui.input(this, str(R.string.backup_password_hint), false).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val wrap = Ui.vertical(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(Ui.text(this@SettingsActivity, str(R.string.restore_password_note), 14f))
            addView(Ui.labelFor(this@SettingsActivity, str(R.string.backup_password), box))
            addView(box)
        }
        Ui.dialog(this).setTitle(l(R.string.restore_backup)).setView(wrap)
            .setPositiveButton(l(R.string.restore)) { _, _ -> confirmRestore(parsed, box.text.toString()) }
            .setNegativeButton(l(R.string.cancel), null).show()
    }

    private fun confirmRestore(parsed: Backup.Parsed, pw: String?) {
        if (!Backup.restore(parsed, pw)) {
            Ui.dialog(this).setTitle(l(R.string.restore_backup)).setMessage(l(R.string.wrong_password))
                .setPositiveButton(l(R.string.close), null).show()
            return
        }
        App.applyTheme()
        Ui.toast(this, str(R.string.backup_restored))
        val lang = Prefs.language
        if (lang.isNotEmpty() && lang != Text.locale(resources.configuration.locales[0].language).language) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(lang))
        } else recreate()
    }
}
