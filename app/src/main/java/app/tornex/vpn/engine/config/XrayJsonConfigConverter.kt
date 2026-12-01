package app.tornex.vpn.engine.config

import org.json.JSONArray
import org.json.JSONObject
import app.tornex.vpn.engine.IpLiteralParser
import java.net.Inet6Address
import java.net.IDN
import java.util.Base64

object XrayJsonConfigConverter {
    fun isXray(source: JSONObject): Boolean {
        val outbounds = source.optJSONArray("outbounds") ?: return false
        return (0 until outbounds.length()).any { index ->
            val outbound = outbounds.optJSONObject(index) ?: return@any false
            outbound.has("protocol") && !outbound.has("type")
        }
    }

    fun convert(source: JSONObject): JSONObject {
        require(isXray(source)) { "JSON не содержит outbound-структуры Xray" }
        rejectUnsupportedKeys(
            source,
            setOf("log", "inbounds", "outbounds", "routing", "remarks", "name", "version", "dns", "policy", "stats", "api", "metrics", "fakedns", "reverse", "observatory", "burstObservatory"),
            "Xray config"
        )
        val inboundsValue = source.opt("inbounds")
        require(inboundsValue == null || inboundsValue == JSONObject.NULL || inboundsValue is JSONArray) {
            "Xray inbounds должен быть массивом"
        }
        require((source.optJSONArray("inbounds")?.length() ?: 0) == 0) {
            "Входящие Xray inbounds не переносятся в клиентский профиль; импортируйте только исходящие узлы"
        }
        val xrayOutbounds = source.optJSONArray("outbounds") ?: JSONArray()
        require(xrayOutbounds.length() in 1..64) { "Xray JSON должен содержать от 1 до 64 outbound-элементов" }
        require(!source.has("observatory") && !source.has("burstObservatory")) {
            "Xray observatory/burstObservatory пока не переносятся; импорт остановлен, чтобы не потерять проверку узлов"
        }
        require(listOf("dns", "policy", "stats", "api", "metrics", "fakedns", "reverse").none { key ->
            val value = source.opt(key)
            value != null && value != JSONObject.NULL && when (value) {
                is JSONObject -> value.length() > 0
                is JSONArray -> value.length() > 0
                is String -> value.isNotBlank()
                else -> true
            }
        }) {
            "Xray JSON содержит DNS/API/policy/stats или другой глобальный раздел, который нельзя безопасно перенести. Используйте отдельные узлы или нативный sing-box JSON"
        }
        val routingValue = source.opt("routing")
        require(routingValue == null || routingValue == JSONObject.NULL || routingValue is JSONObject) {
            "Xray routing должен быть JSON-объектом"
        }
        val routing = source.optJSONObject("routing")
        routing?.let {
            rejectUnsupportedKeys(it, setOf("domainStrategy", "rules", "balancers"), "Xray routing")
        }
        val domainStrategy = routing?.optString("domainStrategy").orEmpty()
        require(domainStrategy.isBlank() || domainStrategy.equals("AsIs", ignoreCase = true)) {
            "Xray routing.domainStrategy='$domainStrategy' пока не поддерживается"
        }
        val rulesValue = routing?.opt("rules")
        require(rulesValue == null || rulesValue == JSONObject.NULL || rulesValue is JSONArray) {
            "Xray routing.rules должен быть массивом"
        }
        val balancersValue = routing?.opt("balancers")
        require(balancersValue == null || balancersValue == JSONObject.NULL || balancersValue is JSONArray) {
            "Xray routing.balancers должен быть массивом"
        }
        val balancers = routing?.optJSONArray("balancers")
        require(balancers == null || balancers.length() == 0) {
            "Xray balancers не поддерживаются конвертером; импортируйте отдельные узлы вместо балансировщика"
        }

        val outbounds = JSONArray()
        val tags = linkedSetOf<String>()
        for (index in 0 until xrayOutbounds.length()) {
            val outbound = xrayOutbounds.optJSONObject(index)
                ?: throw IllegalArgumentException("Xray outbounds[$index] должен быть JSON-объектом")
            val converted = convertOutbound(outbound, index) ?: continue
            val tag = converted.optString("tag")
            require(tag.isNotBlank() && tags.add(tag)) { "В Xray JSON обнаружены пустые или повторяющиеся outbound-теги" }
            outbounds.put(converted)
        }
        require(outbounds.length() > 0) { "В Xray JSON не найдено поддерживаемых исходящих серверов" }
        if ((0 until outbounds.length()).none { outbounds.getJSONObject(it).optString("tag") == "direct" }) {
            outbounds.put(JSONObject().put("type", "direct").put("tag", "direct"))
        }
        if ((0 until outbounds.length()).none { outbounds.getJSONObject(it).optString("tag") == "block" }) {
            outbounds.put(JSONObject().put("type", "block").put("tag", "block"))
        }
        val proxyTag = (0 until outbounds.length()).map { outbounds.getJSONObject(it) }
            .firstOrNull { it.optString("type") !in setOf("direct", "block") }
            ?.optString("tag") ?: throw IllegalArgumentException("В Xray JSON отсутствует VPN-outbound")

        require(VpnLatencyConfig.GROUP_TAG !in tags) {
            "Xray outbound tag '${VpnLatencyConfig.GROUP_TAG}' конфликтует со встроенной группой проверки задержки"
        }
        outbounds.put(VpnLatencyConfig.outbound(proxyTag))
        val routeRules = convertRoutingRules(routing, tags + setOf("direct", "block"))
        val tun = JSONObject()
            .put("type", "tun")
            .put("tag", "tun-in")
            .put("address", JSONArray().put("172.19.0.1/30").put("fdfe:dcba:9876::1/126"))
            .put("mtu", 1400)
            .put("auto_route", true)
            .put("dns_mode", "hijack")
        return JSONObject()
            .put("log", JSONObject().put("level", "warn"))
            .put("inbounds", JSONArray().put(tun))
            .put("outbounds", outbounds)
            .put("route", JSONObject().put("rules", routeRules).put("final", VpnLatencyConfig.GROUP_TAG))
    }

