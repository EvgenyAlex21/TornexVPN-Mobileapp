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

internal class LibboxCommandRuntime(
    private val context: Context,
    private val service: VpnService,
    private val onNativeStop: () -> Unit,
    private val onNativeReload: () -> Unit,
    private val onTraffic: (LibboxTrafficStats?) -> Unit,
    private val onLatency: (Long?) -> Unit
) {
    private val androidPlatform = AndroidLibboxPlatform(service)
    private var commandServer: Any? = null
    private var handlerProxy: Any? = null
    private var platformProxy: Any? = null
    private var statsClient: Any? = null
    private var statsHandlerProxy: Any? = null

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
        onTraffic(null)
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
            val commandField = libboxType.fields.firstOrNull { it.name == "CommandStatus" }
                ?: throw IllegalStateException("libbox не экспортирует CommandStatus")
            val command = (commandField.get(null) as Number).toInt()
            val groupCommand = libboxType.fields.firstOrNull { it.name == "CommandGroup" }
                ?.let { (it.get(null) as? Number)?.toInt() }
            val options = optionsType.getDeclaredConstructor().newInstance()
            val addCommand = optionsType.methods.firstOrNull {
                (it.name == "addCommand" || it.name == "AddCommand") && it.parameterCount == 1
            } ?: throw IllegalStateException("libbox не экспортирует CommandClientOptions.addCommand")
            addCommand.invoke(options, command)
            groupCommand?.let { addCommand.invoke(options, it) }
            optionsType.methods.firstOrNull {
                (it.name == "setStatusInterval" || it.name == "SetStatusInterval") && it.parameterCount == 1
            }?.invoke(options, 1_000_000_000L)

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
        }
    }


    private fun readLatencyFromGroups(iterator: Any): Long? {
        fun method(target: Any, vararg names: String): java.lang.reflect.Method? =
            target.javaClass.methods.firstOrNull { it.parameterCount == 0 && names.any { name -> it.name.equals(name, true) } }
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
        val getter = target.javaClass.methods.firstOrNull {
            it.parameterCount == 0 && (it.name == "get${property.replaceFirstChar { c -> c.uppercase() }}" || it.name == "get$exported")
        } ?: return ""
        return getter.invoke(target)?.toString().orEmpty()
    }

    private fun readOptionalLong(target: Any, property: String, exported: String): Long? {
        val getter = target.javaClass.methods.firstOrNull {
            it.parameterCount == 0 && (it.name == "get${property.replaceFirstChar { c -> c.uppercase() }}" || it.name == "get$exported")
        } ?: return null
        return (getter.invoke(target) as? Number)?.toLong()
    }

    private fun readLong(target: Any, property: String, exported: String): Long =
        readOptionalLong(target, property, exported) ?: 0L

    private fun readBoolean(target: Any, property: String, exported: String): Boolean {
        val getter = target.javaClass.methods.firstOrNull {
            it.parameterCount == 0 && (it.name == "is${property.replaceFirstChar { it.uppercase() }}" || it.name == "get${property.replaceFirstChar { it.uppercase() }}" || it.name == "get$exported")
        } ?: return false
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

    private fun invoke(target: Any, name: String, vararg args: Any?): Any? {
        val method = target.javaClass.methods.firstOrNull { candidate ->
            candidate.name.equals(name, ignoreCase = true) && candidate.parameterCount == args.size &&
                candidate.parameterTypes.indices.all { index ->
                    val arg = args[index]
                    arg == null || boxed(candidate.parameterTypes[index]).isAssignableFrom(arg.javaClass)
                }
        } ?: throw IllegalStateException("В libbox отсутствует метод $name")
        return try {
            method.invoke(target, *args)
        } catch (error: InvocationTargetException) {
            throw IllegalStateException("Вызов libbox $name завершился ошибкой", error.targetException)
        }
    }

    private fun boxed(type: Class<*>): Class<*> = when (type) {
        java.lang.Boolean.TYPE -> java.lang.Boolean::class.java
        java.lang.Integer.TYPE -> java.lang.Integer::class.java
        java.lang.Long.TYPE -> java.lang.Long::class.java
        else -> type
    }
}
