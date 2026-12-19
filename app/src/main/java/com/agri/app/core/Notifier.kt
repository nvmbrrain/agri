package com.agri.app.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.AudioAttributes
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.agri.app.MainActivity
import com.agri.app.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class Notifier @Inject constructor(@ApplicationContext private val context: Context) {
    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun createChannels() {
        val channels = listOf(
            Triple(CH_SOUND_VIBRATE, "Messages with sound and vibration", true to true),
            Triple(CH_SOUND, "Messages with sound", true to false),
            Triple(CH_VIBRATE, "Messages with vibration", false to true),
            Triple(CH_SILENT, "Silent messages", false to false),
        )
        for ((id, name, flags) in channels) {
            if (manager.getNotificationChannel(id) != null) continue
            val channel = NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH).apply {
                description = "AGRI private message notifications"
                enableVibration(flags.second)
                enableLights(true)
                lightColor = Color.parseColor("#9B83FF")
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                setShowBadge(true)
                if (flags.first) {
                    val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                    setSound(Settings.System.DEFAULT_NOTIFICATION_URI, attrs)
                } else {
                    setSound(null, null)
                }
                if (flags.second) vibrationPattern = longArrayOf(0, 180, 90, 180)
            }
            manager.createNotificationChannel(channel)
        }
        if (manager.getNotificationChannel(CH_CONNECTION) == null) {
            val connection = NotificationChannel(CH_CONNECTION, "Private connection", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Keeps the encrypted AGRI connection active for new messages"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
            manager.createNotificationChannel(connection)
        }
    }

    private fun channelFor(sound: Boolean, vibrate: Boolean): String = when {
        sound && vibrate -> CH_SOUND_VIBRATE
        sound -> CH_SOUND
        vibrate -> CH_VIBRATE
        else -> CH_SILENT
    }

    fun showMessage(
        conversationId: String,
        senderName: String,
        previewBody: String,
        previewEnabled: Boolean,
        sound: Boolean,
        vibrate: Boolean,
        lockScreenPrivacy: Boolean,
    ) {
        createChannels()
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_CONVERSATION_ID, conversationId)
        }
        val pending = PendingIntent.getActivity(
            context, conversationId.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(context, channelFor(sound, vibrate))
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(Color.parseColor("#7652E8"))
            .setContentTitle("AGRI — New message from $senderName")
            .setContentText(if (previewEnabled) previewBody else "New private message")
            .setStyle(NotificationCompat.BigTextStyle().bigText(if (previewEnabled) previewBody else "Open AGRI to read your private message."))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setOnlyAlertOnce(false)
            .setVisibility(if (lockScreenPrivacy) NotificationCompat.VISIBILITY_SECRET else NotificationCompat.VISIBILITY_PRIVATE)
            .setGroup("agri_messages")
        runCatching { NotificationManagerCompat.from(context).notify(conversationId.hashCode(), builder.build()) }
    }

    fun connectionNotification(): Notification {
        createChannels()
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(context, 1001, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(context, CH_CONNECTION)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(Color.parseColor("#7652E8"))
            .setContentTitle("AGRI is connected")
            .setContentText("Your private portal is listening for encrypted messages")
            .setContentIntent(pending)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        const val CH_SOUND_VIBRATE = "agri_msg_sv"
        const val CH_SOUND = "agri_msg_s"
        const val CH_VIBRATE = "agri_msg_v"
        const val CH_SILENT = "agri_msg_n"
        const val CH_CONNECTION = "agri_connection"
        const val CONNECTION_NOTIFICATION_ID = 1001
    }
}
