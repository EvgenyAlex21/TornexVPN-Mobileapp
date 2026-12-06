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
import app.tornex.vpn.MainActivity
import app.tornex.vpn.R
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

            val hwid = if (current.settings.sendHwidInCookie || subscription.sendHwidCookie) {
                val preferences = applicationContext.getSharedPreferences("Tornex_subscription_identity", Context.MODE_PRIVATE)
                preferences.getString("hwid", null) ?: java.util.UUID.randomUUID().toString().also {
                    preferences.edit().putString("hwid", it).commit()
                }
            } else null
            val cookie = hwid?.let { "HWID=$it" }
            val fetched = withContext(Dispatchers.IO) {
                SubscriptionFetcher.fetchWithMetadata(
                    urlText = subscription.url,
                    allowInsecureTls = subscription.allowInsecureTls || current.settings.allowInsecureSubscriptionCertificates,
                    userAgent = current.settings.subscriptionUserAgent,
                    hwidCookie = cookie,
                    timeoutSeconds = current.settings.subscriptionRequestTimeoutSeconds
                )
            }
            val parsed = withContext(Dispatchers.Default) { ProfileParser.parseText(fetched.body).distinctBy { it.rawConfig } }
            if (parsed.isEmpty()) return Result.failure()

            var refreshedNodeCount: Int? = null
            var refreshedName: String? = null
            var shouldNotify = false
            VaultProcessLock.mutex.withLock {
                val latest = withContext(Dispatchers.IO) { store.load() }
                val latestSubscription = latest.subscriptions.firstOrNull { it.id == subscriptionId }
                if (!latest.settings.autoRefreshSubscriptions || latestSubscription == null ||
                    latestSubscription.url != subscription.url
                ) {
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
                runCatching {
                    SubscriptionExpiryNotificationScheduler.sync(
                        context = applicationContext,
                        hasExpiringSubscriptions = merged.subscriptions.any {
                            (it.usage?.expiresAtEpochSeconds ?: 0L) > 0L
                        }
                    )
                }.onFailure {
                    android.util.Log.w("TornexExpiry", "Не удалось обновить планировщик уведомлений о сроке подписки", it)
                }
                refreshedNodeCount = merged.subscriptions.firstOrNull { it.id == subscriptionId }?.nodeIds?.size
                refreshedName = latestSubscription.name
                shouldNotify = latest.settings.notifyOnSubscriptionUpdate
                applicationContext.sendBroadcast(
                    Intent(ACTION_REFRESHED).setPackage(applicationContext.packageName)
                        .putExtra(KEY_SUBSCRIPTION_ID, subscriptionId)
                )
            }
            if (shouldNotify && refreshedNodeCount != null) {
                postRefreshNotification(refreshedName.orEmpty(), refreshedNodeCount ?: 0)
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            if (runAttemptCount < MAX_IO_RETRIES) Result.retry() else Result.failure()
        } catch (_: Exception) {
            Result.failure()
        }
    }

    private fun postRefreshNotification(subscriptionName: String, nodeCount: Int) {
        val context = applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager.getNotificationChannel(NOTIFICATION_CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    NOTIFICATION_CHANNEL_ID,
                    "Обновления подписок",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply { description = "Уведомления об успешном обновлении VPN-подписок Tornex" }
            )
        }
        val openApp = PendingIntent.getActivity(
            context,
            7411,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val safeName = subscriptionName.replace(Regex("[\\r\\n\\t]+"), " ").take(96).ifBlank { "Подписка" }
        val notificationBuilder = NotificationCompat.Builder(context, NOTIFICATION_CHANNEL_ID)
        notificationBuilder.setSmallIcon(R.drawable.ic_stat_tornex)
        notificationBuilder.setContentTitle("Подписка обновлена")
        notificationBuilder.setContentText("$safeName · серверов: $nodeCount")
        notificationBuilder.setStyle(
            NotificationCompat.BigTextStyle().bigText("$safeName успешно обновлена. Серверов: $nodeCount.")
        )
        notificationBuilder.setContentIntent(openApp)
        notificationBuilder.setAutoCancel(true)
        notificationBuilder.setOnlyAlertOnce(true)
        notificationBuilder.setPriority(NotificationCompat.PRIORITY_DEFAULT)
        val notification = notificationBuilder.build()
        NotificationManagerCompat.from(context).notify(
            (subscriptionName.hashCode() and 0x7fffffff).coerceAtLeast(1),
            notification
        )
    }

    companion object {
        private const val NOTIFICATION_CHANNEL_ID = "Tornex_subscription_updates"
        const val KEY_SUBSCRIPTION_ID = "subscription_id"
        const val ACTION_REFRESHED = "app.tornex.vpn.action.SUBSCRIPTION_REFRESHED"
        private const val MAX_IO_RETRIES = 4
    }
}
