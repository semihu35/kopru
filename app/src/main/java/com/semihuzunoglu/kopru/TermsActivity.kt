package com.semihuzunoglu.kopru

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.widget.LinearLayout
import android.widget.TextView

/**
 * EVREN's terms of use. EVREN refuses every request until its terms are accepted once with the
 * API key itself; accepting on the website does not count. This page shows the current terms,
 * each heading, paragraph and item on its own line, with Kabul et and Vazgeç at the end.
 * Nothing is sent unless the user presses Kabul et.
 */
class TermsActivity : BaseActivity() {
    companion object {
        private const val EXTRA_PROVIDER = "provider"

        fun intent(c: Context, providerId: String): Intent =
            Intent(c, TermsActivity::class.java).putExtra(EXTRA_PROVIDER, providerId)

        /** True for the error that this page solves. */
        fun needed(e: ApiException?) = e?.kind == ErrKind.TERMS
    }

    private lateinit var p: ProviderDef
    private lateinit var status: TextView
    private lateinit var body: LinearLayout
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val found = Providers.get(intent.getStringExtra(EXTRA_PROVIDER) ?: "")
        if (found == null) {
            finish()
            return
        }
        p = found
        val b = page(p.name + " kullanım koşulları")
        b.addV(makeText(
            p.name + ", API anahtarınızla istek gönderebilmeniz için kullanım koşullarını bir kez de bu anahtarla onaylamanızı istiyor. " +
                "Sitede verdiğiniz onay bunun yerine geçmiyor. Koşulları okuyup sayfanın sonundaki Kabul et düğmesine basın. " +
                "Kabul ettikten sonra Köprü yaptığınız işlemi yeniden dener. Vazgeç derseniz hiçbir şey gönderilmez.", 15f
        ), 12)
        status = makeText("", 15f)
        b.addV(status, 12)
        body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        b.addV(body, 4)
        load()
    }

    private fun load() {
        body.removeAllViews()
        status.text = "Koşullar yükleniyor."
        status.announce("Koşullar yükleniyor.")
        val target = p
        Bg.run {
            var terms: Api.Terms? = null
            var err: ApiException? = null
            try {
                terms = Api.termsText(target)
            } catch (e: ApiException) {
                err = e
            } catch (e: Exception) {
                err = ApiException(ErrKind.UNKNOWN, 0, e.toString())
            }
            Bg.ui {
                if (isDestroyed) return@ui
                val t = terms
                if (t != null) show(t) else failed("Koşullar alınamadı. " + Errors.message(err!!))
            }
        }
    }

    private fun show(t: Api.Terms) {
        status.text = "Koşulların sürümü: ${t.version}."
        render(t.content)
        body.addV(makeButton("Kabul et") { accept(t.version) }, 24)
        body.addV(makeButton("Vazgeç") { finish() }, 8)
        status.announce("Koşullar yüklendi. Kabul et ve Vazgeç düğmeleri sayfanın sonunda.")
    }

    private fun failed(msg: String) {
        status.text = msg
        body.removeAllViews()
        body.addV(makeButton("Yeniden dene") { load() }, 12)
        body.addV(makeButton("Vazgeç") { finish() }, 8)
        status.announce(msg)
    }

    /** The terms come as Markdown; each part becomes its own line for the screen reader. */
    private fun render(content: String) {
        Markdown.parse(content).forEach { b ->
            when (b) {
                is Block.Heading -> body.addV(makeHeading(b.text, if (b.level <= 1) 21f else if (b.level == 2) 19f else 17f), 18)
                is Block.Paragraph -> body.addV(makeText(b.text, 16f), 10)
                is Block.Item -> {
                    val bullet = b.marker == "•"
                    val v = makeText(SpannableStringBuilder(if (bullet) "•  " else "${b.marker}  ").append(b.text), 16f)
                    // The bullet sign is not read out; numbers are.
                    if (bullet) v.contentDescription = b.text.toString()
                    v.setPadding(dp(12 + b.depth * 16), 0, 0, 0)
                    body.addV(v, 6)
                }
                is Block.Quote -> body.addV(makeText(b.text, 16f).apply { setTypeface(null, Typeface.ITALIC) }, 10)
                is Block.Code -> body.addV(makeText(b.code, 14f).apply { typeface = Typeface.MONOSPACE }, 10)
                is Block.Table -> body.addV(makeText(Markdown.plainBlock(b), 16f), 10)
            }
        }
    }

    private fun accept(version: Int) {
        if (busy) return
        busy = true
        status.text = "Onay gönderiliyor."
        status.announce("Onay gönderiliyor.")
        val target = p
        Bg.run {
            var err: ApiException? = null
            try {
                Api.acceptTerms(target, version)
            } catch (e: ApiException) {
                err = e
            } catch (e: Exception) {
                err = ApiException(ErrKind.UNKNOWN, 0, e.toString())
            }
            Bg.ui {
                busy = false
                if (isDestroyed) return@ui
                val e = err
                if (e == null) {
                    say("Kullanım koşulları kabul edildi.")
                    setResult(Activity.RESULT_OK)
                    finish()
                } else {
                    val msg = "Onay gönderilemedi. " + if (e.kind == ErrKind.TERMS) "Koşullar değişmiş olabilir. Sayfayı yeniden yükleyip tekrar deneyin." else Errors.message(e)
                    status.text = msg
                    status.announce(msg)
                    focus(status)
                }
            }
        }
    }
}