    private fun convertOutbound(source: JSONObject, index: Int): JSONObject? {
        rejectUnsupportedKeys(
            source,
            setOf("protocol", "settings", "tag", "streamSettings", "proxySettings", "mux", "sockopt", "sendThrough", "domainStrategy", "mark", "bindToDevice"),
            "Xray outbound[$index]"
        )
        rejectNonEmptyFields(source, setOf("mux", "sockopt", "proxySettings", "sendThrough", "domainStrategy", "mark", "bindToDevice"), "Xray outbound[$index]")
        val protocol = source.optString("protocol").trim().lowercase()
        val tag = source.optString("tag").trim().ifBlank { "xray-$index" }
        if (protocol == "freedom" || protocol == "blackhole") {
            require(listOf("settings", "streamSettings").none { key ->
                val value = source.opt(key)
                value != null && value != JSONObject.NULL && isNonEmpty(value)
            }) { "Xray outbound '$tag' содержит дополнительные параметры для $protocol, которые не переносятся" }
            return JSONObject().put("type", if (protocol == "freedom") "direct" else "block").put("tag", tag)
        }
        require(protocol in setOf("vless", "vmess", "trojan", "shadowsocks", "socks")) {
            "Xray outbound '$tag' использует неподдерживаемый протокол '$protocol'"
        }
        val settingsValue = source.opt("settings")
        require(settingsValue is JSONObject) { "В Xray outbound '$tag' отсутствует корректный settings-объект" }
        val streamValue = source.opt("streamSettings")
        require(streamValue == null || streamValue == JSONObject.NULL || streamValue is JSONObject) {
            "В Xray outbound '$tag' streamSettings должен быть объектом"
        }
        val settings = source.optJSONObject("settings")
            ?: throw IllegalArgumentException("В Xray outbound '$tag' отсутствует settings")
        val (server, port, result) = when (protocol) {
            "vless", "vmess" -> {
                rejectUnsupportedKeys(settings, setOf("vnext"), "Xray outbound '$tag'.settings")
                val servers = settings.optJSONArray("vnext")
                    ?: throw IllegalArgumentException("В Xray '$protocol' outbound '$tag' отсутствует vnext")
                require(servers.length() == 1) { "Xray outbound '$tag': поддерживается один vnext endpoint на outbound" }
                val endpoint = servers.getJSONObject(0)
                rejectUnsupportedKeys(endpoint, setOf("address", "port", "users"), "Xray outbound '$tag'.vnext[0]")
                val users = endpoint.optJSONArray("users")
                    ?: throw IllegalArgumentException("В Xray outbound '$tag' отсутствует users")
                require(users.length() == 1) { "Xray outbound '$tag': поддерживается один user на endpoint" }
                val user = users.getJSONObject(0)
                rejectUnsupportedKeys(user, setOf("id", "encryption", "flow", "level", "security", "alterId"), "Xray outbound '$tag'.user")
                val host = validateServerHost(endpoint.optString("address").trim(), tag)
                val serverPort = endpoint.optInt("port", -1)
                val uuid = user.optString("id").trim()
                require(host.isNotBlank() && serverPort in 1..65535 && uuid.isNotBlank()) {
                    "В Xray outbound '$tag' отсутствует корректный адрес, порт или UUID"
                }
                val outbound = JSONObject()
                    .put("type", protocol)
                    .put("tag", tag)
                    .put("server", host)
                    .put("server_port", serverPort)
                    .put("uuid", uuid)
                if (protocol == "vless") {
                    val encryption = user.optString("encryption").ifBlank { "none" }
                    require(encryption == "none") { "Xray VLESS encryption '$encryption' не поддерживается" }
                    outbound.put("encryption", encryption)
                    user.optString("flow").takeIf { it.isNotBlank() }?.let {
                        require(it == "xtls-rprx-vision") { "Xray VLESS flow '$it' не поддерживается" }
                        outbound.put("flow", it)
                    }
                } else {
                    val alterId = user.optInt("alterId", 0)
                    require(alterId >= 0) { "Xray VMess alterId не может быть отрицательным" }
                    val security = user.optString("security").ifBlank { "auto" }
                    require(security in setOf("auto", "none", "zero", "aes-128-gcm", "chacha20-poly1305")) {
                        "Xray VMess security '$security' не поддерживается"
                    }
                    outbound.put("alter_id", alterId)
                    outbound.put("security", security)
                }
                Triple(host, serverPort, outbound)
            }
            "trojan", "shadowsocks", "socks" -> {
                rejectUnsupportedKeys(settings, setOf("servers"), "Xray outbound '$tag'.settings")
                val servers = settings.optJSONArray("servers")
                    ?: throw IllegalArgumentException("В Xray '$protocol' outbound '$tag' отсутствует servers")
                require(servers.length() == 1) { "Xray outbound '$tag': поддерживается один server на outbound" }
                val endpoint = servers.getJSONObject(0)
                val endpointKeys = when (protocol) {
                    "trojan" -> setOf("address", "port", "password", "level", "email")
                    "shadowsocks" -> setOf("address", "port", "method", "password", "level", "email")
                    else -> setOf("address", "port", "users", "level", "email")
                }
                rejectUnsupportedKeys(endpoint, endpointKeys, "Xray outbound '$tag'.servers[0]")
                val host = validateServerHost(endpoint.optString("address").trim(), tag)
                val serverPort = endpoint.optInt("port", -1)
                require(host.isNotBlank() && serverPort in 1..65535) { "В Xray outbound '$tag' отсутствует корректный адрес или порт" }
                val outbound = JSONObject().put("type", protocol).put("tag", tag).put("server", host).put("server_port", serverPort)
                when (protocol) {
                    "trojan" -> {
                        val password = endpoint.optString("password")
                        require(password.isNotBlank()) { "В Xray Trojan outbound '$tag' отсутствует пароль" }
                        outbound.put("password", password)
                    }
                    "shadowsocks" -> {
                        val method = endpoint.optString("method")
                        val password = endpoint.optString("password")
                        require(method.isNotBlank() && password.isNotBlank()) { "В Xray Shadowsocks outbound '$tag' отсутствует метод или пароль" }
                        outbound.put("method", method).put("password", password)
                    }
                    "socks" -> {
                        val users = endpoint.optJSONArray("users")
                        if (users != null && users.length() > 0) {
                            require(users.length() == 1) { "Xray SOCKS outbound '$tag': поддерживается один пользователь" }
                            val user = users.getJSONObject(0)
                            rejectUnsupportedKeys(user, setOf("user", "pass"), "Xray outbound '$tag'.user")
                            user.optString("user").takeIf { it.isNotBlank() }?.let { outbound.put("username", it) }
                            user.optString("pass").takeIf { it.isNotBlank() }?.let { outbound.put("password", it) }
                        }
                    }
                }
                Triple(host, serverPort, outbound)
            }
            else -> error("unreachable")
        }
        attachStreamSettings(result, source.optJSONObject("streamSettings"), server)
        return result
    }

