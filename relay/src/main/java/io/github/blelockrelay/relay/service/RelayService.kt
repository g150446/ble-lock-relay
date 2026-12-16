package io.github.blelockrelay.relay.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.blelockrelay.relay.R
import io.github.blelockrelay.relay.RelayApp
import io.github.blelockrelay.relay.core.EventKind
import io.github.blelockrelay.relay.ui.MainActivity

/**
 * Keeps the relay alive with the screen off: a `connectedDevice` foreground service holding a partial wake lock.
 * The phone is expected to stay on its charger.
 */
class RelayService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val runtime = (application as RelayApp).runtime
        createChannel()
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } catch (e: Exception) {
            // Android 14+ refuses connectedDevice without the Bluetooth permissions, and refuses some background starts.
            runtime.events.record(EventKind.SERVICE_ERROR, "startForeground refused (${e.javaClass.simpleName})")
            stopSelf()
            return START_NOT_STICKY
        }
        if (!runtime.relayRunning.value && !runtime.startRelay()) {
            runtime.events.record(EventKind.SERVICE_ERROR, "no usable key")
            stopSelf()
            return START_NOT_STICKY
        }
        acquireWakeLock()
        return START_STICKY
    }

    override fun onDestroy() {
        (application as RelayApp).runtime.stopRelay()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        super.onDestroy()
    }

    // The relay must keep the CPU awake for as long as the service runs; it is released in onDestroy.
    @Suppress("WakelockTimeout")
    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "中継", NotificationManager.IMPORTANCE_LOW).apply {
            description = "中継の実行中に表示します"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        // Generic text only: the lock screen can show it.
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_relay)
            .setContentTitle("BLE Lock Relay")
            .setContentText("中継を実行中")
            .setOngoing(true)
            .setContentIntent(open)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "relay"
        private const val NOTIFICATION_ID = 1
        private const val WAKE_LOCK_TAG = "BleLockRelay:relay"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, RelayService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, RelayService::class.java))
        }
    }
}
