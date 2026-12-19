package com.agri.app.service

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.agri.app.core.Notifier
import com.agri.app.data.AppRepository
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Optional foreground service that keeps the encrypted WebSocket open while the
 * app is in the background. It shows an ongoing notification (Android requires
 * this). Without it, AGRI still receives messages through periodic WorkManager
 * sync, but delivery can be delayed by Android battery management.
 */
@AndroidEntryPoint
class AgriConnectionService : Service() {
    @Inject lateinit var repository: AppRepository
    @Inject lateinit var notifier: Notifier

    override fun onCreate() {
        super.onCreate()
        notifier.createChannels()
        runCatching { startForeground(Notifier.CONNECTION_NOTIFICATION_ID, notifier.connectionNotification()) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        runCatching { repository.ensureRealtime() }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
