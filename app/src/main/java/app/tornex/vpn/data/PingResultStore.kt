package app.tornex.vpn.data

import android.content.Context
import org.json.JSONObject

/** Stores non-sensitive endpoint latency measurements between app launches. */
internal object PingResultStore {
    private const val PREFS = "Tornex_ping_results"
    private const val KEY_RESULTS = "latency_by_node"
    private const val KEY_TUNNEL_RESULTS = "tunnel_http_latency_by_node"
    private const val MAX_RESULTS = 5_000

    @Synchronized
    fun load(context: Context): Map<String, Long> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_RESULTS, null) ?: return emptyMap()
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        return buildMap {
            val keys = json.keys()
            while (keys.hasNext() && size < MAX_RESULTS) {
                val id = keys.next()
                val latency = json.optLong(id, -1L)
                if (id.isNotBlank() && latency in 1L..120_000L) put(id, latency)
            }
        }
    }

    @Synchronized
    fun save(context: Context, values: Map<String, Long>) {
        saveKey(context, KEY_RESULTS, values)
    }

    @Synchronized
    fun loadTunnel(context: Context): Map<String, Long> = loadKey(context, KEY_TUNNEL_RESULTS)

    @Synchronized
    fun saveTunnel(context: Context, values: Map<String, Long>) {
        saveKey(context, KEY_TUNNEL_RESULTS, values)
    }

    private fun loadKey(context: Context, key: String): Map<String, Long> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(key, null) ?: return emptyMap()
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        return buildMap {
            val keys = json.keys()
            while (keys.hasNext() && size < MAX_RESULTS) {
                val id = keys.next()
                val latency = json.optLong(id, -1L)
                if (id.isNotBlank() && latency in 1L..120_000L) put(id, latency)
            }
        }
    }

    private fun saveKey(context: Context, key: String, values: Map<String, Long>) {
        val json = JSONObject()
        values.entries.asSequence()
            .filter { it.key.isNotBlank() && it.value in 1L..120_000L }
            .take(MAX_RESULTS)
            .forEach { (id, latency) -> json.put(id, latency) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(key, json.toString())
            .apply()
    }

    @Synchronized
    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_RESULTS)
            .remove(KEY_TUNNEL_RESULTS)
            .apply()
    }
}