    private fun attachStreamSettings(outbound: JSONObject, stream: JSONObject?, server: String) {
        if (stream == null) return
        rejectUnsupportedKeys(stream, setOf("network", "security", "tcpSettings", "wsSettings", "grpcSettings", "httpSettings", "h2Settings", "tlsSettings", "realitySettings"), "Xray streamSettings")
        listOf("tcpSettings", "wsSettings", "grpcSettings", "httpSettings", "h2Settings", "tlsSettings", "realitySettings").forEach { key ->
            val value = stream.opt(key)
            require(value == null || value == JSONObject.NULL || value is JSONObject) {
                "Xray streamSettings.$key должен быть объектом"
            }
        }
        val network = stream.optString("network").trim().lowercase().ifBlank { "tcp" }
        when (network) {
            "tcp", "raw" -> {
                val tcpSettings = stream.optJSONObject("tcpSettings")
                tcpSettings?.let {
                    rejectUnsupportedKeys(it, setOf("header"), "Xray tcpSettings")
                    val headerValue = it.opt("header")
                    require(headerValue == null || headerValue == JSONObject.NULL || headerValue is JSONObject) {
                        "Xray tcpSettings.header должен быть объектом"
                    }
                }
                val header = tcpSettings?.optJSONObject("header")
                header?.let { rejectUnsupportedKeys(it, setOf("type"), "Xray tcpSettings.header") }
                require(header == null || header.optString("type").isBlank() || header.optString("type") == "none") {
                    "Xray TCP header obfuscation пока не поддерживается"
                }
            }
            "ws" -> {
                val settings = stream.optJSONObject("wsSettings") ?: JSONObject()
                rejectUnsupportedKeys(settings, setOf("path", "headers"), "Xray wsSettings")
                val headers = settings.opt("headers")
                require(headers == null || headers == JSONObject.NULL || headers is JSONObject) {
                    "Xray wsSettings.headers должен быть объектом"
                }
                settings.optJSONObject("headers")?.let { rejectUnsupportedKeys(it, setOf("Host"), "Xray wsSettings.headers") }
                val transport = JSONObject().put("type", "ws")
                settings.optString("path").takeIf { it.isNotBlank() }?.let { transport.put("path", it) }
                val host = settings.optJSONObject("headers")?.optString("Host").orEmpty()
                if (host.isNotBlank()) transport.put("headers", JSONObject().put("Host", host))
                outbound.put("transport", transport)
            }
            "grpc" -> {
                val settings = stream.optJSONObject("grpcSettings") ?: JSONObject()
                rejectUnsupportedKeys(settings, setOf("serviceName", "authority"), "Xray grpcSettings")
                require(settings.optString("authority").isBlank()) {
                    "Xray gRPC authority пока не поддерживается конвертером"
                }
                val transport = JSONObject().put("type", "grpc")
                settings.optString("serviceName").takeIf { it.isNotBlank() }?.let { transport.put("service_name", it) }
                outbound.put("transport", transport)
            }
            "http", "h2" -> {
                require(!(stream.has("httpSettings") && stream.has("h2Settings"))) {
                    "Xray одновременно задаёт httpSettings и h2Settings; выберите один формат"
                }
                val settings = stream.optJSONObject("httpSettings") ?: stream.optJSONObject("h2Settings") ?: JSONObject()
                rejectUnsupportedKeys(settings, setOf("path", "host"), "Xray httpSettings")
                val transport = JSONObject().put("type", "http")
                settings.optString("path").takeIf { it.isNotBlank() }?.let { transport.put("path", it) }
                val hostValue = settings.opt("host")
                require(hostValue == null || hostValue == JSONObject.NULL || hostValue is JSONArray) {
                    "Xray httpSettings.host должен быть массивом"
                }
                val hosts = settings.optJSONArray("host")
                if (hosts != null && hosts.length() > 0) transport.put("host", hosts)
                outbound.put("transport", transport)
            }
            "xhttp", "splithttp" -> throw IllegalArgumentException(
                "Транспорт XHTTP (Xray/splithttp) не поддерживается стандартным ядром sing-box в этой сборке. " +
                    "Он не будет автоматически заменён на HTTP Upgrade, поскольку это другой протокол. " +
                    "Для этого узла требуется Xray или сборка sing-box с поддержкой XHTTP."
            )
            else -> throw IllegalArgumentException("Xray transport '$network' пока не поддерживается")
        }

        val security = stream.optString("security").trim().lowercase()
        when (security) {
            "", "none" -> Unit
            "tls" -> {
                val tlsSettings = stream.optJSONObject("tlsSettings") ?: JSONObject()
                rejectUnsupportedKeys(tlsSettings, setOf("allowInsecure", "serverName", "alpn", "utlsSettings"), "Xray tlsSettings")
                val utlsValue = tlsSettings.opt("utlsSettings")
                require(utlsValue == null || utlsValue == JSONObject.NULL || utlsValue is JSONObject) {
                    "Xray tlsSettings.utlsSettings должен быть объектом"
                }
                val alpnValue = tlsSettings.opt("alpn")
                require(alpnValue == null || alpnValue == JSONObject.NULL || alpnValue is JSONArray) {
                    "Xray tlsSettings.alpn должен быть массивом"
                }
                val utls = tlsSettings.optJSONObject("utlsSettings")
                utls?.let { rejectUnsupportedKeys(it, setOf("fingerprint"), "Xray tlsSettings.utlsSettings") }
                require(!tlsSettings.optBoolean("allowInsecure", false)) {
                    "Xray TLS '$server' отключает проверку сертификата; такой импорт отклонён"
                }
                val tlsServerName = validateServerHost(tlsSettings.optString("serverName").ifBlank { server }, "TLS serverName")
                val tls = JSONObject()
                    .put("enabled", true)
                    .put("server_name", tlsServerName)
                    .put("insecure", false)
                val alpn = tlsSettings.optJSONArray("alpn")
                if (alpn != null && alpn.length() > 0) tls.put("alpn", alpn)
                val fingerprint = tlsSettings.optJSONObject("utlsSettings")?.optString("fingerprint").orEmpty()
                if (fingerprint.isNotBlank()) tls.put("utls", JSONObject().put("enabled", true).put("fingerprint", fingerprint))
                outbound.put("tls", tls)
            }
            "reality" -> {
                val reality = stream.optJSONObject("realitySettings")
                    ?: throw IllegalArgumentException("В Xray Reality для '$server' отсутствует realitySettings")
                rejectUnsupportedKeys(reality, setOf("publicKey", "shortId", "fingerprint", "serverName", "show", "spiderX"), "Xray realitySettings")
                rejectNonEmptyFields(reality, setOf("show", "spiderX"), "Xray realitySettings")
                val publicKey = validateRealityPublicKey(reality.optString("publicKey").trim(), server)
                val shortId = reality.optString("shortId").trim().lowercase()
                require(shortId.length <= 16 && shortId.length % 2 == 0 && shortId.all { it in '0'..'9' || it in 'a'..'f' }) {
                    "Некорректный Reality shortId у '$server'"
                }
                val tlsServerName = validateServerHost(reality.optString("serverName").ifBlank { server }, "Reality serverName")
                val tls = JSONObject()
                    .put("enabled", true)
                    .put("server_name", tlsServerName)
                    .put("insecure", false)
                    .put("reality", JSONObject().put("enabled", true).put("public_key", publicKey).put("short_id", shortId))
                val fingerprint = reality.optString("fingerprint").ifBlank { "chrome" }
                tls.put("utls", JSONObject().put("enabled", true).put("fingerprint", fingerprint))
                outbound.put("tls", tls)
            }
            else -> throw IllegalArgumentException("Xray stream security '$security' не поддерживается")
        }
    }

