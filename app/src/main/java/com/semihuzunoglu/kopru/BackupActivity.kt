package com.semihuzunoglu.kopru

import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Making and restoring the backup file. Encryption and file work run in the background. */
class BackupActivity : BaseActivity() {
    private var backupText = ""
    private var busy = false

    private val saveBackup = registerForActivityResult(SaveFileContract()) { uri -> if (uri != null) writeBackup(uri) }
    private val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) readBackup(uri) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val b = page("Yedekle ve geri yükle")
        b.addV(makeText("Yedek dosyası ayarları, talimat profillerini, sağlayıcı adreslerini ve sohbetleri içerir. Sohbetlere eklenen dosyaların kendisi yedeğe girmez; geri yüklenen sohbetlerde bu dosyaların adı görünür ama içeriği gönderilemez.", 15f), 12)
        b.addV(makeButton("Yedek dosyası oluştur") { askPassword() }, 12)
        b.addV(makeButton("Yedekten geri yükle") {
            try {
                openBackup.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*"))
            } catch (e: Exception) {
                say("Dosya seçme ekranı açılamadı.")
            }
        })
    }

    private fun passwordBox(note: String): Pair<EditText, LinearLayout> {
        val box = makeInput("Parola")
        box.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        val wrap = LinearLayout(this)
        wrap.orientation = LinearLayout.VERTICAL
        wrap.setPadding(dp(20), dp(8), dp(20), 0)
        wrap.addView(makeText(note, 15f))
        wrap.addV(box, 8)
        return box to wrap
    }

    private fun askPassword() {
        if (busy) return
        val (box, wrap) = passwordBox(
            "Bir parola yazarsanız yedeğin tamamı, API anahtarlarınızla birlikte bu parolayla şifrelenir ve parola olmadan açılamaz. " +
                "Parolayı unutursanız yedek açılamaz. Boş bırakırsanız yedek şifresiz olur ve API anahtarları yedeğe girmez."
        )
        AlertDialog.Builder(this).setTitle("Yedek dosyası oluştur").setView(wrap)
            .setPositiveButton("Devam et") { _, _ ->
                val pw = box.text.toString()
                busy = true
                say("Yedek hazırlanıyor.")
                val snapshot = Backup.snapshot()
                Bg.run {
                    val text = try { Backup.create(pw.ifEmpty { null }, snapshot) } catch (e: Exception) { null }
                    Bg.ui {
                        busy = false
                        if (isDestroyed) return@ui
                        if (text == null) {
                            info("Yedek", "Yedek hazırlanamadı.")
                            return@ui
                        }
                        backupText = text
                        val date = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
                        saveBackup.launch("kopru-yedek-$date.json")
                    }
                }
            }
            .setNegativeButton("Vazgeç", null).show()
    }

    private fun writeBackup(uri: Uri) {
        val text = backupText
        backupText = ""
        Bg.run {
            val ok = try {
                contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null
            } catch (e: Exception) {
                false
            }
            Bg.ui { say(if (ok) "Yedek dosyası kaydedildi." else "Dosya kaydedilemedi.") }
        }
    }

    private fun readBackup(uri: Uri) {
        Bg.run {
            val text = try { contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } } catch (e: Exception) { null }
            val parsed = text?.let { Backup.parse(it) }
            Bg.ui {
                if (isDestroyed) return@ui
                if (parsed == null || parsed.tooNew) {
                    info(
                        "Yedekten geri yükle",
                        if (parsed == null) "Bu dosya bir Köprü yedeği değil ya da bozuk."
                        else "Bu yedek Köprü'nün daha yeni bir sürümüyle oluşturulmuş. Önce uygulamayı güncelleyin."
                    )
                    return@ui
                }
                if (!parsed.needsPassword) {
                    chooseMode(parsed, null)
                    return@ui
                }
                val (box, wrap) = passwordBox(
                    if (parsed.encrypted) "Bu yedek parolayla şifrelenmiş. Yedeği oluştururken yazdığınız parolayı girin."
                    else "Bu eski yedekte şifreli API anahtarları var. Yedeği oluştururken yazdığınız parolayı girin. Boş bırakırsanız anahtarlar dışındaki her şey geri yüklenir."
                )
                AlertDialog.Builder(this).setTitle("Yedekten geri yükle").setView(wrap)
                    .setPositiveButton("Devam et") { _, _ -> chooseMode(parsed, box.text.toString()) }
                    .setNegativeButton("Vazgeç", null).show()
            }
        }
    }

    /** Merge keeps what is on the phone and adds what is missing; replace takes the backup as it is. */
    private fun chooseMode(parsed: Backup.Parsed, pw: String?) {
        val items = listOf(
            "Birleştir: telefondaki sohbetler ve ayarlar kalır, yedekteki sohbetler ve eksik olanlar eklenir",
            "Değiştir: telefondaki sohbetler silinir, yedekteki sohbetler ve ayarlar yüklenir"
        )
        choose("Yedek nasıl geri yüklensin?", items) { w ->
            if (w == 1) {
                confirm("Telefondaki bütün sohbetler silinip yedektekiler yüklensin mi?", "Bu işlem geri alınamaz.", "Geri yükle") { restore(parsed, pw, false) }
            } else restore(parsed, pw, true)
        }
    }

    private fun restore(parsed: Backup.Parsed, pw: String?, merge: Boolean) {
        if (busy) return
        busy = true
        say("Yedek geri yükleniyor.")
        Bg.run {
            val content = Backup.open(parsed, pw)
            val ok = content != null && Backup.applySettings(parsed, content, pw, merge)
            // Merging keeps the phone's own copy of a chat that is in both places.
            val chats = if (ok) Backup.chats(content!!).filter { !merge || ChatStore.get(it.id) == null } else emptyList()
            Bg.ui {
                busy = false
                if (!ok) {
                    info("Yedekten geri yükle", "Parola yanlış. Hiçbir şey değiştirilmedi.")
                    return@ui
                }
                if (!merge) {
                    if (Generator.runningChat != null) Generator.stop()
                    ChatStore.deleteAll()
                }
                ChatStore.putAll(chats)
                App.applyTheme()
                say("Yedek geri yüklendi.")
            }
        }
    }
}
