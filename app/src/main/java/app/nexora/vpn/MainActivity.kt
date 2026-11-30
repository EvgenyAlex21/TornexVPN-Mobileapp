package app.tornex.vpn

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tornex.vpn.data.AppSnapshot
import app.tornex.vpn.data.EncryptedProfileStore
import app.tornex.vpn.data.NodeProfile
import app.tornex.vpn.data.SubscriptionProfile
import app.tornex.vpn.importer.ProfileParser
import app.tornex.vpn.diagnostics.EndpointProbe
import app.tornex.vpn.diagnostics.toUiText
import app.tornex.vpn.engine.config.SingBoxConfigBuilder
import app.tornex.vpn.importer.SubscriptionFetcher
import app.tornex.vpn.subscription.SubscriptionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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
            NexoraApp(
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

private enum class Tab(val title: String) {
    HOME("Главная"), SERVERS("Серверы"), ROUTING("Маршруты"), SETTINGS("Настройки")
}

private val NexoraColors = darkColorScheme(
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
private fun NexoraApp(store: EncryptedProfileStore, initialImportText: String?, onImportIntentConsumed: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf(AppSnapshot()) }
    var isLoaded by remember { mutableStateOf(false) }
    var vaultAvailable by remember { mutableStateOf(false) }
    var activeTab by remember { mutableStateOf(Tab.HOME) }
    var showImportDialog by remember { mutableStateOf(false) }
    var showEngineInfo by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var isImporting by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    var pendingExportContent by remember { mutableStateOf<String?>(null) }
    var refreshingSubscriptionId by remember { mutableStateOf<String?>(null) }
    var probingNodeId by remember { mutableStateOf<String?>(null) }
    var probeResults by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var nodePendingDelete by remember { mutableStateOf<NodeProfile?>(null) }
    var subscriptionPendingDelete by remember { mutableStateOf<SubscriptionProfile?>(null) }

    fun notifyUser(text: String) {
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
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
        withContext(Dispatchers.IO) { store.save(next) }
        snapshot = next
    }

    fun saveSnapshot(next: AppSnapshot) {
        if (!vaultAvailable) {
            notifyUser("Хранилище не открыто. Запись отключена, чтобы не перезаписать недоступные данные.")
            return
        }
        scope.launch {
            runCatching { commitSnapshot(next) }
                .onFailure { notifyUser("Не удалось сохранить защищённое хранилище: ${it.message}") }
        }
    }

    suspend fun importTextNow(raw: String) {
        require(vaultAvailable) { "Хранилище не открыто; импорт заблокирован ради сохранности данных" }
        val trimmed = raw.trim()
        require(trimmed.isNotEmpty()) { "Добавьте ссылку или текст конфигурации" }
        val isSubscription = trimmed.startsWith("https://", ignoreCase = true)
        val subscriptionId = if (isSubscription) UUID.randomUUID().toString() else null
        val body = if (isSubscription) {
            withContext(Dispatchers.IO) { SubscriptionFetcher.fetch(trimmed) }
        } else trimmed
        val parsed = withContext(Dispatchers.Default) { ProfileParser.parseText(body) }
        val importedNodes = if (subscriptionId != null) parsed.map { it.copy(subscriptionId = subscriptionId) } else parsed
        val newSubscription = if (subscriptionId != null) {
            SubscriptionProfile(
                id = subscriptionId,
                name = "Подписка ${snapshot.subscriptions.size + 1}",
                url = trimmed,
                nodeIds = importedNodes.map { it.id }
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

    suspend fun refreshSubscriptionNow(subscription: SubscriptionProfile): Int {
        require(vaultAvailable) { "Хранилище не открыто; обновление заблокировано" }
        val currentSubscription = snapshot.subscriptions.firstOrNull { it.id == subscription.id }
            ?: throw IllegalArgumentException("Подписка больше не существует")
        val body = withContext(Dispatchers.IO) { SubscriptionFetcher.fetch(currentSubscription.url) }
        val parsed = withContext(Dispatchers.Default) { ProfileParser.parseText(body).distinctBy { it.rawConfig } }
        val next = SubscriptionManager.mergeRefresh(snapshot, currentSubscription.id, parsed)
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
        runCatching { withContext(Dispatchers.IO) { store.load() } }
            .onSuccess {
                snapshot = it
                vaultAvailable = true
            }
            .onFailure { notifyUser("Хранилище не удалось открыть. Запись заблокирована, данные не сброшены: ${it.message}") }
        isLoaded = true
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

    MaterialTheme(colorScheme = NexoraColors) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Scaffold(
                contentWindowInsets = WindowInsets.navigationBars,
                topBar = {
                    TopAppBar(
                        title = {
                            Column {
                                Text("NEXORA", fontWeight = FontWeight.Black, letterSpacing = 2.sp, fontSize = 17.sp)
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
                            onConnect = { showEngineInfo = true },
                            onExportSelected = {
                                val selected = snapshot.nodes.firstOrNull { it.id == snapshot.selectedNodeId } ?: snapshot.nodes.firstOrNull()
                                if (selected == null) notifyUser("Сначала импортируйте сервер")
                                else runCatching { SingBoxConfigBuilder.build(selected) }
                                    .onSuccess { content ->
                                        pendingExportContent = content
                                        val safeName = selected.name.replace(Regex("[^A-Za-z0-9._-]+"), "_").take(40).ifBlank { "server" }
                                        configExporter.launch("tornex-$safeName.json")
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
                            onImport = { showImportDialog = true }
                        )
                        Tab.ROUTING -> RoutingScreen()
                        Tab.SETTINGS -> SettingsScreen(
                            snapshot = snapshot,
                            refreshingSubscriptionId = refreshingSubscriptionId,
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
            title = { Text("VPN-ядро не подключено") },
            text = {
                Text(
                    "В этой сборке реализованы интерфейс, импорт конфигураций и зашифрованное локальное хранилище. Реальный сетевой туннель ещё не включён: требуется интеграция и тестирование sing-box/libbox с Android VpnService. Приложение не будет показывать статус «Подключено», пока ядро действительно не подтвердит запуск."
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
                        Box(Modifier.size(9.dp).clip(CircleShape).background(Color(0xFFFFC46B)))
                        Text("НЕ ПОДКЛЮЧЕНО", fontSize = 11.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFFD18B))
                        Spacer(Modifier.weight(1f))
                        Text("ENGINE PENDING", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        "Туннель пока не активен",
                        modifier = Modifier.fillMaxWidth(),
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Профили можно добавлять и хранить. Для передачи трафика потребуется подключить и проверить VPN-ядро.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp
                    )
                    Button(
                        onClick = onConnect,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Text("Проверить готовность подключения", fontWeight = FontWeight.Bold)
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
                SelectedNodeCard(node = selected, onOpenServers = onOpenServers)
            }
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
private fun SelectedNodeCard(node: NodeProfile, onOpenServers: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = RoundedCornerShape(20.dp)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF1D3D4B)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Public, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(node.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(node.endpointLabel(), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    onImport: () -> Unit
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
            Button(onClick = onImport) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(4.dp)); Text("Добавить") }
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
                        onProbe = { onProbe(node) }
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
    onProbe: () -> Unit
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
                TextButton(onClick = onProbe, enabled = !isProbing) {
                    Text(if (isProbing) "Проверка…" else "Проверить узел", fontSize = 10.sp)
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
private fun RoutingScreen() {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Сеть и маршруты", fontSize = 25.sp, fontWeight = FontWeight.Bold)
            Text("Настройки, которые будут применяться VPN-ядром после его интеграции.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        }
        item { FeatureInfoCard("Раздельное туннелирование", "Списки приложений: только через VPN или исключить из VPN.", "Требуется VPN-ядро") }
        item { FeatureInfoCard("Маршруты по доменам", "Правила Proxy / Direct / Block, локальные и пользовательские списки.", "Требуется VPN-ядро") }
        item { FeatureInfoCard("DNS", "Выбор DNS-сервера, режим FakeDNS и защита от DNS-утечек.", "Требуется VPN-ядро") }
        item { FeatureInfoCard("Kill Switch", "Системное ограничение трафика при потере туннеля. Не активируется одной настройкой приложения.", "Не активирован") }
        item { FeatureInfoCard("Автопереподключение", "Восстановление соединения после смены Wi-Fi / мобильной сети.", "Требуется VPN-ядро") }
        item { FeatureInfoCard("Проверка соединения", "Задержка, IP-check, DNS-probe и скорость через активный туннель.", "Требуется VPN-ядро") }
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
            FeatureInfoCard(
                "Подписки",
                "Сохранено подписок: ${snapshot.subscriptions.size}. Обновление выполняется вручную по HTTPS; при успешном обновлении старые узлы подписки заменяются новыми.",
                "Ручное обновление"
            )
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
            FeatureInfoCard("Сетевое ядро", "В архив не встроен бинарный sing-box/libbox. До интеграции и тестирования ядра приложение не создаёт VPN-туннель.", "Не подключено")
        }
        item {
            FeatureInfoCard("Версия", "Tornex VPN 0.6.0 · Android 8.0+ · Kotlin / Jetpack Compose.", "Prototype")
        }
    }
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