    private fun convertRoutingRules(routing: JSONObject?, knownTags: Set<String>): JSONArray {
        val rules = routing?.optJSONArray("rules") ?: return JSONArray()
        require(rules.length() <= 512) { "В Xray routing слишком много правил" }
        val result = JSONArray()
        for (index in 0 until rules.length()) {
            val source = rules.optJSONObject(index)
                ?: throw IllegalArgumentException("Xray routing.rules[$index] должен быть JSON-объектом")
            require(source.optString("type").ifBlank { "field" } == "field") {
                "Xray routing.rules[$index]: поддерживаются только правила типа field"
            }
            require(source.optString("balancerTag").isBlank()) {
                "Xray routing.rules[$index] использует balancerTag, который не поддерживается"
            }
            rejectUnsupportedKeys(source, setOf("type", "outboundTag", "balancerTag", "inboundTag", "source", "user", "attrs", "network", "protocol", "port", "domain", "ip"), "Xray routing.rules[$index]")
            require(listOf("inboundTag", "source", "user", "attrs").all { key ->
                val value = source.opt(key)
                value == null || value == JSONObject.NULL || (value is JSONArray && value.length() == 0) || (value is String && value.isBlank())
            }) { "Xray routing.rules[$index] содержит условия, которые нельзя безопасно перенести" }
            val target = source.optString("outboundTag").trim()
            require(target.isNotBlank() && target in knownTags) { "Xray routing.rules[$index] ссылается на неизвестный outboundTag" }
            val rule = JSONObject().put("outbound", target)
            addStringArray(rule, source, "network", "network")
            addStringArray(rule, source, "protocol", "protocol")
            addPortMatcher(rule, source.opt("port"))
            val domainValue = source.opt("domain")
            require(domainValue == null || domainValue == JSONObject.NULL || domainValue is JSONArray) {
                "Xray routing.rules[$index].domain должен быть массивом"
            }
            val domains = source.optJSONArray("domain")
            if (domains != null && domains.length() > 0) {
                val exact = JSONArray()
                val suffix = JSONArray()
                val keyword = JSONArray()
                val regex = JSONArray()
                for (i in 0 until domains.length()) {
                    val value = domains.optString(i).trim()
                    when {
                        value.startsWith("full:") -> exact.put(value.removePrefix("full:"))
                        value.startsWith("domain:") -> suffix.put(value.removePrefix("domain:"))
                        value.startsWith("keyword:") -> keyword.put(value.removePrefix("keyword:"))
                        value.startsWith("regexp:") -> regex.put(value.removePrefix("regexp:"))
                        value.startsWith("geosite:") -> throw IllegalArgumentException("Xray geosite-правила требуют geo-базу и пока не переносятся")
                        else -> suffix.put(value)
                    }
                }
                if (exact.length() > 0) rule.put("domain", exact)
                if (suffix.length() > 0) rule.put("domain_suffix", suffix)
                if (keyword.length() > 0) rule.put("domain_keyword", keyword)
                if (regex.length() > 0) rule.put("domain_regex", regex)
            }
            val ipValue = source.opt("ip")
            require(ipValue == null || ipValue == JSONObject.NULL || ipValue is JSONArray) {
                "Xray routing.rules[$index].ip должен быть массивом"
            }
            val ips = source.optJSONArray("ip")
            if (ips != null && ips.length() > 0) {
                val cidrs = JSONArray()
                var privateOnly = false
                for (i in 0 until ips.length()) {
                    val value = ips.optString(i).trim()
                    if (value == "geoip:private") {
                        privateOnly = true
                    } else {
                        require(!value.startsWith("geoip:")) { "Xray geoip-правила требуют geo-базу и пока не переносятся" }
                        require(!value.startsWith("ext:")) { "Xray внешние geo-файлы пока не поддерживаются" }
                        cidrs.put(normalizeCidr(value))
                    }
                }
                if (privateOnly) rule.put("ip_is_private", true)
                if (cidrs.length() > 0) rule.put("ip_cidr", cidrs)
            }
            require(rule.keys().asSequence().any { it != "outbound" }) {
                "Xray routing.rules[$index] не содержит поддерживаемого условия"
            }
            result.put(rule)
        }
        return result
    }

