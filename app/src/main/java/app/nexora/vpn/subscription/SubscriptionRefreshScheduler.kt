package app.tornex.vpn.subscription

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/** Schedules durable daily refreshes, one per subscription to keep each job bounded. */
object SubscriptionRefreshScheduler {
    private const val TAG = "tornex-subscription-refresh"
    private const val ID_TAG_PREFIX = "tornex-subscription-id:"
    private const val NAME_PREFIX = "tornex-subscription-refresh-"
    private const val INTERVAL_HOURS = 24L

    /** Call from an IO dispatcher: the existing work list is queried synchronously. */
    fun sync(context: Context, enabled: Boolean, subscriptionIds: List<String>) {
        val manager = WorkManager.getInstance(context.applicationContext)
        if (!enabled || subscriptionIds.isEmpty()) {
            manager.cancelAllWorkByTag(TAG)
            return
        }

        val desired = subscriptionIds.distinct().toSet()
        val existingIds = manager.getWorkInfosByTag(TAG).get()
            .flatMap { it.tags }
            .filter { it.startsWith(ID_TAG_PREFIX) }
            .map { it.removePrefix(ID_TAG_PREFIX) }
            .toSet()

        // Cancel only deleted subscriptions. Existing jobs keep their original cadence;
        // UPDATE is used below so re-opening the app does not reset their 24-hour timer.
        (existingIds - desired).forEach { id -> manager.cancelUniqueWork(NAME_PREFIX + id) }
        desired.forEach { id ->
            val request = PeriodicWorkRequestBuilder<SubscriptionRefreshWorker>(
                INTERVAL_HOURS, TimeUnit.HOURS
            )
                .setInputData(androidx.work.workDataOf(SubscriptionRefreshWorker.KEY_SUBSCRIPTION_ID to id))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .setRequiresBatteryNotLow(true)
                        .build()
                )
                .addTag(TAG)
                .addTag(ID_TAG_PREFIX + id)
                .build()
            manager.enqueueUniquePeriodicWork(
                NAME_PREFIX + id,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }
    }
}
