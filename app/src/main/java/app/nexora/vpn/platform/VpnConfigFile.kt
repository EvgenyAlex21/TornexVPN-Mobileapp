package app.tornex.vpn.platform

import android.content.Context
import java.io.File
import java.util.UUID

/** Short-lived hand-off of a generated sing-box config from Activity to the VPN service.
 * Files are kept only in the app-private cache, named by an unguessable UUID, bounded,
 * and deleted after one read (or on permission denial/start failure).
 */
object VpnConfigFile {
    const val MAX_BYTES = 1024 * 1024
    private val safeName = Regex("^[0-9a-fA-F-]{36}\\.json$")

    fun write(context: Context, content: String): String {
        pruneExpired(context)
        val bytes = content.toByteArray(Charsets.UTF_8)
        require(bytes.isNotEmpty() && bytes.size <= MAX_BYTES) { "VPN-конфигурация пуста или превышает 1 МиБ" }
        val name = "${UUID.randomUUID()}.json"
        val directory = context.cacheDir.canonicalFile
        val destination = File(directory, name)
        val temporary = File(directory, "$name.tmp")
        try {
            temporary.outputStream().use { output -> output.write(bytes); output.fd.sync() }
            require(temporary.renameTo(destination)) { "Не удалось подготовить конфигурацию для VPN-сервиса" }
            return name
        } finally {
            bytes.fill(0)
            temporary.delete()
        }
    }

    fun consume(context: Context, name: String): String {
        require(safeName.matches(name)) { "Недопустимое имя временной конфигурации" }
        val directory = context.cacheDir.canonicalFile
        val file = File(directory, name).canonicalFile
        require(file.parentFile == directory && file.isFile) { "Временная конфигурация не найдена" }
        try {
            require(file.length() in 1..MAX_BYTES.toLong()) { "Размер VPN-конфигурации недопустим" }
            val bytes = file.readBytes()
            try {
                require(bytes.size <= MAX_BYTES) { "Размер VPN-конфигурации недопустим" }
                return bytes.toString(Charsets.UTF_8)
            } finally {
                bytes.fill(0)
            }
        } finally {
            file.delete()
        }
    }

    fun delete(context: Context, name: String?) {
        if (name.isNullOrBlank() || !safeName.matches(name)) return
        runCatching {
            val directory = context.cacheDir.canonicalFile
            val file = File(directory, name).canonicalFile
            if (file.parentFile == directory) file.delete()
        }
    }

    /** Remove abandoned one-shot config handoffs left behind by a killed process. */
    private fun pruneExpired(context: Context) {
        runCatching {
            val directory = context.cacheDir.canonicalFile
            val cutoff = System.currentTimeMillis() - MAX_AGE_MILLIS
            directory.listFiles()?.forEach { file ->
                if (safeName.matches(file.name) && file.lastModified() in 1L until cutoff) {
                    val candidate = file.canonicalFile
                    if (candidate.parentFile == directory) candidate.delete()
                }
            }
        }
    }

    private const val MAX_AGE_MILLIS = 15 * 60 * 1000L
}
