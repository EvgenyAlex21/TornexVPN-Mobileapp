package app.tornex.vpn.subscription

import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.tornex.vpn.data.EncryptedProfileStore
import app.tornex.vpn.data.VaultProcessLock
import app.tornex.vpn.importer.ProfileParser
import app.tornex.vpn.importer.SubscriptionFetcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

/** Updates one HTTPS subscription without holding the vault lock during network I/O. */
class SubscriptionRefreshWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val subscriptionId = inputData.getString(KEY_SUBSCRIPTION_ID)
            ?: return Result.failure()
        val store = EncryptedProfileStore(applicationContext.noBackupFilesDir)

        return try {
            val current = VaultProcessLock.mutex.withLock {
                withContext(Dispatchers.IO) { store.load() }
            }
            if (!current.settings.autoRefreshSubscriptions) return Result.success()
            val subscription = current.subscriptions.firstOrNull { it.id == subscriptionId }
                ?: return Result.success()

            val fetched = withContext(Dispatchers.IO) { SubscriptionFetcher.fetchWithMetadata(subscription.url, current.settings.allowInsecureSubscriptionCertificates) }
            val parsed = withContext(Dispatchers.Default) { ProfileParser.parseText(fetched.body).distinctBy { it.rawConfig } }
            if (parsed.isEmpty()) return Result.failure()

            VaultProcessLock.mutex.withLock {
                // Re-read after the network request: UI edits or a manual refresh may have
                // committed while this worker was downloading the subscription.
                val latest = withContext(Dispatchers.IO) { store.load() }
                val latestSubscription = latest.subscriptions.firstOrNull { it.id == subscriptionId }
                if (!latest.settings.autoRefreshSubscriptions || latestSubscription == null ||
                    latestSubscription.url != subscription.url
                ) {
                    // The user may have changed or removed this subscription while the fetch
                    // was running. Never apply a response fetched from an outdated URL.
                    return@withLock
                }
                val merged = SubscriptionManager.mergeRefresh(
                    latest,
                    subscriptionId,
                    parsed,
                    usage = fetched.usage,
                    webPageUrl = fetched.webPageUrl
                )
                withContext(Dispatchers.IO) { store.save(merged) }
                applicationContext.sendBroadcast(
                    Intent(ACTION_REFRESHED).setPackage(applicationContext.packageName)
                        .putExtra(KEY_SUBSCRIPTION_ID, subscriptionId)
                )
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            if (runAttemptCount < MAX_IO_RETRIES) Result.retry() else Result.failure()
        } catch (_: Exception) {
            // Avoid writing server credentials or response contents to WorkManager's logs.
            Result.failure()
        }
    }

    companion object {
        const val KEY_SUBSCRIPTION_ID = "subscription_id"
        const val ACTION_REFRESHED = "app.tornex.vpn.action.SUBSCRIPTION_REFRESHED"
        private const val MAX_IO_RETRIES = 4
    }
}