    private fun addStringArray(target: JSONObject, source: JSONObject, sourceKey: String, targetKey: String) {
        val value = source.opt(sourceKey) ?: return
        val values = when (value) {
            is JSONArray -> (0 until value.length()).map { value.optString(it).trim() }
            is String -> value.split(',').map { it.trim() }
            else -> throw IllegalArgumentException("Xray routing.$sourceKey имеет неподдерживаемый тип")
        }.filter { it.isNotBlank() }.distinct()
        if (values.isEmpty()) return
        if (targetKey == "network") {
            require(values.all { it in setOf("tcp", "udp") }) { "Xray network matcher поддерживает только tcp/udp" }
        }
        target.put(targetKey, JSONArray(values))
    }

    private fun addPortMatcher(target: JSONObject, value: Any?) {
        if (value == null || value == JSONObject.NULL) return
        if (value is Number) {
            val port = value.toInt()
            require(port in 1..65535) { "Xray port вне допустимого диапазона" }
            target.put("port", port)
            return
        }
        if (value is String && value.isNotBlank()) {
            val ports = value.split(',').map { it.trim() }
            val ranges = JSONArray()
            val singles = JSONArray()
            ports.forEach { part ->
                if ('-' in part) {
                    val bounds = part.split('-', limit = 2).mapNotNull { it.toIntOrNull() }
                    require(bounds.size == 2 && bounds[0] in 1..65535 && bounds[1] in bounds[0]..65535) {
                        "Некорректный диапазон портов в Xray routing"
                    }
                    ranges.put("${bounds[0]}:${bounds[1]}")
                } else {
                    val port = part.toIntOrNull()
                    require(port != null && port in 1..65535) { "Некорректный порт в Xray routing" }
                    singles.put(port)
                }
            }
            if (singles.length() == 1 && ranges.length() == 0) target.put("port", singles.getInt(0))
            else {
                if (singles.length() > 0) target.put("port", singles)
                if (ranges.length() > 0) target.put("port_range", ranges)
            }
            return
        }
        throw IllegalArgumentException("Неподдерживаемый формат Xray port matcher")
    }

