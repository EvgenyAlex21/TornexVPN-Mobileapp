package app.tornex.vpn

import android.Manifest
import android.app.StatusBarManager
import android.content.Intent
import android.content.ComponentName
import android.content.ClipboardManager
import android.content.ClipData
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.content.Context
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.net.VpnService
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.filled.Home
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tornex.vpn.data.AppSnapshot
import app.tornex.vpn.data.AppSettings
import app.tornex.vpn.data.vpnRuntimeConfigChanged
import app.tornex.vpn.data.EncryptedProfileStore
import app.tornex.vpn.data.VaultProcessLock
import app.tornex.vpn.data.SnapshotDelta
import app.tornex.vpn.data.EncryptedBackup
import app.tornex.vpn.data.NodeProfile
import app.tornex.vpn.data.TrafficRouteRule
import app.tornex.vpn.data.RemoteRuleSet
import app.tornex.vpn.data.SubscriptionProfile
import app.tornex.vpn.data.SubscriptionUsage
import app.tornex.vpn.importer.ProfileParser
import app.tornex.vpn.qr.QrCodeEncoder
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import app.tornex.vpn.diagnostics.EndpointProbe
import app.tornex.vpn.diagnostics.toUiText
import app.tornex.vpn.diagnostics.latencyMillisOrNull
import app.tornex.vpn.engine.LibboxConfigValidator
import app.tornex.vpn.engine.LibboxRuntimeInitializer
import app.tornex.vpn.engine.config.SingBoxConfigBuilder
import app.tornex.vpn.engine.config.RoutingPolicyCompiler
import app.tornex.vpn.importer.SubscriptionFetcher
import app.tornex.vpn.subscription.SubscriptionManager
import app.tornex.vpn.subscription.SubscriptionRefreshScheduler
import app.tornex.vpn.platform.TornexVpnService
import app.tornex.vpn.platform.TornexQuickSettingsTileService
import app.tornex.vpn.platform.VpnRuntimeStatus
import app.tornex.vpn.platform.VpnConfigFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.util.UUID

class MainActivity : ComponentActivity() {
    private var pendingImportText by mutableStateOf<String?>(null)
    private var pendingControlAction by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        pendingImportText = extractImportText(intent)
        pendingControlAction = extractControlAction(intent)
        val store = EncryptedProfileStore(noBackupFilesDir)
        setContent {
            TornexApp(
                store = store,
                initialImportText = pendingImportText,
                initialControlAction = pendingControlAction,
                onImportIntentConsumed = {
                    pendingImportText = null
                    pendingControlAction = null
                    setIntent(Intent(this, MainActivity::class.java))
                }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingImportText = extractImportText(intent)
        pendingControlAction = extractControlAction(intent)
    }

    private fun extractImportText(source: Intent?): String? {
        if (source == null) return null
        val raw = when (source.action) {
            Intent.ACTION_SEND -> source.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            Intent.ACTION_PROCESS_TEXT -> source.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            else -> {
                val uri = source.data
                if (uri != null && uri.scheme in setOf("v2raytun", "tornex", "incy")) {
                    val host = uri.host?.lowercase()
                    when {
                        uri.scheme.equals("incy", true) && host == "import" -> {
                            val encoded = uri.getQueryParameter("base64")
                                ?: uri.encodedPath.orEmpty().removePrefix("/").takeIf { it.isNotBlank() }?.let(android.net.Uri::decode)
                                ?: uri.getQueryParameter("text")
                                ?: uri.getQueryParameter("url")
                            decodeIncyPayload(encoded) ?: source.dataString
                        }
                        uri.scheme.equals("incy", true) && host == "add" -> {
                            val value = uri.getQueryParameter("url")
                                ?: uri.encodedPath.orEmpty().removePrefix("/").takeIf { it.isNotBlank() }?.let(android.net.Uri::decode)
                            value?.takeIf { it.startsWith("https://", true) } ?: source.dataString
                        }
                        uri.scheme.equals("incy", true) && host == "routing" -> {
                            val routeAction = uri.pathSegments.firstOrNull()?.lowercase()
                            if (routeAction in setOf("add", "onadd")) {
                                // Keep embedded '/' characters: standard Base64 may contain them.
                                val encoded = uri.getQueryParameter("base64")
                                    ?: uri.encodedPath.orEmpty().removePrefix("/").substringAfter('/', "").takeIf { it.isNotBlank() }?.let(android.net.Uri::decode)
                                decodeIncyPayload(encoded)?.let { payload ->
                                    val normalized = payload.trim()
                                    if (normalized.startsWith("{", true) || normalized.startsWith("[", true)) {
                                        "tornex-route:${android.util.Base64.encodeToString(normalized.toByteArray(Charsets.UTF_8), android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP)}"
                                    } else "tornex-route:$encoded"
                                }
                            } else null
                        }
                        host == "import" -> uri.getQueryParameter("url") ?: uri.getQueryParameter("text") ?: runCatching {
                            android.net.Uri.decode(uri.encodedPath.orEmpty().removePrefix("/"))
                        }.getOrNull()
                        host in setOf("import-ruleset", "import_ruleset") -> {
                            val value = uri.getQueryParameter("url") ?: android.net.Uri.decode(uri.encodedPath.orEmpty().removePrefix("/"))
                            "tornex-rule-set:$value"
                        }
                        host in setOf("import_route", "import-route") -> {
                            val value = uri.getQueryParameter("base64") ?: android.net.Uri.decode(uri.encodedPath.orEmpty().removePrefix("/"))
                            "tornex-route:$value"
                        }
                        host == "control" || (uri.scheme.equals("incy", true) && host in setOf("connect", "open", "disconnect", "close", "toggle")) -> null
                        else -> source.dataString
                    }
                } else source.dataString
            }
        }
        return raw?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun extractControlAction(source: Intent?): String? {
        val uri = source?.data ?: return null
        val scheme = uri.scheme?.lowercase()
        val host = uri.host?.lowercase()
        if (scheme == "incy") {
            return when (host) {
                "connect", "open" -> "start"
                "disconnect", "close" -> "stop"
                "toggle" -> "toggle"
                else -> null
            }
        }
        if (scheme !in setOf("v2raytun", "tornex") || host != "control") return null
        return uri.pathSegments.firstOrNull()?.lowercase()?.takeIf { it in setOf("start", "stop", "restart", "update", "toggle") }
    }

    private fun decodeIncyPayload(value: String?): String? {
        val encoded = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (encoded.length > 2_000_000) throw IllegalArgumentException("Слишком большой импортируемый профиль")
        // The INCY import scheme uses Base64. Also accept already-decoded text for
        // interoperability with launchers that URL-decode path segments for us.
        val decoded = runCatching {
            val bytes = runCatching { android.util.Base64.decode(encoded, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP) }
                .recoverCatching { android.util.Base64.decode(encoded, android.util.Base64.DEFAULT) }
                .getOrThrow()
            try {
                require(bytes.size <= 1_500_000) { "Слишком большой импортируемый профиль" }
                bytes.toString(Charsets.UTF_8)
            } finally {
                bytes.fill(0)
            }
        }.getOrNull()
        return decoded?.takeIf { it.isNotBlank() } ?: encoded.takeIf {
            it.startsWith("vless://", true) || it.startsWith("vmess://", true) ||
                it.startsWith("trojan://", true) || it.startsWith("ss://", true) ||
                it.startsWith("socks://", true) || it.startsWith("socks5://", true) ||
                it.startsWith("hy2://", true) || it.startsWith("hysteria2://", true) ||
                it.startsWith("tuic://", true) || it.startsWith("anytls://", true) ||
                it.startsWith("https://", true) || it.startsWith("{") || it.startsWith("[")
        }
    }
}

internal data class LaunchableApp(val packageName: String, val label: String)

internal data class TrafficUiState(
    val available: Boolean = false,
    val receivedBytes: Long = 0L,
    val sentBytes: Long = 0L,
    val receiveBytesPerSecond: Long = 0L,
    val sendBytesPerSecond: Long = 0L,
    val source: String = "none",
    val breakdownAvailable: Boolean = false,
    val proxyReceivedBytes: Long? = null,
    val proxySentBytes: Long? = null,
    val directReceivedBytes: Long? = null,
    val directSentBytes: Long? = null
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

private fun detectPhysicalNetworkType(context: Context): String {
    val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return "other"
    val capabilities = manager.allNetworks.mapNotNull { manager.getNetworkCapabilities(it) }
        .filter { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) }
    return when {
        capabilities.any { it.hasCapability(NetworkCapabilities.TRANSPORT_WIFI) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) } -> "wifi"
        capabilities.any { it.hasCapability(NetworkCapabilities.TRANSPORT_CELLULAR) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) } -> "mobile"
        capabilities.any { it.hasCapability(NetworkCapabilities.TRANSPORT_WIFI) } -> "wifi"
        capabilities.any { it.hasCapability(NetworkCapabilities.TRANSPORT_CELLULAR) } -> "mobile"
        else -> "other"
    }
}

