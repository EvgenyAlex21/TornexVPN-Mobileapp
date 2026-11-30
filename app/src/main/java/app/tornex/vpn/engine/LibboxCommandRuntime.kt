package app.tornex.vpn.engine

import android.content.Context
import android.util.Log
import android.net.VpnService
import app.tornex.vpn.platform.AndroidLibboxPlatform
import app.tornex.vpn.engine.config.VpnLatencyConfig
import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy

internal data class LibboxTrafficStats(
    val available: Boolean,
    val uploadBytesPerSecond: Long,
    val downloadBytesPerSecond: Long,
    val uploadTotalBytes: Long,
    val downloadTotalBytes: Long
)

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
        // Connect the debug log subscriber before starting the profile so startup
        // errors and native Go panics have a chance to reach logcat.
        startStatsClient(loader)

        val overrideType = Class.forName("io.nekohasekai.libbox.OverrideOptions", true, loader)
        val overrides = overrideType.getDeclaredConstructor().newInstance()
        invoke(server, "startOrReloadService", config, overrides)
        statsClient?.let { client -> runCatching { invoke(client, "urlTest", VpnLatencyConfig.GROUP_TAG) } }
    }

    fun reload(config: String) {
        val server = commandServer ?: throw IllegalStateException("libbox CommandServer не запущен")
        LibboxConfigValidator.validate(config)
        val loader = service.classLoader ?: javaClass.classLoader
        val overrideType = Class.forName("io.nekohasekai.libbox.OverrideOptions", true, loader)
        val overrides = overrideType.getDeclaredConstructor().newInstance()
        invoke(server, "startOrReloadService", config, overrides)
        statsClient?.let { client -> runCatching { invoke(client, "urlTest", VpnLatencyConfig.GROUP_TAG) } }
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
            val logCommand = libboxType.fields.firstOrNull { it.name == "CommandLog" }
                ?.let { (it.get(null) as? Number)?.toInt() }
            val debugBuild = context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
            val options = optionsType.getDeclaredConstructor().newInstance()
            val addCommand = optionsType.methods.firstOrNull {
                (it.name == "addCommand" || it.name == "AddCommand") && it.parameterCount == 1
            } ?: throw IllegalStateException("libbox не экспортирует CommandClientOptions.addCommand")
            addCommand.invoke(options, command)
            groupCommand?.let { addCommand.invoke(options, it) }
            connectionsCommand?.let { addCommand.invoke(options, it) }
            if (debugBuild) logCommand?.let { addCommand.invoke(options, it) }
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
                try {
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
                            args?.firstOrNull()?.let { events -> readConnectionEvents(events, connectionClosedEventType) }
                            null
                        }
                        "writeLogs" -> {
                            args?.firstOrNull()?.let { entries -> writeNativeLogs(entries) }
                            null
                        }
                        "clearLogs", "setDefaultLogLevel", "connected" -> null
                        "disconnected" -> {
                            Log.w(TAG, "libbox command client disconnected")
                            null
                        }
                        else -> null
                    }
                } catch (error: Throwable) {
                    if (error is VirtualMachineError || error is ThreadDeath) throw error
                    Log.e(TAG, "CommandClient callback failed: ${method.name}", error)
                    defaultCallbackValue(method.returnType)
                }
            }
            val constructor = clientType.constructors.firstOrNull { candidate ->
                candidate.parameterCount == 2 &&
                    candidate.parameterTypes[0].isAssignableFrom(handlerType) &&
                    candidate.parameterTypes[1].isAssignableFrom(optionsType)
            } ?: throw IllegalStateException("libbox не экспортирует CommandClient(handler, options)")
            val client = constructor.newInstance(handler, options)
            invoke(client, "connect")
            statsHandlerProxy = handler
            statsClient = client
            if (debugBuild && logCommand != null) {
                Log.i(TAG, "Native libbox CommandLog stream subscribed")
            }
        }.onFailure {
            onTraffic(null)
            onTrafficBreakdown(null)
            Log.w(TAG, "Unable to attach libbox command client", it)
        }
    }

    private fun writeNativeLogs(iterator: Any) {
        runCatching {
            val hasNext = LibboxReflection.findMethod(iterator, listOf("hasNext"), emptyArray(), ignoreCase = true)
                ?: return
            val next = LibboxReflection.findMethod(iterator, listOf("next"), emptyArray(), ignoreCase = true)
                ?: return
            var processed = 0
            while (processed < MAX_NATIVE_LOG_BATCH) {
                if (hasNext.invoke(iterator) as? Boolean != true) break
                val entry = next.invoke(iterator)
                processed++
                if (entry == null) continue
                val level = readLong(entry, "level", "Level").toInt()
                val message = sanitizeNativeLog(readString(entry, "message", "Message"))
                if (message.isNotBlank()) Log.i(TAG_NATIVE_LOG, "[$level] $message")
            }
        }.onFailure { Log.w(TAG, "Unable to forward libbox logs to logcat", it) }
    }

    private fun sanitizeNativeLog(message: String): String {
        val urlCredentials = Regex("""(?i)([a-z][a-z0-9+.-]*://)[^/\s@]+@""")
        val sensitiveValue = Regex("""(?i)("?(?:password|passwd|token|uuid|private[_-]?key|secret)"?\s*[:=]\s*"?)([^"\s,;}&\]]+)""")
        return message.take(MAX_NATIVE_LOG_LENGTH)
            .replace(urlCredentials) { match -> "${match.groupValues[1]}<redacted>@" }
            .replace(sensitiveValue) { match -> "${match.groupValues[1]}<redacted>" }
    }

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
                        connectionTrafficById[id] = ConnectionTrafficSnapshot(route, upload, download)
                    }
                } else {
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
        try {
            when (method.name) {
                "toString" -> "TornexCommandServerHandler"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                "serviceStop" -> {
                    runCatching(onNativeStop).onFailure { Log.e(TAG, "libbox serviceStop callback failed", it) }
                    null
                }
                "serviceReload" -> {
                    runCatching(onNativeReload).onFailure { Log.e(TAG, "libbox serviceReload callback failed", it) }
                    null
                }
                "getSystemProxyStatus" -> runCatching { newDisabledSystemProxyStatus(method.returnType.classLoader) }
                    .onFailure { Log.e(TAG, "Unable to build disabled system proxy status", it) }
                    .getOrNull()
                "setSystemProxyEnabled" -> {
                    Log.d(TAG, "System HTTP proxy toggle ignored; this Android client does not expose it")
                    null
                }
                "triggerNativeCrash" -> {
                    Log.w(TAG, "Ignored native crash trigger callback")
                    null
                }
                "writeDebugMessage" -> {
                    args?.firstOrNull()?.toString()?.let { Log.d(TAG, sanitizeNativeLog(it).take(2048)) }
                    null
                }
                "connectSSHAgent" -> -1
                else -> {
                    Log.w(TAG, "Unknown CommandServer callback ${method.name}; returning a neutral value")
                    defaultCallbackValue(method.returnType)
                }
            }
        } catch (error: Throwable) {
            if (error is VirtualMachineError || error is ThreadDeath) throw error
            Log.e(TAG, "CommandServer callback failed: ${method.name}", error)
            defaultCallbackValue(method.returnType)
        }
    }

    private fun defaultCallbackValue(returnType: Class<*>): Any? = when (returnType) {
        java.lang.Boolean.TYPE -> false
        java.lang.Byte.TYPE -> 0.toByte()
        java.lang.Short.TYPE -> 0.toShort()
        java.lang.Character.TYPE -> '\u0000'
        java.lang.Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Float.TYPE -> 0f
        java.lang.Double.TYPE -> 0.0
        else -> null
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
    private companion object {
        const val TAG = "TornexLibboxRuntime"
        const val TAG_NATIVE_LOG = "TornexGoLog"
        const val MAX_NATIVE_LOG_BATCH = 1_000
        const val MAX_NATIVE_LOG_LENGTH = 4_096
    }
}