    private fun rejectUnsupportedKeys(source: JSONObject, allowed: Set<String>, label: String) {
        val iterator = source.keys()
        while (iterator.hasNext()) {
            val key = iterator.next()
            if (key in allowed) continue
            val value = source.opt(key)
            if (isNonEmpty(value)) {
                throw IllegalArgumentException("$label содержит неподдерживаемый параметр '$key'; его нельзя безопасно отбросить")
            }
        }
    }

    private fun rejectNonEmptyFields(source: JSONObject, fields: Set<String>, label: String) {
        fields.forEach { key ->
            if (source.has(key) && isNonEmpty(source.opt(key))) {
                throw IllegalArgumentException("$label использует '$key', который пока не поддерживается")
            }
        }
    }

    private fun isNonEmpty(value: Any?): Boolean = when (value) {
        null, JSONObject.NULL -> false
        is JSONObject -> value.length() > 0
        is JSONArray -> value.length() > 0
        is String -> value.isNotBlank()
        is Boolean -> value
        is Number -> value.toDouble() != 0.0
        else -> true
    }

    private fun validateRealityPublicKey(value: String, server: String): String {
        require(value.isNotBlank()) { "В Xray Reality для '$server' отсутствует publicKey" }
        val decoded = runCatching { Base64.getDecoder().decode(value) }
            .recoverCatching { Base64.getUrlDecoder().decode(value) }
            .getOrElse { throw IllegalArgumentException("Некорректный Reality publicKey для '$server'") }
        require(decoded.size == 32) { "Reality publicKey для '$server' должен содержать 32 байта" }
        return value
    }

