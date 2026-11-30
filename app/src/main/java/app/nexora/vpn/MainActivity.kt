package app.tornex.vpn

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.content.Context
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.net.VpnService
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tornex.vpn.data.AppSnapshot
import app.tornex.vpn.data.AppSettings
import app.tornex.vpn.data.EncryptedProfileStore
import app.tornex.vpn.data.VaultProcessLock
import app.tornex.vpn.data.SnapshotDelta
import app.tornex.vpn.data.EncryptedBackup
import app.tornex.vpn.data.NodeProfile
import app.tornex.vpn.data.SubscriptionProfile
import app.tornex.vpn.data.SubscriptionUsage
import app.tornex.vpn.importer.ProfileParser
import app.tornex.vpn.qr.QrCodeEncoder
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import app.tornex.vpn.diagnostics.EndpointProbe
import app.tornex.vpn.diagnostics.toUiText
import app.tornex.vpn.engine.LibboxConfigValidator
import app.tornex.vpn.engine.LibboxRuntimeInitializer
import app.tornex.vpn.engine.config.SingBoxConfigBuilder
import app.tornex.vpn.engine.config.RoutingPolicyCompiler
import app.tornex.vpn.importer.SubscriptionFetcher
import app.tornex.vpn.subscription.SubscriptionManager
import app.tornex.vpn.subscription.SubscriptionRefreshScheduler
import app.tornex.vpn.platform.TornexVpnService
import app.tornex.vpn.platform.VpnRuntimeStatus
import app.tornex.vpn.platform.VpnConfigFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.util.UUID

class MainActivity : ComponentActivity() {
    private var pendingImportText by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingImportText = extractImportText(intent)
        val store = EncryptedProfileStore(noBackupFilesDir)
        setContent {
            TornexApp(
                store = store,
                initialImportText = pendingImportText,
                onImportIntentConsumed = {
                    pendingImportText = null
                    setIntent(Intent(this, MainActivity::class.java))
                }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingImportText = extractImportText(intent)
    }

    private fun extractImportText(source: Intent?): String? {
        if (source == null) return null
        return when (source.action) {
            Intent.ACTION_SEND -> source.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            Intent.ACTION_PROCESS_TEXT -> source.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            else -> source.dataString
        }?.trim()?.takeIf { it.isNotEmpty() }
    }
}

private data class LaunchableApp(val packageName: String, val label: String)

private data class TrafficUiState(
    val available: Boolean = false,
    val receivedBytes: Long = 0L,
    val sentBytes: Long = 0L,
    val receiveBytesPerSecond: Long = 0L,
    val sendBytesPerSecond: Long = 0L,
    val source: String = "none"
)

private fun loadLaunchableApps(context: Context): List<LaunchableApp> {
    val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val manager = context.packageManager
    val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        manager.queryIntentActivities(query, PackageManager.ResolveInfoFlags.of(0L))
    } else {
        @Suppress("DEPRECATION")
        manager.queryIntentActivities(query, 0)
    }
    return resolved.mapNotNull { info ->
        val packageName = info.activityInfo?.packageName ?: return@mapNotNull null
        if (packageName == context.packageName) return@mapNotNull null
        val label = info.loadLabel(manager)?.toString()?.takeIf { it.isNotBlank() } ?: packageName
        LaunchableApp(packageName, label)
    }.distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
}

private enum class BackupDialogMode { EXPORT, IMPORT }

private enum class Tab(val title: String) {
    HOME("Главная"), SERVERS("Серверы"), ROUTING("Маршруты"), SETTINGS("Настройки")
}

