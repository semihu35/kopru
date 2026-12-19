package com.semihuzunoglu.kopru

import android.os.Bundle

/**
 * Help, like Accessibility IPTV Player's: a short introduction, then one button per topic.
 * Each topic opens on its own page, so a page never gets long.
 */
class HelpActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val b = page("Yardım")
        val lines = TextActivity.load(this, TextActivity.HELP).lines()
        val intro = mutableListOf<String>()
        val topics = mutableListOf<String>()
        var first = true
        for (raw in lines) {
            val l = raw.trim()
            if (l.startsWith("# ")) {
                if (first) first = false else topics.add(l.substring(2))
                continue
            }
            if (!first && topics.isEmpty()) intro.add(l)
        }
        TextActivity.fill(this, b, intro)
        b.addV(makeHeading("Yardım konuları"), 20)
        if (topics.isEmpty()) b.addV(makeText("Yardım metni yüklenemedi.", 16f), 8)
        topics.forEach { t ->
            b.addV(makeButton(t) { startActivity(TextActivity.intent(this, TextActivity.HELP, t)) }, 8)
        }
    }
}
