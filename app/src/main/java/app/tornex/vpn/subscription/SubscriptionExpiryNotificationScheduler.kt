package app.tornex.vpn.subscription

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * Keeps an inexpensive periodic deadline check scheduled while at least one
 * subscription has a known server-provided expiry timestamp.
 */
object SubscriptionExpiryNotificationScheduler {
    private const val CHECK_INTERVAL_MINUTES = 15L

    fun sync(context: Context, hasExpiringSubscriptions: Boolean) {
        val manager = WorkManager.getInstance(context.applicationContext)
        if (!hasExpiringSubscriptions) {
            manager.cancelUniqueWork(SubscriptionExpiryNotificationWorker.WORK_NAME)
            return
        }

        val request = PeriodicWorkRequestBuilder<SubscriptionExpiryNotificationWorker>(
            CHECK_INTERVAL_MINUTES,
            TimeUnit.MINUTES
        ).addTag(SubscriptionExpiryNotificationWorker.WORK_NAME).build()

        manager.enqueueUniquePeriodicWork(
            SubscriptionExpiryNotificationWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }
}