private val TornexColors = darkColorScheme(
    primary = Color(0xFF66E0C2),
    onPrimary = Color(0xFF06251F),
    secondary = Color(0xFF8DAAFF),
    background = Color(0xFF0A1020),
    surface = Color(0xFF111B2E),
    surfaceVariant = Color(0xFF1A2940),
    onSurface = Color(0xFFEAF1FF),
    onSurfaceVariant = Color(0xFFA8B5C9),
    error = Color(0xFFFF7B83)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TornexApp(store: EncryptedProfileStore, initialImportText: String?, onImportIntentConsumed: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snapshotWriteMutex = remember { VaultProcessLock.mutex }
    var snapshot by remember { mutableStateOf(AppSnapshot()) }
    var snapshotRevision by remember { mutableStateOf(0L) }
    var isLoaded by remember { mutableStateOf(false) }
    var vaultAvailable by remember { mutableStateOf(false) }
    var activeTab by remember { mutableStateOf(Tab.HOME) }
    var showImportDialog by remember { mutableStateOf(false) }
    var showEngineInfo by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var isImporting by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    var pendingExportContent by remember { mutableStateOf<String?>(null) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var qrTitle by remember { mutableStateOf("") }
    var notificationsAllowed by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )
    }
    var pendingBackupBytes by remember { mutableStateOf<ByteArray?>(null) }
    var importedBackupBytes by remember { mutableStateOf<ByteArray?>(null) }
    var backupDialogMode by remember { mutableStateOf<BackupDialogMode?>(null) }
    var backupPassphrase by remember { mutableStateOf("") }
    var backupPassphraseConfirm by remember { mutableStateOf("") }
    var refreshingSubscriptionId by remember { mutableStateOf<String?>(null) }
    var probingNodeId by remember { mutableStateOf<String?>(null) }
    var probeResults by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var trafficStats by remember { mutableStateOf(TrafficUiState()) }
    var vpnLatencyMs by remember { mutableStateOf<Long?>(null) }
    var nodePendingDelete by remember { mutableStateOf<NodeProfile?>(null) }
    var subscriptionPendingDelete by remember { mutableStateOf<SubscriptionProfile?>(null) }
    var launchableApps by remember { mutableStateOf(emptyList<LaunchableApp>()) }
    val initialVpnState = remember(context) {
        val prefs = context.getSharedPreferences(TornexVpnService.PREFERENCES, Context.MODE_PRIVATE)
        VpnRuntimeStatus.normalizeForProcess(
            persistedState = prefs.getString(TornexVpnService.PREF_STATE, TornexVpnService.STATE_DISCONNECTED),
            persistedMessage = prefs.getString(TornexVpnService.PREF_MESSAGE, ""),
            persistedPid = prefs.getInt(TornexVpnService.PREF_PID, -1),
            currentPid = android.os.Process.myPid()
        )
    }
    var vpnStatus by remember { mutableStateOf(initialVpnState.state) }
    var vpnMessage by remember { mutableStateOf(initialVpnState.message) }
    var pendingVpnConfigFile by remember { mutableStateOf<String?>(null) }

    fun notifyUser(text: String) {
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }

    fun startVpnService(configFileName: String) {
        val serviceIntent = Intent(context, TornexVpnService::class.java)
            .setAction(TornexVpnService.ACTION_START)
            .putExtra(TornexVpnService.EXTRA_CONFIG_FILE, configFileName)
            .putExtra(TornexVpnService.EXTRA_AUTO_RECONNECT, snapshot.settings.autoReconnect)
        ContextCompat.startForegroundService(context, serviceIntent)
        vpnStatus = TornexVpnService.STATE_STARTING
        vpnMessage = "Подготовка VPN-туннеля"
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val configFileName = pendingVpnConfigFile
        pendingVpnConfigFile = null
        if (result.resultCode == android.app.Activity.RESULT_OK && !configFileName.isNullOrBlank()) {
            runCatching { startVpnService(configFileName) }
                .onFailure {
                    VpnConfigFile.delete(context, configFileName)
                    notifyUser("Не удалось запустить VPN-сервис. Проверьте разрешение и сборку приложения.")
                }
        } else {
            VpnConfigFile.delete(context, configFileName)
            notifyUser("Разрешение VPN не предоставлено")
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsAllowed = granted
        notifyUser(if (granted) "Уведомления разрешены" else "Уведомления отключены. Работа VPN не должна зависеть от них.")
    }
    val notificationSettingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        notificationsAllowed = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    fun openNotificationSettings() {
        if (Build.VERSION.SDK_INT >= 26) {
            runCatching {
                notificationSettingsLauncher.launch(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                )
            }.onFailure { notifyUser("Не удалось открыть настройки уведомлений приложения") }
        }
    }

    fun requestNotifications() {
        if (Build.VERSION.SDK_INT < 33) {
            notificationsAllowed = true
            notifyUser("На этой версии Android отдельное разрешение на уведомления не требуется")
            return
        }
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    fun connectVpn() {
        val selected = snapshot.nodes.firstOrNull { it.id == snapshot.selectedNodeId } ?: snapshot.nodes.firstOrNull()
        if (selected == null) {
            notifyUser("Сначала импортируйте и выберите VPN-сервер")
            return
        }
        if (!vaultAvailable) {
            notifyUser("Защищённое хранилище недоступно; подключение заблокировано")
            return
        }
        runCatching {
            val config = SingBoxConfigBuilder.build(selected, snapshot.settings)
            VpnConfigFile.write(context, config)
        }.onSuccess { fileName ->
            val permissionIntent = VpnService.prepare(context)
            if (permissionIntent != null) {
                pendingVpnConfigFile = fileName
                vpnPermissionLauncher.launch(permissionIntent)
            } else {
                runCatching { startVpnService(fileName) }
                    .onFailure {
                        VpnConfigFile.delete(context, fileName)
                        notifyUser("Не удалось запустить VPN-сервис")
                    }
            }
        }.onFailure { notifyUser("Не удалось подготовить VPN-конфигурацию: ${it.message}") }
    }

    fun disconnectVpn() {
        runCatching {
            context.startService(Intent(context, TornexVpnService::class.java).setAction(TornexVpnService.ACTION_STOP))
        }.onFailure { notifyUser("Не удалось отправить команду отключения VPN") }
    }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receivedContext: Context?, intent: Intent?) {
                when (intent?.action) {
                    TornexVpnService.ACTION_STATUS -> {
                        vpnStatus = intent.getStringExtra(TornexVpnService.EXTRA_STATE) ?: TornexVpnService.STATE_FAILED
                        vpnMessage = intent.getStringExtra(TornexVpnService.EXTRA_MESSAGE).orEmpty()
                        if (vpnStatus != TornexVpnService.STATE_TUN_READY && vpnStatus != TornexVpnService.STATE_STARTING) {
                            trafficStats = TrafficUiState()
                            vpnLatencyMs = null
                        }
                    }
                    TornexVpnService.ACTION_LATENCY -> {
                        val latency = intent.getLongExtra(TornexVpnService.EXTRA_LATENCY_MS, -1L)
                        vpnLatencyMs = latency.takeIf { it >= 0L }
                    }
                    TornexVpnService.ACTION_TRAFFIC -> {
                        trafficStats = TrafficUiState(
                            available = intent.getBooleanExtra(TornexVpnService.EXTRA_TRAFFIC_AVAILABLE, false),
                            receivedBytes = intent.getLongExtra(TornexVpnService.EXTRA_RX_BYTES, 0L).coerceAtLeast(0L),
                            sentBytes = intent.getLongExtra(TornexVpnService.EXTRA_TX_BYTES, 0L).coerceAtLeast(0L),
                            receiveBytesPerSecond = intent.getLongExtra(TornexVpnService.EXTRA_RX_BPS, 0L).coerceAtLeast(0L),
                            sendBytesPerSecond = intent.getLongExtra(TornexVpnService.EXTRA_TX_BPS, 0L).coerceAtLeast(0L),
                            source = intent.getStringExtra(TornexVpnService.EXTRA_TRAFFIC_SOURCE) ?: TornexVpnService.SOURCE_NONE
                        )
                    }
                    app.tornex.vpn.subscription.SubscriptionRefreshWorker.ACTION_REFRESHED -> {
                        scope.launch {
                            runCatching {
                                VaultProcessLock.mutex.withLock {
                                    withContext(Dispatchers.IO) { store.load() }
                                }
                            }.onSuccess { snapshot = it }
                                .onFailure { notifyUser("Не удалось обновить список серверов после фонового обновления") }
                        }
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(TornexVpnService.ACTION_STATUS)
            addAction(TornexVpnService.ACTION_TRAFFIC)
            addAction(TornexVpnService.ACTION_LATENCY)
            addAction(app.tornex.vpn.subscription.SubscriptionRefreshWorker.ACTION_REFRESHED)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            context.registerReceiver(receiver, filter)
        }
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    fun startEndpointProbe(node: NodeProfile) {
        if (probingNodeId != null) return
        probingNodeId = node.id
        scope.launch {
            val summary = runCatching {
                withContext(Dispatchers.IO) { EndpointProbe.probe(node).toUiText() }
            }.getOrElse { "Проверка не выполнена" }
            probeResults = probeResults + (node.id to summary)
            if (probingNodeId == node.id) probingNodeId = null
        }
    }

    suspend fun commitSnapshot(next: AppSnapshot) {
        require(vaultAvailable) { "Хранилище не открыто; запись заблокирована" }
        val base = snapshot
        val revision = snapshotRevision
        val committed = snapshotWriteMutex.withLock {
            withContext(Dispatchers.IO) {
                val latest = store.load()
                SnapshotDelta.rebase(base, next, latest).also(store::save)
            }
        }
        if (snapshotRevision == revision) snapshot = committed
    }

    fun saveSnapshot(next: AppSnapshot) {
        if (!vaultAvailable) {
            notifyUser("Хранилище не открыто. Запись отключена, чтобы не перезаписать недоступные данные.")
            return
        }
        // Keep the UI responsive, but rebase this edit onto the latest vault snapshot under
        // the process-wide lock so a background subscription refresh cannot be overwritten.
        val base = snapshot
        val revision = snapshotRevision + 1L
        snapshotRevision = revision
        snapshot = next
        scope.launch {
            runCatching {
                snapshotWriteMutex.withLock {
                    withContext(Dispatchers.IO) {
                        val latest = store.load()
                        SnapshotDelta.rebase(base, next, latest).also(store::save)
                    }
                }
            }.onSuccess { committed ->
                // A background reload may have updated the UI while this write was in flight.
                // Update only if no newer local edit has been issued.
                if (snapshotRevision == revision) snapshot = committed
            }.onFailure { notifyUser("Не удалось сохранить защищённое хранилище: ${it.message}") }
        }
    }

    suspend fun importTextNow(raw: String) {
        require(vaultAvailable) { "Хранилище не открыто; импорт заблокирован ради сохранности данных" }
        val trimmed = raw.trim()
        require(trimmed.isNotEmpty()) { "Добавьте ссылку или текст конфигурации" }
        val isSubscription = trimmed.startsWith("https://", ignoreCase = true)
        val subscriptionId = if (isSubscription) UUID.randomUUID().toString() else null
        val fetched = if (isSubscription) {
            withContext(Dispatchers.IO) { SubscriptionFetcher.fetchWithMetadata(trimmed) }
        } else null
        val body = fetched?.body ?: trimmed
        val parsed = withContext(Dispatchers.Default) { ProfileParser.parseText(body) }
        val importedNodes = if (subscriptionId != null) parsed.map { it.copy(subscriptionId = subscriptionId) } else parsed
        val newSubscription = if (subscriptionId != null) {
            SubscriptionProfile(
                id = subscriptionId,
                name = "Подписка ${snapshot.subscriptions.size + 1}",
                url = trimmed,
                nodeIds = importedNodes.map { it.id },
                usage = fetched?.usage,
                webPageUrl = fetched?.webPageUrl
            )
        } else null
        val next = snapshot.copy(
            nodes = snapshot.nodes + importedNodes,
            subscriptions = snapshot.subscriptions + listOfNotNull(newSubscription),
            selectedNodeId = snapshot.selectedNodeId ?: importedNodes.firstOrNull()?.id
        )
        commitSnapshot(next)
        notifyUser("Импортировано серверов: ${importedNodes.size}")
    }

    fun showNodeQr(node: NodeProfile) {
        runCatching { QrCodeEncoder.encode(node.rawConfig) }
            .onSuccess {
                qrBitmap = it
                qrTitle = node.name
            }
            .onFailure { notifyUser("Не удалось создать QR: ${it.message}") }
    }

    fun scanProfileQr() {
        if (!vaultAvailable) {
            notifyUser("Защищённое хранилище недоступно; импорт заблокирован")
            return
        }
        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .enableAutoZoom()
            .build()
        runCatching {
            GmsBarcodeScanning.getClient(context, options).startScan()
                .addOnSuccessListener { barcode ->
                    val payload = barcode.rawValue?.trim()
                    if (payload.isNullOrBlank()) {
                        notifyUser("QR-код не содержит текста")
                    } else {
                        scope.launch {
                            runCatching { importTextNow(payload) }
                                .onSuccess { activeTab = Tab.SERVERS }
                                .onFailure { notifyUser("QR не содержит поддерживаемый профиль или HTTPS-подписку: ${it.message}") }
                        }
                    }
                }
                .addOnFailureListener {
                    notifyUser("Сканер недоступен. Требуются Google Play services; импортируйте ссылку или файл вручную.")
                }
        }.onFailure {
            notifyUser("Не удалось открыть сканер QR. Используйте импорт по ссылке или из файла.")
        }
    }

    suspend fun refreshSubscriptionNow(subscription: SubscriptionProfile): Int {
        require(vaultAvailable) { "Хранилище не открыто; обновление заблокировано" }
        val currentSubscription = snapshot.subscriptions.firstOrNull { it.id == subscription.id }
            ?: throw IllegalArgumentException("Подписка больше не существует")
        val fetched = withContext(Dispatchers.IO) { SubscriptionFetcher.fetchWithMetadata(currentSubscription.url) }
        val parsed = withContext(Dispatchers.Default) { ProfileParser.parseText(fetched.body).distinctBy { it.rawConfig } }
        val next = SubscriptionManager.mergeRefresh(
            snapshot,
            currentSubscription.id,
            parsed,
            usage = fetched.usage,
            webPageUrl = fetched.webPageUrl
        )
        commitSnapshot(next)
        return next.subscriptions.first { it.id == currentSubscription.id }.nodeIds.size
    }

    suspend fun deleteNodeNow(node: NodeProfile) {
        require(vaultAvailable) { "Хранилище не открыто; удаление заблокировано" }
        commitSnapshot(SubscriptionManager.removeNode(snapshot, node.id))
    }

    suspend fun deleteSubscriptionNow(subscription: SubscriptionProfile) {
        require(vaultAvailable) { "Хранилище не открыто; удаление заблокировано" }
        commitSnapshot(SubscriptionManager.removeSubscription(snapshot, subscription.id))
    }

    LaunchedEffect(Unit) {
        launchableApps = runCatching { withContext(Dispatchers.IO) { loadLaunchableApps(context) } }
            .getOrElse { emptyList() }
        runCatching { withContext(Dispatchers.IO) { store.load() } }
            .onSuccess {
                snapshot = it
                vaultAvailable = true
            }
            .onFailure { notifyUser("Хранилище не удалось открыть. Запись заблокирована, данные не сброшены: ${it.message}") }
        isLoaded = true
    }

    LaunchedEffect(
        isLoaded,
        vaultAvailable,
        snapshot.settings.autoRefreshSubscriptions,
        snapshot.subscriptions.map { it.id }
    ) {
        if (isLoaded && vaultAvailable) {
            try {
                withContext(Dispatchers.IO) {
                    SubscriptionRefreshScheduler.sync(
                        context = context,
                        enabled = snapshot.settings.autoRefreshSubscriptions,
                        subscriptionIds = snapshot.subscriptions.map { it.id }
                    )
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                notifyUser("Не удалось настроить автообновление подписок: ${error.message}")
            }
        }
    }

    val selectedNodeForProbe = snapshot.nodes.firstOrNull { it.id == snapshot.selectedNodeId }
        ?: snapshot.nodes.firstOrNull()
    LaunchedEffect(selectedNodeForProbe?.id, activeTab, vpnStatus, isLoaded) {
        val node = selectedNodeForProbe
        val shouldProbe = isLoaded && node != null &&
            (activeTab == Tab.HOME || activeTab == Tab.SERVERS) &&
            vpnStatus != TornexVpnService.STATE_TUN_READY &&
            vpnStatus != TornexVpnService.STATE_STARTING
        if (shouldProbe && node != null) {
            while (true) {
                val summary = runCatching {
                    withContext(Dispatchers.IO) { EndpointProbe.probe(node).toUiText() }
                }.getOrElse { "Проверка не выполнена" }
                probeResults = probeResults + (node.id to summary)
                delay(30_000)
            }
        }
    }

    LaunchedEffect(initialImportText, isLoaded) {
        if (isLoaded && !initialImportText.isNullOrBlank()) {
            runCatching { importTextNow(initialImportText) }
                .onSuccess { activeTab = Tab.SERVERS }
                .onFailure { notifyUser("Импорт из внешнего приложения не выполнен: ${it.message}") }
            onImportIntentConsumed()
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val result = runCatching {
                    val raw = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { it.readTextBounded(1_500_000) }
                            ?: throw IllegalArgumentException("Не удалось открыть выбранный файл")
                    }
                    importTextNow(raw)
                }
                result.onFailure { notifyUser("Импорт файла не выполнен: ${it.message}") }
            }
        }
    }

    val configExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val content = pendingExportContent
        pendingExportContent = null
        if (uri != null && content != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use { it.write(content) }
                            ?: throw IllegalStateException("Не удалось создать файл")
                    }
                }.onSuccess { notifyUser("JSON сохранён. В нём есть ключи и пароли — храните файл безопасно.") }
                    .onFailure { notifyUser("Экспорт не выполнен: ${it.message}") }
            }
        }
    }

    val qrImageExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val bitmap = qrBitmap
        if (uri != null && bitmap != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        val output = context.contentResolver.openOutputStream(uri, "w")
                            ?: throw IllegalStateException("Не удалось создать PNG")
                        output.use { stream ->
                            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) { "Не удалось записать изображение" }
                        }
                    }
                }.onSuccess { notifyUser("QR сохранён. Изображение содержит секреты профиля — храните его безопасно.") }
                    .onFailure { notifyUser("Не удалось сохранить QR: ${it.message}") }
            }
        }
    }

    val backupExporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.tornex.backup")
    ) { uri ->
        val bytes = pendingBackupBytes
        pendingBackupBytes = null
        if (uri != null && bytes != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
                            ?: throw IllegalStateException("Не удалось создать файл резервной копии")
                    }
                }.onSuccess { notifyUser("Зашифрованная резервная копия сохранена") }
                    .onFailure { notifyUser("Не удалось сохранить резервную копию: ${it.message}") }
                    .also { bytes.fill(0) }
            }
        } else {
            bytes?.fill(0)
        }
    }

    val backupImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytesBounded(EncryptedBackup.MAX_BACKUP_BYTES) }
                            ?: throw IllegalArgumentException("Не удалось открыть резервную копию")
                    }
                }.onSuccess {
                    importedBackupBytes?.fill(0)
                    importedBackupBytes = it
                    backupPassphrase = ""
                    backupDialogMode = BackupDialogMode.IMPORT
                }.onFailure { notifyUser("Файл резервной копии не прочитан: ${it.message}") }
            }
        }
    }

    MaterialTheme(colorScheme = TornexColors) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Scaffold(
                contentWindowInsets = WindowInsets.navigationBars,
                topBar = {
                    TopAppBar(
                        title = {
                            Column {
                                Text("Tornex", fontWeight = FontWeight.Black, letterSpacing = 2.sp, fontSize = 17.sp)
                                Text("VPN CLIENT", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 9.sp, letterSpacing = 2.sp)
                            }
                        },
                        actions = {
                            Icon(Icons.Default.Shield, contentDescription = "Локальная защита", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 18.dp))
                        }
                    )
                },
                bottomBar = {
                    NavigationBar(containerColor = Color(0xFF0E1728)) {
                        Tab.values().forEach { tab ->
                            val icon = when (tab) {
                                Tab.HOME -> Icons.Default.Home
                                Tab.SERVERS -> Icons.Default.Public
                                Tab.ROUTING -> Icons.Default.Tune
                                Tab.SETTINGS -> Icons.Default.Settings
                            }
                            NavigationBarItem(
                                selected = activeTab == tab,
                                onClick = { activeTab = tab },
                                icon = { Icon(icon, contentDescription = tab.title) },
                                label = { Text(tab.title, fontSize = 10.sp) },
                                alwaysShowLabel = true
                            )
                        }
                    }
                }
            ) { padding ->
                Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                    when (activeTab) {
                        Tab.HOME -> HomeScreen(
                            snapshot = snapshot,
                            onImport = { showImportDialog = true },
                            onImportFile = { filePicker.launch(arrayOf("text/*", "application/json", "application/octet-stream")) },
                            onOpenServers = { activeTab = Tab.SERVERS },
                            vpnStatus = vpnStatus,
                            vpnMessage = vpnMessage,
                            traffic = trafficStats,
                            probeSummary = selectedNodeForProbe?.let { probeResults[it.id] },
                            latencyMs = vpnLatencyMs,
                            onConnect = {
                                if (vpnStatus == TornexVpnService.STATE_TUN_READY || vpnStatus == TornexVpnService.STATE_STARTING) disconnectVpn()
                                else connectVpn()
                            },
                            onExportSelected = {
                                val selected = snapshot.nodes.firstOrNull { it.id == snapshot.selectedNodeId } ?: snapshot.nodes.firstOrNull()
                                if (selected == null) notifyUser("Сначала импортируйте сервер")
                                else runCatching { SingBoxConfigBuilder.build(selected, snapshot.settings) }
                                    .onSuccess { content ->
                                        scope.launch {
                                            runCatching {
                                                withContext(Dispatchers.IO) {
                                                    LibboxRuntimeInitializer.ensureInitialized(context.applicationContext)
                                                    LibboxConfigValidator.validate(content)
                                                }
                                            }.onSuccess { result ->
                                                pendingExportContent = content
                                                val safeName = selected.name.replace(Regex("[^A-Za-z0-9._-]+"), "_").take(40).ifBlank { "server" }
                                                configExporter.launch("tornex-$safeName.json")
                                                notifyUser("Конфигурация принята sing-box ${result.coreVersion}. VPN-туннель при этом не запускался.")
                                            }.onFailure { error ->
                                                notifyUser("Проверка libbox не пройдена: ${error.message}")
                                            }
                                        }
                                    }
                                    .onFailure { notifyUser("Не удалось подготовить конфигурацию: ${it.message}") }
                            }
                        )
                        Tab.SERVERS -> ServersScreen(
                            snapshot = snapshot,
                            query = searchText,
                            onQueryChange = { searchText = it },
                            onSelect = { node -> saveSnapshot(snapshot.copy(selectedNodeId = node.id)) },
                            onFavorite = { node ->
                                saveSnapshot(snapshot.copy(nodes = snapshot.nodes.map { if (it.id == node.id) it.copy(favorite = !it.favorite) else it }))
                            },
                            onDelete = { nodePendingDelete = it },
                            probingNodeId = probingNodeId,
                            probeResults = probeResults,
                            onProbe = { startEndpointProbe(it) },
                            onImport = { showImportDialog = true },
                            onScanQr = { scanProfileQr() },
                            onQr = { node -> showNodeQr(node) }
                        )
                        Tab.ROUTING -> RoutingScreen(
                            settings = snapshot.settings,
                            apps = launchableApps,
                            onSettingsChange = { next ->
                                saveSnapshot(snapshot.copy(settings = next))
                                if (vpnStatus == TornexVpnService.STATE_TUN_READY || vpnStatus == TornexVpnService.STATE_STARTING) {
                                    runCatching {
                                        context.startService(
                                            Intent(context, TornexVpnService::class.java)
                                                .setAction(TornexVpnService.ACTION_SET_AUTO_RECONNECT)
                                                .putExtra(TornexVpnService.EXTRA_AUTO_RECONNECT, next.autoReconnect)
                                        )
                                    }
                                }
                            },
                            onOpenVpnSettings = {
                                runCatching { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
                                    .onFailure { notifyUser("Не удалось открыть системные настройки VPN Android") }
                            }
                        )
                        Tab.SETTINGS -> SettingsScreen(
                            snapshot = snapshot,
                            refreshingSubscriptionId = refreshingSubscriptionId,
                            notificationsAllowed = notificationsAllowed,
                            onRequestNotifications = { requestNotifications() },
                            onOpenNotificationSettings = { openNotificationSettings() },
                            onSettingsChange = { next -> saveSnapshot(snapshot.copy(settings = next)) },
                            onCreateBackup = {
                                if (!vaultAvailable) notifyUser("Защищённое хранилище недоступно; создание копии заблокировано")
                                else {
                                    backupPassphrase = ""
                                    backupPassphraseConfirm = ""
                                    backupDialogMode = BackupDialogMode.EXPORT
                                }
                            },
                            onRestoreBackup = {
                                if (!vaultAvailable) notifyUser("Защищённое хранилище недоступно; восстановление заблокировано")
                                else backupImporter.launch(arrayOf("application/vnd.tornex.backup", "application/octet-stream", "application/*"))
                            },
                            onDeleteSubscription = { subscriptionPendingDelete = it },
                            onRefreshSubscription = { subscription ->
                                if (refreshingSubscriptionId == null) {
                                    refreshingSubscriptionId = subscription.id
                                    scope.launch {
                                        runCatching { refreshSubscriptionNow(subscription) }
                                            .onSuccess { count -> notifyUser("Подписка обновлена. Серверов: $count") }
                                            .onFailure { error -> notifyUser("Не удалось обновить подписку: ${error.message}") }
                                        refreshingSubscriptionId = null
                                    }
                                }
                            }
                        )
                    }
                    if (!isLoaded) {
                        Box(Modifier.fillMaxSize().background(Color(0x990A1020)), contentAlignment = Alignment.Center) {
                            Text("Открываем защищённое хранилище…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }

    qrBitmap?.let { bitmap ->
        AlertDialog(
            onDismissRequest = {
                qrBitmap = null
                qrTitle = ""
            },
            title = { Text("QR-профиль: $qrTitle") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "QR-код конфигурации $qrTitle",
                        modifier = Modifier.fillMaxWidth().size(260.dp),
                        contentScale = ContentScale.Fit
                    )
                    Text(
                        "QR содержит адрес сервера и секретные данные профиля. Не публикуйте его и не отправляйте посторонним.",
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 12.sp
                    )
                }
            },
            confirmButton = {
                Button(onClick = { qrImageExporter.launch("tornex-profile-qr.png") }) { Text("Сохранить PNG") }
            },
            dismissButton = {
                TextButton(onClick = {
                        qrBitmap = null
                    qrTitle = ""
                }) { Text("Закрыть") }
            }
        )
    }

    backupDialogMode?.let { mode ->
        AlertDialog(
            onDismissRequest = {
                backupDialogMode = null
                backupPassphrase = ""
                backupPassphraseConfirm = ""
                if (mode == BackupDialogMode.IMPORT) {
                    importedBackupBytes?.fill(0)
                    importedBackupBytes = null
                }
            },
            title = { Text(if (mode == BackupDialogMode.EXPORT) "Создать резервную копию" else "Восстановить резервную копию") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (mode == BackupDialogMode.EXPORT)
                            "Все серверы, подписки и настройки будут зашифрованы отдельным паролем. Пароль не сохраняется в приложении. Используйте не менее 12 символов и сохраните его отдельно."
                        else
                            "Введите пароль, заданный при создании копии. Текущие серверы, подписки и настройки будут заменены данными из резервной копии. При неверном пароле текущие данные останутся без изменений.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = backupPassphrase,
                        onValueChange = { backupPassphrase = it.take(128) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Пароль резервной копии") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                    )
                    if (mode == BackupDialogMode.EXPORT) {
                        OutlinedTextField(
                            value = backupPassphraseConfirm,
                            onValueChange = { backupPassphraseConfirm = it.take(128) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("Повторите пароль") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                        )
                        if (backupPassphraseConfirm.isNotEmpty() && backupPassphraseConfirm != backupPassphrase) {
                            Text("Пароли не совпадают", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                        }
                    }
                    if (backupPassphrase.length < EncryptedBackup.MIN_PASSPHRASE_LENGTH) {
                        Text("Минимум ${EncryptedBackup.MIN_PASSPHRASE_LENGTH} символов", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = backupPassphrase.length >= EncryptedBackup.MIN_PASSPHRASE_LENGTH &&
                        (mode == BackupDialogMode.IMPORT || backupPassphrase == backupPassphraseConfirm),
                    onClick = {
                        val password = backupPassphrase.toCharArray()
                        backupPassphrase = ""
                        backupPassphraseConfirm = ""
                        scope.launch {
                            val result = runCatching {
                                if (mode == BackupDialogMode.EXPORT) {
                                    val plain = snapshotWriteMutex.withLock {
                                        withContext(Dispatchers.IO) { store.exportSnapshotForBackup() }
                                    }
                                    try {
                                        withContext(Dispatchers.IO) { EncryptedBackup.encrypt(plain, password) }
                                    } finally {
                                        plain.fill(0)
                                    }
                                } else {
                                    val blob = importedBackupBytes ?: throw IllegalStateException("Файл резервной копии не выбран")
                                    val plain = withContext(Dispatchers.IO) { EncryptedBackup.decrypt(blob, password) }
                                    val restored = try {
                                        snapshotWriteMutex.withLock {
                                            withContext(Dispatchers.IO) { store.restoreSnapshotFromBackup(plain) }
                                        }
                                    } finally {
                                        plain.fill(0)
                                    }
                                    blob.fill(0)
                                    importedBackupBytes = null
                                    restored
                                }
                            }
                            password.fill('\u0000')
                            result.onSuccess { value ->
                                backupDialogMode = null
                                if (mode == BackupDialogMode.EXPORT) {
                                    pendingBackupBytes = value as ByteArray
                                    backupExporter.launch("tornex-backup.nxb")
                                } else {
                                    snapshot = value as AppSnapshot
                                    notifyUser("Резервная копия восстановлена. Серверов: ${snapshot.nodes.size}")
                                }
                            }.onFailure { error ->
                                backupDialogMode = mode
                                notifyUser(if (mode == BackupDialogMode.IMPORT) "Восстановление не выполнено: ${error.message}. Проверьте пароль и повторите попытку." else "Создание копии не выполнено: ${error.message}. Повторите попытку.")
                            }
                        }
                    }
                ) { Text(if (mode == BackupDialogMode.EXPORT) "Зашифровать и сохранить" else "Проверить пароль и восстановить") }
            },
            dismissButton = {
                TextButton(onClick = {
                    backupDialogMode = null
                    backupPassphrase = ""
                    backupPassphraseConfirm = ""
                    if (mode == BackupDialogMode.IMPORT) {
                        importedBackupBytes?.fill(0)
                        importedBackupBytes = null
                    }
                }) { Text("Отмена") }
            }
        )
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Добавить подключение") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Вставьте ссылку сервера, несколько ссылок (по одной на строку) или HTTPS-ссылку подписки. WireGuard .conf можно выбрать через кнопку «Из файла».", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(
                        value = importText,
                        onValueChange = { importText = it },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        maxLines = 6,
                        placeholder = { Text("vless://… или https://…") }
                    )
                    Text("Файлы и подписки обрабатываются локально. HTTP-подписки блокируются.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                Button(
                    enabled = importText.isNotBlank() && !isImporting,
                    onClick = {
                        isImporting = true
                        scope.launch {
                            runCatching { importTextNow(importText) }
                                .onFailure { notifyUser("Импорт не выполнен: ${it.message}") }
                            isImporting = false
                            showImportDialog = false
                            importText = ""
                        }
                    }
                ) { Text(if (isImporting) "Импорт…" else "Импортировать") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { showImportDialog = false }) { Text("Отмена") }
                    TextButton(onClick = { filePicker.launch(arrayOf("text/*", "application/json", "application/octet-stream")); showImportDialog = false }) { Text("Из файла") }
                }
            }
        )
    }

    if (showEngineInfo) {
        AlertDialog(
            onDismissRequest = { showEngineInfo = false },
            icon = { Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Состояние VPN-ядра") },
            text = {
                Text(
                    "В исходниках подключён адаптер sing-box/libbox и Android VpnService. Статус «TUN создан» подтверждает только создание системного виртуального интерфейса. Он не подтверждает авторизацию на удалённом сервере, успешный handshake или передачу интернет-трафика. Пока нативная библиотека не собрана и не проверена на устройстве, не используйте приложение для защиты важных данных."
                )
            },
            confirmButton = { TextButton(onClick = { showEngineInfo = false }) { Text("Понятно") } }
        )
    }

    nodePendingDelete?.let { node ->
        AlertDialog(
            onDismissRequest = { nodePendingDelete = null },
            title = { Text("Удалить сервер?") },
            text = { Text("${node.name} (${node.endpointLabel()}) будет удалён из локального списка.") },
            confirmButton = {
                TextButton(onClick = {
                    nodePendingDelete = null
                    scope.launch {
                        runCatching { deleteNodeNow(node) }
                            .onSuccess { notifyUser("Сервер удалён") }
                            .onFailure { notifyUser("Не удалось удалить сервер: ${it.message}") }
                    }
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { nodePendingDelete = null }) { Text("Отмена") } }
        )
    }

    subscriptionPendingDelete?.let { subscription ->
        AlertDialog(
            onDismissRequest = { subscriptionPendingDelete = null },
            title = { Text("Удалить подписку?") },
            text = { Text("Подписка «${subscription.name}» и все импортированные из неё серверы будут удалены из локального хранилища.") },
            confirmButton = {
                TextButton(onClick = {
                    subscriptionPendingDelete = null
                    scope.launch {
                        runCatching { deleteSubscriptionNow(subscription) }
                            .onSuccess { notifyUser("Подписка и её серверы удалены") }
                            .onFailure { notifyUser("Не удалось удалить подписку: ${it.message}") }
                    }
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { subscriptionPendingDelete = null }) { Text("Отмена") } }
        )
    }
}

@Composable
private fun HomeScreen(
    snapshot: AppSnapshot,
    onImport: () -> Unit,
    onImportFile: () -> Unit,
    onOpenServers: () -> Unit,
    vpnStatus: String,
    vpnMessage: String,
    traffic: TrafficUiState,
    probeSummary: String?,
    latencyMs: Long?,
    onConnect: () -> Unit,
    onExportSelected: () -> Unit
) {
    val selected = snapshot.nodes.firstOrNull { it.id == snapshot.selectedNodeId }
        ?: snapshot.nodes.firstOrNull()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text("Ваше соединение", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                Text("Под контролем.", fontSize = 27.sp, fontWeight = FontWeight.Bold)
            }
        }
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF14243A)),
                shape = RoundedCornerShape(26.dp),
                border = BorderStroke(1.dp, Color(0xFF29435B))
            ) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        val connected = vpnStatus == TornexVpnService.STATE_TUN_READY
                        val starting = vpnStatus == TornexVpnService.STATE_STARTING
                        val failed = vpnStatus == TornexVpnService.STATE_FAILED
                        Box(Modifier.size(9.dp).clip(CircleShape).background(if (connected) Color(0xFF66E0C2) else if (failed) Color(0xFFFF7B83) else Color(0xFFFFC46B)))
                        Text(
                            when { connected -> "TUN СОЗДАН"; starting -> "ПОДКЛЮЧЕНИЕ"; failed -> "ОШИБКА"; else -> "НЕ ПОДКЛЮЧЕНО" },
                            fontSize = 11.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold,
                            color = if (connected) Color(0xFF66E0C2) else if (failed) Color(0xFFFF7B83) else Color(0xFFFFD18B)
                        )
                        Spacer(Modifier.weight(1f))
                        Text(if (connected) "TUN READY" else "LIBBOX", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Box(
                        modifier = Modifier.fillMaxWidth().height(132.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(Modifier.size(118.dp).clip(CircleShape).background(Color(0xFF1D344A)), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(92.dp).clip(CircleShape).background(Color(0xFF234A57)), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(44.dp))
                            }
                        }
                    }
                    Text(
                        when (vpnStatus) {
                            TornexVpnService.STATE_TUN_READY -> "Системный TUN создан; сервер не подтверждён"
                            TornexVpnService.STATE_STARTING -> "Запускаем VPN-ядро…"
                            TornexVpnService.STATE_FAILED -> "Не удалось подключиться"
                            else -> "Туннель не активен"
                        },
                        modifier = Modifier.fillMaxWidth(),
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        vpnMessage.ifBlank {
                            "Создание TUN не доказывает авторизацию на сервере или передачу трафика."
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp
                    )
                    Button(
                        onClick = onConnect,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Text(if (vpnStatus == TornexVpnService.STATE_TUN_READY || vpnStatus == TornexVpnService.STATE_STARTING) "Остановить VPN" else "Подключить VPN", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Выбранный сервер", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onOpenServers) { Text("Все серверы") }
            }
        }
        item {
            if (selected == null) {
                EmptyServerCard(onImport = onImport, onImportFile = onImportFile)
            } else {
                SelectedNodeCard(
                    node = selected,
                    probeSummary = if (vpnStatus == TornexVpnService.STATE_TUN_READY && latencyMs == null) "URL-проверка через VPN ожидается" else probeSummary,
                    latencyMs = latencyMs.takeIf { vpnStatus == TornexVpnService.STATE_TUN_READY },
                    onOpenServers = onOpenServers
                )
            }
        }
        item {
            TrafficStatsCard(traffic = traffic, connected = vpnStatus == TornexVpnService.STATE_TUN_READY)
        }
        item {
            OutlinedButton(
                onClick = onExportSelected,
                enabled = selected != null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Lock, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Экспорт конфигурации sing-box")
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuickStatCard("Серверы", snapshot.nodes.size.toString(), Modifier.weight(1f))
                QuickStatCard("Подписки", snapshot.subscriptions.size.toString(), Modifier.weight(1f))
                QuickStatCard("Избранное", snapshot.nodes.count { it.favorite }.toString(), Modifier.weight(1f))
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(18.dp)) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Локальное хранилище", fontWeight = FontWeight.SemiBold)
                        Text("AES-GCM · Android Keystore · без резервного копирования", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun EmptyServerCard(onImport: () -> Unit, onImportFile: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, Color(0xFF263B53))
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Список пока пуст", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
            Text("Добавьте ссылку подключения, подписку или файл конфигурации.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            Button(onClick = onImport, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Добавить сервер / подписку")
            }
            OutlinedButton(onClick = onImportFile, modifier = Modifier.fillMaxWidth()) { Text("Импортировать из файла") }
        }
    }
}

@Composable
private fun SelectedNodeCard(node: NodeProfile, probeSummary: String?, latencyMs: Long?, onOpenServers: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(20.dp)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF1D3D4B)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Public, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(node.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(node.endpointLabel(), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    latencyMs?.let { "RTT через VPN · URL: ${it} мс" }
                        ?: if (probeSummary?.startsWith("RTT через VPN") == true) probeSummary
                        else probeSummary?.takeIf { it.isNotBlank() } ?: "Ожидается проверка узла",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(onClick = onOpenServers) { Text("Выбрать") }
        }
    }
}

@Composable
private fun QuickStatCard(title: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(13.dp)) {
            Text(value, fontSize = 23.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text(title, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TrafficStatsCard(traffic: TrafficUiState, connected: Boolean) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Трафик текущего сеанса", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Text(
                    when {
                        !traffic.available || !connected -> "—"
                        traffic.source == TornexVpnService.SOURCE_LIBBOX -> "ЯДРО"
                        else -> "ОЦЕНКА"
                    },
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            if (!connected) {
                Text("Подключите VPN, чтобы увидеть скорость и счётчики.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            } else if (!traffic.available) {
                Text("Счётчики трафика недоступны на этом устройстве.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickStatCard("↓ Скорость", formatRate(traffic.receiveBytesPerSecond), Modifier.weight(1f))
                    QuickStatCard("↑ Скорость", formatRate(traffic.sendBytesPerSecond), Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickStatCard("Получено", formatBytes(traffic.receivedBytes), Modifier.weight(1f))
                    QuickStatCard("Отправлено", formatBytes(traffic.sentBytes), Modifier.weight(1f))
                }
                Text(
                    if (traffic.source == TornexVpnService.SOURCE_LIBBOX)
                        "Источник: встроенная статистика sing-box. Скорость и объём относятся к текущему процессу ядра."
                    else
                        "Оценка по UID Tornex: может включать служебные запросы и не учитывать весь трафик приложений, перенаправленный через VPN.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 10.sp
                )
            }
        }
    }
}

private fun formatBytes(value: Long): String {
    if (value < 1024L) return "$value Б"
    val units = listOf("КБ", "МБ", "ГБ", "ТБ")
    var amount = value.toDouble()
    var unit = -1
    while (amount >= 1024.0 && unit < units.lastIndex) {
        amount /= 1024.0
        unit++
    }
    return String.format(java.util.Locale.getDefault(), "%.1f %s", amount, units[unit])
}

private fun formatRate(value: Long): String = "${formatBytes(value)}/с"

@Composable
private fun ServersScreen(
    snapshot: AppSnapshot,
    query: String,
    onQueryChange: (String) -> Unit,
    onSelect: (NodeProfile) -> Unit,
    onFavorite: (NodeProfile) -> Unit,
    onDelete: (NodeProfile) -> Unit,
    probingNodeId: String?,
    probeResults: Map<String, String>,
    onProbe: (NodeProfile) -> Unit,
    onImport: () -> Unit,
    onScanQr: () -> Unit,
    onQr: (NodeProfile) -> Unit
) {
    val filtered = snapshot.nodes.filter {
        it.name.contains(query, true) || it.host.contains(query, true) || it.protocol.contains(query, true)
    }.sortedWith(compareByDescending<NodeProfile> { it.favorite }.thenBy { it.name })
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Ваши узлы", fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Text("${snapshot.nodes.size} серверов · ${snapshot.subscriptions.size} подписок", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            Text("Проверка DNS/TCP доступности узла, не VPN-туннеля", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onScanQr) { Text("QR") }
                Button(onClick = onImport) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(4.dp)); Text("Добавить") }
            }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            placeholder = { Text("Поиск по названию, адресу или протоколу") }
        )
        Spacer(Modifier.height(12.dp))
        if (filtered.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Router, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(40.dp))
                    Text(if (snapshot.nodes.isEmpty()) "Серверов ещё нет" else "Ничего не найдено", fontWeight = FontWeight.SemiBold)
                    Text("Добавьте VLESS, VMess, Trojan, Shadowsocks, Hysteria2, TUIC, AnyTLS, SOCKS или WireGuard .conf.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 20.dp)) {
                items(filtered, key = { it.id }) { node ->
                    ServerRow(
                        node = node,
                        selected = node.id == snapshot.selectedNodeId,
                        onClick = { onSelect(node) },
                        onFavorite = { onFavorite(node) },
                        onDelete = { onDelete(node) },
                        isProbing = probingNodeId == node.id,
                        probeSummary = probeResults[node.id],
                        onProbe = { onProbe(node) },
                        onQr = { onQr(node) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ServerRow(
    node: NodeProfile,
    selected: Boolean,
    onClick: () -> Unit,
    onFavorite: () -> Unit,
    onDelete: () -> Unit,
    isProbing: Boolean,
    probeSummary: String?,
    onProbe: () -> Unit,
    onQr: () -> Unit
) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = if (selected) Color(0xFF173344) else MaterialTheme.colorScheme.surface),
        border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)) else null,
        shape = RoundedCornerShape(18.dp)
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(Color(0xFF1D3D4B)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Public, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(node.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(node.endpointLabel(), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (selected) Text("ВЫБРАН", color = MaterialTheme.colorScheme.primary, fontSize = 9.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Bold)
                if (probeSummary != null || isProbing) {
                    Text(
                        text = if (isProbing) "Проверяем DNS/TCP…" else probeSummary.orEmpty(),
                        color = if (probeSummary?.startsWith("Ошибка:") == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 10.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onProbe, enabled = !isProbing) {
                        Text(if (isProbing) "Проверка…" else "Проверить узел", fontSize = 10.sp)
                    }
                    TextButton(onClick = onQr) { Text("QR", fontSize = 10.sp) }
                }
            }
            IconButton(onClick = onFavorite) {
                Icon(Icons.Default.Star, contentDescription = "Избранное", tint = if (node.favorite) Color(0xFFFFC46B) else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.DeleteOutline, contentDescription = "Удалить сервер", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun RoutingScreen(
    settings: app.tornex.vpn.data.AppSettings,
    apps: List<LaunchableApp>,
    onSettingsChange: (app.tornex.vpn.data.AppSettings) -> Unit,
    onOpenVpnSettings: () -> Unit
) {
    var appSearch by remember { mutableStateOf("") }
    var directDomainText by remember(settings.directDomains) { mutableStateOf(settings.directDomains.joinToString("\n")) }
    var blockedDomainText by remember(settings.blockedDomains) { mutableStateOf(settings.blockedDomains.joinToString("\n")) }
    var domainRuleError by remember { mutableStateOf<String?>(null) }
    val mode = RoutingPolicyCompiler.normalizeMode(settings.routingMode)
    val filteredApps = apps.filter {
        appSearch.isBlank() || it.label.contains(appSearch, ignoreCase = true) || it.packageName.contains(appSearch, ignoreCase = true)
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Сеть и маршруты", fontSize = 25.sp, fontWeight = FontWeight.Bold)
            Text("Настройте логику маршрутизации заранее. Эти правила начнут действовать только после подключения и проверки VPN-ядра.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Режим приложений", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = mode == RoutingPolicyCompiler.MODE_ALL, onClick = { onSettingsChange(settings.copy(routingMode = RoutingPolicyCompiler.MODE_ALL)) }, label = { Text("Все") })
                        FilterChip(selected = mode == RoutingPolicyCompiler.MODE_INCLUDE, onClick = { onSettingsChange(settings.copy(routingMode = RoutingPolicyCompiler.MODE_INCLUDE)) }, label = { Text("Только выбранные") })
                    }
                    FilterChip(selected = mode == RoutingPolicyCompiler.MODE_EXCLUDE, onClick = { onSettingsChange(settings.copy(routingMode = RoutingPolicyCompiler.MODE_EXCLUDE)) }, label = { Text("Исключить выбранные") })
                    Text(
                        when (mode) {
                            RoutingPolicyCompiler.MODE_INCLUDE -> "Через VPN пойдут только выбранные приложения. Для включения режима нужно выбрать хотя бы одно приложение; пустой список не позволит запустить конфигурацию."
                            RoutingPolicyCompiler.MODE_EXCLUDE -> "Выбранные приложения пойдут напрямую; остальные — через VPN."
                            else -> "Весь трафик пойдёт через выбранный VPN-сервер, кроме локальных адресов при включённом обходе LAN."
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 11.sp
                    )
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Локальная сеть", fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Обход LAN", fontSize = 14.sp)
                            Text("Частные IPv4/IPv6-сети направлять напрямую", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = settings.bypassLan, onCheckedChange = { onSettingsChange(settings.copy(bypassLan = it)) })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Автопереподключение", fontSize = 14.sp)
                            Text("Повторить запуск ядра после неожиданной остановки (до 5 попыток)", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = settings.autoReconnect, onCheckedChange = { onSettingsChange(settings.copy(autoReconnect = it)) })
                    }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Зашифрованный DNS", fontWeight = FontWeight.SemiBold)
                    Text("Выбор DoH-провайдера для обычных DNS-запросов внутри VPN-туннеля.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = settings.dnsMode == "cloudflare", onClick = { onSettingsChange(settings.copy(dnsMode = "cloudflare")) }, label = { Text("Cloudflare") })
                        FilterChip(selected = settings.dnsMode == "google", onClick = { onSettingsChange(settings.copy(dnsMode = "google")) }, label = { Text("Google") })
                        FilterChip(selected = settings.dnsMode == "quad9", onClick = { onSettingsChange(settings.copy(dnsMode = "quad9")) }, label = { Text("Quad9") })
                    }
                    Text("Для поиска адреса VPN-сервера до запуска туннеля используется DoT по обычной сети. DNS из WireGuard .conf направляется через WireGuard. Реальная защита зависит от проверки ядра и устройства.", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("Правила по доменам", fontWeight = FontWeight.SemiBold)
                    Text("Один домен на строку. Поддомены тоже будут совпадать. Максимум 200 в каждом списке.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(
                        value = directDomainText,
                        onValueChange = { directDomainText = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Напрямую (Direct)") },
                        minLines = 2,
                        maxLines = 5,
                        placeholder = { Text("example.com\nmybank.example") }
                    )
                    OutlinedTextField(
                        value = blockedDomainText,
                        onValueChange = { blockedDomainText = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Блокировать (Reject)") },
                        minLines = 2,
                        maxLines = 5,
                        placeholder = { Text("ads.example\ntracker.example") }
                    )
                    domainRuleError?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 11.sp) }
                    Button(onClick = {
                        runCatching {
                            RoutingPolicyCompiler.parseDomainLines(directDomainText) to
                                RoutingPolicyCompiler.parseDomainLines(blockedDomainText)
                        }.onSuccess { (direct, blocked) ->
                            onSettingsChange(settings.copy(directDomains = direct, blockedDomains = blocked))
                            domainRuleError = null
                        }.onFailure { domainRuleError = it.message ?: "Некорректные домены" }
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("Сохранить правила доменов")
                    }
                }
            }
        }
        if (mode != RoutingPolicyCompiler.MODE_ALL) {
            item {
                Text("Приложения · ${settings.selectedPackages.size} выбрано", fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = appSearch,
                    onValueChange = { appSearch = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("Поиск приложения") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) }
                )
            }
            if (apps.isEmpty()) {
                item { Text("Не удалось получить список приложений с ярлыками запуска. Проверьте системные ограничения Android.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp) }
            } else {
                items(filteredApps, key = { it.packageName }) { app ->
                    val checked = app.packageName in settings.selectedPackages
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(14.dp)) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(app.label, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(app.packageName, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { selected ->
                                    val next = if (selected) settings.selectedPackages + app.packageName else settings.selectedPackages - app.packageName
                                    onSettingsChange(settings.copy(selectedPackages = next.distinct().take(500)))
                                }
                            )
                        }
                    }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("Kill Switch · системная защита Android", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Настоящая блокировка трафика при остановке VPN выполняется системой Android. Откройте настройки VPN, выберите Tornex VPN и вручную включите «Постоянная VPN» и «Блокировать соединения без VPN» (названия пунктов могут отличаться у производителя).",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                    Text(
                        "Приложение не может включить Lockdown за пользователя и не получает надёжного подтверждения, что эта системная опция активна. До ручной настройки Kill Switch считайте выключенным.",
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 11.sp
                    )
                    OutlinedButton(onClick = onOpenVpnSettings, modifier = Modifier.fillMaxWidth()) {
                        Text("Открыть настройки VPN Android")
                    }
                }
            }
        }
        item {
            Text("Правила приложений и доменов сохраняются в зашифрованном хранилище и включаются в экспортируемый sing-box JSON для преобразуемых share-ссылок и WireGuard-профилей. Фактическое применение возможно только после интеграции нативного движка; импортированные пользовательские JSON-конфигурации сохраняются без изменения маршрутов.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
        }
    }
}

@Composable
private fun FeatureInfoCard(title: String, description: String, status: String) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(status, fontSize = 9.sp, color = Color(0xFFFFC46B), fontWeight = FontWeight.Bold)
            }
            Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        }
    }
}