    private fun validateServerHost(value: String, tag: String): String {
        require(value.isNotBlank() && value.length <= 253 && value.none { it.isWhitespace() || it in "/\\@?#" }) {
            "Xray outbound '$tag' содержит некорректный адрес сервера"
        }
        if (':' in value) {
            runCatching { IpLiteralParser.parse(value) }.getOrElse {
                throw IllegalArgumentException("Xray outbound '$tag' содержит некорректный IPv6-адрес")
            }
            return value
        }
        if (value.all { it.isDigit() || it == '.' }) {
            runCatching { IpLiteralParser.parse(value) }.getOrElse {
                throw IllegalArgumentException("Xray outbound '$tag' содержит некорректный IPv4-адрес")
            }
            return value
        }
        val ascii = runCatching { IDN.toASCII(value, IDN.USE_STD3_ASCII_RULES) }.getOrElse {
            throw IllegalArgumentException("Xray outbound '$tag' содержит некорректное доменное имя")
        }
        require(ascii.length <= 253 && ascii.removeSuffix(".").split('.').all { label ->
            label.length in 1..63 && label.first().isLetterOrDigit() && label.last().isLetterOrDigit()
        }) { "Xray outbound '$tag' содержит некорректное доменное имя" }
        return ascii
    }

    private fun normalizeCidr(value: String): String {
        val parts = value.split('/', limit = 2)
        require(parts.size <= 2 && parts[0].isNotBlank()) {
            "Некорректный IP matcher в Xray routing"
        }
        val address = runCatching { IpLiteralParser.parse(parts[0]) }.getOrElse {
            throw IllegalArgumentException("Некорректный IP matcher в Xray routing")
        }
        val maxPrefix = if (address is Inet6Address) 128 else 32
        val prefix = parts.getOrNull(1)?.toIntOrNull() ?: maxPrefix
        require(prefix in 0..maxPrefix) { "Некорректная маска IP matcher в Xray routing" }
        return "${parts[0]}/$prefix"
    }
}
