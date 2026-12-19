package com.semihuzunoglu.kopru

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Keeps the app alive while a reply is being written, so it is not cut off when the screen
 * locks or another app is opened. When the reply is done a notification says so, unless the
 * chat is already on screen.
 */
class ReplyService : Service() {
    companion object {
        private const val CHANNEL_WORK = "writing"
        private const val CHANNEL_DONE = "done"
        private const val ID_WORK = 1
        private const val ID_DONE = 2
        @Volatile private var instance: ReplyService? = null

        fun channels(c: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val nm = c.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_WORK, Strings.get(R.string.channel_writing), NotificationManager.IMPORTANCE_LOW).apply {
                    setSound(null, null)
                    enableVibration(false)
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_DONE, Strings.get(R.string.channel_done), NotificationManager.IMPORTANCE_DEFAULT)
            )
        }

        fun begin(c: Context) {
            try {
                ContextCompat.startForegroundService(c, Intent(c, ReplyService::class.java))
            } catch (e: Exception) {
                // Starting is not allowed in some background states; the reply still runs while the app is open.
            }
        }

        fun end(c: Context, chat: Chat, reply: Message) {
            // If the service has not started yet, it stops itself right after starting.
            instance?.stopSelf()
            if (!Prefs.notifyDone || Generator.visibleChat == chat.id) return
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return
            channels(c)
            val open = Intent(c, ChatActivity::class.java).putExtra(ChatActivity.EXTRA_ID, chat.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val pi = PendingIntent.getActivity(c, chat.id.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val title = when (reply.state) {
                "error" -> Strings.get(R.string.notify_failed)
                "stopped" -> Strings.get(R.string.reply_stopped)
                else -> Strings.get(R.string.notify_done)
            }
            val body = chat.title.ifBlank { Strings.get(R.string.untitled_chat) }
            val n = NotificationCompat.Builder(c, CHANNEL_DONE)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(Text.span(title))
                .setContentText(Text.span(body))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            try { NotificationManagerCompat.from(c).notify(ID_DONE, n) } catch (e: SecurityException) { }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        channels(this)
        val open = Intent(this, ChatActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        Generator.runningChat?.let { open.putExtra(ChatActivity.EXTRA_ID, it) }
        val pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(this, CHANNEL_WORK)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(Text.span(Strings.get(R.string.notify_writing)))
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pi)
            .build()
        try {
            ServiceCompat.startForeground(
                this, ID_WORK, n,
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
            )
        } catch (e: Exception) {
            stopSelf()
        }
        if (Generator.runningChat == null) stopSelf()
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }
}
