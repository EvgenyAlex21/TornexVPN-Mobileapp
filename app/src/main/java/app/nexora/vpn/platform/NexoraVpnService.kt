package app.tornex.vpn.platform

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.IBinder
import android.os.Process
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.tornex.vpn.R
import app.tornex.vpn.connection.ConnectionStateMachine
import app.tornex.vpn.engine.LibboxCommandRuntime
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Android VPN foreground service. The UI status means only that libbox created the system TUN; remote connectivity is not implied. */
class TornexVpnService : VpnService() {
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "Tornex-VPN-Engine").apply { isDaemon = true }
    }
    private val startInProgress = AtomicBoolean(false)
    private val connectionLifecycle = ConnectionStateMachine()
    @Volatile private var activeAttemptId: Long? = null
    @Volatile private var runtime: LibboxCommandRuntime? = null
    @Volatile private var lastConfig: String? = null

    override fun onBind(intent: Intent?): IBinder? {
        return if (intent?.action == SERVICE_INTERFACE) super.onBind(intent) else null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                worker.execute { stopEngine("DISCONNECTED", "VPN отключён пользователем", stopService = true) }
            }
            ACTION_START -> {
                if (runtime != null) {
                    sendState(STATE_TUN_READY, "Системный TUN уже создан; серверное соединение и передача трафика не подтверждены")
                    return START_NOT_STICKY
                }
                if (!startInProgress.compareAndSet(false, true)) return START_NOT_STICKY
                val attemptId = connectionLifecycle.beginAttempt()
                if (attemptId == null) {
                    startInProgress.set(false)
                    reportFailure(IllegalStateException("Предыдущая попытка VPN ещё не завершена"))
                    stopSelfResult(startId)
                    return START_NOT_STICKY
                }
                activeAttemptId = attemptId
                try {
                    ensureNotificationChannel()
                    promoteToForeground("Подготовка VPN-туннеля…")
                    val permissionGranted = prepare(this) == null
                    connectionLifecycle.onPermissionResult(attemptId, permissionGranted)
                    if (!permissionGranted) throw IllegalStateException("Системное разрешение VPN не предоставлено")
                    sendState(STATE_STARTING, "Запуск VPN-движка")
                    val configName = intent.getStringExtra(EXTRA_CONFIG_FILE)
                        ?: throw IllegalArgumentException("Временная конфигурация VPN отсутствует")
                    worker.execute { startEngine(configName, startId, attemptId) }
                } catch (error: Exception) {
                    connectionLifecycle.onFailure(attemptId, safeUserError(error))
                    activeAttemptId = null
                    startInProgress.set(false)
                    reportFailure(error)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelfResult(startId)
                }
            }
            else -> stopSelfResult(startId)
        }
        return START_NOT_STICKY
    }

    private fun startEngine(configName: String, startId: Int, attemptId: Long) {
        try {
            check(runtime == null) { "VPN-сервис уже запущен" }
            val config = VpnConfigFile.consume(this, configName)
            lastConfig = config
            val instance = LibboxCommandRuntime(
                applicationContext,
                this,
                onNativeStop = {
                    worker.execute { stopEngine(STATE_DISCONNECTED, "VPN остановлен ядром", stopService = true) }
                },
                onNativeReload = {
                    worker.execute {
                        val saved = lastConfig
                        if (saved == null) {
                            stopEngine(STATE_FAILED, "Ядро запросило перезапуск без сохранённой конфигурации", stopService = true)
                        } else {
                            runCatching { runtime?.reload(saved) }
                                .onFailure { stopEngine(STATE_FAILED, "Не удалось безопасно перезагрузить VPN-конфигурацию", stopService = true) }
                        }
                    }
                }
            )
            runtime = instance
            instance.start(config)

            // startOrReloadService can dispatch OpenTun during service startup; never fake success if it did not.
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TUN_WAIT_SECONDS)
            while (System.nanoTime() < deadline) {
                if (isTunEstablished()) {
                    check(connectionLifecycle.onNativeTunReady(attemptId, tunEstablished = true)) {
                        "Устаревшая попытка запуска VPN была отменена"
                    }
                    sendState(STATE_TUN_READY, "Системный TUN создан; авторизация на сервере и передача трафика ещё не подтверждены")
                    updateNotification("Tornex: системный TUN создан")
                    startInProgress.set(false)
                    return
                }
                Thread.sleep(100)
            }
            throw IllegalStateException("Ядро не создало системный TUN-интерфейс за отведённое время")
        } catch (error: Exception) {
            Log.e(TAG, "VPN startup failed (${error.javaClass.simpleName})")
            connectionLifecycle.onFailure(attemptId, safeUserError(error))
            stopEngine(STATE_FAILED, safeUserError(error), stopService = true)
        } catch (error: LinkageError) {
            Log.e(TAG, "Native libbox linkage failed (${error.javaClass.simpleName})")
            connectionLifecycle.onFailure(attemptId, safeUserError(error))
            stopEngine(STATE_FAILED, safeUserError(error), stopService = true)
        } finally {
            startInProgress.set(false)
        }
    }

    private fun isTunEstablished(): Boolean = runtime?.hasTunInterface() == true

    private fun stopEngine(state: String, message: String, stopService: Boolean) {
        val attemptId = activeAttemptId
        val stopAttemptId = if (state == STATE_DISCONNECTED) connectionLifecycle.beginStop() else null
        if (state == STATE_FAILED && attemptId != null) connectionLifecycle.onFailure(attemptId, message)

        val current = runtime
        runtime = null
        runCatching { current?.close() }.onFailure { Log.w(TAG, "Error while closing libbox (${it.javaClass.simpleName})") }
        if (stopAttemptId != null) connectionLifecycle.onNativeStopped(stopAttemptId)
        activeAttemptId = null
        lastConfig = null
        VpnConfigFile.delete(this, null)
        sendState(state, message)
        if (stopService) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun reportFailure(error: Exception) {
        Log.e(TAG, "VPN service could not start (${error.javaClass.simpleName})")
        sendState(STATE_FAILED, safeUserError(error))
    }

    private fun safeUserError(error: Throwable): String {
        val name = error.javaClass.simpleName
        return when {
            error is ClassNotFoundException || error is LinkageError || name.contains("UnsatisfiedLink") || name.contains("NoClassDef") ->
                "Не удалось загрузить libbox для этой сборки Android"
            error.message?.contains("разрешение", true) == true -> "Android не предоставил разрешение VPN"
            error.message?.contains("TUN", true) == true -> "Не удалось создать системный VPN-туннель"
            error is UnsupportedOperationException -> "Конфигурация использует неподдерживаемую функцию Android"
            else -> "Не удалось запустить VPN. Проверьте конфигурацию и доступность сервера"
        }
    }

    private fun promoteToForeground(text: String) {
        val notification = buildNotification(text)
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(text))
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
        getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
            .putString(PREF_STATE, state)
            .putString(PREF_MESSAGE, message.take(240))
            .putInt(PREF_PID, Process.myPid())
            .apply()
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName).putExtra(EXTRA_STATE, state).putExtra(EXTRA_MESSAGE, message))
    }

    override fun onRevoke() {
        worker.execute { stopEngine(STATE_DISCONNECTED, "Разрешение VPN отозвано Android", stopService = true) }
        super.onRevoke()
    }

    override fun onDestroy() {
        val activeRuntime = runtime
        runtime = null
        if (activeRuntime != null) {
            val stopAttemptId = connectionLifecycle.beginStop()
            runCatching { activeRuntime.close() }
            if (stopAttemptId != null) connectionLifecycle.onNativeStopped(stopAttemptId)
            activeAttemptId = null
            // Do not leave a persisted active state after an orderly service teardown.
            sendState(STATE_DISCONNECTED, "VPN-служба остановлена Android")
        }
        worker.shutdownNow()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "app.tornex.vpn.action.START"
        const val ACTION_STOP = "app.tornex.vpn.action.STOP"
        const val ACTION_STATUS = "app.tornex.vpn.action.STATUS"
        const val EXTRA_CONFIG_FILE = "config_file"
        const val EXTRA_STATE = "state"
        const val EXTRA_MESSAGE = "message"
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
        private const val CHANNEL_ID = "Tornex_vpn_status"
        private const val NOTIFICATION_ID = 7301
        private const val TUN_WAIT_SECONDS = 12L
        private const val TAG = "TornexVpnService"
    }
}
