package app.tornex.vpn.platform

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import app.tornex.vpn.R

/**
 * Android VPN service entry point reserved for the libbox platform adapter.
 * This prototype intentionally fails closed: it does not call Builder.establish(),
 * create a dummy TUN, or claim that traffic is protected while libbox is absent.
 */
class TornexVpnService : VpnService() {
    override fun onBind(intent: Intent?): IBinder? {
        // Android binds this action to establish the system-managed VPN permission channel.
        return if (intent?.action == SERVICE_INTERFACE) super.onBind(intent) else null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelfResult(startId)
            }
            ACTION_START -> rejectUntilNativeEngineIsBundled(startId)
            else -> stopSelfResult(startId)
        }
        return START_NOT_STICKY
    }

    private fun rejectUntilNativeEngineIsBundled(startId: Int) {
        ensureNotificationChannel()
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("VPN-ядро не встроено — туннель не запущен")
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(false)
            .build()

        // Promote first for Android foreground-service timing rules, then fail closed.
        startForeground(NOTIFICATION_ID, notification)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelfResult(startId)
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Состояние VPN", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
    }

    companion object {
        const val ACTION_START = "app.tornex.vpn.action.START"
        const val ACTION_STOP = "app.tornex.vpn.action.STOP"
        private const val CHANNEL_ID = "Tornex_vpn_status"
        private const val NOTIFICATION_ID = 7301
    }
}
