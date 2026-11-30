package app.tornex.vpn.engine

import java.lang.reflect.InvocationTargetException
import java.nio.charset.StandardCharsets

/** Result of native sing-box configuration validation. */
data class LibboxValidationResult(
    val coreVersion: String,
    val configBytes: Int
)

/**
 * Calls the generated gomobile API shipped by com.github.singbox-android:libbox.
 * Reflection keeps pure JVM unit tests independent from Android JNI loading; on a
 * device the class and native method are resolved from the pinned AAR.
 */
object LibboxConfigValidator {
    const val MAX_CONFIG_BYTES = 1024 * 1024
    private const val LIBBOX_CLASS = "io.nekohasekai.libbox.Libbox"

    fun validate(config: String): LibboxValidationResult = validateUsing(config) { content ->
        val libbox = try {
            Class.forName(LIBBOX_CLASS)
        } catch (error: ClassNotFoundException) {
            throw IllegalStateException("Нативная библиотека libbox отсутствует в сборке", error)
        }

        val checkMethod = libbox.methods.firstOrNull { method ->
            (method.name == "checkConfig" || method.name == "CheckConfig") &&
                method.parameterTypes.contentEquals(arrayOf(String::class.java))
        } ?: throw IllegalStateException("Эта сборка libbox не предоставляет CheckConfig(String)")

        try {
            checkMethod.invoke(null, content)
        } catch (error: InvocationTargetException) {
            // Avoid surfacing native parser errors that can echo UUIDs, passwords or keys.
            throw IllegalArgumentException(
                "Ядро sing-box отклонило конфигурацию. Проверьте параметры узла и правил маршрутизации; детали скрыты, чтобы не раскрыть секреты."
            )
        } catch (error: ReflectiveOperationException) {
            throw IllegalStateException("Не удалось вызвать проверку конфигурации libbox", error)
        }
    }

    internal fun validateUsing(config: String, check: (String) -> Unit): LibboxValidationResult {
        val byteCount = config.toByteArray(StandardCharsets.UTF_8).size
        require(byteCount in 1..MAX_CONFIG_BYTES) {
            "Конфигурация пуста или превышает ограничение 1 МиБ"
        }
        check(config)
        return LibboxValidationResult(coreVersion = detectVersion(), configBytes = byteCount)
    }

    private fun detectVersion(): String = runCatching {
        val libbox = Class.forName(LIBBOX_CLASS)
        val method = libbox.methods.firstOrNull {
            (it.name == "version" || it.name == "Version") && it.parameterCount == 0
        } ?: return@runCatching "1.14.x"
        method.invoke(null)?.toString()?.take(40)?.ifBlank { "1.14.x" } ?: "1.14.x"
    }.getOrDefault("1.14.x")
}
