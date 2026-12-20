package com.nexo.tool.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.nexo.tool.core.ui.R

/**
 * Play-compliant foreground service (foregroundServiceType="dataSync") keeping long media
 * split/merge/compression exports alive cleanly when the user backgrounds NexoCut.
 */
class MediaExportForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopForegroundCompat()
                stopSelf()
            }
            ACTION_UPDATE -> {
                ensureChannel()
                val fileName = intent.getStringExtra(EXTRA_FILE_NAME).orEmpty().ifBlank { getString(R.string.app_name) }
                val progress = intent.getIntExtra(EXTRA_PROGRESS, 0).coerceIn(0, 100)
                val activeCount = intent.getIntExtra(EXTRA_ACTIVE_COUNT, 1).coerceAtLeast(1)
                val notification = buildNotification(fileName, progress, activeCount)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun buildNotification(fileName: String, progress: Int, activeCount: Int): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val contentPending = PendingIntent.getActivity(this, 0, openIntent, pendingFlags)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(getString(R.string.export_notification_title, activeCount))
            .setContentText(getString(R.string.export_notification_body, fileName, progress))
            .setProgress(100, progress, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(contentPending)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.export_notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = getString(R.string.export_notification_channel_desc)
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            stopForeground(true)
        }
    }

    companion object {
        private const val CHANNEL_ID = "nexocut_export_progress"
        private const val NOTIFICATION_ID = 4107
        private const val ACTION_UPDATE = "com.nexo.tool.action.EXPORT_PROGRESS"
        private const val ACTION_STOP = "com.nexo.tool.action.EXPORT_STOP"
        private const val EXTRA_FILE_NAME = "extra_file_name"
        private const val EXTRA_PROGRESS = "extra_progress"
        private const val EXTRA_ACTIVE_COUNT = "extra_active_count"

        fun updateProgress(context: Context, fileName: String, progressPercent: Int, activeCount: Int) {
            runCatching {
                val appCtx = context.applicationContext
                val intent = Intent(appCtx, MediaExportForegroundService::class.java).apply {
                    action = ACTION_UPDATE
                    putExtra(EXTRA_FILE_NAME, fileName)
                    putExtra(EXTRA_PROGRESS, progressPercent)
                    putExtra(EXTRA_ACTIVE_COUNT, activeCount)
                }
                ContextCompat.startForegroundService(appCtx, intent)
            }
        }

        fun stop(context: Context) {
            runCatching {
                val appCtx = context.applicationContext
                val intent = Intent(appCtx, MediaExportForegroundService::class.java).apply {
                    action = ACTION_STOP
                }
                appCtx.startService(intent)
            }
        }
    }
}
