package com.semihuzunoglu.kopru

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * A quiet sign that a reply is being written, instead of reading every word aloud.
 * Plays at most once every 1.6 seconds while text keeps arriving.
 */
object Feedback {
    private var tone: ToneGenerator? = null
    @Volatile private var last = 0L
    @Volatile private var active = false

    fun startWriting() {
        active = true
        last = 0L
    }

    @Synchronized
    fun stopWriting() {
        active = false
        try { tone?.release() } catch (e: Exception) { }
        tone = null
    }

    @Synchronized
    fun pulse() {
        if (!active) return
        val now = System.currentTimeMillis()
        if (now - last < 1600) return
        last = now
        when (Prefs.writingFeedback) {
            "sound" -> try {
                if (tone == null) tone = ToneGenerator(AudioManager.STREAM_MUSIC, 25)
                tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 35)
            } catch (e: Exception) { }
            "vibrate" -> vibrate(25)
        }
    }

    fun vibrate(ms: Long) {
        try {
            val c = App.instance
            val v: Vibrator = if (Build.VERSION.SDK_INT >= 31) {
                (c.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                c.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (e: Exception) { }
    }
}
