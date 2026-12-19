package com.semihuzunoglu.kopru

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

class AttachResult(val added: List<Attachment>, val skipped: List<String>)

object Attachments {
    private const val MAX_TEXT_FILE = 3L * 1024 * 1024
    /** Bigger PDF files are not taken; they would not fit any model and could fill the phone's memory. */
    private const val MAX_PDF = 32L * 1024 * 1024
    private const val MAX_IMAGE_SIDE = 2048

    private val textExt = setOf(
        "txt", "md", "markdown", "csv", "tsv", "json", "xml", "yaml", "yml", "toml", "ini", "cfg", "conf", "properties",
        "log", "html", "htm", "css", "scss", "sass", "less", "js", "mjs", "cjs", "ts", "tsx", "jsx", "vue", "svelte",
        "kt", "kts", "java", "gradle", "groovy", "scala", "c", "h", "cpp", "hpp", "cc", "cs", "go", "rs", "swift", "m",
        "py", "rb", "php", "pl", "lua", "r", "sh", "bash", "zsh", "bat", "cmd", "ps1", "sql", "dart", "ex", "exs", "erl",
        "hs", "clj", "fs", "vb", "asm", "s", "tex", "srt", "vtt", "env", "gitignore", "dockerfile", "makefile", "mk",
        "cmake", "proto", "graphql", "gql", "rst", "adoc", "org", "nvgt", "as", "bas", "pas", "jl", "nim", "zig", "v",
        "sol", "tf", "hcl", "lock", "editorconfig", "svg", "m3u", "m3u8", "rtf"
    )

    private val officeExt = setOf("docx", "odt", "xlsx", "ods", "pptx", "odp")

