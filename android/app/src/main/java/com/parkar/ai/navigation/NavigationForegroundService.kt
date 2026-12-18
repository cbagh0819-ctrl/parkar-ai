package com.parkar.ai.navigation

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
import com.parkar.ai.MainActivity

/**
 * Foreground Location Service started ONLY during active live parking navigation
 * (`NavigationForegroundService.kt`). Stopped immediately when navigation ends.
 */
class NavigationForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                ensureChannel()
                val title = intent?.getStringExtra(EXTRA_TITLE) ?: "PARKAR AI Navigation Active"
                val subtitle = intent?.getStringExtra(EXTRA_SUBTITLE) ?: "Tracking route to side-lane parking"
                val notif = buildNotification(title, subtitle)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
                } else {
                    startForeground(NOTIF_ID, notif)
                }
                return START_STICKY
            }
        }
    }

    private fun ensureChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Live Parking Navigation",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Active turn-by-turn route guidance toward verified parking entrance."
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(title: String, subtitle: String): Notification {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_directions)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "parkar_live_nav_channel"
        private const val NOTIF_ID = 3042
        const val ACTION_START_OR_UPDATE = "com.parkar.ai.NAV_START_OR_UPDATE"
        const val ACTION_STOP = "com.parkar.ai.NAV_STOP"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_SUBTITLE = "extra_subtitle"

        fun startOrUpdate(context: Context, title: String, subtitle: String) {
            val i = Intent(context, NavigationForegroundService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_SUBTITLE, subtitle)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(i)
                } else {
                    context.startService(i)
                }
            }
        }

        fun stop(context: Context) {
            val i = Intent(context, NavigationForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.stopService(i) }
        }
    }
}
