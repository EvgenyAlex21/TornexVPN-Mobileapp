package app.tornex.vpn.engine

import android.content.Context
import android.net.VpnService
import app.tornex.vpn.platform.AndroidLibboxPlatform
import app.tornex.vpn.engine.config.VpnLatencyConfig
import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy

/** Owns a libbox CommandServer instance and the Android PlatformInterface proxy. */
internal data class LibboxTrafficStats(
    val available: Boolean,
    val uploadBytesPerSecond: Long,
    val downloadBytesPerSecond: Long,
    val uploadTotalBytes: Long,
    val downloadTotalBytes: Long
)

/** Per-outbound traffic attributed from libbox connection snapshots, not inferred from UID totals. */
internal data class LibboxTrafficBreakdown(
    val proxyUploadBytes: Long,
    val proxyDownloadBytes: Long,
    val directUploadBytes: Long,
    val directDownloadBytes: Long
)

internal class LibboxCommandRuntime(
    private val context: Context,
    private val service: VpnService,
    private val onNativeStop: () -> Unit,
    private val onNativeReload: () -> Unit,
    private val onTraffic: (LibboxTrafficStats?) -> Unit,
    private val onTrafficBreakdown: (LibboxTrafficBreakdown?) -> Unit,
    private val onLatency: (Long?) -> Unit
) {
    private val androidPlatform = AndroidLibboxPlatform(service)
    private var commandServer: Any? = null
    private var handlerProxy: Any? = null
    private var platformProxy: Any? = null
    private var statsClient: Any? = null
    private var statsHandlerProxy: Any? = null
    private var connectionClosedEventType: Int? = null
    private val connectionTrafficLock = Any()
    private val connectionTrafficById = mutableMapOf<String, ConnectionTrafficSnapshot>()
    private var proxyUploadBytes = 0L
    private var proxyDownloadBytes = 0L
    private var directUploadBytes = 0L
    private var directDownloadBytes = 0L

    private data class ConnectionTrafficSnapshot(
        val route: String,
        val uploadBytes: Long,
        val downloadBytes: Long
    )

    fun start(config: String) {
        check(commandServer == null) { "libbox CommandServer уже запущен" }
        LibboxRuntimeInitializer.ensureInitialized(context.applicationContext)
        LibboxConfigValidator.validate(config)

        val loader = service.classLoader ?: javaClass.classLoader
        val handlerType = Class.forName("io.nekohasekai.libbox.CommandServerHandler", true, loader)
        val platformType = Class.forName("io.nekohasekai.libbox.PlatformInterface", true, loader)
        handlerProxy = Proxy.newProxyInstance(loader, arrayOf(handlerType), commandHandler())
        platformProxy = androidPlatform.createProxy()

        val serverType = Class.forName("io.nekohasekai.libbox.CommandServer", true, loader)
        val constructor = serverType.constructors.firstOrNull { constructor ->
            constructor.parameterCount == 2 &&
                constructor.parameterTypes[0].isAssignableFrom(handlerType) &&
                constructor.parameterTypes[1].isAssignableFrom(platformType)
        } ?: throw IllegalStateException("В libbox отсутствует конструктор CommandServer(handler, platform)")

        val server = try {
            constructor.newInstance(handlerProxy, platformProxy)
        } catch (error: InvocationTargetException) {
            throw IllegalStateException("Не удалось создать CommandServer libbox", error.targetException)
        }
        commandServer = server
        invoke(server, "start")

        val overrideType = Class.forName("io.nekohasekai.libbox.OverrideOptions", true, loader)
        val overrides = overrideType.getDeclaredConstructor().newInstance()
        invoke(server, "startOrReloadService", config, overrides)
        // Subscribe to sing-box's own traffic manager. Android UID counters remain a
        // fallback only for builds where the gomobile command client is unavailable.
        startStatsClient(loader)
    }

    fun reload(config: String) {
        val server = commandServer ?: throw IllegalStateException("libbox CommandServer не запущен")
        LibboxConfigValidator.validate(config)
        val loader = service.classLoader ?: javaClass.classLoader
        val overrideType = Class.forName("io.nekohasekai.libbox.OverrideOptions", true, loader)
        val overrides = overrideType.getDeclaredConstructor().newInstance()
        invoke(server, "startOrReloadService", config, overrides)
    }

    fun hasTunInterface(): Boolean = androidPlatform.isTunEstablished()

    fun close() {
        statsClient?.let { client -> runCatching { invoke(client, "disconnect") } }
        statsClient = null
        statsHandlerProxy = null
        connectionClosedEventType = null
        onTraffic(null)
        onTrafficBreakdown(null)
        synchronized(connectionTrafficLock) {
            connectionTrafficById.clear()
            proxyUploadBytes = 0L
            proxyDownloadBytes = 0L
            directUploadBytes = 0L
            directDownloadBytes = 0L
        }
        onLatency(null)
        val server = commandServer
        commandServer = null
        if (server != null) {
            runCatching { invoke(server, "closeService") }
            runCatching { invoke(server, "close") }
        }
        androidPlatform.close()
        handlerProxy = null
        platformProxy = null
    }


    private fun startStatsClient(loader: ClassLoader) {
        runCatching {
            val handlerType = Class.forName("io.nekohasekai.libbox.CommandClientHandler", true, loader)
            val optionsType = Class.forName("io.nekohasekai.libbox.CommandClientOptions", true, loader)
            val clientType = Class.forName("io.nekohasekai.libbox.CommandClient", true, loader)
            val libboxType = Class.forName("io.nekohasekai.libbox.Libbox", true, loader)
            connectionClosedEventType = libboxType.fields.firstOrNull { it.name == "ConnectionEventClosed" }
                ?.let { (it.get(null) as? Number)?.toInt() }
            val commandField = libboxType.fields.firstOrNull { it.name == "CommandStatus" }
                ?: throw IllegalStateException("libbox не экспортирует CommandStatus")
            val command = (commandField.get(null) as Number).toInt()
            val groupCommand = libboxType.fields.firstOrNull { it.name == "CommandGroup" }
                ?.let { (it.get(null) as? Number)?.toInt() }
            val connectionsCommand = libboxType.fields.firstOrNull { it.name == "CommandConnections" }
                ?.let { (it.get(null) as? Number)?.toInt() }
            val options = optionsType.getDeclaredConstructor().newInstance()
            val addCommand = optionsType.methods.firstOrNull {
                (it.name == "addCommand" || it.name == "AddCommand") && it.parameterCount == 1
            } ?: throw IllegalStateException("libbox не экспортирует CommandClientOptions.addCommand")
            addCommand.invoke(options, command)
            groupCommand?.let { addCommand.invoke(options, it) }
            connectionsCommand?.let { addCommand.invoke(options, it) }
            optionsType.methods.firstOrNull {
                (it.name == "setStatusInterval" || it.name == "SetStatusInterval") && it.parameterCount == 1
            }?.invoke(options, 1_000_000_000L)

            synchronized(connectionTrafficLock) {
                connectionTrafficById.clear()
                proxyUploadBytes = 0L
                proxyDownloadBytes = 0L
                directUploadBytes = 0L
                directDownloadBytes = 0L
            }
            onTrafficBreakdown(LibboxTrafficBreakdown(0L, 0L, 0L, 0L))
            val handler = Proxy.newProxyInstance(loader, arrayOf(handlerType)) { proxy, method, args ->
                when (method.name) {
                    "toString" -> "TornexLibboxStatsHandler"
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args?.firstOrNull()
                    "writeStatus" -> {
                        args?.firstOrNull()?.let { message ->
                            val available = readBoolean(message, "trafficAvailable", "TrafficAvailable")
                            onTraffic(
                                LibboxTrafficStats(
                                    available = available,
                                    uploadBytesPerSecond = readLong(message, "uplink", "Uplink").coerceAtLeast(0L),
                                    downloadBytesPerSecond = readLong(message, "downlink", "Downlink").coerceAtLeast(0L),
                                    uploadTotalBytes = readLong(message, "uplinkTotal", "UplinkTotal").coerceAtLeast(0L),
                                    downloadTotalBytes = readLong(message, "downlinkTotal", "DownlinkTotal").coerceAtLeast(0L)
                                )
                            )
                        }
                        null
                    }
                    "writeGroups" -> {
                        args?.firstOrNull()?.let { groups -> onLatency(readLatencyFromGroups(groups)) }
                        null
                    }
                    "writeConnectionEvents" -> {
                        args?.firstOrNull()?.let { events -> runCatching { readConnectionEvents(events, connectionClosedEventType) } }
                        null
                    }
                    else -> null // Other command streams are intentionally not subscribed.
                }
            }
            val constructor = clientType.constructors.firstOrNull { candidate ->
                candidate.parameterCount == 2 &&
                    candidate.parameterTypes[0].isAssignableFrom(handlerType) &&
                    candidate.parameterTypes[1].isAssignableFrom(optionsType)
            } ?: throw IllegalStateException("libbox не экспортирует CommandClient(handler, options)")
            val client = constructor.newInstance(handler, options)
            invoke(client, "connect")
            // Trigger an initial URL test. The urltest outbound also refreshes on its configured
            // interval while selected; this is HTTP reachability latency through the proxy,
            // not ICMP ping and not proof that every remote destination is reachable.
            runCatching { invoke(client, "urlTest", VpnLatencyConfig.GROUP_TAG) }
            statsHandlerProxy = handler
            statsClient = client
        }.onFailure {
            // Do not fail a VPN connection just because optional live statistics are unavailable.
            onTraffic(null)
            onTrafficBreakdown(null)
        }
    }

    /** Consume libbox per-connection snapshots and accumulate their counter deltas by outbound. */
    private fun readConnectionEvents(events: Any, closedEventType: Int?) {
        fun noArg(target: Any, vararg names: String): Any? {
            val method = LibboxReflection.findMethod(target, names.toList(), emptyArray(), ignoreCase = true) ?: return null
            return runCatching { method.invoke(target) }.getOrNull()
        }
        fun iteratorHasNext(iterator: Any): Boolean =
            (noArg(iterator, "hasNext", "HasNext") as? Boolean) == true
        fun iteratorNext(iterator: Any): Any? = noArg(iterator, "next", "Next")
        val iterator = noArg(events, "iterator", "Iterator") ?: return
        val reset = readBoolean(events, "reset", "Reset")
        var shouldPublish = false
        synchronized(connectionTrafficLock) {
            if (reset) {
                connectionTrafficById.clear()
                proxyUploadBytes = 0L
                proxyDownloadBytes = 0L
                directUploadBytes = 0L
                directDownloadBytes = 0L
                shouldPublish = true
            }
            while (iteratorHasNext(iterator)) {
                val event = iteratorNext(iterator) ?: continue
                val connection = noArg(event, "connection", "getConnection", "Connection") ?: continue
                val id = readString(connection, "id", "ID")
                    .ifBlank { readString(event, "id", "ID") }
                if (id.isBlank()) continue
                val outbound = readString(connection, "outbound", "Outbound").lowercase()
                val outboundType = readString(connection, "outboundType", "OutboundType").lowercase()
                val route = when {
                    outbound == "direct" || outboundType == "direct" -> "direct"
                    outbound == "block" || outboundType == "block" -> "block"
                    outbound.isNotBlank() || outboundType.isNotBlank() -> "proxy"
                    else -> "unknown"
                }
                val upload = readLong(connection, "uplinkTotal", "UplinkTotal").coerceAtLeast(0L)
                val download = readLong(connection, "downlinkTotal", "DownlinkTotal").coerceAtLeast(0L)
                val previous = connectionTrafficById[id]
                if (previous != null) {
                    val uploadDelta = (upload - previous.uploadBytes).coerceAtLeast(0L)
                    val downloadDelta = (download - previous.downloadBytes).coerceAtLeast(0L)
                    when (previous.route) {
                        "direct" -> {
                            directUploadBytes = saturatingAdd(directUploadBytes, uploadDelta)
                            directDownloadBytes = saturatingAdd(directDownloadBytes, downloadDelta)
                        }
                        "proxy" -> {
                            proxyUploadBytes = saturatingAdd(proxyUploadBytes, uploadDelta)
                            proxyDownloadBytes = saturatingAdd(proxyDownloadBytes, downloadDelta)
                        }
                    }
                    if (route != previous.route && route in setOf("direct", "proxy")) {
                        // Route changes are rare for a connection; assign only future bytes to the new route.
                        connectionTrafficById[id] = ConnectionTrafficSnapshot(route, upload, download)
                    }
                } else {
                    // A first snapshot may already carry bytes when the CommandClient attaches.
                    when (route) {
                        "direct" -> {
                            directUploadBytes = saturatingAdd(directUploadBytes, upload)
                            directDownloadBytes = saturatingAdd(directDownloadBytes, download)
                        }
                        "proxy" -> {
                            proxyUploadBytes = saturatingAdd(proxyUploadBytes, upload)
                            proxyDownloadBytes = saturatingAdd(proxyDownloadBytes, download)
                        }
                    }
                    connectionTrafficById[id] = ConnectionTrafficSnapshot(route, upload, download)
                }
                val closedAt = readLong(connection, "closedAt", "ClosedAt")
                if ((closedEventType != null && readLong(event, "type", "Type").toInt() == closedEventType) || closedAt > 0L) {
                    connectionTrafficById.remove(id)
                }
                shouldPublish = true
            }
        }
        if (shouldPublish) {
            val snapshot = synchronized(connectionTrafficLock) {
                LibboxTrafficBreakdown(proxyUploadBytes, proxyDownloadBytes, directUploadBytes, directDownloadBytes)
            }
            onTrafficBreakdown(snapshot)
        }
    }

    private fun saturatingAdd(left: Long, right: Long): Long =
        if (right > 0L && left > Long.MAX_VALUE - right) Long.MAX_VALUE else left + right

    private fun readLatencyFromGroups(iterator: Any): Long? {
        fun method(target: Any, vararg names: String): java.lang.reflect.Method? =
            LibboxReflection.findMethod(target, names.toList(), emptyArray(), ignoreCase = true)
        val hasNext = method(iterator, "hasNext") ?: return null
        val next = method(iterator, "next") ?: return null
        while (runCatching { hasNext.invoke(iterator) as? Boolean ?: false }.getOrDefault(false)) {
            val group = runCatching { next.invoke(iterator) }.getOrNull() ?: continue
            val groupTag = readString(group, "tag", "Tag")
            if (groupTag != VpnLatencyConfig.GROUP_TAG) continue
            val items = method(group, "items", "getItems")?.let { runCatching { it.invoke(group) }.getOrNull() }
                ?: return null
            val hasItem = method(items, "hasNext") ?: return null
            val nextItem = method(items, "next") ?: return null
            while (runCatching { hasItem.invoke(items) as? Boolean ?: false }.getOrDefault(false)) {
                val item = runCatching { nextItem.invoke(items) }.getOrNull() ?: continue
                val delay = readOptionalLong(item, "urlTestDelay", "URLTestDelay")
                // libbox uses a negative delay for an unsuccessful test.
                if (delay != null && delay >= 0L && readString(item, "tag", "Tag").isNotBlank()) return delay
            }
            return null
        }
        return null
    }

    private fun readString(target: Any, property: String, exported: String): String {
        val getter = LibboxReflection.findMethod(
            target, listOf("get${property.replaceFirstChar { c -> c.uppercase() }}", "get$exported"), emptyArray()
        ) ?: return ""
        return getter.invoke(target)?.toString().orEmpty()
    }

    private fun readOptionalLong(target: Any, property: String, exported: String): Long? {
        val getter = LibboxReflection.findMethod(
            target, listOf("get${property.replaceFirstChar { c -> c.uppercase() }}", "get$exported"), emptyArray()
        ) ?: return null
        return (getter.invoke(target) as? Number)?.toLong()
    }

    private fun readLong(target: Any, property: String, exported: String): Long =
        readOptionalLong(target, property, exported) ?: 0L

    private fun readBoolean(target: Any, property: String, exported: String): Boolean {
        val cap = property.replaceFirstChar { it.uppercase() }
        val getter = LibboxReflection.findMethod(target, listOf("is$cap", "get$cap", "get$exported"), emptyArray())
            ?: return false
        return getter.invoke(target) as? Boolean ?: false
    }

    private fun commandHandler(): InvocationHandler = InvocationHandler { proxy, method, args ->
        when (method.name) {
            "toString" -> "TornexCommandServerHandler"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.firstOrNull()
            "serviceStop" -> { onNativeStop(); null }
            "serviceReload" -> { onNativeReload(); null }
            "getSystemProxyStatus" -> newDisabledSystemProxyStatus(method.returnType.classLoader)
            "setSystemProxyEnabled" -> throw UnsupportedOperationException("Изменение системного HTTP proxy не поддерживается")
            "triggerNativeCrash" -> throw UnsupportedOperationException("Native crash trigger is disabled in production builds")
            "writeDebugMessage" -> null // do not persist native logs that could include credentials
            "connectSSHAgent" -> -1 // SSH agent is intentionally unavailable in this Android build.
            else -> throw UnsupportedOperationException("Неизвестный callback CommandServer: ${method.name}")
        }
    }

    private fun newDisabledSystemProxyStatus(loader: ClassLoader?): Any {
        val type = Class.forName("io.nekohasekai.libbox.SystemProxyStatus", true, loader)
        val result = type.getDeclaredConstructor().newInstance()
        type.methods.firstOrNull { it.name == "setAvailable" && it.parameterCount == 1 }?.invoke(result, false)
        type.methods.firstOrNull { it.name == "setEnabled" && it.parameterCount == 1 }?.invoke(result, false)
        return result
    }

    private fun invoke(target: Any, name: String, vararg args: Any?): Any? =
        LibboxReflection.invoke(target, listOf(name), *args, ignoreCase = true)

    private fun boxed(type: Class<*>): Class<*> = when (type) {
        java.lang.Boolean.TYPE -> java.lang.Boolean::class.java
        java.lang.Integer.TYPE -> java.lang.Integer::class.java
        java.lang.Long.TYPE -> java.lang.Long::class.java
        else -> type
    }
}
