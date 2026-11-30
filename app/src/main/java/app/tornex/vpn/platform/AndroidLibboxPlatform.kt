package app.tornex.vpn.platform

import android.app.NotificationChannel
import android.app.PendingIntent
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.ProxyInfo
import android.net.VpnService
import android.os.Build
import android.system.OsConstants
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.tornex.vpn.engine.IpLiteralParser
import app.tornex.vpn.engine.LibboxReflection
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.net.InetAddress
import java.net.Inet6Address
import java.net.InterfaceAddress
import java.net.InetSocketAddress
import java.net.UnknownHostException
import java.net.NetworkInterface as JavaNetworkInterface
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal class AndroidLibboxPlatform(private val service: VpnService) {
    private val context: Context = service.applicationContext
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val tun = AtomicReference<android.os.ParcelFileDescriptor?>(null)
    private val ownInterfaceName = AtomicReference("")
    private val underlyingNetwork = AtomicReference<Network?>(connectivity.activeNetwork)
    private val callbacks = ConcurrentHashMap<Any, ConnectivityManager.NetworkCallback>()
    private val dnsExecutor = ThreadPoolExecutor(
        2, 2, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(64),
        { runnable -> Thread(runnable, "Tornex-LocalDNS").apply { isDaemon = true } },
        ThreadPoolExecutor.AbortPolicy()
    )

    fun createProxy(): Any {
        val api = Class.forName("io.nekohasekai.libbox.PlatformInterface")
        return Proxy.newProxyInstance(api.classLoader, arrayOf(api)) { proxy, method, args ->
            try {
                invokePlatform(proxy, method, args.orEmpty())
            } catch (error: Throwable) {
                if (error is VirtualMachineError || error is ThreadDeath) throw error
                // A Java exception escaping a gomobile callback can become a fatal Go
                // panic. Log it and return a typed failure value instead of crossing JNI.
                Log.e(TAG, "libbox PlatformInterface callback failed: ${method.name}", error)
                callbackFailureValue(method)
            }
        }
    }

    fun isTunEstablished(): Boolean = tun.get() != null

    fun closeTun() {
        runCatching { tun.getAndSet(null)?.close() }
        runCatching { service.setUnderlyingNetworks(null) }
    }

    fun close() {
        callbacks.values.forEach { callback -> runCatching { connectivity.unregisterNetworkCallback(callback) } }
        callbacks.clear()
        closeTun()
        dnsExecutor.shutdownNow()
    }

    private fun invokePlatform(proxy: Any, method: Method, args: Array<out Any?>): Any? {
        return when (method.name) {
            "toString" -> "TornexAndroidLibboxPlatform"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args.firstOrNull()
            "localDNSTransport" -> localDnsTransport(method.returnType)
            "usePlatformAutoDetectInterfaceControl" -> true
            "autoDetectInterfaceControl" -> {
                val fd = (args.firstOrNull() as? Number)?.toInt()
                    ?: throw IllegalArgumentException("Некорректный файловый дескриптор сокета")
                if (!service.protect(fd)) throw IllegalStateException("Android не разрешил защитить сокет VPN")
                null
            }
            "openTun" -> openTun(args.firstOrNull() ?: error("TunOptions отсутствует"))
            // The gomobile PlatformInterface contract requires a non-null ConnectionOwner.
            // Returning null here makes sing-box dereference a nil owner in
            // platformInterfaceWrapper.FindConnectionOwner while processing DNS packets.
            "findConnectionOwner" -> findConnectionOwner(args)
            "startDefaultInterfaceMonitor" -> startMonitor(args.firstOrNull())
            "closeDefaultInterfaceMonitor" -> closeMonitor(args.firstOrNull())
            "getInterfaces" -> interfacesIterator(method.returnType)
            "underNetworkExtension", "includeAllNetworks", "usePlatformShell", "usePlatformBridge" -> false
            "readWIFIState" -> null
            "clearDNSCache" -> {
                null
            }
            "registerMyInterface" -> {
                ownInterfaceName.set(args.firstOrNull()?.toString().orEmpty())
                null
            }
            "sendNotification" -> {
                sendLibboxNotification(args.firstOrNull() ?: error("Notification отсутствует"))
                null
            }
            "cancelNotification" -> {
                val identifier = args.getOrNull(0)?.toString().orEmpty()
                val typeId = (args.getOrNull(1) as? Number)?.toInt() ?: 0
                cancelLibboxNotification(identifier, typeId)
                null
            }
            // These APIs are optional for the Android VPN use case. Returning a neutral
            // value is safer than throwing UnsupportedOperationException through the
            // gomobile/JNI callback boundary into the Go runtime.
            "startNeighborMonitor", "closeNeighborMonitor", "checkPlatformShell" -> {
                Log.d(TAG, "Optional libbox callback ignored on Android: ${method.name}")
                null
            }
            "openShellSession", "lookupUser", "createBridge" -> {
                Log.w(TAG, "Optional libbox callback is unavailable on Android: ${method.name}")
                null
            }
            "lookupSFTPServer", "readSystemSSHHostKey" -> {
                Log.w(TAG, "Optional libbox callback is unavailable on Android: ${method.name}")
                ""
            }
            "tailscaleHostname" -> ""
            else -> {
                Log.w(TAG, "Unknown libbox callback ${method.name}; returning a neutral value")
                defaultCallbackValue(method.returnType)
            }
        }
    }

    private fun callbackFailureValue(method: Method): Any? = when (method.name) {
        // openTun returns an fd; -1 is the conventional invalid descriptor and is
        // converted by sing-box into a tunnel-start error.
        "openTun" -> -1
        // This gomobile method has a non-null object contract. A Java null becomes
        // a nil *ConnectionOwner in Go and can panic in platformInterfaceWrapper.
        "findConnectionOwner" -> unknownConnectionOwner()
        else -> defaultCallbackValue(method.returnType)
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

    private fun openTun(options: Any): Int {
        check(VpnService.prepare(service) == null) { "Android-разрешение VPN отсутствует" }
        val configureIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, app.tornex.vpn.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = service.Builder()
            .setSession("Tornex VPN")
            .setConfigureIntent(configureIntent)
            .setBlocking(false)
        val mtu = number(call(options, "getMTU", "mtu")).toInt().coerceIn(576, 9000)
        builder.setMtu(mtu)
        val physicalNetwork = findUnderlyingNetwork()
        val physicalCapabilities = physicalNetwork?.let { connectivity.getNetworkCapabilities(it) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(physicalCapabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) != true)
        }
        service.setUnderlyingNetworks(physicalNetwork?.let { arrayOf(it) })

        val ipv4Addresses = routePrefixes(call(options, "getInet4Address", "inet4Address"))
        val ipv6Addresses = routePrefixes(call(options, "getInet6Address", "inet6Address"))
        require(ipv4Addresses.isNotEmpty() || ipv6Addresses.isNotEmpty()) { "TUN-конфигурация не содержит IPv4 или IPv6 адрес" }
        (ipv4Addresses + ipv6Addresses).forEach { (address, prefix) -> builder.addAddress(address, prefix) }

        val autoRoute = boolean(call(options, "getAutoRoute", "autoRoute"))
        val dnsMode = readStringBox(call(options, "getDNSMode", "dnsMode")).lowercase()
        val dnsServers = stringIterator(call(options, "getDNSServerAddress", "dnsServerAddress"))
        if (dnsMode != "disabled") {
            dnsServers.forEach { server ->
                val ip = parseNumericAddress(server)
                builder.addDnsServer(ip)
                if (!autoRoute) builder.addRoute(ip, if (ip.address.size == 4) 32 else 128)
            }
        }

        if (autoRoute) {
            val route4 = routePrefixes(call(options, "getInet4RouteAddress", "inet4RouteAddress"))
            val route6 = routePrefixes(call(options, "getInet6RouteAddress", "inet6RouteAddress"))
            val excludedRoutes = routePrefixes(call(options, "getInet4RouteExcludeAddress", "inet4RouteExcludeAddress")) +
                routePrefixes(call(options, "getInet6RouteExcludeAddress", "inet6RouteExcludeAddress"))
            if (Build.VERSION.SDK_INT >= 33) {
                if (route4.isEmpty() && ipv4Addresses.isNotEmpty()) builder.addRoute(android.net.IpPrefix(IpLiteralParser.parse("0.0.0.0"), 0))
                else route4.forEach { (address, prefix) -> builder.addRoute(android.net.IpPrefix(address, prefix)) }
                if (route6.isEmpty() && ipv6Addresses.isNotEmpty()) builder.addRoute(android.net.IpPrefix(IpLiteralParser.parse("::"), 0))
                else route6.forEach { (address, prefix) -> builder.addRoute(android.net.IpPrefix(address, prefix)) }
                excludedRoutes.forEach { (address, prefix) -> builder.excludeRoute(android.net.IpPrefix(address, prefix)) }
            } else {
                require(excludedRoutes.isEmpty()) {
                    "Исключённые IP-маршруты требуют Android 13 или новее; правила не будут проигнорированы"
                }
                val legacy4 = routePrefixes(call(options, "getInet4RouteRange", "inet4RouteRange"))
                val legacy6 = routePrefixes(call(options, "getInet6RouteRange", "inet6RouteRange"))
                (legacy4 + legacy6).forEach { (address, prefix) -> builder.addRoute(address, prefix) }
                if (legacy4.isEmpty() && ipv4Addresses.isNotEmpty()) builder.addRoute("0.0.0.0", 0)
                if (legacy6.isEmpty() && ipv6Addresses.isNotEmpty()) builder.addRoute("::", 0)
            }
        }

        val include = stringIterator(call(options, "getIncludePackage", "includePackage")).distinct()
        val exclude = stringIterator(call(options, "getExcludePackage", "excludePackage")).distinct()
        require(include.isEmpty() || exclude.isEmpty()) { "Нельзя одновременно включить и исключить списки приложений" }
        require(autoRoute || (include.isEmpty() && exclude.isEmpty())) {
            "Android-фильтрация приложений требует auto_route=true"
        }
        include.forEach { packageName ->
            requirePackageInstalled(packageName)
            builder.addAllowedApplication(packageName)
        }
        exclude.forEach { packageName ->
            requirePackageInstalled(packageName)
            builder.addDisallowedApplication(packageName)
        }

        val proxyEnabled = boolean(call(options, "isHTTPProxyEnabled", "getHTTPProxyEnabled"))
        if (proxyEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val host = call(options, "getHTTPProxyServer")?.toString().orEmpty()
            val port = number(call(options, "getHTTPProxyServerPort")).toInt()
            require(host.isNotBlank() && port in 1..65535) { "Некорректные параметры HTTP-прокси TUN" }
            val bypass = stringIterator(call(options, "getHTTPProxyBypassDomain"))
            builder.setHttpProxy(ProxyInfo.buildDirectProxy(host, port, bypass))
        } else if (proxyEnabled) {
            Log.w(TAG, "System HTTP proxy is not available before Android 10; continuing without it")
        }

        val descriptor = builder.establish() ?: throw IllegalStateException("Android не смог создать TUN-интерфейс")
        val previous = tun.getAndSet(descriptor)
        runCatching { previous?.close() }
        return descriptor.fd
    }

    private fun parseNumericAddress(value: String): InetAddress = IpLiteralParser.parse(value)

    private fun requirePackageInstalled(packageName: String) {
        require(packageName.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+"))) { "Некорректное имя Android-приложения" }
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                context.packageManager.getApplicationInfo(packageName, android.content.pm.PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getApplicationInfo(packageName, 0)
            }
        } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
            throw IllegalArgumentException("Приложение из правила VPN больше не установлено: $packageName")
        }
    }

    /**
     * Always returns a real gomobile ConnectionOwner object. The Go wrapper in
     * sing-box dereferences the returned object without a nil check. In particular,
     * ConnectivityManager.getConnectionOwnerUid() commonly returns -1 for DNS and
     * short-lived UDP flows; returning Java null in that case becomes a Go nil pointer
     * and was the direct cause of the panic seen in the device log.
     */
    private fun unknownConnectionOwner(): Any {
        val ownerClass = Class.forName("io.nekohasekai.libbox.ConnectionOwner")
        val owner = ownerClass.getDeclaredConstructor().newInstance()
        setBean(owner, "userId", -1)
        setBean(owner, "userName", "")
        setBean(owner, "processPath", "")
        val iteratorType = Class.forName("io.nekohasekai.libbox.StringIterator")
        LibboxReflection.invoke(owner, listOf("setAndroidPackageNames"), stringIteratorProxy(iteratorType, emptyList()))
        return owner
    }

    private fun findConnectionOwner(args: Array<out Any?>): Any {
        if (args.size < 5) return unknownConnectionOwner()
        val protocol = (args[0] as? Number)?.toInt() ?: return unknownConnectionOwner()
        val sourceAddress = args[1]?.toString()?.takeIf { it.isNotBlank() } ?: return unknownConnectionOwner()
        val sourcePort = (args[2] as? Number)?.toInt() ?: return unknownConnectionOwner()
        val destinationAddress = args[3]?.toString()?.takeIf { it.isNotBlank() } ?: return unknownConnectionOwner()
        val destinationPort = (args[4] as? Number)?.toInt() ?: return unknownConnectionOwner()
        if (sourcePort !in 0..65535 || destinationPort !in 0..65535) return unknownConnectionOwner()

        val ownerClass = Class.forName("io.nekohasekai.libbox.ConnectionOwner")
        val owner = if (Build.VERSION.SDK_INT >= 29) {
            val source = InetSocketAddress(sourceAddress, sourcePort)
            val destination = InetSocketAddress(destinationAddress, destinationPort)
            val uid = runCatching { connectivity.getConnectionOwnerUid(protocol, source, destination) }
                .onFailure { Log.d(TAG, "Connection owner UID is unavailable for this flow", it) }
                .getOrDefault(-1)
            if (uid < 0) return unknownConnectionOwner()
            ownerClass.getDeclaredConstructor().newInstance().also { setBean(it, "userId", uid) }
        } else {
            val libbox = Class.forName("io.nekohasekai.libbox.Libbox")
            val finder = libbox.methods.firstOrNull { it.name == "findConnectionOwner" && it.parameterCount == 5 }
                ?: return unknownConnectionOwner()
            runCatching {
                finder.invoke(null, protocol, sourceAddress, sourcePort, destinationAddress, destinationPort)
            }.onFailure { Log.d(TAG, "Legacy connection owner lookup failed", it) }
                .getOrNull() ?: return unknownConnectionOwner()
        }

        val uid = runCatching { number(call(owner, "getUserId", "userId")).toInt() }.getOrDefault(-1)
        val packages = if (uid >= 0) {
            runCatching { context.packageManager.getPackagesForUid(uid)?.toList().orEmpty() }
                .onFailure { Log.d(TAG, "Could not map connection owner UID to packages", it) }
                .getOrDefault(emptyList())
        } else emptyList()
        setBean(owner, "userName", packages.firstOrNull().orEmpty())
        val iteratorType = Class.forName("io.nekohasekai.libbox.StringIterator")
        LibboxReflection.invoke(owner, listOf("setAndroidPackageNames"), stringIteratorProxy(iteratorType, packages))
        return owner
    }

    private fun startMonitor(listener: Any?): Any? {
        if (listener == null) return null
        callbacks.remove(listener)?.let { runCatching { connectivity.unregisterNetworkCallback(it) } }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = notifyNetwork(listener, network)
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = notifyNetwork(listener, network)
            override fun onLost(network: Network) {
                underlyingNetwork.compareAndSet(network, findUnderlyingNetwork(excluding = network))
                val replacement = underlyingNetwork.get()
                if (replacement != null) notifyNetwork(listener, replacement)
                else runCatching {
                    service.setUnderlyingNetworks(null)
                    LibboxReflection.invokeOrNull(listener, listOf("updateDefaultInterface"), "", -1, false, false)
                    LibboxReflection.invokeOrNull(listener, listOf("updateNetworkPath"), "none")
                }.onFailure { Log.w(TAG, "Unable to deliver network-lost callback") }
            }
        }
        callbacks[listener] = callback
        runCatching { connectivity.registerDefaultNetworkCallback(callback) }
            .getOrElse { callbacks.remove(listener); throw IllegalStateException("Не удалось подписаться на изменение сети", it) }
        return null
    }

    private fun closeMonitor(listener: Any?): Any? {
        if (listener != null) callbacks.remove(listener)?.let { runCatching { connectivity.unregisterNetworkCallback(it) } }
        return null
    }

    private fun notifyNetwork(listener: Any, network: Network) {
        val caps = runCatching { connectivity.getNetworkCapabilities(network) }.getOrNull()
        if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) return
        underlyingNetwork.set(network)
        runCatching { service.setUnderlyingNetworks(arrayOf(network)) }
            .onFailure { Log.w(TAG, "Unable to update VPN underlying network") }
        val iface = runCatching { connectivity.getLinkProperties(network)?.interfaceName }.getOrNull().orEmpty()
        val expensive = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) != true
        val index = runCatching { JavaNetworkInterface.getByName(iface)?.index ?: 0 }.getOrDefault(0)
        runCatching {
            LibboxReflection.invokeOrNull(listener, listOf("updateDefaultInterface"), iface, index, expensive, false)
            LibboxReflection.invokeOrNull(listener, listOf("updateNetworkPath"), networkPath(caps))
        }.onFailure { Log.w(TAG, "Unable to deliver default-network callback") }
    }

    private fun localDnsTransport(returnType: Class<*>): Any {
        return Proxy.newProxyInstance(returnType.classLoader, arrayOf(returnType)) { proxy, method, args ->
            try {
                when (method.name) {
                    "raw" -> false
                    "lookup" -> {
                        val exchangeContext = args?.getOrNull(0)
                        if (exchangeContext == null) {
                            Log.e(TAG, "Local DNS lookup called without ExchangeContext")
                        } else {
                            try {
                                val network = args.getOrNull(1)?.toString().orEmpty().lowercase()
                                val domain = args.getOrNull(2)?.toString().orEmpty().trim().trimEnd('.')
                                require(network in setOf("ip", "ip4", "ip6")) { "Unsupported DNS query network" }
                                require(domain.isNotBlank() && domain.length <= 253) { "Invalid DNS domain" }
                                resolveOnUnderlyingNetwork(exchangeContext, network, domain)
                            } catch (error: Throwable) {
                                if (error is VirtualMachineError || error is ThreadDeath) throw error
                                Log.w(TAG, "Local DNS lookup callback failed (${error.javaClass.simpleName})", error)
                                notifyDnsError(exchangeContext, DNS_ERROR_NETWORK)
                            }
                        }
                        null
                    }
                    "exchange" -> {
                        val exchangeContext = args?.firstOrNull()
                        if (exchangeContext != null) notifyDnsError(exchangeContext, DNS_ERROR_NETWORK)
                        Log.w(TAG, "Raw DNS exchange requested although raw mode is disabled")
                        null
                    }
                    "toString" -> "TornexLocalDnsTransport"
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args?.firstOrNull()
                    else -> {
                        Log.w(TAG, "Unknown LocalDNSTransport callback ${method.name}; returning a neutral value")
                        defaultCallbackValue(method.returnType)
                    }
                }
            } catch (error: Throwable) {
                if (error is VirtualMachineError || error is ThreadDeath) throw error
                Log.e(TAG, "LocalDNSTransport callback failed: ${method.name}", error)
                args?.firstOrNull()?.let { exchangeContext ->
                    if (method.name == "lookup" || method.name == "exchange") {
                        notifyDnsError(exchangeContext, DNS_ERROR_NETWORK)
                    }
                }
                defaultCallbackValue(method.returnType)
            }
        }
    }

    private fun notifyDnsError(exchangeContext: Any, code: Int) {
        runCatching { callWithArguments(exchangeContext, listOf("errorCode", "ErrorCode"), code) }
            .onFailure { Log.w(TAG, "Unable to return local DNS error to libbox", it) }
    }

    private fun notifyDnsSuccess(exchangeContext: Any, addresses: List<String>) {
        runCatching { callWithArguments(exchangeContext, listOf("success", "Success"), addresses.joinToString("\n")) }
            .onFailure { Log.w(TAG, "Unable to return local DNS result to libbox", it) }
    }

    private fun resolveOnUnderlyingNetwork(exchangeContext: Any, requestedNetwork: String, domain: String) {
        val cancelled = AtomicBoolean(false)
        val callbackType = Class.forName("io.nekohasekai.libbox.Func")
        val cancellationCallback = Proxy.newProxyInstance(callbackType.classLoader, arrayOf(callbackType)) { proxy, method, args ->
            when (method.name) {
                "invoke" -> { cancelled.set(true); null }
                "toString" -> "TornexLocalDnsCancellation"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                else -> {
                    Log.w(TAG, "Unknown DNS cancellation callback ${method.name}; returning a neutral value")
                    defaultCallbackValue(method.returnType)
                }
            }
        }
        callWithArguments(exchangeContext, listOf("onCancel", "OnCancel"), cancellationCallback)

        try {
            dnsExecutor.execute {
                if (cancelled.get()) return@execute
                val network = underlyingNetwork.get()?.takeIf(::isPhysicalNetwork) ?: findUnderlyingNetwork()
                if (network == null) {
                    if (!cancelled.get()) notifyDnsError(exchangeContext, DNS_ERROR_NETWORK)
                    return@execute
                }
                try {
                    val addresses = network.getAllByName(domain)
                        .filter { address ->
                            when (requestedNetwork) {
                                "ip4" -> address !is Inet6Address
                                "ip6" -> address is Inet6Address
                                else -> true
                            }
                        }
                        .mapNotNull { it.hostAddress?.substringBefore('%') }
                        .distinct()
                    if (cancelled.get()) return@execute
                    if (addresses.isEmpty()) notifyDnsError(exchangeContext, DNS_ERROR_NO_RESULTS)
                    else if (!cancelled.get()) notifyDnsSuccess(exchangeContext, addresses)
                } catch (_: UnknownHostException) {
                    if (!cancelled.get()) notifyDnsError(exchangeContext, DNS_ERROR_NO_RESULTS)
                } catch (_: SecurityException) {
                    if (!cancelled.get()) notifyDnsError(exchangeContext, DNS_ERROR_NETWORK)
                } catch (error: Throwable) {
                    if (error is VirtualMachineError || error is ThreadDeath) throw error
                    if (!cancelled.get()) {
                        Log.w(TAG, "Local DNS lookup failed (${error.javaClass.simpleName})", error)
                        notifyDnsError(exchangeContext, DNS_ERROR_NETWORK)
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            if (!cancelled.get()) notifyDnsError(exchangeContext, DNS_ERROR_NETWORK)
        }
    }

    private fun networkPath(caps: NetworkCapabilities?): String = when {
        caps == null -> "unknown"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
        else -> "other"
    }

    private fun sendLibboxNotification(notification: Any) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.i(TAG, "Libbox notification suppressed: POST_NOTIFICATIONS permission not granted")
            return
        }

        val identifier = call(notification, "getIdentifier", "identifier")?.toString().orEmpty()
        val typeId = number(call(notification, "getTypeID", "getTypeId", "typeID", "typeId")).toInt()
        val typeName = call(notification, "getTypeName", "typeName")?.toString().orEmpty()
        require(identifier.isNotBlank() && identifier.length <= 160) { "Некорректный идентификатор уведомления libbox" }
        val title = call(notification, "getTitle", "title")?.toString().orEmpty().take(120)
        val subtitle = call(notification, "getSubtitle", "subtitle")?.toString().orEmpty().take(180)
        val body = call(notification, "getBody", "body")?.toString().orEmpty().take(800)
        val channelId = "tornex-libbox-${typeId.coerceIn(-9999, 9999)}"
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(channelId) == null) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, typeName.take(60).ifBlank { "Tornex VPN" }, NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val content = listOf(subtitle, body).filter { it.isNotBlank() }.joinToString("\n")
        val notificationBuilder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(app.tornex.vpn.R.drawable.ic_launcher)
            .setContentTitle(title.ifBlank { typeName.ifBlank { "Tornex VPN" } })
            .setContentText(content.ifBlank { "Уведомление VPN-сервиса" })
            .setStyle(NotificationCompat.BigTextStyle().bigText(content.ifBlank { title }))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
        manager.notify(libboxNotificationId(identifier, typeId), notificationBuilder.build())
    }

    private fun cancelLibboxNotification(identifier: String, typeId: Int) {
        require(identifier.length <= 160) { "Некорректный идентификатор уведомления libbox" }
        context.getSystemService(NotificationManager::class.java).cancel(libboxNotificationId(identifier, typeId))
    }

    private fun libboxNotificationId(identifier: String, typeId: Int): Int =
        identifier.hashCode() * 31 + typeId

    private fun isPhysicalNetwork(network: Network): Boolean {
        val caps = runCatching { connectivity.getNetworkCapabilities(network) }.getOrNull() ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }

    private fun findUnderlyingNetwork(excluding: Network? = null): Network? {
        val active = runCatching { connectivity.activeNetwork }.getOrNull()
        if (active != null && active != excluding && isPhysicalNetwork(active)) return active
        return runCatching { connectivity.allNetworks.toList() }.getOrDefault(emptyList())
            .firstOrNull { it != excluding && isPhysicalNetwork(it) }
    }

    private fun interfacesIterator(returnType: Class<*>): Any {
        val values = ArrayList<Any>()
        val entryType = Class.forName("io.nekohasekai.libbox.NetworkInterface")
        val stringIteratorType = Class.forName("io.nekohasekai.libbox.StringIterator")
        val networks = runCatching { connectivity.allNetworks.toList() }.getOrDefault(emptyList())
        for (network in networks) {
            val linkProperties = runCatching { connectivity.getLinkProperties(network) }.getOrNull() ?: continue
            val capabilities = runCatching { connectivity.getNetworkCapabilities(network) }.getOrNull() ?: continue
            if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            val interfaceName = linkProperties.interfaceName ?: continue
            if (interfaceName == ownInterfaceName.get()) continue
            val networkInterface = runCatching { JavaNetworkInterface.getByName(interfaceName) }.getOrNull() ?: continue
            if (networkInterface.isLoopback) continue

            val entry = entryType.getDeclaredConstructor().newInstance()
            setBean(entry, "index", networkInterface.index)
            setBean(entry, "mtu", runCatching { networkInterface.mtu }.getOrDefault(1500))
            setBean(entry, "name", interfaceName)
            setBean(entry, "addresses", stringIteratorProxy(stringIteratorType,
                networkInterface.interfaceAddresses.mapNotNull { it.toPrefixOrNull() }))
            setBean(entry, "dnsServer", stringIteratorProxy(stringIteratorType,
                linkProperties.dnsServers.mapNotNull { it.hostAddress }))
            setBean(entry, "gateway", stringIteratorProxy(stringIteratorType,
                linkProperties.routes.filter { it.destination.prefixLength == 0 }
                    .mapNotNull { it.gateway }.filterNot { it.isAnyLocalAddress }
                    .mapNotNull { it.hostAddress }))

            var flags = 0
            if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                flags = flags or OsConstants.IFF_UP or OsConstants.IFF_RUNNING
            }
            if (networkInterface.isLoopback) flags = flags or OsConstants.IFF_LOOPBACK
            if (networkInterface.isPointToPoint) flags = flags or OsConstants.IFF_POINTOPOINT
            if (networkInterface.supportsMulticast()) flags = flags or OsConstants.IFF_MULTICAST
            setBean(entry, "flags", flags)
            setBean(entry, "type", detectInterfaceType(capabilities))
            setBean(entry, "metered", !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
            values += entry
        }
        return iteratorProxy(returnType, values)
    }

    private fun InterfaceAddress.toPrefixOrNull(): String? {
        val host = if (address is Inet6Address) {
            runCatching { Inet6Address.getByAddress(null, address.address, -1).hostAddress }.getOrNull()
        } else address.hostAddress
        return host?.let { "$it/$networkPrefixLength" }
    }

    private fun detectInterfaceType(caps: NetworkCapabilities): Int {
        val field = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "InterfaceTypeWIFI"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "InterfaceTypeCellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "InterfaceTypeEthernet"
            else -> null
        }
        val fallback = INTERFACE_TYPE_OTHER
        if (field == null) return fallback
        return runCatching { Class.forName("io.nekohasekai.libbox.Libbox").getField(field).getInt(null) }
            .getOrDefault(fallback)
    }

    private fun routePrefixes(iterator: Any?): List<Pair<InetAddress, Int>> {
        if (iterator == null) return emptyList()
        val result = ArrayList<Pair<InetAddress, Int>>()
        while (boolean(call(iterator, "hasNext", "HasNext"))) {
            val item = call(iterator, "next", "Next") ?: continue
            val addressText = call(item, "address", "getAddress")?.toString() ?: continue
            val prefix = number(call(item, "prefix", "getPrefix")).toInt()
            val address = parseNumericAddress(addressText.substringBefore('/'))
            require(prefix in 0..(address.address.size * 8)) { "Некорректная длина префикса TUN" }
            result += address to prefix
        }
        return result
    }

    private fun stringIterator(iterator: Any?): List<String> {
        if (iterator == null) return emptyList()
        val result = ArrayList<String>()
        while (boolean(call(iterator, "hasNext", "HasNext"))) {
            val value = call(iterator, "next", "Next")?.toString().orEmpty()
            if (value.isNotBlank()) result += value
            require(result.size <= 512) { "Слишком много элементов в параметрах libbox" }
        }
        return result
    }

    private fun readStringBox(value: Any?): String = value?.let {
        runCatching { call(it, "value", "getValue")?.toString().orEmpty() }.getOrDefault("")
    }.orEmpty()

    private fun callWithArguments(target: Any, names: List<String>, vararg args: Any?): Any? =
        LibboxReflection.invoke(target, names, *args)

    private fun call(target: Any, vararg names: String): Any? {
        val method = LibboxReflection.findMethod(target, names.toList(), emptyArray())
            ?: throw IllegalStateException("В libbox отсутствует ожидаемый метод ${names.first()}")
        return try { method.invoke(target) } catch (error: java.lang.reflect.InvocationTargetException) {
            throw IllegalStateException("Не удалось прочитать параметры libbox", error.targetException)
        }
    }

    private fun boxed(type: Class<*>): Class<*> = when (type) {
        java.lang.Boolean.TYPE -> java.lang.Boolean::class.java
        java.lang.Integer.TYPE -> java.lang.Integer::class.java
        java.lang.Long.TYPE -> java.lang.Long::class.java
        else -> type
    }

    private fun number(value: Any?): Number = value as? Number ?: throw IllegalArgumentException("Числовой параметр libbox отсутствует")
    private fun boolean(value: Any?): Boolean = value as? Boolean ?: false

    private fun setBean(target: Any, property: String, value: Any) {
        val capitalized = property.replaceFirstChar { it.uppercase() }
        val setters = when (property) {
            "dnsServer" -> listOf("setDNSServer", "setDnsServer")
            "mtu" -> listOf("setMTU", "setMtu")
            else -> listOf("set$capitalized")
        }
        LibboxReflection.invoke(target, setters, value)
    }

    private fun stringIteratorProxy(type: Class<*>, values: List<String>): Any = iteratorProxy(type, values)

    private fun iteratorProxy(type: Class<*>, values: List<Any>): Any {
        var index = 0
        return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, args ->
            when (method.name) {
                "hasNext" -> index < values.size
                "next" -> if (index < values.size) values[index++] else null
                "len" -> values.size
                "toString" -> "TornexIterator(${values.size})"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                else -> {
                    Log.w(TAG, "Unknown libbox iterator callback ${method.name}; returning a neutral value")
                    defaultCallbackValue(method.returnType)
                }
            }
        }
    }

    companion object {
        private const val TAG = "TornexLibboxPlatform"
        private const val INTERFACE_TYPE_OTHER = 3
        private const val DNS_ERROR_NETWORK = 2
        private const val DNS_ERROR_NO_RESULTS = 3
    }
}
