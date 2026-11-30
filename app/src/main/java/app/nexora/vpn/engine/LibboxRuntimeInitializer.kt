package app.tornex.vpn.engine

import android.content.Context
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Modifier

/**
 * Performs libbox process setup once, using app-private directories.
 * This initializes the core runtime only; it does not create a VPN or TUN interface.
 */
object LibboxRuntimeInitializer {
    private const val LIBBOX_CLASS = "io.nekohasekai.libbox.Libbox"
    private const val OPTIONS_CLASS = "io.nekohasekai.libbox.SetupOptions"

    @Volatile
    private var initialized = false
    private val lock = Any()

    fun ensureInitialized(context: Context) {
        if (initialized) return
        synchronized(lock) {
            if (initialized) return
            val app = context.applicationContext
            val baseDir = app.filesDir
            val workingDir = File(baseDir, "libbox-work")
            val tempDir = File(app.cacheDir, "libbox-tmp")
            ensureDirectory(baseDir)
            ensureDirectory(workingDir)
            ensureDirectory(tempDir)

            val libbox = loadClass(LIBBOX_CLASS)
            val optionsType = loadClass(OPTIONS_CLASS)
            val options = try {
                optionsType.getDeclaredConstructor().newInstance()
            } catch (error: ReflectiveOperationException) {
                throw IllegalStateException("Не удалось создать параметры инициализации libbox", error)
            }

            setRequired(options, "setBasePath", baseDir.absolutePath)
            setRequired(options, "setWorkingPath", workingDir.absolutePath)
            setRequired(options, "setTempPath", tempDir.absolutePath)
            // Keep the command server on a private Unix-domain socket (port 0), never TCP.
            // Optional fields are applied only when exposed by the resolved gomobile binding.
            setOptional(options, "setCommandServerListenPort", 0)
            // Same rule as the official sing-box Android client: only Android 8.0/8.1 need the workaround.
            setOptional(options, "setFixAndroidStack", android.os.Build.VERSION.SDK_INT in 26..27)
            setOptional(options, "setLogMaxLines", 300L)
            setOptional(options, "setDebug", false)
            val packageInfo = app.packageManager.getPackageInfo(app.packageName, 0)
            val appVersionCode = if (android.os.Build.VERSION.SDK_INT >= 28) {
                packageInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION") packageInfo.versionCode.toLong()
            }
            setOptional(options, "setAppVersion", appVersionCode.toString())
            setOptional(options, "setAppMarketingVersion", packageInfo.versionName ?: "0.22.0")
            setOptional(options, "setOomKillerEnabled", false)
            setOptional(options, "setPowerReportEnabled", false)

            val setup = libbox.methods.firstOrNull { method ->
                (method.name == "setup" || method.name == "Setup") &&
                    Modifier.isStatic(method.modifiers) &&
                    method.parameterTypes.contentEquals(arrayOf(optionsType))
            } ?: throw IllegalStateException("Эта сборка libbox не предоставляет Setup(SetupOptions)")

            try {
                setup.invoke(null, options)
            } catch (error: InvocationTargetException) {
                throw IllegalStateException("Не удалось инициализировать нативное ядро sing-box", error.targetException)
            } catch (error: ReflectiveOperationException) {
                throw IllegalStateException("Ошибка вызова Setup для libbox", error)
            }
            initialized = true
        }
    }

    private fun loadClass(name: String): Class<*> = try {
        Class.forName(name)
    } catch (error: ClassNotFoundException) {
        throw IllegalStateException("Нативная библиотека libbox отсутствует в сборке", error)
    } catch (error: LinkageError) {
        throw IllegalStateException(
            "Не удалось загрузить libbox.so. ABI устройства: ${android.os.Build.SUPPORTED_ABIS.joinToString()}; сборка содержит arm64-v8a", error
        )
    }

    private fun ensureDirectory(directory: File) {
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("Не удалось подготовить каталог libbox")
        }
        require(directory.isDirectory && directory.canWrite()) {
            "Каталог libbox недоступен для записи"
        }
    }

    private fun setRequired(target: Any, methodName: String, value: String) {
        val method = target.javaClass.methods.firstOrNull {
            it.name == methodName && it.parameterTypes.contentEquals(arrayOf(String::class.java))
        } ?: throw IllegalStateException("В SetupOptions отсутствует обязательное поле ${methodName.removePrefix("set")}")
        try {
            method.invoke(target, value)
        } catch (error: ReflectiveOperationException) {
            throw IllegalStateException("Не удалось установить параметр libbox", error)
        }
    }

    private fun setOptional(target: Any, methodName: String, value: Any) {
        val method = target.javaClass.methods.firstOrNull {
            it.name == methodName && it.parameterCount == 1 && boxed(it.parameterTypes[0]).isAssignableFrom(value.javaClass)
        } ?: return
        runCatching { method.invoke(target, value) }
            .getOrElse { throw IllegalStateException("Не удалось применить параметр libbox", it) }
    }

    private fun boxed(type: Class<*>): Class<*> = when (type) {
        java.lang.Boolean.TYPE -> java.lang.Boolean::class.java
        java.lang.Integer.TYPE -> java.lang.Integer::class.java
        java.lang.Long.TYPE -> java.lang.Long::class.java
        else -> type
    }
}
