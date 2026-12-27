package com.storylistener

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch

/** Keeps reading with the screen off, and provides notification and headset controls. */
class PlaybackService : Service() {
    private val scope = MainScope()
    private lateinit var session: MediaSession
    private lateinit var wakeLock: PowerManager.WakeLock
    private val player get() = (application as App).player

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Playback", NotificationManager.IMPORTANCE_LOW)
        )
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "storylistener:playback")
        session = MediaSession(this, "StoryListener").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = player.play()
                override fun onPause() = player.pause()
                override fun onSkipToNext() = player.seek(player.state.value.index + 1)
                override fun onSkipToPrevious() = player.seek(player.state.value.index - 1)
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            TOGGLE -> player.toggle()
            NEXT -> player.seek(player.state.value.index + 1)
            PREVIOUS -> player.seek(player.state.value.index - 1)
        }
        ServiceCompat.startForeground(
            this, ID, notification(player.state.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        )
        if (!player.state.value.playing) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
        }
        watch()
        return START_NOT_STICKY
    }

    private var watching = false

    private fun watch() {
        if (watching) return
        watching = true
        scope.launch {
            player.state.distinctUntilChangedBy { it.story?.id to it.playing }.collectLatest { s ->
                if (s.playing) {
                    if (!wakeLock.isHeld) wakeLock.acquire(3 * 60 * 60 * 1000L)
                } else if (wakeLock.isHeld) wakeLock.release()
                session.setPlaybackState(
                    PlaybackState.Builder()
                        .setActions(
                            PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                                PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or
                                PlaybackState.ACTION_SKIP_TO_PREVIOUS
                        )
                        .setState(
                            if (s.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                            PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f
                        )
                        .build()
                )
                if (s.story == null) {
                    stopSelf()
                } else {
                    getSystemService(NotificationManager::class.java).notify(ID, notification(s))
                    // Once paused, let the notification be swiped away.
                    if (!s.playing) ServiceCompat.stopForeground(this@PlaybackService, ServiceCompat.STOP_FOREGROUND_DETACH)
                }
            }
        }
    }

    private fun notification(s: PlayerState): Notification {
        fun action(name: String, icon: Int, title: String) = Notification.Action.Builder(
            Icon.createWithResource(this, icon), title,
            PendingIntent.getForegroundService(
                this, 0, Intent(this, PlaybackService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE
            )
        ).build()
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(s.story?.title ?: "Story Listener")
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
                )
            )
            .addAction(action(PREVIOUS, android.R.drawable.ic_media_previous, "Previous"))
            .addAction(
                if (s.playing) action(TOGGLE, android.R.drawable.ic_media_pause, "Pause")
                else action(TOGGLE, android.R.drawable.ic_media_play, "Play")
            )
            .addAction(action(NEXT, android.R.drawable.ic_media_next, "Next"))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        if (wakeLock.isHeld) wakeLock.release()
        session.release()
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "playback"
        const val ID = 1
        const val TOGGLE = "toggle"
        const val NEXT = "next"
        const val PREVIOUS = "previous"
    }
}
