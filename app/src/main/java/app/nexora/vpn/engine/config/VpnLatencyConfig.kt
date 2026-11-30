package app.tornex.vpn.engine.config

import org.json.JSONArray
import org.json.JSONObject

/** Shared sing-box URL-test group for generated proxy configurations. */
internal object VpnLatencyConfig {
    const val GROUP_TAG = "tornex-urltest"
    const val PROXY_TAG = "proxy"
    const val TEST_URL = "https://www.gstatic.com/generate_204"

    fun outbound(proxyTag: String = PROXY_TAG, testUrl: String = TEST_URL): JSONObject = JSONObject()
        .put("type", "urltest")
        .put("tag", GROUP_TAG)
        .put("outbounds", JSONArray().put(proxyTag))
        .put("url", testUrl)
        .put("interval", "30s")
        .put("tolerance", 50)
        .put("idle_timeout", "5m")
        .put("interrupt_exist_connections", false)
}
