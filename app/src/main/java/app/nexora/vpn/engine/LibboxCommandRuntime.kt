package app.tornex.vpn.engine

import android.content.Context
import android.net.VpnService
import app.tornex.vpn.platform.AndroidLibboxPlatform
import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy

/** Owns a libbox CommandServer instance and the Android PlatformInterface proxy. */
internal class LibboxCommandRuntime(
    private val context: Context,
    private val service: VpnService,
    private val onNativeStop: () -> Unit,
    private val onNativeReload: () -> Unit
) {
    private val androidPlatform = AndroidLibboxPlatform(service)
    private var commandServer: Any? = null
    private var handlerProxy: Any? = null
    private var platformProxy: Any? = null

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
            candidate.name == name && candidate.parameterCount == args.size &&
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
