package com.example.sshclient.ssh

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.sshclient.MainActivity
import com.example.sshclient.R
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Foreground service that keeps live SSH sessions alive while the app is
 * in the background. The notification mirrors [SshSessionManager.active];
 * when the last session goes away the service stops itself.
 */
@AndroidEntryPoint
class SshForegroundService : Service() {

    @Inject lateinit var sessionManager: SshSessionManager

    private val serviceScope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private var started = false
    private var wakeLock: PowerManager.WakeLock? = null

    /**
     * Keep the CPU running while sessions are up. Without it, Doze
     * suspends the keep-alive thread and the server times the session out.
     */
    @SuppressLint("WakelockTimeout")
    private fun ensureWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(POWER_SERVICE) as? PowerManager ?: return
        val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SshClient::SessionsAlive")
        wl.setReferenceCounted(false)
        wl.acquire()
        wakeLock = wl
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) runCatching { it.release() } }
        wakeLock = null
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        ensureChannel()
        serviceScope.launch {
            sessionManager.active.collect { active ->
                when {
                    !started -> Unit
                    active.isEmpty() -> shutDown()
                    else -> updateNotification(active)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_ALL) {
            sessionManager.disconnectAll()
            shutDown()
            return START_NOT_STICKY
        }

        // startForeground() can be refused (app in the background on
        // Android 12+). That used to crash the app; now the service just
        // steps aside and the sessions carry on unprotected.
        val promoted = runCatching {
            val notif = buildNotification(sessionManager.active.value)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        }.onFailure { Log.w(TAG, "Could not enter the foreground", it) }.isSuccess

        if (!promoted || sessionManager.active.value.isEmpty()) {
            shutDown()
            return START_NOT_STICKY
        }
        started = true
        ensureWakeLock()
        // Not sticky: after a process death there are no sessions left to
        // protect, and a sticky restart is exactly what the OS refuses.
        return START_NOT_STICKY
    }

    private fun shutDown() {
        started = false
        isRunning = false
        releaseWakeLock()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        isRunning = false
        serviceScope.cancel()
        releaseWakeLock()
        super.onDestroy()
    }

    // ── Notification ─────────────────────────────────────────────────────

    private fun updateNotification(active: Map<Int, SshSessionManager.SessionState>) {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        runCatching { nm.notify(NOTIF_ID, buildNotification(active)) }
    }

    private fun nameOf(s: SshSessionManager.SessionState): String =
        s.title.ifBlank { s.profileLabel.ifBlank { "host" } }

    private fun buildNotification(active: Map<Int, SshSessionManager.SessionState>): Notification {
        val sessions = active.values.toList()
        val title: String
        val text: String
        var big: String? = null
        when (sessions.size) {
            0 -> { title = "Pocket SSH"; text = "Starting session…" }
            1 -> {
                val s = sessions.first()
                title = nameOf(s)
                text = when {
                    s.isConnected -> "Connected to ${s.profileLabel}"
                    s.isReconnecting -> "Reconnecting…"
                    else -> "Connecting…"
                }
            }
            else -> {
                val up = sessions.count { it.isConnected }
                title = "${sessions.size} SSH sessions"
                text = if (up == sessions.size) "All connected" else "$up connected"
                big = sessions.joinToString("\n") { s ->
                    val st = when {
                        s.isConnected -> "connected"
                        s.isReconnecting -> "reconnecting"
                        else -> "connecting"
                    }
                    "${nameOf(s)}: $st"
                }
            }
        }

        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, SshForegroundService::class.java).apply {
            action = ACTION_STOP_ALL
        }
        val stopPi = PendingIntent.getService(
            this, 1, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_ssh_notification)
            .setColor(0xFFF2A93B.toInt())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setGroup("ssh_sessions")
            .setContentIntent(openPi)
            .addAction(0, if (sessions.size > 1) "Disconnect all" else "Disconnect", stopPi)

        if (big != null) builder.setStyle(NotificationCompat.BigTextStyle().bigText(big))
        return builder.build()
    }

    private fun ensureChannel() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID, "SSH sessions",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps SSH connections alive in the background"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    companion object {
        private const val TAG = "SshForegroundService"
        const val CHANNEL_ID = "ssh_sessions"
        const val NOTIF_ID = 42
        const val ACTION_START = "com.example.sshclient.action.SSH_START"
        const val ACTION_STOP_ALL = "com.example.sshclient.action.SSH_STOP_ALL"

        @Volatile var isRunning: Boolean = false
            private set
    }
}
