package app.tornex.vpn.subscription

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object SubscriptionRefreshScheduler {
    private const val TAG = "tornex-subscription-refresh"
    private const val ID_TAG_PREFIX = "tornex-subscription-id:"
    private const val NAME_PREFIX = "tornex-subscription-refresh-"
    fun sync(
        context: Context,
        enabled: Boolean,
        subscriptionIds: List<String>,
        intervalMinutes: Int = 1440,
        intervalsBySubscription: Map<String, Int> = emptyMap()
    ) {
        val manager = WorkManager.getInstance(context.applicationContext)
        if (!enabled || subscriptionIds.isEmpty()) {
            manager.cancelAllWorkByTag(TAG)
            return
        }

        val defaultInterval = intervalMinutes.coerceIn(15, 43800)
        val desired = subscriptionIds.distinct().toSet()
        val existingIds = manager.getWorkInfosByTag(TAG).get()
            .flatMap { it.tags }
            .filter { it.startsWith(ID_TAG_PREFIX) }
            .map { it.removePrefix(ID_TAG_PREFIX) }
            .toSet()

        (existingIds - desired).forEach { id -> manager.cancelUniqueWork(NAME_PREFIX + id) }
        desired.forEach { id ->
            val interval = (intervalsBySubscription[id] ?: defaultInterval).coerceIn(15, 43800).toLong()
            val request = PeriodicWorkRequestBuilder<SubscriptionRefreshWorker>(
                interval, TimeUnit.MINUTES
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
