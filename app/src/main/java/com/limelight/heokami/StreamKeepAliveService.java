package com.limelight.heokami;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import com.limelight.LimeLog;
import com.limelight.R;

/**
 * Keeps a stream alive while the app is in the background, the way a video player keeps playing: a
 * foreground service (media playback: the stream's audio keeps playing) with an ongoing notification that
 * brings the stream back or ends it. Game starts it when the stream connects and stops it when the stream
 * ends; Game itself keeps the connection up and parks the video decoder offscreen while it has no window.
 */
public final class StreamKeepAliveService extends Service {
    private static final String CHANNEL_ID = "stream_keep_alive";
    private static final int NOTIFICATION_ID = 0x5701;
    private static final String EXTRA_TITLE = "title";
    private static final String ACTION_DISCONNECT = "com.limelight.action.STREAM_DISCONNECT";

    /** Ends the stream when the notification's "disconnect" is tapped (set by Game, run on the main thread). */
    private static volatile Runnable disconnectHandler;

    public static void start(Context context, String title, Runnable onDisconnect) {
        disconnectHandler = onDisconnect;
        Intent intent = new Intent(context, StreamKeepAliveService.class).putExtra(EXTRA_TITLE, title);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (Exception e) {
            // Background start restrictions or a missing permission: the stream works, just without the
            // notification (and with the system's usual background limits).
            LimeLog.warning("Stream keep-alive service not started: " + e.getMessage());
        }
    }

    public static void stop(Context context) {
        disconnectHandler = null;
        context.stopService(new Intent(context, StreamKeepAliveService.class));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_DISCONNECT.equals(intent.getAction())) {
            Runnable handler = disconnectHandler;
            if (handler != null) {
                new Handler(Looper.getMainLooper()).post(handler);
            }
            stopSelf();
            return START_NOT_STICKY;
        }
        String title = intent != null ? intent.getStringExtra(EXTRA_TITLE) : null;
        Notification notification = buildNotification(title);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
        } catch (Exception e) {
            LimeLog.warning("Stream keep-alive: startForeground failed: " + e.getMessage());
            stopSelf();
        }
        // Not restarted by the system: without the Game activity there is no stream to keep.
        return START_NOT_STICKY;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // Swiped away from recents: nothing to return to.
        Runnable handler = disconnectHandler;
        if (handler != null) {
            new Handler(Looper.getMainLooper()).post(handler);
        }
        stopSelf();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private Notification buildNotification(String title) {
        int immutable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0;
        // Game is singleTask: this brings the running stream to the front.
        Intent open = new Intent(this, com.limelight.Game.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                .putExtra("keep_alive_return", true);
        PendingIntent openIntent = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | immutable);
        PendingIntent disconnect = PendingIntent.getService(this, 1,
                new Intent(this, StreamKeepAliveService.class).setAction(ACTION_DISCONNECT),
                PendingIntent.FLAG_UPDATE_CURRENT | immutable);

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null && manager.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                        getString(R.string.stream_keep_alive_channel), NotificationManager.IMPORTANCE_LOW);
                channel.setDescription(getString(R.string.stream_keep_alive_channel_desc));
                channel.setShowBadge(false);
                manager.createNotificationChannel(channel);
            }
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this).setPriority(Notification.PRIORITY_LOW);
        }
        builder.setSmallIcon(R.drawable.ic_computer)
                .setContentTitle(title != null && !title.isEmpty() ? title : getString(R.string.stream_keep_alive_title))
                .setContentText(getString(R.string.stream_keep_alive_text))
                .setContentIntent(openIntent)
                .setOngoing(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE);
        builder.addAction(new Notification.Action.Builder(0, getString(R.string.stream_keep_alive_return), openIntent).build());
        builder.addAction(new Notification.Action.Builder(0, getString(R.string.stream_keep_alive_disconnect), disconnect).build());
        return builder.build();
    }
}