    fun displayName(c: Context, uri: Uri): String {
        var name: String? = null
        try {
            c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) name = it.getString(0)
            }
        } catch (e: Exception) { }
        return name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "dosya"
    }

    private fun ext(name: String) = name.substringAfterLast('.', "").lowercase()

    private fun newFile(suffix: String) = File(ChatStore.attachDir, UUID.randomUUID().toString() + suffix)

    /** Reads a picked or shared file. Runs off the main thread. */
    fun read(c: Context, uri: Uri): AttachResult {
        val name = displayName(c, uri)
        val mime = c.contentResolver.getType(uri) ?: ""
        val e = ext(name)
        return when {
            mime.startsWith("image/") || e in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif") ->
                image(c, uri, name)?.let { AttachResult(listOf(it), emptyList()) } ?: AttachResult(emptyList(), listOf(name))
            mime == "application/pdf" || e == "pdf" -> pdf(c, uri, name)
            e in officeExt -> c.contentResolver.openInputStream(uri)?.use { office(it, name) }
                ?: AttachResult(emptyList(), listOf(name))
            mime == "application/zip" || mime == "application/x-zip-compressed" || e == "zip" ->
                c.contentResolver.openInputStream(uri)?.use { zip(it) } ?: AttachResult(emptyList(), listOf(name))
            else -> {
                val bytes = c.contentResolver.openInputStream(uri)?.use { readLimited(it, MAX_TEXT_FILE) }
                if (bytes != null && (e in textExt || mime.startsWith("text/") || looksLikeText(bytes))) {
                    AttachResult(listOf(saveText(name, decode(bytes))), emptyList())
                } else AttachResult(emptyList(), listOf(name))
            }
        }
    }

    private fun pdf(c: Context, uri: Uri, name: String): AttachResult {
        val f = newFile(".pdf")
        var ok = false
        try {
            c.contentResolver.openInputStream(uri)?.use { i ->
                f.outputStream().use { o ->
                    val buf = ByteArray(65536)
                    var total = 0L
                    var tooBig = false
                    while (true) {
                        val n = i.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_PDF) { tooBig = true; break }
                        o.write(buf, 0, n)
                    }
                    ok = !tooBig
                }
            }
        } finally {
            if (!ok) f.delete()
        }
        return if (ok) AttachResult(listOf(Attachment(name, "pdf", f.path, "application/pdf", f.length())), emptyList())
        else AttachResult(emptyList(), listOf("$name (32 MB'den büyük)"))
    }

    private fun readLimited(i: InputStream, max: Long): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16384)
        var total = 0L
        while (true) {
            val n = i.read(buf)
            if (n < 0) break
            total += n
            if (total > max) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun looksLikeText(b: ByteArray): Boolean {
        val n = minOf(b.size, 8000)
        if (n == 0) return true
        var bad = 0
        for (i in 0 until n) {
            val v = b[i].toInt() and 0xff
            if (v == 0) return false
            if (v < 9 || v in 14..31) bad++
        }
        return bad < n / 50
    }

    private fun decode(b: ByteArray): String {
        val s = String(b, Charsets.UTF_8)
        // Old Turkish files are often Windows-1254; fall back when UTF-8 clearly fails.
        if (s.count { it == '\uFFFD' } > 3) {
            try { return String(b, charset("windows-1254")) } catch (e: Exception) { }
        }
        return s.removePrefix("\uFEFF")
    }

    private fun saveText(name: String, content: String): Attachment {
        val f = newFile(".txt")
        f.writeText(content)
        return Attachment(name, "text", f.path, "text/plain", f.length())
    }

    private val skipDirs = setOf(
        "__MACOSX", ".git", "node_modules", "build", ".gradle", ".idea", "__pycache__", ".venv", "venv",
        ".next", ".nuxt", "target", ".dart_tool", "Pods", ".svn", ".hg", "bin", "obj"
    )

    private val binaryExt = setOf(
        "png", "jpg", "jpeg", "gif", "webp", "bmp", "ico", "heic", "mp3", "wav", "ogg", "flac", "m4a", "mp4", "mkv",
        "avi", "mov", "webm", "exe", "dll", "so", "dylib", "class", "jar", "aar", "apk", "aab", "dex", "o", "a", "lib",
        "bin", "dat", "db", "sqlite", "zip", "rar", "7z", "gz", "tar", "bz2", "xz", "pdf", "ttf", "otf", "woff", "woff2",
        "keystore", "jks", "p12", "pyc", "psd", "ai", "iso", "img"
    )

    /** Limits against archives built to fill the phone's memory when opened. */
    private const val MAX_ENTRIES = 5000
    private const val MAX_TOTAL = 200L * 1024 * 1024

    private fun zip(input: InputStream): AttachResult {
        val added = mutableListOf<Attachment>()
        val skipped = mutableListOf<String>()
        var entries = 0
        var total = 0L
        ZipInputStream(input).use { z ->
            var entry: ZipEntry? = z.nextEntry
            while (entry != null) {
                val n = entry.name
                entries++
                if (entries > MAX_ENTRIES || total > MAX_TOTAL || n.contains("../")) {
                    skipped.add("zip dosyasının geri kalanı (çok fazla ya da çok büyük dosya)")
                    break
                }
                val dirs = n.split('/').dropLast(1)
                val skipDir = dirs.any { it in skipDirs }
                if (!entry.isDirectory && !skipDir && ext(n) in binaryExt) {
                    skipped.add(n)
                } else if (!entry.isDirectory && !skipDir) {
                    val e = ext(n)
                    val bytes = readLimited(z, MAX_TEXT_FILE)
                    total += bytes?.size?.toLong() ?: MAX_TEXT_FILE
                    when {
                        bytes == null -> skipped.add(n)
                        e in textExt || n.substringAfterLast('/').lowercase() in setOf("dockerfile", "makefile", "readme", "license") || looksLikeText(bytes) ->
                            added.add(saveText(n, decode(bytes)))
                        else -> skipped.add(n)
                    }
                }
                z.closeEntry()
                entry = z.nextEntry
            }
        }
        return AttachResult(added, skipped)
    }

    private fun office(input: InputStream, name: String): AttachResult {
        val parts = sortedMapOf<String, String>()
        ZipInputStream(input).use { z ->
            var entry: ZipEntry? = z.nextEntry
            while (entry != null) {
                val n = entry.name
                val wanted = n == "word/document.xml" || n == "content.xml" || n == "xl/sharedStrings.xml" ||
                    (n.startsWith("ppt/slides/slide") && n.endsWith(".xml"))
                if (wanted) readLimited(z, 20L * 1024 * 1024)?.let { parts[n] = xmlText(String(it, Charsets.UTF_8)) }
                z.closeEntry()
                entry = z.nextEntry
            }
        }
        val text = parts.entries.sortedWith(compareBy({ it.key.length }, { it.key })).joinToString("\n\n") { it.value }.trim()
        return if (text.isEmpty()) AttachResult(emptyList(), listOf(name)) else AttachResult(listOf(saveText(name, text)), emptyList())
    }

    private fun xmlText(xml: String): String {
        val s = xml
            .replace(Regex("</w:p>|</text:p>|</a:p>|</si>|</text:h>"), "\n")
            .replace(Regex("<w:tab/>|<text:tab/>"), "\t")
            .replace(Regex("<[^>]+>"), "")
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
            .lines().joinToString("\n") { it.trimEnd() }.replace(Regex("\n{3,}"), "\n\n")
    }

    private fun image(c: Context, uri: Uri, name: String): Attachment? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        if (opts.outWidth <= 0) return null
        var sample = 1
        while (opts.outWidth / sample > MAX_IMAGE_SIDE * 2 || opts.outHeight / sample > MAX_IMAGE_SIDE * 2) sample *= 2
        val bmp = c.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val turned = rotate(bmp, orientation(c, uri))
        val scaled = scale(turned, MAX_IMAGE_SIDE)
        val f = newFile(".jpg")
        f.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        return Attachment(name, "image", f.path, "image/jpeg", f.length())
    }

    /** Phones often save photos sideways and note the right way up separately; that note is read here. */
    private fun orientation(c: Context, uri: Uri): Int = try {
        c.contentResolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL
    } catch (e: Exception) {
        ExifInterface.ORIENTATION_NORMAL
    }

    private fun rotate(b: Bitmap, o: Int): Bitmap {
        val m = Matrix()
        when (o) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
            else -> return b
        }
        return try { Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true) } catch (e: Throwable) { b }
    }

    private fun scale(b: Bitmap, max: Int): Bitmap {
        val big = maxOf(b.width, b.height)
        if (big <= max) return b
        val r = max.toFloat() / big
        return Bitmap.createScaledBitmap(b, (b.width * r).toInt().coerceAtLeast(1), (b.height * r).toInt().coerceAtLeast(1), true)
    }

    fun base64(a: Attachment): String = Base64.encodeToString(a.file().readBytes(), Base64.NO_WRAP)

    fun text(a: Attachment): String? = try { a.file().readText() } catch (e: Exception) { null }

    /** For services that do not read PDF files, pages are sent as pictures. */
    fun pdfPages(a: Attachment, maxPages: Int = 20): List<Img> {
        val out = mutableListOf<Img>()
        try {
            ParcelFileDescriptor.open(a.file(), ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { r ->
                    for (i in 0 until minOf(r.pageCount, maxPages)) {
                        r.openPage(i).use { page ->
                            val w = 1200
                            val h = (w.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val bo = ByteArrayOutputStream()
                            bmp.compress(Bitmap.CompressFormat.JPEG, 80, bo)
                            out.add(Img("image/jpeg", Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP)))
                            bmp.recycle()
                        }
                    }
                }
            }
        } catch (e: Exception) { }
        return out
    }
}
