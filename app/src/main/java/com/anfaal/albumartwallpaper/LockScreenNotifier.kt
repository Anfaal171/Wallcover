package com.anfaal.albumartwallpaper

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

object LockScreenNotifier {
    private const val CHANNEL_ID = "coverwall_lock_context"
    private const val NOTIF_ID = 4401

    const val ACTION_PREV = "com.anfaal.albumartwallpaper.action.LOCK_PREV"
    const val ACTION_PLAY_PAUSE = "com.anfaal.albumartwallpaper.action.LOCK_PLAY_PAUSE"
    const val ACTION_NEXT = "com.anfaal.albumartwallpaper.action.LOCK_NEXT"

    fun hasNotificationPermission(ctx: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= 33) {
            ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "Smart Lock Screen Context",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Quick access to Coverwall's live lock-screen music context"
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                }
                nm.createNotificationChannel(ch)
            }
        }
    }

    fun update(ctx: Context) {
        val cfg = LockScreenSettings.load(ctx)
        val n = ArtState.now
        if (!cfg.enabled || n.title.isBlank() || n.art == null || !hasNotificationPermission(ctx)) {
            clear(ctx)
            return
        }
        try {
            ensureChannel(ctx)
            val openIntent = Intent(ctx, LockScreenActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
            val contentPi = PendingIntent.getActivity(ctx, 10, openIntent, flags)

            fun actionPi(action: String, code: Int): PendingIntent =
                PendingIntent.getBroadcast(
                    ctx,
                    code,
                    Intent(ctx, LockScreenActionReceiver::class.java).setAction(action),
                    flags
                )

            val subtitle = buildString {
                if (n.artist.isNotBlank()) append(n.artist)
                if (cfg.showDetails && n.album.isNotBlank()) {
                    if (isNotEmpty()) append(" · ")
                    append(n.album)
                }
            }.ifBlank { "Coverwall" }

            val builder = if (Build.VERSION.SDK_INT >= 26) {
                Notification.Builder(ctx, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(ctx)
            }

            val style = Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2)
            val notif = builder
                .setSmallIcon(R.drawable.coverwall_brand_icon)
                .setLargeIcon(n.art)
                .setContentTitle(n.title)
                .setContentText(subtitle)
                .setSubText("Coverwall Lock View")
                .setContentIntent(contentPi)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(n.isPlaying)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setStyle(style)
                .addAction(
                    Notification.Action.Builder(
                        android.R.drawable.ic_media_previous,
                        "Previous",
                        actionPi(ACTION_PREV, 11)
                    ).build()
                )
                .addAction(
                    Notification.Action.Builder(
                        if (n.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                        if (n.isPlaying) "Pause" else "Play",
                        actionPi(ACTION_PLAY_PAUSE, 12)
                    ).build()
                )
                .addAction(
                    Notification.Action.Builder(
                        android.R.drawable.ic_media_next,
                        "Next",
                        actionPi(ACTION_NEXT, 13)
                    ).build()
                )
                .build()

            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, notif)
        } catch (_: Exception) {
        }
    }

    fun clear(ctx: Context) {
        try {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(NOTIF_ID)
        } catch (_: Exception) {
        }
    }
}

class LockScreenActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            LockScreenNotifier.ACTION_PREV -> ArtState.skipPrevious()
            LockScreenNotifier.ACTION_PLAY_PAUSE -> ArtState.togglePlayPause()
            LockScreenNotifier.ACTION_NEXT -> ArtState.skipNext()
        }
    }
}
