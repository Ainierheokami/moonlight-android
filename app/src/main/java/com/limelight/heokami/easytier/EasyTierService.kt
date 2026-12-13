package com.limelight.heokami.easytier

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
import com.limelight.LimeLog
import com.limelight.R
import com.limelight.heokami.easytier.ui.EasyTierNetworksActivity

/**
 * Keeps the process in the foreground while EasyTier networks run, with a notification that lists
 * them and stops them all.
 */
class EasyTierService : Service() {

    companion object {
        private const val CHANNEL_ID = "easytier"
        private const val NOTIFICATION_ID = 0x5703
        private const val ACTION_STOP_ALL = "com.limelight.easytier.STOP_ALL"
        private const val EXTRA_NAMES = "names"

        fun show(context: Context, networkTitles: List<String>) {
            val intent = Intent(context, EasyTierService::class.java)
                .putStringArrayListExtra(EXTRA_NAMES, ArrayList(networkTitles))
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                // Not allowed from the background on Android 12+: the networks still run while
                // Moonlight is open.
                LimeLog.warning("EasyTier: foreground service not started: ${e.message}")
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, EasyTierService::class.java))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_ALL) {
            EasyTierRuntime.stopAll(this)
            stopSelf()
            return START_NOT_STICKY
        }
        val names = intent?.getStringArrayListExtra(EXTRA_NAMES).orEmpty()
        val notification = buildNotification(names)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                // Not dataSync: Android 15 allows that type 6 hours a day, then kills the app (and
                // the stream with it) when the service is still up.
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            LimeLog.warning("EasyTier: startForeground failed: ${e.message}")
        }
        return START_NOT_STICKY
    }

    /**
     * The system ended a time-limited foreground service type. Leave the foreground now instead of
     * being killed for it; the networks keep running while Moonlight is open.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        LimeLog.warning("EasyTier: foreground service timed out (type $fgsType), leaving the foreground")
        @Suppress("DEPRECATION")
        stopForeground(true)
        stopSelf()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onTimeout(startId: Int) {
        onTimeout(startId, 0)
    }

    private fun buildNotification(names: List<String>): Notification {
        val immutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, EasyTierNetworksActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or immutable,
        )
        val stopAll = PendingIntent.getService(
            this, 1,
            Intent(this, EasyTierService::class.java).setAction(ACTION_STOP_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or immutable,
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager != null && manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, getString(R.string.easytier_notification_channel), NotificationManager.IMPORTANCE_LOW)
                )
            }
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        val text = if (names.isEmpty()) "" else names.joinToString("、")
        return builder
            .setSmallIcon(R.drawable.ic_computer)
            .setContentTitle(resources.getQuantityString(R.plurals.easytier_notification_title, names.size.coerceAtLeast(1), names.size))
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setShowWhen(false)
            .addAction(stopAllAction(stopAll))
            .build()
    }

    @Suppress("DEPRECATION")
    private fun stopAllAction(intent: PendingIntent): Notification.Action =
        // The icon-less builder (Icon) needs API 23; this one works from the app's minSdk.
        Notification.Action.Builder(0, getString(R.string.easytier_stop_all), intent).build()
}
