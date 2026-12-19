package com.semihuzunoglu.kopru

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

/** Something shared from another app: the text and files are read, then the app opens as usual. */
object SharePayload {
    var text: String = ""
    var files: List<Attachment> = emptyList()
    var skipped: List<String> = emptyList()
    var pending = false

    fun take(): Triple<String, List<Attachment>, List<String>>? {
        if (!pending) return null
        pending = false
        val r = Triple(text, files, skipped)
        text = ""; files = emptyList(); skipped = emptyList()
        return r
    }
}

class ShareActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_SHARED = "shared"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = ""
        val text = listOfNotNull(
            intent.getStringExtra(Intent.EXTRA_SUBJECT),
            intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        ).filter { it.isNotBlank() }.distinct().joinToString("\n")
        val uris = mutableListOf<Uri>()
        if (intent.action == Intent.ACTION_SEND) uri(intent)?.let { uris.add(it) }
        if (intent.action == Intent.ACTION_SEND_MULTIPLE) uris.addAll(uriList(intent))
        Thread {
            val files = mutableListOf<Attachment>()
            val skipped = mutableListOf<String>()
            uris.forEach { u ->
                try {
                    val r = Attachments.read(this, u)
                    files.addAll(r.added); skipped.addAll(r.skipped)
                } catch (e: Exception) {
                    skipped.add(Attachments.displayName(this, u))
                }
            }
            runOnUiThread {
                SharePayload.text = text
                SharePayload.files = files
                SharePayload.skipped = skipped
                SharePayload.pending = true
                startActivity(Intent(this, SplashActivity::class.java).putExtra(EXTRA_SHARED, true))
                finish()
            }
        }.start()
    }

    @Suppress("DEPRECATION")
    private fun uri(i: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableExtra(Intent.EXTRA_STREAM)

    @Suppress("DEPRECATION")
    private fun uriList(i: Intent): List<Uri> =
        (if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableArrayListExtra(Intent.EXTRA_STREAM)) ?: emptyList()
}
