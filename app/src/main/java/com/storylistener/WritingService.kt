package com.storylistener

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Holds the app in the foreground while a story is being written, then says it is ready. */
class WritingService : Service() {
    private val scope = MainScope()
    private var waiting: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Story writing", NotificationManager.IMPORTANCE_DEFAULT)
        )
        ServiceCompat.startForeground(
            this, WRITING, notification("Writing your story…", ongoing = true),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
        waiting?.cancel()
        waiting = scope.launch {
            val result = (application as App).writer.state.first { it != Writing.Running }
            when (result) {
                is Writing.Done -> manager.notify(READY, notification("\"${result.title}\" is ready to listen to."))
                is Writing.Failed -> manager.notify(READY, notification("Your story couldn't be written."))
                else -> {}
            }
            ServiceCompat.stopForeground(this@WritingService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun notification(text: String, ongoing: Boolean = false): Notification =
        Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_edit)
            .setContentTitle("Story Listener")
            .setContentText(text)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(
                PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            )
            .build()

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "writing"
        const val WRITING = 2
        const val READY = 3
    }
}