private enum class BackupDialogMode { EXPORT, IMPORT }
internal enum class SettingsPage { OVERVIEW, SUBSCRIPTIONS, TRAFFIC, APP, PING, STATISTICS, URL_SCHEMES, TRAFFIC_RULES, ROUTE_RULES, GEO_RESOURCES, LOGS }

private enum class Tab(val title: String) {
    HOME("Главная"), SERVERS("Серверы"), ROUTING("Маршруты"), SETTINGS("Настройки")
}

@Composable
private fun TornexApp(store: EncryptedProfileStore, initialImportText: String?, initialControlAction: String?, onImportIntentConsumed: () -> Unit) {
    val context = LocalContext.current
    val uiPreferences = remember(context) { context.getSharedPreferences("Tornex_ui_preferences", Context.MODE_PRIVATE) }
    var themeMode by remember { mutableStateOf(uiPreferences.getString("theme_mode", "dark") ?: "dark") }
    var fontScale by remember { mutableStateOf(uiPreferences.getFloat("font_scale", 1.0f).coerceIn(0.85f, 1.3f)) }
    var materialYouEnabled by remember { mutableStateOf(uiPreferences.getBoolean("material_you", false)) }
    var hapticsEnabled by remember { mutableStateOf(uiPreferences.getBoolean("haptics_enabled", true)) }
    TornexTheme(themeMode, fontScale, materialYouEnabled, hapticsEnabled) {
        TornexAppContent(
            store, initialImportText, initialControlAction, onImportIntentConsumed,
            onThemeModeChanged = { mode ->
                themeMode = mode
                uiPreferences.edit().putString("theme_mode", mode).apply()
            },
            onFontScaleChanged = { scale ->
                fontScale = scale.coerceIn(0.85f, 1.3f)
                uiPreferences.edit().putFloat("font_scale", fontScale).apply()
            },
            onMaterialYouChanged = { enabled ->
                materialYouEnabled = enabled
                uiPreferences.edit().putBoolean("material_you", enabled).apply()
            },
            onHapticsChanged = { enabled ->
                hapticsEnabled = enabled
                uiPreferences.edit().putBoolean("haptics_enabled", enabled).apply()
            }
        )
    }
}

