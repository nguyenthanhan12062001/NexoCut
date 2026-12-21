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
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.nexo.tool.core.ui.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Play-compliant foreground service (foregroundServiceType="dataSync") keeping long media
 * exports alive when backgrounded. Holds a timeout-bounded PARTIAL_WAKE_LOCK, observes
 * ExportJobProgressHub directly, and implements Android 15+ onTimeout cleanly.
 */
class MediaExportForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startObservingHub()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                releaseWakeLock()
                stopForegroundCompat()
                stopSelf()
            }
            ACTION_UPDATE -> {
                ensureChannel()
                acquireWakeLock()
                val snap = ExportJobProgressHub.snapshot.value
                val fileName = snap?.fileName
                    ?: intent.getStringExtra(EXTRA_FILE_NAME).orEmpty().ifBlank { getString(R.string.app_name) }
                val progress = snap?.progressPercent
                    ?: intent.getIntExtra(EXTRA_PROGRESS, 0).coerceIn(0, 100)
                val activeCount = snap?.activeCount
                    ?: intent.getIntExtra(EXTRA_ACTIVE_COUNT, 1).coerceAtLeast(1)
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

    override fun onTimeout(startId: Int, fgsType: Int) {
        ExportJobProgressHub.clear()
        releaseWakeLock()
        stopForegroundCompat()
        stopSelf(startId)
    }

    override fun onDestroy() {
        observerJob?.cancel()
        serviceScope.cancel()
        releaseWakeLock()
        super.onDestroy()
    }

    private fun startObservingHub() {
        observerJob?.cancel()
        observerJob = serviceScope.launch {
            ExportJobProgressHub.snapshot.collectLatest { snap ->
                val nm = getSystemService(NotificationManager::class.java) ?: return@collectLatest
                if (snap == null) {
                    releaseWakeLock()
                    stopForegroundCompat()
                    stopSelf()
                } else {
                    ensureChannel()
                    nm.notify(NOTIFICATION_ID, buildNotification(snap.fileName, snap.progressPercent, snap.activeCount))
                }
            }
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        runCatching {
            val pm = getSystemService(PowerManager::class.java) ?: return
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NexoCut::ExportWakeLock").apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.let { lock ->
                if (lock.isHeld) lock.release()
            }
        }
        wakeLock = null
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
        private const val WAKE_LOCK_TIMEOUT_MS = 10L * 60L * 1_000L

        fun updateProgress(context: Context, fileName: String, progressPercent: Int, activeCount: Int) {
            ExportJobProgressHub.publish(fileName, progressPercent, activeCount)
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
            ExportJobProgressHub.clear()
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
