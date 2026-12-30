package com.niconex.filevibes.ops

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.niconex.filevibes.MainActivity
import com.niconex.filevibes.R
import com.niconex.filevibes.app
import com.niconex.filevibes.ui.label
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Holds the process and the processor awake while files move, and shows how far they got. */
class TransferService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val wake by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FileVibes:transfer") }
    private var watching = false
    private var lastStart = 0

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == CANCEL) app.transfers.all.value.filter { it.running }.forEach { it.cancel() }
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.activity), NotificationManager.IMPORTANCE_LOW))
        ServiceCompat.startForeground(this, ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        lastStart = startId
        if (!watching) {
            watching = true
            wake.acquire(6 * 3_600_000L)
            scope.launch {
                while (app.transfers.all.value.any { it.running }) {
                    getSystemService(NotificationManager::class.java).notify(ID, notification())
                    delay(500)
                }
                watching = false
                // Not when another start is on its way: that one must find the service alive.
                stopSelf(lastStart)
            }
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val running = app.transfers.all.value.filter { it.running }
        val total = running.sumOf { it.meter.totalBytes }
        val done = running.sumOf { it.meter.bytes }
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val cancel = PendingIntent.getService(this, 1, Intent(this, TransferService::class.java).setAction(CANCEL), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(running.firstOrNull()?.label(resources) ?: getString(R.string.activity))
            .setContentText(running.firstOrNull()?.meter?.current)
            .setProgress(1000, if (total > 0) (done * 1000 / total).toInt().coerceAtMost(1000) else 0, total <= 0)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, getString(R.string.cancel), cancel)
            .build()
    }

    /** Android's daily allowance for this kind of service ran out: the work stops cleanly, files whole. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        app.transfers.all.value.filter { it.running }.forEach { it.cancel() }
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        if (wake.isHeld) wake.release()
    }

    private companion object {
        const val CHANNEL = "transfers"
        const val CANCEL = "cancel"
        const val ID = 1
    }
}