@Composable
private fun TornexAppContent(store: EncryptedProfileStore, initialImportText: String?, initialControlAction: String?, onImportIntentConsumed: () -> Unit, onThemeModeChanged: (String) -> Unit, onFontScaleChanged: (Float) -> Unit, onMaterialYouChanged: (Boolean) -> Unit, onHapticsChanged: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snapshotWriteMutex = remember { VaultProcessLock.mutex }
    var snapshot by remember { mutableStateOf(AppSnapshot()) }
    var snapshotRevision by remember { mutableStateOf(0L) }
    var isLoaded by remember { mutableStateOf(false) }
    var vaultAvailable by remember { mutableStateOf(false) }
    var activeTab by remember { mutableStateOf(Tab.HOME) }
    var settingsPage by remember { mutableStateOf(SettingsPage.OVERVIEW) }
    var logEntries by remember { mutableStateOf(TornexEventLog.load(context, 168)) }
    var currentNetworkType by remember(context) { mutableStateOf(detectPhysicalNetworkType(context)) }
    var pendingBulkAction by remember { mutableStateOf<String?>(null) }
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
    var probingNodeIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isProbingAll by remember { mutableStateOf(false) }
    var probeAllProgress by remember { mutableStateOf(0) }
    var probeResults by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var pingMsByNode by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var lastSubscriptionPingStamp by remember { mutableStateOf<List<Pair<String, Long>>?>(null) }
    var trafficStats by remember { mutableStateOf(TrafficUiState()) }
    var vpnLatencyMs by remember { mutableStateOf<Long?>(null) }
    var pingTunnelTestRunning by remember { mutableStateOf(false) }
    var pingTunnelTestResult by remember { mutableStateOf<String?>(null) }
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
    var connectedSinceMillis by remember { mutableStateOf(if (initialVpnState.state == TornexVpnService.STATE_TUN_READY) System.currentTimeMillis() else null) }
    val hostView = LocalView.current
    val keepScreenOn = snapshot.settings.keepScreenOnWhileConnected && vpnStatus == TornexVpnService.STATE_TUN_READY
    DisposableEffect(hostView, keepScreenOn) {
        val previousKeepScreenOn = hostView.keepScreenOn
        hostView.keepScreenOn = keepScreenOn
        onDispose { hostView.keepScreenOn = previousKeepScreenOn }
    }
    var clockMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    var pendingVpnConfigFile by remember { mutableStateOf<String?>(null) }

    fun notifyUser(text: String) {
        logEntries = TornexEventLog.append(context, text, snapshot.settings.logRetentionHours)
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }

    fun requestQuickSettingsTile() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            notifyUser("Автоматическое добавление плитки доступно с Android 13. Откройте настройки быстрых переключателей и добавьте Tornex вручную.")
            return
        }
        runCatching {
            val manager = context.getSystemService(StatusBarManager::class.java)
                ?: throw IllegalStateException("Системный менеджер быстрых настроек недоступен")
            manager.requestAddTileService(
                ComponentName(context, TornexQuickSettingsTileService::class.java),
                "Tornex VPN",
                Icon.createWithResource(context, R.drawable.ic_stat_Tornex),
                ContextCompat.getMainExecutor(context)
            ) { result ->
                notifyUser("Android обработал запрос добавления плитки Tornex (код $result). Подтвердите действие в системном диалоге.")
            }
        }.onFailure { notifyUser("Не удалось запросить добавление плитки: ${it.message}") }
    }

    fun copyToClipboard(label: String, value: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
        notifyUser("Скопировано: $label")
    }

    fun getOrCreateSubscriptionHwid(): String {
        val prefs = context.getSharedPreferences("Tornex_subscription_identity", Context.MODE_PRIVATE)
        val existing = prefs.getString("hwid", null)
        if (!existing.isNullOrBlank()) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit().putString("hwid", created).commit()
        return created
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
        val selected = if (snapshot.settings.connectToLastUsed) {
            snapshot.nodes.firstOrNull { it.id == snapshot.selectedNodeId } ?: snapshot.nodes.firstOrNull()
        } else snapshot.nodes.firstOrNull()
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
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val networkCallback = object : ConnectivityManager.NetworkCallback() {
            private fun refresh() { scope.launch { currentNetworkType = detectPhysicalNetworkType(context) } }
            override fun onAvailable(network: android.net.Network) = refresh()
            override fun onLost(network: android.net.Network) = refresh()
            override fun onCapabilitiesChanged(network: android.net.Network, networkCapabilities: NetworkCapabilities) = refresh()
        }
        runCatching {
            connectivity?.registerNetworkCallback(
                NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    .build(),
                networkCallback
            )
        }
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
                        val previousTraffic = trafficStats
                        val hasAggregate = intent.hasExtra(TornexVpnService.EXTRA_TRAFFIC_AVAILABLE)
                        val hasBreakdown = intent.hasExtra(TornexVpnService.EXTRA_BREAKDOWN_AVAILABLE)
                        val breakdownAvailable = if (hasBreakdown) intent.getBooleanExtra(TornexVpnService.EXTRA_BREAKDOWN_AVAILABLE, false) else previousTraffic.breakdownAvailable
                        trafficStats = previousTraffic.copy(
                            available = if (hasAggregate) intent.getBooleanExtra(TornexVpnService.EXTRA_TRAFFIC_AVAILABLE, false) else previousTraffic.available,
                            receivedBytes = if (intent.hasExtra(TornexVpnService.EXTRA_RX_BYTES)) intent.getLongExtra(TornexVpnService.EXTRA_RX_BYTES, 0L).coerceAtLeast(0L) else previousTraffic.receivedBytes,
                            sentBytes = if (intent.hasExtra(TornexVpnService.EXTRA_TX_BYTES)) intent.getLongExtra(TornexVpnService.EXTRA_TX_BYTES, 0L).coerceAtLeast(0L) else previousTraffic.sentBytes,
                            receiveBytesPerSecond = if (intent.hasExtra(TornexVpnService.EXTRA_RX_BPS)) intent.getLongExtra(TornexVpnService.EXTRA_RX_BPS, 0L).coerceAtLeast(0L) else previousTraffic.receiveBytesPerSecond,
                            sendBytesPerSecond = if (intent.hasExtra(TornexVpnService.EXTRA_TX_BPS)) intent.getLongExtra(TornexVpnService.EXTRA_TX_BPS, 0L).coerceAtLeast(0L) else previousTraffic.sendBytesPerSecond,
                            source = intent.getStringExtra(TornexVpnService.EXTRA_TRAFFIC_SOURCE) ?: previousTraffic.source,
                            breakdownAvailable = breakdownAvailable,
                            proxyReceivedBytes = if (hasBreakdown && breakdownAvailable) intent.getLongExtra(TornexVpnService.EXTRA_PROXY_RX_BYTES, 0L).coerceAtLeast(0L) else if (hasBreakdown) null else previousTraffic.proxyReceivedBytes,
                            proxySentBytes = if (hasBreakdown && breakdownAvailable) intent.getLongExtra(TornexVpnService.EXTRA_PROXY_TX_BYTES, 0L).coerceAtLeast(0L) else if (hasBreakdown) null else previousTraffic.proxySentBytes,
                            directReceivedBytes = if (hasBreakdown && breakdownAvailable) intent.getLongExtra(TornexVpnService.EXTRA_DIRECT_RX_BYTES, 0L).coerceAtLeast(0L) else if (hasBreakdown) null else previousTraffic.directReceivedBytes,
                            directSentBytes = if (hasBreakdown && breakdownAvailable) intent.getLongExtra(TornexVpnService.EXTRA_DIRECT_TX_BYTES, 0L).coerceAtLeast(0L) else if (hasBreakdown) null else previousTraffic.directSentBytes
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
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
            runCatching { connectivity?.unregisterNetworkCallback(networkCallback) }
        }
    }

    fun recordProbeResult(nodeId: String, result: app.tornex.vpn.diagnostics.EndpointProbeResult) {
        probeResults = probeResults + (nodeId to result.toUiText())
        val measuredPing = result.latencyMillisOrNull()
        pingMsByNode = if (measuredPing != null) pingMsByNode + (nodeId to measuredPing) else pingMsByNode - nodeId
    }

    fun startEndpointProbe(node: NodeProfile) {
        if (isProbingAll || probingNodeIds.isNotEmpty()) return
        probingNodeIds = probingNodeIds + node.id
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    when (snapshot.settings.pingMethod) {
                        "icmp" -> EndpointProbe.probeIcmp(node, timeoutMillis = snapshot.settings.pingTimeoutSeconds * 1_000)
                        "proxy_get", "proxy_head" -> throw IllegalStateException("GET/HEAD проверяет активный туннель, а не отдельный сервер. Откройте Настройки → Пинг.")
                        else -> EndpointProbe.probe(node, timeoutMillis = snapshot.settings.pingTimeoutSeconds * 1_000)
                    }
                }
                recordProbeResult(node.id, result)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                probeResults = probeResults + (node.id to "Ошибка: проверка не выполнена")
                pingMsByNode = pingMsByNode - node.id
            } finally {
                probingNodeIds = probingNodeIds - node.id
            }
        }
    }

    fun startEndpointProbes(nodes: List<NodeProfile>) {
        if (snapshot.settings.pingMethod in setOf("proxy_get", "proxy_head")) {
            notifyUser("Proxy GET/HEAD проверяет активный VPN-туннель целиком. Откройте Настройки → Пинг и запустите тест туннеля.")
            return
        }
        val nodesToProbe = nodes.distinctBy { it.id }
        if (nodesToProbe.isEmpty() || isProbingAll || probingNodeIds.isNotEmpty()) return
        isProbingAll = true
        probeAllProgress = 0
        probingNodeIds = nodesToProbe.map { it.id }.toSet()
        scope.launch {
            val semaphore = Semaphore(permits = 6)
            try {
                nodesToProbe.map { node ->
                    async {
                        try {
                            val result = semaphore.withPermit {
                                withContext(Dispatchers.IO) {
                                    if (snapshot.settings.pingMethod == "icmp") {
                                        EndpointProbe.probeIcmp(node, timeoutMillis = snapshot.settings.pingTimeoutSeconds * 1_000)
                                    } else {
                                        EndpointProbe.probe(node, timeoutMillis = snapshot.settings.pingTimeoutSeconds * 1_000)
                                    }
                                }
                            }
                            recordProbeResult(node.id, result)
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            probeResults = probeResults + (node.id to "Ошибка: проверка не выполнена")
                            pingMsByNode = pingMsByNode - node.id
                        } finally {
                            probingNodeIds = probingNodeIds - node.id
                            probeAllProgress += 1
                        }
                    }
                }.awaitAll()
            } finally {
                probingNodeIds = emptySet()
                isProbingAll = false
            }
        }
    }

    fun startAllEndpointProbes() = startEndpointProbes(snapshot.nodes)

    fun testCurrentTunnel() {
        if (vpnStatus != TornexVpnService.STATE_TUN_READY) {
            pingTunnelTestResult = "Ошибка: VPN не подключён"
            return
        }
        if (snapshot.settings.pingMethod !in setOf("proxy_get", "proxy_head")) {
            pingTunnelTestResult = "Выберите Proxy GET или Proxy HEAD"
            return
        }
        if (pingTunnelTestRunning) return
        pingTunnelTestRunning = true
        pingTunnelTestResult = null
        scope.launch {
            val method = if (snapshot.settings.pingMethod == "proxy_head") "HEAD" else "GET"
            val repeats = if (snapshot.settings.pingMode == "double") 2 else 1
            runCatching {
                withContext(Dispatchers.IO) {
                    EndpointProbe.probeCurrentTunnelHttp(
                        urlText = snapshot.settings.pingTestUrl,
                        method = method,
                        timeoutMillis = snapshot.settings.pingTimeoutSeconds * 1_000,
                        repeats = repeats,
                        keepAlive = snapshot.settings.pingMode == "keepalive"
                    )
                }
            }.onSuccess { pingTunnelTestResult = "$method через активный туннель: $it мс" }
                .onFailure { pingTunnelTestResult = "Ошибка HTTP ping: ${it.message}" }
            pingTunnelTestRunning = false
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
        if (next.settings.themeMode != snapshot.settings.themeMode) onThemeModeChanged(next.settings.themeMode)
        if (next.settings.uiFontScale != snapshot.settings.uiFontScale) onFontScaleChanged(next.settings.uiFontScale)
        if (next.settings.materialYouEnabled != snapshot.settings.materialYouEnabled) onMaterialYouChanged(next.settings.materialYouEnabled)
        if (next.settings.hapticsEnabled != snapshot.settings.hapticsEnabled) onHapticsChanged(next.settings.hapticsEnabled)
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
        if (trimmed.startsWith("tornex-rule-set:", ignoreCase = true)) {
            val url = trimmed.substringAfter(':').trim()
            val uri = java.net.URI(url)
            require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null) { "Rule-set должен загружаться по HTTPS" }
            val tag = "imported-${UUID.randomUUID().toString().take(8)}"
            val item = RemoteRuleSet(tag = tag, url = url, format = if (url.endsWith(".json", true)) "source" else "binary")
            val nextSettings = snapshot.settings.copy(remoteRuleSets = (snapshot.settings.remoteRuleSets + item).take(20))
            RoutingPolicyCompiler.buildRoute(nextSettings, "proxy")
            commitSnapshot(snapshot.copy(settings = nextSettings))
            notifyUser("Rule-set добавлен: $tag. Он будет загружен ядром при следующем подключении.")
            return
        }
        if (trimmed.startsWith("tornex-route:", ignoreCase = true)) {
            val encoded = trimmed.substringAfter(':').trim()
            val payload = runCatching { android.util.Base64.decode(encoded, android.util.Base64.DEFAULT) }
                .recoverCatching { android.util.Base64.decode(encoded, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP) }
                .getOrElse { throw IllegalArgumentException("Некорректная Base64-маршрутизация") }
            val routeJson = try { org.json.JSONObject(payload.toString(Charsets.UTF_8)) } finally { payload.fill(0) }
            val ruleArray = routeJson.optJSONArray("rules") ?: routeJson.optJSONObject("route")?.optJSONArray("rules")
                ?: throw IllegalArgumentException("В JSON не найден массив route.rules")
            val imported = buildList {
                for (i in 0 until minOf(ruleArray.length(), 100)) {
                    val obj = ruleArray.optJSONObject(i) ?: continue
                    val domains = mutableListOf<String>()
                    listOf("domain", "domain_suffix", "domain_keyword", "domain_regex").forEach { key ->
                        val arr = obj.optJSONArray(key)
                        if (arr != null) for (j in 0 until arr.length()) {
                            val value = arr.optString(j)
                            val prefix = when (key) { "domain" -> "full:"; "domain_keyword" -> "keyword:"; "domain_regex" -> "regexp:"; else -> "" }
                            if (value.isNotBlank()) domains += prefix + value
                        }
                    }
                    val ips = obj.optJSONArray("ip_cidr")?.let { arr -> (0 until arr.length()).map { arr.optString(it) } }.orEmpty()
                    val ports = buildList {
                        obj.optJSONArray("port")?.let { arr -> for (j in 0 until arr.length()) add(arr.optString(j)) }
                        obj.optJSONArray("port_range")?.let { arr -> for (j in 0 until arr.length()) add(arr.optString(j).replace(':', '-')) }
                    }.joinToString(",")
                    val network = obj.optJSONArray("network")?.optString(0)?.takeIf { it in setOf("tcp", "udp") } ?: "all"
                    val action = obj.optString("action", "route")
                    val outbound = if (action == "reject") "block" else if (obj.optString("outbound") == "direct") "direct" else "proxy"
                    if (domains.isNotEmpty() || ips.isNotEmpty() || ports.isNotBlank() || network != "all") {
                        add(TrafficRouteRule(name = "Импортированное правило ${i + 1}", domains = domains, ipCidrs = ips, ports = ports, network = network, outbound = outbound))
                    }
                }
            }
            require(imported.isNotEmpty()) { "Не найдено поддерживаемых доменных, IP, портовых или сетевых правил" }
            val next = snapshot.settings.copy(routeRules = (snapshot.settings.routeRules + imported).take(100))
            RoutingPolicyCompiler.buildRoute(next.copy(useTrafficPreset = false), "proxy")
            commitSnapshot(snapshot.copy(settings = next))
            notifyUser("Импортировано правил маршрутизации: ${imported.size}")
            return
        }
        val isSubscription = trimmed.startsWith("https://", ignoreCase = true)
        val subscriptionId = if (isSubscription) UUID.randomUUID().toString() else null
        val fetched = if (isSubscription) {
            withContext(Dispatchers.IO) {
                val cookie = if (snapshot.settings.sendHwidInCookie) "HWID=${getOrCreateSubscriptionHwid()}" else null
                SubscriptionFetcher.fetchWithMetadata(
                    urlText = trimmed,
                    allowInsecureTls = snapshot.settings.allowInsecureSubscriptionCertificates,
                    userAgent = snapshot.settings.subscriptionUserAgent,
                    hwidCookie = cookie,
                    timeoutSeconds = snapshot.settings.subscriptionRequestTimeoutSeconds
                )
            }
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

    fun importFromClipboard() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val text = runCatching { clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString() }.getOrNull()?.trim()
        if (text.isNullOrBlank()) {
            notifyUser("В буфере обмена нет текста для импорта")
            return
        }
        scope.launch {
            runCatching { importTextNow(text) }
                .onSuccess { activeTab = Tab.SERVERS; notifyUser("Импорт из буфера обмена завершён") }
                .onFailure { notifyUser("Импорт из буфера обмена не выполнен: ${it.message}") }
        }
    }

    fun restartVpnService() {
        val wasActive = vpnStatus == TornexVpnService.STATE_TUN_READY || vpnStatus == TornexVpnService.STATE_STARTING
        if (!wasActive) {
            connectVpn()
            return
        }
        disconnectVpn()
        scope.launch {
            delay(700)
            connectVpn()
        }
    }

    fun removeDuplicateProfiles() {
        val unique = linkedMapOf<String, NodeProfile>()
        val remap = mutableMapOf<String, String>()
        snapshot.nodes.forEach { node ->
            val key = node.rawConfig.trim()
            val first = unique[key]
            if (first == null) unique[key] = node else remap[node.id] = first.id
        }
        val nodes = unique.values.toList()
        val validIds = nodes.mapTo(HashSet()) { it.id }
        val subscriptions = snapshot.subscriptions.map { sub ->
            sub.copy(nodeIds = sub.nodeIds.map { remap[it] ?: it }.filter { it in validIds }.distinct())
        }
        saveSnapshot(snapshot.copy(nodes = nodes, subscriptions = subscriptions, selectedNodeId = snapshot.selectedNodeId?.let { remap[it] ?: it }))
        notifyUser("Удалено дубликатов: ${snapshot.nodes.size - nodes.size}")
    }

    fun exportAllProfilesToClipboard() {
        if (snapshot.nodes.isEmpty()) return
        val content = snapshot.nodes.joinToString("\n\n") { node -> "# ${node.name}\n${node.rawConfig.trim()}" }
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Tornex VPN profiles", content))
        notifyUser("Скопировано конфигураций: ${snapshot.nodes.size}. Буфер содержит секретные ключи и пароли.")
    }

    suspend fun refreshSubscriptionNow(subscription: SubscriptionProfile): Int {
        require(vaultAvailable) { "Хранилище не открыто; обновление заблокировано" }
        val currentSubscription = snapshot.subscriptions.firstOrNull { it.id == subscription.id }
            ?: throw IllegalArgumentException("Подписка больше не существует")
        val fetched = withContext(Dispatchers.IO) {
            val cookie = if (snapshot.settings.sendHwidInCookie || currentSubscription.sendHwidCookie) "HWID=${getOrCreateSubscriptionHwid()}" else null
            SubscriptionFetcher.fetchWithMetadata(
                urlText = currentSubscription.url,
                allowInsecureTls = currentSubscription.allowInsecureTls || snapshot.settings.allowInsecureSubscriptionCertificates,
                userAgent = snapshot.settings.subscriptionUserAgent,
                hwidCookie = cookie,
                timeoutSeconds = snapshot.settings.subscriptionRequestTimeoutSeconds
            )
        }
        val parsed = withContext(Dispatchers.Default) { ProfileParser.parseText(fetched.body).distinctBy { it.rawConfig } }
        val next = SubscriptionManager.mergeRefresh(
            snapshot,
            currentSubscription.id,
            parsed,
            usage = fetched.usage,
            webPageUrl = fetched.webPageUrl
        )
        commitSnapshot(next)
        if (next.settings.autoPingServers) startAllEndpointProbes()
        return next.subscriptions.first { it.id == currentSubscription.id }.nodeIds.size
    }

    fun refreshAllSubscriptions() {
        if (refreshingSubscriptionId != null) return
        val subscriptions = snapshot.subscriptions.toList()
        if (subscriptions.isEmpty()) return
        scope.launch {
            var succeeded = 0
            subscriptions.forEach { subscription ->
                refreshingSubscriptionId = subscription.id
                runCatching { refreshSubscriptionNow(subscription) }
                    .onSuccess { succeeded++ }
            }
            refreshingSubscriptionId = null
            notifyUser("Обновление подписок завершено: $succeeded из ${subscriptions.size}")
        }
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

    suspend fun deleteNodeNow(node: NodeProfile) {
        require(vaultAvailable) { "Хранилище не открыто; удаление заблокировано" }
        commitSnapshot(SubscriptionManager.removeNode(snapshot, node.id))
    }

    suspend fun deleteSubscriptionNow(subscription: SubscriptionProfile) {
        require(vaultAvailable) { "Хранилище не открыто; удаление заблокировано" }
        commitSnapshot(SubscriptionManager.removeSubscription(snapshot, subscription.id))
    }

    LaunchedEffect(vpnStatus) {
        if (vpnStatus == TornexVpnService.STATE_TUN_READY) {
            if (connectedSinceMillis == null) connectedSinceMillis = System.currentTimeMillis()
        } else {
            connectedSinceMillis = null
        }
    }
    LaunchedEffect(connectedSinceMillis) {
        while (connectedSinceMillis != null) {
            clockMillis = System.currentTimeMillis()
            delay(1_000)
        }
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
        onThemeModeChanged(snapshot.settings.themeMode)
        onMaterialYouChanged(snapshot.settings.materialYouEnabled)
        onHapticsChanged(snapshot.settings.hapticsEnabled)
    }

    LaunchedEffect(isLoaded, snapshot.settings.logRetentionHours) {
        if (isLoaded) logEntries = TornexEventLog.load(context, snapshot.settings.logRetentionHours)
    }

    LaunchedEffect(isLoaded, snapshot.settings.showSpeedInNotification) {
        if (isLoaded) {
            context.getSharedPreferences(TornexVpnService.PREFERENCES, Context.MODE_PRIVATE).edit()
                .putBoolean(TornexVpnService.PREF_SHOW_SPEED_NOTIFICATION, snapshot.settings.showSpeedInNotification)
                .apply()
        }
    }

    LaunchedEffect(
        isLoaded,
        vaultAvailable,
        snapshot.settings.autoRefreshSubscriptions,
        snapshot.settings.subscriptionRefreshIntervalMinutes,
        snapshot.subscriptions.map { it.id to it.customRefreshIntervalMinutes }
    ) {
        if (isLoaded && vaultAvailable) {
            try {
                withContext(Dispatchers.IO) {
                    SubscriptionRefreshScheduler.sync(
                        context = context,
                        enabled = snapshot.settings.autoRefreshSubscriptions,
                        subscriptionIds = snapshot.subscriptions.map { it.id },
                        intervalMinutes = snapshot.settings.subscriptionRefreshIntervalMinutes,
                        intervalsBySubscription = snapshot.subscriptions.mapNotNull { sub ->
                            sub.customRefreshIntervalMinutes?.let { sub.id to it }
                        }.toMap()
                    )
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                notifyUser("Не удалось настроить автообновление подписок: ${error.message}")
            }
        }
    }

    var launchRefreshTriggered by remember { mutableStateOf(false) }
    LaunchedEffect(isLoaded, vaultAvailable, snapshot.settings.autoRefreshOnLaunch) {
        if (isLoaded && vaultAvailable && snapshot.settings.autoRefreshOnLaunch && !launchRefreshTriggered) {
            launchRefreshTriggered = true
            val subscriptionsAtLaunch = snapshot.subscriptions.toList()
            if (subscriptionsAtLaunch.isNotEmpty()) {
                subscriptionsAtLaunch.forEach { subscription ->
                    if (refreshingSubscriptionId == null) {
                        refreshingSubscriptionId = subscription.id
                        runCatching { refreshSubscriptionNow(subscription) }
                        refreshingSubscriptionId = null
                    }
                }
            }
        }
    }

    var autoConnectTriggered by remember { mutableStateOf(false) }
    LaunchedEffect(isLoaded, vaultAvailable, snapshot.settings.autoConnectOnLaunch) {
        if (isLoaded && vaultAvailable && snapshot.settings.autoConnectOnLaunch && !autoConnectTriggered && snapshot.nodes.isNotEmpty()) {
            autoConnectTriggered = true
            connectVpn()
        }
    }

    var previousSettingsForRestart by remember { mutableStateOf<app.tornex.vpn.data.AppSettings?>(null) }
    LaunchedEffect(isLoaded, snapshot.settings) {
        val previous = previousSettingsForRestart
        previousSettingsForRestart = snapshot.settings
        val vpnActive = vpnStatus == TornexVpnService.STATE_TUN_READY
        if (isLoaded && previous != null && vpnRuntimeConfigChanged(previous, snapshot.settings) && snapshot.settings.restartOnSettingsChange && vpnActive) {
            delay(650)
            restartVpnService()
        }
    }

    LaunchedEffect(isLoaded, vaultAvailable, snapshot.settings.autoPingServers, snapshot.nodes.map { it.id }) {
        if (isLoaded && vaultAvailable && snapshot.settings.autoPingServers && snapshot.nodes.isNotEmpty()) {
            startAllEndpointProbes()
        }
    }
    var pingOnLaunchTriggered by remember { mutableStateOf(false) }
    LaunchedEffect(isLoaded, vaultAvailable, snapshot.settings.pingOnLaunch) {
        if (isLoaded && vaultAvailable && snapshot.settings.pingOnLaunch && !pingOnLaunchTriggered && snapshot.nodes.isNotEmpty()) {
            pingOnLaunchTriggered = true
            startAllEndpointProbes()
        }
    }

    LaunchedEffect(isLoaded, snapshot.settings.autoPingServers, snapshot.subscriptions.map { it.id to it.updatedAt }) {
        val stamp = snapshot.subscriptions.map { it.id to it.updatedAt }
        val previous = lastSubscriptionPingStamp
        if (isLoaded && vaultAvailable && snapshot.settings.autoPingServers && previous != null && previous != stamp) {
            startAllEndpointProbes()
        }
        lastSubscriptionPingStamp = stamp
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
                if (!isProbingAll && probingNodeIds.isEmpty()) startEndpointProbe(node)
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

    LaunchedEffect(initialControlAction, isLoaded) {
        val action = initialControlAction?.lowercase() ?: return@LaunchedEffect
        if (!isLoaded) return@LaunchedEffect
        when (action) {
            "start" -> connectVpn()
            "stop" -> disconnectVpn()
            "restart" -> restartVpnService()
            "update" -> refreshAllSubscriptions()
            "toggle" -> if (vpnStatus == TornexVpnService.STATE_TUN_READY || vpnStatus == TornexVpnService.STATE_STARTING) disconnectVpn() else connectVpn()
        }
        onImportIntentConsumed()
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

    val shellAccent = when (vpnStatus) {
        TornexVpnService.STATE_TUN_READY -> Nx.Green
        TornexVpnService.STATE_STARTING -> Nx.Amber
        TornexVpnService.STATE_FAILED -> Nx.Red
        else -> Nx.Violet
    }
    val navItems = remember {
        listOf(
            NxNavItem("Главная", Icons.Default.Home),
            NxNavItem("Серверы", Icons.Default.Public),
            NxNavItem("Маршруты", Icons.Default.Tune),
            NxNavItem("Настройки", Icons.Default.Settings)
        )
    }
    NxBackground(accent = shellAccent) {
        Box(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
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
                            connectionDuration = connectedSinceMillis?.let { formatDuration((clockMillis - it).coerceAtLeast(0L)) },
                            scrollLongNames = snapshot.settings.scrollLongNames,
                            connectionStyle = snapshot.settings.connectionStyle,
                            pinConnectionButton = snapshot.settings.pinConnectionButton,
                            showMemoryMonitor = snapshot.settings.showMemoryMonitor,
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
                            onDelete = { node ->
                                if (snapshot.settings.confirmDelete) nodePendingDelete = node
                                else scope.launch { runCatching { deleteNodeNow(node) }.onSuccess { notifyUser("Сервер удалён") }.onFailure { notifyUser("Не удалось удалить сервер: ${it.message}") } }
                            },
                            probingNodeIds = probingNodeIds,
                            isProbingAll = isProbingAll,
                            probeAllProgress = probeAllProgress,
                            probeResults = probeResults,
                            pingMsByNode = pingMsByNode,
                            pingDisplayMode = snapshot.settings.pingDisplayMode,
                            sortMode = snapshot.settings.serverSortOrder,
                            onSortModeChange = { value ->
                                saveSnapshot(snapshot.copy(settings = snapshot.settings.copy(serverSortOrder = value)))
                            },
                            pingFilter = snapshot.settings.serverPingFilter,
                            onPingFilterChange = { value ->
                                saveSnapshot(snapshot.copy(settings = snapshot.settings.copy(serverPingFilter = value)))
                            },
                            settingsScrollLongNames = snapshot.settings.scrollLongNames,
                            filterProfilesByNetwork = snapshot.settings.filterProfilesByNetwork,
                            currentNetworkType = currentNetworkType,
                            onProbe = { startEndpointProbe(it) },
                            onProbeAll = { startAllEndpointProbes() },
                            onImport = { showImportDialog = true },
                            onImportFile = { filePicker.launch(arrayOf("text/*", "application/json", "application/octet-stream", "application/*")) },
                            onImportClipboard = { importFromClipboard() },
                            onScanQr = { scanProfileQr() },
                            onQr = { node -> showNodeQr(node) },
                            allowCollapseSubscriptions = snapshot.settings.allowCollapseSubscriptions,
                            onUpdateSubscription = { updated ->
                                saveSnapshot(snapshot.copy(subscriptions = snapshot.subscriptions.map { if (it.id == updated.id) updated else it }))
                            },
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
                            },
                            onPingSubscription = { subscription ->
                                val subNodes = snapshot.nodes.filter { it.id in subscription.nodeIds }
                                startEndpointProbes(subNodes)
                            },
                            onDeleteSubscription = { subscription ->
                                if (snapshot.settings.confirmDelete) subscriptionPendingDelete = subscription
                                else scope.launch {
                                    runCatching { deleteSubscriptionNow(subscription) }
                                        .onSuccess { notifyUser("Подписка и её серверы удалены") }
                                        .onFailure { notifyUser("Не удалось удалить подписку: ${it.message}") }
                                }
                            },
                            onManageAction = { action ->
                                when (action) {
                                    "restart" -> restartVpnService()
                                    "delete_all" -> pendingBulkAction = "delete_all"
                                    "duplicates" -> removeDuplicateProfiles()
                                    "failed" -> pendingBulkAction = "failed"
                                    "export_all" -> exportAllProfilesToClipboard()
                                    "availability", "latency" -> startAllEndpointProbes()
                                    "sort_ping" -> saveSnapshot(snapshot.copy(settings = snapshot.settings.copy(serverSortOrder = "ping")))
                                    "clear_tests" -> {
                                        probeResults = emptyMap(); pingMsByNode = emptyMap()
                                        notifyUser("Результаты диагностики очищены")
                                    }
                                    "refresh_subscriptions" -> refreshAllSubscriptions()
                                }
                            }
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
                        Tab.SETTINGS -> when (settingsPage) {
                            SettingsPage.OVERVIEW -> SettingsScreen(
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
                                onDeleteSubscription = { subscription ->
                                    if (snapshot.settings.confirmDelete) subscriptionPendingDelete = subscription
                                    else scope.launch { runCatching { deleteSubscriptionNow(subscription) }.onSuccess { notifyUser("Подписка и её серверы удалены") }.onFailure { notifyUser("Не удалось удалить подписку: ${it.message}") } }
                                },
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
                                },
                                onOpenPage = { settingsPage = it }
                            )
                            SettingsPage.SUBSCRIPTIONS -> SubscriptionSettingsPage(snapshot.settings, { saveSnapshot(snapshot.copy(settings = it)) }) { settingsPage = SettingsPage.OVERVIEW }
                            SettingsPage.TRAFFIC -> TrafficSettingsPage(snapshot.settings, { saveSnapshot(snapshot.copy(settings = it)) }, { settingsPage = SettingsPage.OVERVIEW }, ::copyToClipboard)
                            SettingsPage.PING -> PingSettingsPage(
                                settings = snapshot.settings,
                                onSettingsChange = { saveSnapshot(snapshot.copy(settings = it)) },
                                vpnConnected = vpnStatus == TornexVpnService.STATE_TUN_READY,
                                testRunning = pingTunnelTestRunning,
                                testResult = pingTunnelTestResult,
                                onTestActiveTunnel = { testCurrentTunnel() },
                                onBack = { settingsPage = SettingsPage.OVERVIEW }
                            )
                            SettingsPage.STATISTICS -> StatisticsPage(
                                connected = vpnStatus == TornexVpnService.STATE_TUN_READY,
                                connectionDuration = connectedSinceMillis?.let { formatDuration((clockMillis - it).coerceAtLeast(0L)) } ?: "00:00:00",
                                traffic = trafficStats,
                                onBack = { settingsPage = SettingsPage.OVERVIEW }
                            )
                            SettingsPage.APP -> AppPreferencesPage(
                                snapshot.settings,
                                { saveSnapshot(snapshot.copy(settings = it)) },
                                onRequestQuickSettingsTile = { requestQuickSettingsTile() },
                                onOpenAppDetails = {
                                    runCatching {
                                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${context.packageName}")))
                                    }.onFailure { notifyUser("Не удалось открыть сведения о приложении") }
                                },
                                onOpenVpnSettings = {
                                    runCatching { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
                                        .onFailure { notifyUser("Настройки VPN недоступны на этом устройстве") }
                                },
                                onRequestBatteryExemption = {
                                    runCatching {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                            context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, android.net.Uri.parse("package:${context.packageName}")))
                                        } else context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${context.packageName}")))
                                    }.onFailure { notifyUser("Android не разрешил открыть настройки исключения батареи") }
                                },
                                batteryOptimizationIgnored = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                                    (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isIgnoringBatteryOptimizations(context.packageName) == true
                            ) { settingsPage = SettingsPage.OVERVIEW }
                            SettingsPage.URL_SCHEMES -> UrlSchemesPage({ settingsPage = SettingsPage.OVERVIEW }, ::copyToClipboard)
                            SettingsPage.TRAFFIC_RULES -> TrafficPresetsPage(snapshot.settings, { saveSnapshot(snapshot.copy(settings = it)) }) { settingsPage = SettingsPage.OVERVIEW }
                            SettingsPage.ROUTE_RULES -> RouteRulesPage(snapshot.settings, { saveSnapshot(snapshot.copy(settings = it)) }) { settingsPage = SettingsPage.OVERVIEW }
                            SettingsPage.GEO_RESOURCES -> GeoResourcesPage(snapshot.settings, { saveSnapshot(snapshot.copy(settings = it)) }) { settingsPage = SettingsPage.OVERVIEW }
                            SettingsPage.LOGS -> LogsPage(snapshot.settings, logEntries, {
                                TornexEventLog.clear(context); logEntries = emptyList(); Toast.makeText(context, "Журнал очищен", Toast.LENGTH_SHORT).show()
                            }) { settingsPage = SettingsPage.OVERVIEW }
                        }
                    }
            if (!isLoaded) {
                Box(Modifier.fillMaxSize().background(Nx.Bg.copy(alpha = 0.85f)), contentAlignment = Alignment.Center) {
                    Text("Открываем защищённое хранилище…", color = Nx.Muted)
                }
            }
        }
        NxBottomNav(
            items = navItems,
            selected = Tab.values().indexOf(activeTab),
            onSelect = { activeTab = Tab.values()[it] },
            modifier = Modifier.align(Alignment.BottomCenter)
        )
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

    pendingBulkAction?.let { action ->
        val title = if (action == "delete_all") "Удалить все конфигурации?" else "Удалить нерабочие конфигурации?"
        val affected = if (action == "delete_all") snapshot.nodes.size else snapshot.nodes.count { node ->
            probeResults[node.id]?.contains("Ошибка", ignoreCase = true) == true || probeResults[node.id]?.contains("недоступ", ignoreCase = true) == true
        }
        AlertDialog(
            onDismissRequest = { pendingBulkAction = null },
            title = { Text(title) },
            text = { Text("Будет удалено конфигураций: $affected. Это действие изменит зашифрованное локальное хранилище.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingBulkAction = null
                    if (action == "delete_all") {
                        saveSnapshot(AppSnapshot(settings = snapshot.settings))
                        probeResults = emptyMap(); pingMsByNode = emptyMap()
                        notifyUser("Все конфигурации и подписки удалены")
                    } else {
                        val removedIds = snapshot.nodes.filter { node ->
                            probeResults[node.id]?.contains("Ошибка", ignoreCase = true) == true || probeResults[node.id]?.contains("недоступ", ignoreCase = true) == true
                        }.map { it.id }.toSet()
                        val nodes = snapshot.nodes.filterNot { it.id in removedIds }
                        val subscriptions = snapshot.subscriptions.map { sub -> sub.copy(nodeIds = sub.nodeIds.filterNot { it in removedIds }) }
                            .filter { it.nodeIds.isNotEmpty() }
                        val selected = snapshot.selectedNodeId?.takeIf { it !in removedIds } ?: nodes.firstOrNull()?.id
                        saveSnapshot(snapshot.copy(nodes = nodes, subscriptions = subscriptions, selectedNodeId = selected))
                        probeResults = probeResults - removedIds; pingMsByNode = pingMsByNode - removedIds
                        notifyUser("Удалено нерабочих конфигураций: ${removedIds.size}")
                    }
                }) { Text("Удалить", color = Nx.Red) }
            },
            dismissButton = { TextButton(onClick = { pendingBulkAction = null }) { Text("Отмена") } }
        )
    }
}

internal fun formatDuration(milliseconds: Long): String {
    val seconds = milliseconds / 1000L
    val hours = seconds / 3600L
    val minutes = (seconds % 3600L) / 60L
    val remaining = seconds % 60L
    return String.format(java.util.Locale.getDefault(), "%02d:%02d:%02d", hours, minutes, remaining)
}

internal fun formatBytes(value: Long): String {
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

internal fun formatRate(value: Long): String = "${formatBytes(value)}/с"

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

internal fun NodeProfile.endpointLabel(): String =
    if (protocol == "JSON") "Полная JSON-конфигурация" else "$protocol · $host:$port"
