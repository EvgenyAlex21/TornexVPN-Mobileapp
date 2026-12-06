package app.tornex.vpn.subscription

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.tornex.vpn.MainActivity
import app.tornex.vpn.R
import app.tornex.vpn.data.EncryptedProfileStore
import app.tornex.vpn.data.VaultProcessLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Checks absolute subscription expiry timestamps and emits each milestone once.
 * WorkManager's periodic cadence is independent of the auto-refresh preference.
 */
class SubscriptionExpiryNotificationWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        return try {
            val store = EncryptedProfileStore(applicationContext.noBackupFilesDir)
            val snapshot = VaultProcessLock.mutex.withLock {
                withContext(Dispatchers.IO) { store.load() }
            }
            val now = System.currentTimeMillis() / 1000L
            val preferences = applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

            snapshot.subscriptions.forEach { subscription ->
                val expiry = subscription.usage?.expiresAtEpochSeconds ?: return@forEach
                if (expiry <= 0L) return@forEach

                val remaining = expiry - now
                val milestones: List<Triple<String, String, String>> = when {
                    remaining <= 0L -> listOf(
                        Triple("expired", "Срок подписки закончился", "Подписка «${subscription.name}» больше не действует.")
                    )
                    remaining <= 3600L -> listOf(
                        Triple("1h", "Подписка закончится в течение часа", "Подписка «${subscription.name}» скоро закончится.")
                    )
                    remaining <= 86400L -> listOf(
                        Triple("24h", "Подписка закончится в течение 24 часов", "Подписка «${subscription.name}» заканчивается в течение суток.")
                    )
                    remaining <= 259200L -> listOf(
                        Triple("3d", "Подписка закончится в течение 3 дней", "Подписка «${subscription.name}» заканчивается в течение трёх дней.")
                    )
                    else -> emptyList()
                }

                milestones.forEach { (key, title, body) ->
                    val marker = "${subscription.id}:${key}:${expiry}"
                    if (!preferences.getBoolean(marker, false) &&
                        postNotification(subscription.id, expiry, key, title, body)
                    ) {
                        preferences.edit().putBoolean(marker, true).apply()
                    }
                }
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun postNotification(
        subscriptionId: String,
        expiry: Long,
        milestone: String,
        title: String,
        body: String
    ): Boolean {
        val context = applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false

        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Срок подписки", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Предупреждения об окончании срока действия VPN-подписок"
                }
            )
        }

        val intent = PendingIntent.getActivity(
            context,
            subscriptionId.hashCode(),
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_tornex)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(intent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        NotificationManagerCompat.from(context).notify(
            "${subscriptionId}:${milestone}:${expiry}".hashCode(), notification
        )
        return true
    }

    companion object {
        const val WORK_NAME = "tornex-subscription-expiry-notifications"
        private const val PREFERENCES = "Tornex_subscription_expiry_notifications"
        private const val CHANNEL_ID = "Tornex_subscription_expiry"
    }
}
