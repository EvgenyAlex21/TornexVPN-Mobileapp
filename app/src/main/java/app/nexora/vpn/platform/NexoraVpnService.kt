package app.tornex.vpn.platform

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.ComponentName
import android.service.quicksettings.TileService
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.net.TrafficStats
import android.os.Build
import android.os.IBinder
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.tornex.vpn.R
import app.tornex.vpn.connection.ConnectionStateMachine
import app.tornex.vpn.connection.ReconnectPolicy
import app.tornex.vpn.data.EncryptedProfileStore
import app.tornex.vpn.engine.LibboxCommandRuntime
import app.tornex.vpn.engine.LibboxTrafficStats
import app.tornex.vpn.engine.LibboxTrafficBreakdown
import app.tornex.vpn.engine.config.SingBoxConfigBuilder
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Android VPN foreground service. TUN_READY confirms creation of a system TUN only;
 * it does not claim successful server authentication or end-to-end traffic.
 */
class TornexVpnService : VpnService() {
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "Tornex-VPN-Engine").apply { isDaemon = true }
    }
    private val reconnectScheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "Tornex-VPN-Reconnect").apply { isDaemon = true }
    }
    private val trafficScheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "Tornex-VPN-Traffic").apply { isDaemon = true }
    }
    private val trafficLock = Any()
    private val startInProgress = AtomicBoolean(false)
    private val connectionLifecycle = ConnectionStateMachine()

    @Volatile private var activeAttemptId: Long? = null
    @Volatile private var runtime: LibboxCommandRuntime? = null
    @Volatile private var lastConfig: String? = null
    /** Kept only in memory while this service is alive; it is regenerated from the encrypted vault after process death. */
    @Volatile private var reconnectConfig: String? = null
    @Volatile private var autoReconnectEnabled = true
    @Volatile private var userRequestedStop = false
    @Volatile private var retriesScheduled = 0
    @Volatile private var reconnectFuture: ScheduledFuture<*>? = null
    @Volatile private var trafficFuture: ScheduledFuture<*>? = null
    @Volatile private var nativeTrafficAvailable = false
    private var previousRxBytes = TrafficStats.UNSUPPORTED.toLong()
    private var previousTxBytes = TrafficStats.UNSUPPORTED.toLong()
    private var previousTrafficSampleAt = 0L
    private var sessionRxBytes = 0L
    private var sessionTxBytes = 0L
    @Volatile private var notificationBaseText: String = "Tornex VPN"

    override fun onBind(intent: Intent?): IBinder? =
        if (intent?.action == SERVICE_INTERFACE) super.onBind(intent) else null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                userRequestedStop = true
                activeAttemptId = null // Interrupt the startup TUN wait before the worker processes teardown.
                cancelPendingReconnect(clearSavedConfig = true)
                worker.execute { stopEngine(STATE_DISCONNECTED, "VPN отключён пользователем", stopService = true) }
                return START_NOT_STICKY
            }
            ACTION_SET_AUTO_RECONNECT -> {
                autoReconnectEnabled = intent.getBooleanExtra(EXTRA_AUTO_RECONNECT, true)
                getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
                    .putBoolean(PREF_AUTO_RECONNECT, autoReconnectEnabled)
                    .apply()
                if (!autoReconnectEnabled) {
                    cancelPendingReconnect(clearSavedConfig = runtime == null && !startInProgress.get())
                    if (runtime == null && !startInProgress.get()) {
                        sendState(STATE_FAILED, "Автоматическое восстановление отключено пользователем")
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                        return START_NOT_STICKY
                    }
                }
                return if (runtime != null || startInProgress.get()) START_STICKY else START_NOT_STICKY
            }
            ACTION_START -> {
                val suppliedConfigName = intent.getStringExtra(EXTRA_CONFIG_FILE)
                if (runtime != null || startInProgress.get()) {
                    suppliedConfigName?.let { VpnConfigFile.delete(this, it) }
                    val isTunReady = connectionLifecycle.status.phase == app.tornex.vpn.connection.ConnectionPhase.TUN_READY &&
                        runCatching { runtime?.hasTunInterface() == true }.getOrDefault(false)
                    if (isTunReady) {
                        sendState(STATE_TUN_READY, "Системный TUN уже создан; серверное соединение и передача трафика не подтверждены")
                    } else {
                        sendState(STATE_STARTING, "VPN уже запускается; повторный запуск не требуется")
                    }
                    return START_STICKY
                }
                if (!startInProgress.compareAndSet(false, true)) {
                    suppliedConfigName?.let { VpnConfigFile.delete(this, it) }
                    return START_STICKY
                }
                userRequestedStop = false
                retriesScheduled = 0
                cancelPendingReconnect(clearSavedConfig = true)
                autoReconnectEnabled = intent.getBooleanExtra(EXTRA_AUTO_RECONNECT, true)
                getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
                    .putBoolean(PREF_AUTO_RECONNECT, autoReconnectEnabled)
                    .apply()

                val attemptId = connectionLifecycle.beginAttempt()
                if (attemptId == null) {
                    suppliedConfigName?.let { VpnConfigFile.delete(this, it) }
                    startInProgress.set(false)
                    reportFailure(IllegalStateException("Предыдущая попытка VPN ещё не завершена"))
                    stopSelfResult(startId)
                    return START_NOT_STICKY
                }
                activeAttemptId = attemptId
                var configFileForCleanup: String? = suppliedConfigName
                try {
                    ensureNotificationChannel()
                    promoteToForeground("Подготовка VPN-туннеля…")
                    val permissionGranted = prepare(this) == null
                    connectionLifecycle.onPermissionResult(attemptId, permissionGranted)
                    if (!permissionGranted) throw IllegalStateException("Системное разрешение VPN не предоставлено")
                    sendState(STATE_STARTING, "Запуск VPN-движка")
                    val configName = configFileForCleanup
                        ?: throw IllegalArgumentException("Временная конфигурация VPN отсутствует")
                    worker.execute { startEngine(configName, startId, attemptId) }
                    configFileForCleanup = null // The worker now owns and consumes this one-shot file.
                } catch (error: Exception) {
                    configFileForCleanup?.let { VpnConfigFile.delete(this, it) }
                    connectionLifecycle.onFailure(attemptId, safeUserError(error))
                    activeAttemptId = null
                    startInProgress.set(false)
                    reportFailure(error)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelfResult(startId)
                    return START_NOT_STICKY
                }
                // The system can recreate a sticky service after process death. Recovery is
                // allowed only when the encrypted vault still requests auto-reconnect.
                return START_STICKY
            }
            null -> {
                if (restoreAfterProcessRestart(startId)) return START_STICKY
                // A sticky restart must still call startForeground in time, or Android kills the app.
                runCatching { ensureNotificationChannel(); promoteToForeground("Tornex VPN"); stopForeground(STOP_FOREGROUND_REMOVE) }
                stopSelfResult(startId)
                return START_NOT_STICKY
            }
            else -> {
                stopSelfResult(startId)
                return START_NOT_STICKY
            }
        }
    }

    private fun startEngine(configName: String, startId: Int, attemptId: Long) {
        try {
            val config = VpnConfigFile.consume(this, configName)
            reconnectConfig = config
            startEngineWithConfig(config, startId, attemptId)
        } catch (error: Exception) {
            handleStartFailure(error, attemptId)
        } catch (error: LinkageError) {
            handleStartFailure(error, attemptId)
        } finally {
            startInProgress.set(false)
        }
    }

    /** Starts libbox from an already validated, in-memory config (used for bounded retries). */
    private fun startEngineWithConfig(config: String, startId: Int, attemptId: Long) {
        try {
            check(runtime == null) { "VPN-сервис уже запущен" }
            lastConfig = config
            val instance = LibboxCommandRuntime(
                applicationContext,
                this,
                onNativeStop = {
                    worker.execute { handleUnexpectedNativeStop(attemptId) }
                },
                onNativeReload = {
                    worker.execute {
                        if (activeAttemptId != attemptId) return@execute
                        val saved = lastConfig
                        if (saved == null) {
                            handleStartFailure(IllegalStateException("Нет сохранённой конфигурации для перезапуска"), attemptId)
                        } else {
                            runCatching { runtime?.reload(saved) }
                                .onFailure { handleStartFailure(it, attemptId) }
                        }
                    }
                },
                onTraffic = ::handleNativeTrafficStats,
                onTrafficBreakdown = ::handleNativeTrafficBreakdown,
                onLatency = ::handleNativeLatency
            )
            runtime = instance
            instance.start(config)

            // startOrReloadService can dispatch OpenTun during service startup; never fake success if it did not.
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TUN_WAIT_SECONDS)
            while (System.nanoTime() < deadline) {
                if (activeAttemptId != attemptId) throw IllegalStateException("Попытка запуска VPN была отменена")
                if (instance.hasTunInterface()) {
                    check(connectionLifecycle.onNativeTunReady(attemptId, tunEstablished = true)) {
                        "Устаревшая попытка запуска VPN была отменена"
                    }
                    retriesScheduled = 0
                    sendState(STATE_TUN_READY, "Системный TUN создан; авторизация на сервере и передача трафика ещё не подтверждены")
                    startTrafficMonitor()
                    updateNotification("Tornex: системный TUN создан")
                    return
                }
                Thread.sleep(100)
            }
            throw IllegalStateException("Ядро не создало системный TUN-интерфейс за отведённое время")
        } catch (error: Exception) {
            handleStartFailure(error, attemptId)
        } catch (error: LinkageError) {
            handleStartFailure(error, attemptId)
        } finally {
            startInProgress.set(false)
        }
    }

    private fun handleStartFailure(error: Throwable, attemptId: Long) {
        if (activeAttemptId != attemptId) return // Ignore stale callbacks from an older retry.
        val message = safeUserError(error)
        activeAttemptId = null
        connectionLifecycle.onFailure(attemptId, message)
        val current = runtime
        runtime = null
        runCatching { current?.close() }
            .onFailure { Log.w(TAG, "Error closing failed libbox runtime (${it.javaClass.simpleName})") }
        lastConfig = null
        stopTrafficMonitor()
        VpnConfigFile.delete(this, null)
        sendState(STATE_FAILED, message)
        scheduleReconnectOrStop(message)
    }

    private fun handleUnexpectedNativeStop(attemptId: Long) {
        if (activeAttemptId != attemptId || userRequestedStop) return
        Log.w(TAG, "Native VPN service stopped unexpectedly; scheduling recovery")
        activeAttemptId = null
        val stopAttemptId = connectionLifecycle.beginStop()
        val current = runtime
        runtime = null
        runCatching { current?.close() }
            .onFailure { Log.w(TAG, "Error closing stopped libbox runtime (${it.javaClass.simpleName})") }
        if (stopAttemptId != null) connectionLifecycle.onNativeStopped(stopAttemptId)
        lastConfig = null
        stopTrafficMonitor()
        sendState(STATE_FAILED, "VPN-ядро неожиданно остановилось")
        scheduleReconnectOrStop("VPN-ядро неожиданно остановилось")
    }

    private fun scheduleReconnectOrStop(reason: String) {
        val allowed = ReconnectPolicy.shouldRetry(
            retriesScheduled = retriesScheduled,
            enabled = autoReconnectEnabled,
            userRequestedStop = userRequestedStop
        ) && !reconnectConfig.isNullOrBlank()

        if (!allowed) {
            reconnectConfig = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        val retryNumber = ++retriesScheduled
        val delayMillis = ReconnectPolicy.delayMillis(retryNumber)
        sendState(STATE_STARTING, "$reason. Повторная попытка $retryNumber/${ReconnectPolicy.MAX_RETRIES} через ${delayMillis / 1000} сек.")
        reconnectFuture?.cancel(false)
        reconnectFuture = reconnectScheduler.schedule({
            worker.execute { runReconnectAttempt(retryNumber) }
        }, delayMillis, TimeUnit.MILLISECONDS)
    }

    private fun runReconnectAttempt(retryNumber: Int) {
        reconnectFuture = null
        if (userRequestedStop || !autoReconnectEnabled || runtime != null) return
        if (VpnService.prepare(this) != null) {
            reconnectConfig = null
            sendState(STATE_FAILED, "Разрешение VPN отозвано Android; автоматическое восстановление остановлено")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        val config = reconnectConfig ?: loadReconnectConfigFromVault()
        if (config.isNullOrBlank()) {
            sendState(STATE_FAILED, "Не удалось восстановить конфигурацию из защищённого хранилища")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        reconnectConfig = config
        if (!startInProgress.compareAndSet(false, true)) {
            scheduleReconnectOrStop("Повторное подключение отложено: предыдущая операция ещё выполняется")
            return
        }
        val attemptId = connectionLifecycle.beginAttempt()
        if (attemptId == null) {
            startInProgress.set(false)
            sendState(STATE_FAILED, "Не удалось начать повторное подключение")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        activeAttemptId = attemptId
        if (!connectionLifecycle.onPermissionResult(attemptId, granted = true)) {
            activeAttemptId = null
            startInProgress.set(false)
            sendState(STATE_FAILED, "Не удалось подтвердить разрешение VPN для повтора")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        sendState(STATE_STARTING, "Автоматическое восстановление VPN: попытка $retryNumber/${ReconnectPolicy.MAX_RETRIES}")
        startEngineWithConfig(config, 0, attemptId)
    }

    private fun restoreAfterProcessRestart(startId: Int): Boolean {
        val preferences = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        // Android Always-on is the authoritative startup trigger after reboot. Otherwise
        // only restore a VPN that had been active and whose in-app reconnect option is on.
        val systemAlwaysOn = isAndroidAlwaysOnConfigured()
        val shouldResume = systemAlwaysOn || (preferences.getBoolean(PREF_WAS_ACTIVE, false) &&
            preferences.getBoolean(PREF_AUTO_RECONNECT, true))
        if (!shouldResume || userRequestedStop) return false

        return runCatching {
            ensureNotificationChannel()
            promoteToForeground("Восстановление VPN после перезапуска…")
            check(prepare(this) == null) { "Разрешение VPN недоступно после перезапуска" }
            val config = loadReconnectConfigFromVault()
                ?: throw IllegalStateException("Нет выбранного сервера в защищённом хранилище")
            val attemptId = connectionLifecycle.beginAttempt()
                ?: throw IllegalStateException("Не удалось начать восстановление VPN")
            activeAttemptId = attemptId
            autoReconnectEnabled = true
            userRequestedStop = false
            reconnectConfig = config
            retriesScheduled = 0
            check(connectionLifecycle.onPermissionResult(attemptId, granted = true))
            sendState(STATE_STARTING, "Восстановление VPN после перезапуска приложения")
            startInProgress.set(true)
            worker.execute { startEngineWithConfig(config, startId, attemptId) }
        }.onFailure { error ->
            Log.w(TAG, "VPN process recovery failed (${error.javaClass.simpleName})")
            sendState(STATE_FAILED, "Не удалось автоматически восстановить VPN. Запустите подключение вручную.")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelfResult(startId)
        }.isSuccess
    }

    private fun isAndroidAlwaysOnConfigured(): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            isAlwaysOn()
        } else {
            Settings.Secure.getString(contentResolver, "always_on_vpn_app") == packageName
        }
    }.getOrDefault(false)

    private fun loadReconnectConfigFromVault(): String? = runCatching {
        val snapshot = EncryptedProfileStore(noBackupFilesDir).load()
        if (!snapshot.settings.autoReconnect && !isAndroidAlwaysOnConfigured()) return@runCatching null
        val selected = snapshot.nodes.firstOrNull { it.id == snapshot.selectedNodeId }
            ?: snapshot.nodes.firstOrNull()
            ?: return@runCatching null
        SingBoxConfigBuilder.build(selected, snapshot.settings)
    }.getOrNull()

    private fun cancelPendingReconnect(clearSavedConfig: Boolean) {
        reconnectFuture?.cancel(false)
        reconnectFuture = null
        if (clearSavedConfig) {
            reconnectConfig = null
            retriesScheduled = 0
        }
    }

    private fun stopEngine(state: String, message: String, stopService: Boolean) {
        val attemptId = activeAttemptId
        activeAttemptId = null // Prevent close() callbacks from being interpreted as an unexpected stop.
        val stopAttemptId = if (state == STATE_DISCONNECTED) connectionLifecycle.beginStop() else null
        if (state == STATE_FAILED && attemptId != null) connectionLifecycle.onFailure(attemptId, message)

        val current = runtime
        runtime = null
        runCatching { current?.close() }.onFailure { Log.w(TAG, "Error while closing libbox (${it.javaClass.simpleName})") }
        if (stopAttemptId != null) connectionLifecycle.onNativeStopped(stopAttemptId)
        lastConfig = null
        stopTrafficMonitor()
        VpnConfigFile.delete(this, null)
        if (state == STATE_DISCONNECTED) cancelPendingReconnect(clearSavedConfig = true)
        sendState(state, message)
        if (stopService) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    /**
     * Samples Android's per-UID byte counters once per second while TUN is ready.
     * This is a useful live estimate, not a pure tunnel counter: app control traffic may be included.
     */
    private fun startTrafficMonitor() {
        stopTrafficMonitor()
        nativeTrafficAvailable = false
        synchronized(trafficLock) {
            sessionRxBytes = 0L
            sessionTxBytes = 0L
            previousRxBytes = TrafficStats.getUidRxBytes(Process.myUid())
            previousTxBytes = TrafficStats.getUidTxBytes(Process.myUid())
            previousTrafficSampleAt = SystemClock.elapsedRealtime()
        }
        publishTraffic(available = previousRxBytes >= 0L && previousTxBytes >= 0L, rxBps = 0L, txBps = 0L)
        trafficFuture = trafficScheduler.scheduleAtFixedRate(
            { sampleTrafficCounters() },
            1L,
            1L,
            TimeUnit.SECONDS
        )
    }

    private fun sampleTrafficCounters() {
        if (nativeTrafficAvailable) return
        val rxNow = TrafficStats.getUidRxBytes(Process.myUid())
        val txNow = TrafficStats.getUidTxBytes(Process.myUid())
        if (rxNow < 0L || txNow < 0L) {
            publishTraffic(available = false, rxBps = 0L, txBps = 0L)
            return
        }
        var rxRate = 0L
        var txRate = 0L
        synchronized(trafficLock) {
            val now = SystemClock.elapsedRealtime()
            val elapsed = (now - previousTrafficSampleAt).coerceAtLeast(1L)
            val rxDelta = if (previousRxBytes >= 0L && rxNow >= previousRxBytes) rxNow - previousRxBytes else 0L
            val txDelta = if (previousTxBytes >= 0L && txNow >= previousTxBytes) txNow - previousTxBytes else 0L
            sessionRxBytes = saturatingAdd(sessionRxBytes, rxDelta)
            sessionTxBytes = saturatingAdd(sessionTxBytes, txDelta)
            rxRate = rxDelta * 1000L / elapsed
            txRate = txDelta * 1000L / elapsed
            previousRxBytes = rxNow
            previousTxBytes = txNow
            previousTrafficSampleAt = now
        }
        publishTraffic(available = true, rxBps = rxRate, txBps = txRate, source = SOURCE_UID_ESTIMATE)
    }

    private fun handleNativeTrafficBreakdown(stats: LibboxTrafficBreakdown?) {
        val intent = Intent(ACTION_TRAFFIC)
            .setPackage(packageName)
            .putExtra(EXTRA_BREAKDOWN_AVAILABLE, stats != null)
        stats?.let {
            intent.putExtra(EXTRA_PROXY_RX_BYTES, it.proxyDownloadBytes.coerceAtLeast(0L))
                .putExtra(EXTRA_PROXY_TX_BYTES, it.proxyUploadBytes.coerceAtLeast(0L))
                .putExtra(EXTRA_DIRECT_RX_BYTES, it.directDownloadBytes.coerceAtLeast(0L))
                .putExtra(EXTRA_DIRECT_TX_BYTES, it.directUploadBytes.coerceAtLeast(0L))
        }
        sendBroadcast(intent)
    }

    private fun handleNativeLatency(latencyMillis: Long?) {
        sendBroadcast(
            Intent(ACTION_LATENCY)
                .setPackage(packageName)
                .putExtra(EXTRA_LATENCY_MS, latencyMillis?.takeIf { it >= 0L } ?: -1L)
        )
    }

    private fun handleNativeTrafficStats(stats: LibboxTrafficStats?) {
        if (stats == null || !stats.available) {
            nativeTrafficAvailable = false
            return
        }
        nativeTrafficAvailable = true
        sendBroadcast(
            Intent(ACTION_TRAFFIC)
                .setPackage(packageName)
                .putExtra(EXTRA_TRAFFIC_AVAILABLE, true)
                .putExtra(EXTRA_RX_BYTES, stats.downloadTotalBytes.coerceAtLeast(0L))
                .putExtra(EXTRA_TX_BYTES, stats.uploadTotalBytes.coerceAtLeast(0L))
                .putExtra(EXTRA_RX_BPS, stats.downloadBytesPerSecond.coerceAtLeast(0L))
                .putExtra(EXTRA_TX_BPS, stats.uploadBytesPerSecond.coerceAtLeast(0L))
                .putExtra(EXTRA_TRAFFIC_SOURCE, SOURCE_LIBBOX)
        )
        updateTrafficNotification(stats.downloadBytesPerSecond, stats.uploadBytesPerSecond)
    }

    private fun publishTraffic(available: Boolean, rxBps: Long, txBps: Long, source: String = SOURCE_UID_ESTIMATE) {
        val rx: Long
        val tx: Long
        synchronized(trafficLock) {
            rx = sessionRxBytes
            tx = sessionTxBytes
        }
        sendBroadcast(
            Intent(ACTION_TRAFFIC)
                .setPackage(packageName)
                .putExtra(EXTRA_TRAFFIC_AVAILABLE, available)
                .putExtra(EXTRA_RX_BYTES, rx)
                .putExtra(EXTRA_TX_BYTES, tx)
                .putExtra(EXTRA_RX_BPS, rxBps)
                .putExtra(EXTRA_TX_BPS, txBps)
                .putExtra(EXTRA_TRAFFIC_SOURCE, if (available) source else SOURCE_NONE)
        )
        if (available) updateTrafficNotification(rxBps, txBps)
    }

    private fun updateTrafficNotification(rxBps: Long, txBps: Long) {
        val preferences = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        if (preferences.getString(PREF_STATE, STATE_DISCONNECTED) != STATE_TUN_READY) return
        val showSpeed = preferences.getBoolean(PREF_SHOW_SPEED_NOTIFICATION, true)
        val text = if (showSpeed) {
            "${notificationBaseText} · ↓ ${formatNotificationRate(rxBps)} · ↑ ${formatNotificationRate(txBps)}"
        } else notificationBaseText
        runCatching { getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(text)) }
            .onFailure { Log.d(TAG, "Unable to refresh VPN notification (${it.javaClass.simpleName})") }
    }

    private fun formatNotificationRate(value: Long): String {
        val amount = value.coerceAtLeast(0L).toDouble()
        return when {
            amount < 1024.0 -> "${amount.toLong()} B/s"
            amount < 1024.0 * 1024.0 -> String.format(java.util.Locale.US, "%.1f KB/s", amount / 1024.0)
            else -> String.format(java.util.Locale.US, "%.1f MB/s", amount / (1024.0 * 1024.0))
        }
    }

    private fun stopTrafficMonitor() {
        nativeTrafficAvailable = false
        synchronized(trafficLock) {
            trafficFuture?.cancel(false)
            trafficFuture = null
            previousRxBytes = TrafficStats.UNSUPPORTED.toLong()
            previousTxBytes = TrafficStats.UNSUPPORTED.toLong()
            previousTrafficSampleAt = 0L
            sessionRxBytes = 0L
            sessionTxBytes = 0L
        }
        if (!trafficScheduler.isShutdown) publishTraffic(available = false, rxBps = 0L, txBps = 0L)
    }

    private fun saturatingAdd(left: Long, right: Long): Long =
        if (Long.MAX_VALUE - left < right) Long.MAX_VALUE else left + right

    private fun reportFailure(error: Exception) {
        Log.e(TAG, "VPN service could not start (${error.javaClass.simpleName})")
        sendState(STATE_FAILED, safeUserError(error))
    }

    private fun safeUserError(error: Throwable): String {
        val name = error.javaClass.simpleName
        val messages = generateSequence(error) { it.cause }
            .take(8)
            .mapNotNull { it.message?.take(512) }
            .joinToString(" ")
        val deviceLimit = listOf(
            "device limit", "too many devices", "maximum devices", "max devices", "concurrent device",
            "simultaneous connections", "maximum number of connections", "too many concurrent connections",
            "concurrent connections limit", "session limit", "device quota", "limit of devices", "device count",
            "устройств достигнут", "лимит устройств", "максимальное количество устройств", "превышено количество устройств",
            "слишком много устройств", "лимит сеансов", "лимит сессий", "одновременных подключений"
        ).any { messages.contains(it, ignoreCase = true) }
        val base = when {
            deviceLimit -> "Провайдер отклонил подключение: достигнут лимит одновременных устройств или сеансов. Отключите одно из устройств в кабинете провайдера либо обратитесь в его поддержку."
            error is ClassNotFoundException || error is LinkageError || name.contains("UnsatisfiedLink") || name.contains("NoClassDef") ->
                "Не удалось загрузить libbox для этой сборки Android"
            messages.contains("разрешение", true) -> "Android не предоставил разрешение VPN"
            messages.contains("TUN", true) -> "Не удалось создать системный VPN-туннель"
            error is UnsupportedOperationException -> "Конфигурация использует неподдерживаемую функцию Android"
            else -> "Не удалось запустить VPN. Проверьте конфигурацию и доступность сервера"
        }
        return if (deviceLimit) base else "$base\n${technicalDetail(error)}"
    }

    /** Root cause for diagnostics, with URLs, UUIDs and long tokens removed so no secrets reach the UI. */
    private fun technicalDetail(error: Throwable): String {
        val root = generateSequence(error) { it.cause }.take(8).last()
        val text = (root.message ?: "").take(200)
            .replace(Regex("[A-Za-z][A-Za-z0-9+.-]*://\\S+"), "<url>")
            .replace(Regex("[0-9a-fA-F]{8}-[0-9a-fA-F-]{27}"), "<id>")
            .replace(Regex("[A-Za-z0-9+/_=-]{32,}"), "<token>")
        return "Причина: ${root.javaClass.simpleName}" + if (text.isNotBlank()) " — $text" else ""
    }

    private fun promoteToForeground(text: String) {
        notificationBaseText = text
        val notification = buildNotification(text)
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                // Android permits this type for VPN apps once the OS recognizes an active VPN.
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
            } catch (error: RuntimeException) {
                // Android may throw ForegroundServiceTypeNotAllowedException for SYSTEM_EXEMPTED
                // before the OS recognizes this service as an active VPN. Some SDK stubs do not
                // expose that concrete exception, so match its platform class name without linking
                // against an unavailable symbol. Do not mask unrelated startForeground failures.
                if (error.javaClass.name != "android.app.ForegroundServiceTypeNotAllowedException") {
                    throw error
                }
                // The fallback is declared in the manifest together with its special-use subtype.
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            }
        } else {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, 0)
        }
    }

    private fun updateNotification(text: String) {
        notificationBaseText = text
        val preferences = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        val showSpeed = preferences.getBoolean(PREF_SHOW_SPEED_NOTIFICATION, true)
        val finalText = if (showSpeed && preferences.getString(PREF_STATE, STATE_DISCONNECTED) == STATE_TUN_READY) {
            "$text · скорость появится после первого замера"
        } else text
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(finalText))
    }

    private fun buildNotification(text: String) = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_launcher)
        .setContentTitle(getString(R.string.app_name))
        .setContentText(text)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .build()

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

    private fun sendState(state: String, message: String) {
        val preferences = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        preferences.edit()
            .putString(PREF_STATE, state)
            .putString(PREF_MESSAGE, message.take(480))
            .putInt(PREF_PID, Process.myPid())
            .putBoolean(PREF_WAS_ACTIVE, state == STATE_STARTING || state == STATE_TUN_READY)
            .apply()
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName).putExtra(EXTRA_STATE, state).putExtra(EXTRA_MESSAGE, message))
        runCatching { TileService.requestListeningState(this, ComponentName(this, TornexQuickSettingsTileService::class.java)) }
    }

    override fun onRevoke() {
        userRequestedStop = true
        cancelPendingReconnect(clearSavedConfig = true)
        worker.execute { stopEngine(STATE_DISCONNECTED, "Разрешение VPN отозвано Android", stopService = true) }
        super.onRevoke()
    }

    override fun onDestroy() {
        userRequestedStop = true
        cancelPendingReconnect(clearSavedConfig = true)
        val activeRuntime = runtime
        runtime = null
        activeAttemptId = null
        if (activeRuntime != null) {
            val stopAttemptId = connectionLifecycle.beginStop()
            runCatching { activeRuntime.close() }
            if (stopAttemptId != null) connectionLifecycle.onNativeStopped(stopAttemptId)
            sendState(STATE_DISCONNECTED, "VPN-служба остановлена Android")
        }
        stopTrafficMonitor()
        reconnectScheduler.shutdownNow()
        trafficScheduler.shutdownNow()
        worker.shutdownNow()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "app.tornex.vpn.action.START"
        const val ACTION_STOP = "app.tornex.vpn.action.STOP"
        const val ACTION_STATUS = "app.tornex.vpn.action.STATUS"
        const val ACTION_TRAFFIC = "app.tornex.vpn.action.TRAFFIC"
        const val ACTION_LATENCY = "app.tornex.vpn.action.LATENCY"
        const val ACTION_SET_AUTO_RECONNECT = "app.tornex.vpn.action.SET_AUTO_RECONNECT"
        const val EXTRA_CONFIG_FILE = "config_file"
        const val EXTRA_AUTO_RECONNECT = "auto_reconnect"
        const val EXTRA_STATE = "state"
        const val EXTRA_MESSAGE = "message"
        const val EXTRA_TRAFFIC_AVAILABLE = "traffic_available"
        const val EXTRA_RX_BYTES = "rx_bytes"
        const val EXTRA_TX_BYTES = "tx_bytes"
        const val EXTRA_RX_BPS = "rx_bytes_per_second"
        const val EXTRA_TX_BPS = "tx_bytes_per_second"
        const val EXTRA_TRAFFIC_SOURCE = "traffic_source"
        const val EXTRA_BREAKDOWN_AVAILABLE = "traffic_breakdown_available"
        const val EXTRA_PROXY_RX_BYTES = "proxy_rx_bytes"
        const val EXTRA_PROXY_TX_BYTES = "proxy_tx_bytes"
        const val EXTRA_DIRECT_RX_BYTES = "direct_rx_bytes"
        const val EXTRA_DIRECT_TX_BYTES = "direct_tx_bytes"
        const val EXTRA_LATENCY_MS = "latency_ms"
        const val SOURCE_LIBBOX = "libbox"
        const val SOURCE_UID_ESTIMATE = "uid_estimate"
        const val SOURCE_NONE = "none"
        const val STATE_DISCONNECTED = "DISCONNECTED"
        const val STATE_STARTING = "STARTING"
        const val STATE_TUN_READY = VpnRuntimeStatus.TUN_READY
        @Deprecated("TUN creation is not proof of remote connectivity; use STATE_TUN_READY")
        const val STATE_CONNECTED = "CONNECTED" // Legacy state value, normalized on read.
        const val STATE_FAILED = "FAILED"
        const val PREFERENCES = "vpn_runtime_state"
        const val PREF_STATE = "state"
        const val PREF_MESSAGE = "message"
        const val PREF_PID = "service_pid"
        const val PREF_WAS_ACTIVE = "was_active"
        const val PREF_AUTO_RECONNECT = "auto_reconnect"
        const val PREF_SHOW_SPEED_NOTIFICATION = "show_speed_notification"
        private const val CHANNEL_ID = "Tornex_vpn_status"
        private const val NOTIFICATION_ID = 7301
        private const val TUN_WAIT_SECONDS = 12L
        private const val TAG = "TornexVpnService"
    }
}
