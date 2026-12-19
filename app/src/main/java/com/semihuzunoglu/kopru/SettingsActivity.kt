package com.semihuzunoglu.kopru

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.widget.Button
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat

/**
 * Settings on one page. A button shows its current value; choosing a new value changes only
 * that button's text, so the screen reader's focus stays where it was.
 */
class SettingsActivity : BaseActivity() {
    private lateinit var defaultBtn: Button
    private lateinit var visionBtn: Button
    private lateinit var profileBtn: Button
    private lateinit var notifySwitch: SwitchCompat

    private val pickDefault = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        ModelPickerActivity.result(r.data)?.let {
            Prefs.defaultModel = it
            showModels()
            defaultBtn.announce("Varsayılan model: " + Providers.label(it))
        }
    }

    private val pickVision = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (ModelPickerActivity.isNone(r.data)) {
            Prefs.visionModel = null
            showModels()
            visionBtn.announce("Ayrı görsel modeli kaldırıldı.")
        } else ModelPickerActivity.result(r.data)?.let {
            Prefs.visionModel = it
            showModels()
            visionBtn.announce("Görsel ve belge modeli: " + Providers.label(it))
        }
    }

    private val notifyPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) {
            Prefs.notifyDone = false
            notifySwitch.isChecked = false
            info("Bildirim izni verilmedi", "Bildirim gönderebilmem için telefonun ayarlarından Köprü'ye bildirim izni vermeniz gerekiyor.")
        }
    }

    private val themes = listOf("system" to "Telefonla aynı", "light" to "Açık", "dark" to "Koyu")
    private val sizes = listOf("normal" to "Normal", "large" to "Büyük", "larger" to "Daha büyük")
    private val feedbacks = listOf("sound" to "Hafif ses çal", "vibrate" to "Hafif titret", "off" to "Sessiz")
    private val levels = listOf("" to "Modelin varsayılanı", "low" to "Düşük", "medium" to "Orta", "high" to "Yüksek")

    private fun name(options: List<Pair<String, String>>, v: String) = (options.firstOrNull { it.first == v } ?: options[0]).second

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val b = page("Ayarlar")

        b.addV(makeHeading("Sağlayıcılar ve modeller"), 20)
        b.addV(makeButton("Sağlayıcılar") { startActivity(Intent(this, ProvidersActivity::class.java)) })
        defaultBtn = makeButton("") { pickDefault.launch(ModelPickerActivity.intent(this, "Varsayılan model", false)) }
        b.addV(defaultBtn)
        visionBtn = makeButton("") { pickVision.launch(ModelPickerActivity.intent(this, "Görsel ve belge modeli", true)) }
        b.addV(visionBtn)
        b.addV(makeText("Resim ya da PDF gönderdiğinizde bu model kullanılır. Seçmezseniz sohbetin kendi modeli kullanılır.", 15f))
        b.addV(makeButton("Yedek model sırası") { startActivity(Intent(this, FallbackActivity::class.java)) })
        b.addV(switch("Model yanıt vermezse sıradakine geç", Prefs.useFallback) { Prefs.useFallback = it })
        b.addV(switch("Ücretsiz modelden ücretli olabilecek modele geçmeden önce sor", Prefs.askBeforePaid) { Prefs.askBeforePaid = it })

        b.addV(makeHeading("Talimatlar"), 20)
        b.addV(makeText("Talimat profili, sohbet boyunca modele iletilen metindir, örneğin Kodlama ya da Kısa cevap. Profil seçilmeyen sohbetlerde modele hiçbir talimat gönderilmez.", 15f))
        profileBtn = makeButton("") { startActivity(Intent(this, ProfilesActivity::class.java)) }
        b.addV(profileBtn)

        b.addV(makeHeading("Yanıtlar"), 20)
        b.addV(makeText("Yanıtlar kendiliğinden okunmaz. Yanıt bitince yalnızca \"Yanıt tamamlandı\" denir. Yanıtı listede kendiniz gezersiniz ya da yanıtın seçeneklerindeki Sesli oku ile okutursunuz.", 15f))
        b.addV(valueButton("Yanıt yazılırken", feedbacks, { Prefs.writingFeedback }, { Prefs.writingFeedback = it }))
        notifySwitch = switch("Yanıt bitince bildirim gönder", Prefs.notifyDone) { on ->
            Prefs.notifyDone = on
            if (on && Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        b.addV(notifySwitch)

        b.addV(makeHeading("Görünüm"), 20)
        b.addV(valueButton("Tema", themes, { Prefs.theme }, { Prefs.theme = it; App.applyTheme() }))
        b.addV(valueButton("Yazı boyutu", sizes, { Prefs.textSize }, { Prefs.textSize = it; recreate() }))

        b.addV(makeHeading("Gelişmiş ayarlar"), 20)
        b.addV(makeText("Bu ayarlar bütün sohbetlerde geçerlidir. Boş bırakılan her ayar için modelin kendi varsayılanı kullanılır. Bir model bu ayarlardan birini kabul etmezse Köprü o yanıt için ayarları kullanmadan yeniden dener ve bunu size söyler.", 15f))
        val temp = makeButton("") {}
        temp.setOnClickListener {
            askNumber("Sıcaklık", "0 ile 2 arası, örneğin 0,7", Prefs.temperature, true) { v ->
                val d = v.replace(',', '.').toDoubleOrNull()
                if (v.isNotEmpty() && (d == null || d < 0 || d > 2)) { say("Sıcaklık 0 ile 2 arasında bir sayı olmalı."); false }
                else { Prefs.temperature = v.replace(',', '.'); temp.text = tempLabel(); true }
            }
        }
        temp.text = tempLabel()
        b.addV(temp)
        val max = makeButton("") {}
        max.setOnClickListener {
            askNumber("En fazla yanıt uzunluğu", "Token sayısı, örneğin 4000", Prefs.maxTokens, false) { v ->
                if (v.isNotEmpty() && (v.toIntOrNull() ?: 0) <= 0) { say("Yanıt uzunluğu sıfırdan büyük bir tam sayı olmalı."); false }
                else { Prefs.maxTokens = v; max.text = maxLabel(); true }
            }
        }
        max.text = maxLabel()
        b.addV(max)
        val reasoning = valueButton("Düşünme seviyesi", levels, { Prefs.reasoning }, { Prefs.reasoning = it })
        b.addV(reasoning)
        b.addV(makeText("Düşünme seviyesi; Claude, Gemini, ChatGPT, Grok, Groq, Cerebras ve OpenRouter'daki düşünen modellerde kullanılır. Seviye arttıkça yanıt gecikir ve daha çok token harcanır.", 15f))
        b.addV(makeButton("Gelişmiş ayarları varsayılana döndür") {
            Prefs.temperature = ""; Prefs.maxTokens = ""; Prefs.reasoning = ""
            temp.text = tempLabel()
            max.text = maxLabel()
            reasoning.text = "Düşünme seviyesi: " + name(levels, "")
            temp.announce("Gelişmiş ayarlar varsayılana döndü.")
        })

        b.addV(makeHeading("Yedek"), 20)
        b.addV(makeButton("Yedekle ve geri yükle") { startActivity(Intent(this, BackupActivity::class.java)) })

        b.addV(makeHeading("Güncelleme"), 20)
        b.addV(makeText("Bu düğmeye bastığınızda Köprü, GitHub'daki sürüm sayfasına bakıp yeni bir sürüm olup olmadığını denetler. Kendiliğinden hiçbir zaman denetlemez.", 15f))
        b.addV(makeButton("Yeni sürümü denetle") { checkUpdate() })

        b.addV(makeHeading("Veriler"), 20)
        b.addV(makeButton("Tüm sohbetleri sil") {
            confirm("Tüm sohbetler silinsin mi?", "Bu işlem geri alınamaz.", "Sil") {
                if (Generator.runningChat != null) Generator.stop()
                ChatStore.deleteAll()
                say("Tüm sohbetler silindi.")
            }
        })
        // Plain text, not a button.
        b.addV(makeText("Sürüm " + BuildConfig.VERSION_NAME, 16f), 24)
    }

    override fun onResume() {
        super.onResume()
        showModels()
        profileBtn.text = Prefs.profile(Prefs.defaultProfile)?.let { "Talimat profilleri, varsayılan: " + it.name } ?: "Talimat profilleri, varsayılan yok"
    }

    private fun showModels() {
        defaultBtn.text = Prefs.defaultModel?.let { "Varsayılan model: " + Providers.label(it) } ?: "Varsayılan model: seçilmedi"
        visionBtn.text = Prefs.visionModel?.let { "Görsel ve belge modeli: " + Providers.label(it) } ?: "Görsel ve belge modeli: sohbetin kendi modeli"
    }

    private fun tempLabel() = "Sıcaklık: " + Prefs.temperature.replace('.', ',').ifEmpty { "modelin varsayılanı" }

    private fun maxLabel() = "En fazla yanıt uzunluğu: " + Prefs.maxTokens.ifEmpty { "modelin varsayılanı" }

    private fun switch(label: String, on: Boolean, change: (Boolean) -> Unit): SwitchCompat {
        val s = SwitchCompat(this)
        s.text = label
        s.textSize = ts(17f)
        s.setTextColor(clr(R.color.text))
        s.minHeight = dp(52)
        s.isChecked = on
        s.setOnCheckedChangeListener { _, v -> change(v) }
        return s
    }

    /** A button such as "Tema: Koyu" that opens the list of choices with the current one marked. */
    private fun valueButton(label: String, options: List<Pair<String, String>>, get: () -> String, set: (String) -> Unit): Button {
        val btn = makeButton("$label: " + name(options, get())) {}
        btn.setOnClickListener {
            val cur = options.indexOfFirst { it.first == get() }.coerceAtLeast(0)
            chooseOne(label, options.map { it.second }, cur) { i ->
                set(options[i].first)
                btn.text = "$label: " + options[i].second
                btn.announce("$label: " + options[i].second)
            }
        }
        return btn
    }

    private fun askNumber(title: String, hint: String, value: String, decimal: Boolean, accept: (String) -> Boolean) {
        val type = InputType.TYPE_CLASS_NUMBER or if (decimal) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0
        promptText(title, "$hint. Boş bırakırsanız modelin kendi varsayılanı kullanılır.", value.replace('.', ','), "Kaydet", if (decimal) InputType.TYPE_CLASS_TEXT else type) { v ->
            if (accept(v)) say("Kaydedildi.")
        }
    }

    private fun checkUpdate() {
        say("Yeni sürüm denetleniyor.")
        Bg.run {
            val r = try { Api.latestRelease() } catch (e: Exception) { null }
            Bg.ui {
                if (isDestroyed) return@ui
                when {
                    r == null || r.version.isEmpty() -> info("Güncelleme", "Sürüm bilgisi alınamadı. İnternet bağlantınızı kontrol edip yeniden deneyin.")
                    Api.newer(r.version, BuildConfig.VERSION_NAME) -> AlertDialog.Builder(this).setTitle("Güncelleme")
                        .setMessage(
                            "Yeni sürüm var: ${r.version}. Kullandığınız sürüm ${BuildConfig.VERSION_NAME}.\n\n" +
                                "İndirdiğiniz APK'yı açıp kurabilirsiniz. Yeni APK, telefonunuzdaki sürümle aynı imzayı taşıyorsa ayarlarınız ve sohbetleriniz yerinde kalır. " +
                                "Android uygulamanın yüklenemediğini söylerse imzalar farklıdır: önce Ayarlar'dan yedek alın, eski sürümü kaldırın, yenisini kurup yedeği geri yükleyin."
                        )
                        .setPositiveButton("APK'yı indir") { _, _ ->
                            try {
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.apkUrl ?: r.pageUrl)))
                            } catch (e: Exception) {
                                say("Bağlantıyı açacak bir tarayıcı bulunamadı.")
                            }
                        }
                        .setNegativeButton("Kapat", null).show()
                    else -> info("Güncelleme", "En yeni sürümü kullanıyorsunuz: ${BuildConfig.VERSION_NAME}.")
                }
            }
        }
    }
}