@Composable
private fun SettingsScreen(
    snapshot: AppSnapshot,
    refreshingSubscriptionId: String?,
    notificationsAllowed: Boolean,
    onRequestNotifications: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onSettingsChange: (AppSettings) -> Unit,
    onCreateBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    onDeleteSubscription: (SubscriptionProfile) -> Unit,
    onRefreshSubscription: (SubscriptionProfile) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Настройки", fontSize = 25.sp, fontWeight = FontWeight.Bold)
            Text("Приватность и параметры приложения", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        }
        item {
            FeatureInfoCard("Защита конфигураций", "AES-256-GCM с ключом Android Keystore. Файл лежит в noBackupFilesDir; Android Backup отключён.", "Включено")
        }
        item {
            FeatureInfoCard("Передача данных", "Приложение не отправляет конфигурации на собственный сервер. Подписки запрашиваются напрямую у указанного HTTPS-адреса.", "Локально")
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Уведомления VPN-ядра", fontWeight = FontWeight.SemiBold)
                    Text(
                        if (notificationsAllowed)
                            "Разрешение доступно. Необязательные уведомления ядра могут отображаться; системное уведомление VPN-сервиса регулируется Android отдельно."
                        else
                            "Разрешение Android 13+ не предоставлено. Необязательные уведомления ядра будут скрыты; VPN не должен зависеть от этого разрешения. Если системный запрос больше не появляется, включите уведомления Tornex в настройках Android.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                    if (!notificationsAllowed) {
                        OutlinedButton(onClick = onRequestNotifications, modifier = Modifier.fillMaxWidth()) {
                            Text("Запросить разрешение")
                        }
                        TextButton(onClick = onOpenNotificationSettings, modifier = Modifier.fillMaxWidth()) {
                            Text("Открыть настройки уведомлений Android")
                        }
                    }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Резервная копия", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Перенос серверов и настроек между устройствами. Архив защищается отдельным паролем AES-256-GCM; без пароля восстановить его нельзя. Экспортируйте копию только в доверенное место.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                    Button(onClick = onCreateBackup, modifier = Modifier.fillMaxWidth()) {
                        Text("Создать зашифрованную копию")
                    }
                    OutlinedButton(onClick = onRestoreBackup, modifier = Modifier.fillMaxWidth()) {
                        Text("Восстановить из файла")
                    }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Автообновление подписок", fontWeight = FontWeight.SemiBold)
                            Text(
                                "${snapshot.subscriptions.size} подписок · HTTPS · примерно раз в сутки",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = snapshot.settings.autoRefreshSubscriptions,
                            onCheckedChange = { enabled -> onSettingsChange(snapshot.settings.copy(autoRefreshSubscriptions = enabled)) },
                            enabled = snapshot.subscriptions.isNotEmpty()
                        )
                    }
                    Text(
                        if (snapshot.settings.autoRefreshSubscriptions)
                            "Обновление выполняется в фоне при доступной сети и неразряженной батарее. Система Android может сдвигать фактическое время запуска."
                        else
                            "Выключено. Подписки можно обновлять вручную в списке ниже.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                }
            }
        }
        if (snapshot.subscriptions.isEmpty()) {
            item { Text("Пока нет сохранённых подписок.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp) }
        } else {
            items(snapshot.subscriptions, key = { it.id }) { subscription ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(subscription.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${subscription.nodeIds.size} серверов · HTTPS", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                            SubscriptionUsageDetails(subscription.usage, subscription.webPageUrl)
                        }
                        OutlinedButton(
                            onClick = { onRefreshSubscription(subscription) },
                            enabled = refreshingSubscriptionId == null
                        ) {
                            Text(if (refreshingSubscriptionId == subscription.id) "Обновление…" else "Обновить")
                        }
                        IconButton(
                            onClick = { onDeleteSubscription(subscription) },
                            enabled = refreshingSubscriptionId == null
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Удалить подписку", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        item {
            FeatureInfoCard("Сетевое ядро", "Android PlatformInterface и CommandServer связаны в исходниках. Настоящий AAR libbox 1.14.4 в архив не вложен; JNI, создание TUN и передача трафика ещё не подтверждены.", "Ожидает AAR")
        }
        item {
            FeatureInfoCard("Версия", "Tornex VPN 0.22.0 · Android 8.0+ · Kotlin / Jetpack Compose.", "Source build")
        }
    }
}

@Composable
private fun SubscriptionUsageDetails(usage: SubscriptionUsage?, webPageUrl: String?) {
    if (usage == null && webPageUrl.isNullOrBlank()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (usage != null) {
            val total = usage.totalBytes
            val bothCountersKnown = usage.uploadBytes != null && usage.downloadBytes != null
            val used = if (bothCountersKnown) {
                val upload = usage.uploadBytes ?: 0L
                val download = usage.downloadBytes ?: 0L
                if (Long.MAX_VALUE - upload < download) Long.MAX_VALUE else upload + download
            } else null
            val quotaText = when {
                total != null && total > 0L && used != null ->
                    "Использовано ${formatBytes(used)} из ${formatBytes(total)} · осталось ${formatBytes((total - used).coerceAtLeast(0L))}"
                total != null && total > 0L -> "Лимит ${formatBytes(total)} · провайдер не передал оба счётчика использования"
                usage.uploadBytes != null || usage.downloadBytes != null ->
                    "↑ ${usage.uploadBytes?.let(::formatBytes) ?: "—"} · ↓ ${usage.downloadBytes?.let(::formatBytes) ?: "—"}"
                else -> "Лимит трафика не указан"
            }
            Text(quotaText, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            usage.expiresAtEpochSeconds?.let { expires ->
                val date = runCatching {
                    java.time.Instant.ofEpochSecond(expires).atZone(java.time.ZoneId.systemDefault())
                        .format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
                }.getOrNull()
                if (date != null) {
                    val expired = expires <= System.currentTimeMillis() / 1000L
                    Text(
                        if (expired) "Подписка истекла: $date" else "Действует до: $date",
                        color = if (expired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 11.sp
                    )
                }
            }
        } else {
            Text("Провайдер не передал данные лимита", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
        }
        if (!webPageUrl.isNullOrBlank()) {
            Text("Есть ссылка на страницу подписки", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
        }
    }
}

private fun InputStream.readBytesBounded(limitBytes: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    var total = 0
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        total += count
        require(total <= limitBytes) { "Файл превышает допустимый размер" }
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}

private fun InputStream.readTextBounded(limitBytes: Int): String {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    var total = 0
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        total += count
        require(total <= limitBytes) { "Файл превышает лимит 1,5 МБ" }
        output.write(buffer, 0, count)
    }
    return output.toString(Charsets.UTF_8.name())
}

private fun NodeProfile.endpointLabel(): String =
    if (protocol == "JSON") "Полная JSON-конфигурация" else "$protocol · $host:$port"
