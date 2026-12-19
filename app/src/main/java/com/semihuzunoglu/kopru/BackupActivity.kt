package com.semihuzunoglu.kopru

import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Creating and restoring the backup file. Encryption and file work run in the background. */
class BackupActivity : BaseActivity() {
    private lateinit var adapter: RowsAdapter
    private var backupText = ""
    private var busy = false

    private val saveBackup = registerForActivityResult(SaveFileContract()) { uri -> if (uri != null) writeBackup(uri) }
    private val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) readBackup(uri) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        screenTitle(R.string.backup_and_restore)
        adapter = rowsPage()
        adapter.submitList(
            listOf(
                Row.heading("title", l(R.string.backup_and_restore), 1),
                Row.text("note", l(R.string.backup_note)),
                Row.button("create", l(R.string.create_backup)) { askPassword() },
                Row.button("restore", l(R.string.restore_backup)) {
                    openBackup.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*"))
                },
            )
        )
    }

    private fun root(): View = window.decorView

    private fun passwordBox(note: Int): Pair<android.widget.EditText, View> {
        val box = Ui.input(this, str(R.string.backup_password_hint), false).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val wrap = Ui.vertical(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(Ui.text(this@BackupActivity, str(note), 14f))
            addView(Ui.labelFor(this@BackupActivity, str(R.string.backup_password), box))
            addView(box)
        }
        return box to wrap
    }

    private fun askPassword() {
        if (busy) return
        val (box, wrap) = passwordBox(R.string.backup_password_note)
        Ui.dialog(this).setTitle(l(R.string.create_backup)).setView(wrap)
            .setPositiveButton(l(R.string.continue_)) { _, _ ->
                val pw = box.text.toString()
                busy = true
                Ui.announce(root(), str(R.string.preparing_backup))
                lifecycleScope.launch {
                    backupText = withContext(Dispatchers.IO) { Backup.create(pw.ifEmpty { null }) }
                    busy = false
                    val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                    saveBackup.launch(if (Text.uiLang(this@BackupActivity) == "en") "kopru-backup-$date.json" else "kopru-yedek-$date.json")
                }
            }
            .setNegativeButton(l(R.string.cancel), null).show()
    }

    private fun writeBackup(uri: Uri) {
        val text = backupText
        backupText = ""
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                    true
                } catch (e: Exception) { false }
            }
            if (ok) Ui.announce(root(), str(R.string.backup_saved)) else Ui.toast(this@BackupActivity, str(R.string.file_not_saved))
        }
    }

    private fun readBackup(uri: Uri) {
        lifecycleScope.launch {
            val parsed = withContext(Dispatchers.IO) {
                val text = try { contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } } catch (e: Exception) { null }
                text?.let { Backup.parse(it) }
            }
            if (parsed == null || parsed.tooNew) {
                Ui.dialog(this@BackupActivity).setTitle(l(R.string.restore_backup))
                    .setMessage(l(if (parsed == null) R.string.backup_invalid else R.string.backup_too_new))
                    .setPositiveButton(l(R.string.close), null).show()
                return@launch
            }
            if (!parsed.needsPassword) {
                chooseMode(parsed, null)
                return@launch
            }
            val (box, wrap) = passwordBox(if (parsed.encrypted) R.string.restore_password_needed else R.string.restore_password_note)
            Ui.dialog(this@BackupActivity).setTitle(l(R.string.restore_backup)).setView(wrap)
                .setPositiveButton(l(R.string.continue_)) { _, _ -> chooseMode(parsed, box.text.toString()) }
                .setNegativeButton(l(R.string.cancel), null).show()
        }
    }

    /** Merge keeps the chats on this phone; replace removes them first. */
    private fun chooseMode(parsed: Backup.Parsed, pw: String?) {
        val items = listOf(R.string.restore_merge, R.string.restore_replace)
        Ui.dialog(this).setTitle(l(R.string.restore_how))
            .setItems(Ui.items(this, items)) { _, w ->
                if (items[w] == R.string.restore_replace) {
                    Ui.confirm(this, str(R.string.restore_replace_q), str(R.string.cannot_undo), str(R.string.restore)) { restore(parsed, pw, false) }
                } else restore(parsed, pw, true)
            }
            .setNegativeButton(l(R.string.cancel), null).show()
    }

    private fun restore(parsed: Backup.Parsed, pw: String?, merge: Boolean) {
        if (busy) return
        busy = true
        Ui.announce(root(), str(R.string.restoring))
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { Backup.restore(parsed, pw, merge) }
            busy = false
            if (!ok) {
                Ui.dialog(this@BackupActivity).setTitle(l(R.string.restore_backup)).setMessage(l(R.string.wrong_password))
                    .setPositiveButton(l(R.string.close), null).show()
                return@launch
            }
            App.applyTheme()
            Ui.toast(this@BackupActivity, str(R.string.backup_restored))
            val lang = Prefs.language
            if (lang.isNotEmpty() && lang != resources.configuration.locales[0].language) {
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(lang))
            }
        }
    }
}
