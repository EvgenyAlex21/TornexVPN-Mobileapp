# Tornex VPN — Android project (prototype 0.7.0)

Tornex is an original Android client project inspired by the common workflows of HAPP, v2rayTun and INCY: profile import, subscription management, server selection, routing settings and privacy-first local storage. It does not reuse their names, branding or proprietary assets.

> **Important status notice:** this archive is an Android Studio source-project starting point, not a finished production VPN. The UI, configuration import and encrypted local vault are implemented. A real network tunnel is **not** implemented yet: the sing-box/libbox native engine and its Android `VpnService` bridge are not included. The Connect control deliberately explains this instead of displaying a false “Connected” state or routing traffic through an incomplete tunnel.

## Included now

- Kotlin + Jetpack Compose application with a custom dark interface and four sections: Home, Servers, Routing and Settings.
- Import of VLESS, VMess, Trojan, Shadowsocks, SOCKS5, Hysteria2, TUIC and AnyTLS share links, plus standard WireGuard `.conf` files (multiple peers, AllowedIPs, keepalive, preshared key and Reserved bytes).
- Import of multiline subscriptions containing supported share links; basic Xray/sing-box JSON profile storage.
- Share-link to sing-box JSON conversion for VLESS (including TLS/Reality + WS/gRPC/HTTP), VMess, Trojan, Shadowsocks, SOCKS5, Hysteria2, TUIC and AnyTLS; WireGuard `.conf` files are converted to the current sing-box WireGuard endpoint schema.
- Export of the selected profile as a sing-box JSON file through Android's Storage Access Framework. Exported JSON contains credentials in plaintext; the export action is user-initiated and the file must be stored securely.
- HTTPS subscription fetch with TLS validation, redirect limits, connection/read timeouts and a 1.5 MB response cap. HTTP subscription URLs and redirects to HTTP are rejected.
- Server list, search, favourites and selected profile; individual nodes can be removed with confirmation.
- On-demand endpoint preflight: DNS resolution plus a short TCP connect check for TCP-based protocols. Hysteria2, TUIC and WireGuard only receive a DNS result because a normal TCP socket cannot validate their UDP endpoint. The probe does not authenticate, send VPN credentials or claim that a tunnel works.
- Manual HTTPS subscription refresh from Settings; matching nodes retain their IDs/favourites, the selected node is preserved when it still exists, and a subscription can be removed together with its imported nodes.
- Local vault encrypted with AES-256-GCM. The key is generated and retained by Android Keystore; ciphertext is stored in `noBackupFilesDir` and Android backup is disabled.
- File import through Android's Storage Access Framework.
- Deep-link intent filters for supported share-link schemes, plus Android Share / Process Text import for text sent from other apps (browsers, messengers and clipboard helpers).
- Parser and sing-box config-builder unit tests covering protocol conversion, Reality, transports, TUIC/AnyTLS and WireGuard peers, plus export-ready JSON shape.

## Not implemented yet

- Real VPN tunnel / packet forwarding. The Android `VpnService` + sing-box/libbox platform bridge must still be implemented and tested on physical Android devices. The generated JSON is a config artifact only; this project still does not activate a tunnel.
- AmneziaWG, MTProto and other protocols not listed in the supported import parser. WireGuard config conversion is available, but a working tunnel is not.
- QR camera scanner and QR code generation.
- Actual per-app routing, domain/IP rules, DNS routing, Kill Switch, IPv6 leak control, auto-reconnect, Always-on integration, speed tests and real traffic counters. The current Routing screen describes these planned engine-backed functions; it does not pretend they are active.
- Automatic subscription scheduler and server latency probing.

## Build

Requirements:

- Android Studio with Android SDK Platform 36 and Build Tools installed.
- JDK 17.
- Internet access for the first Gradle sync (Gradle and Maven dependencies are downloaded on demand).

On Linux/macOS:

```bash
./gradlew assembleDebug
./gradlew test
```

On Windows:

```bat
gradlew.bat assembleDebug
gradlew.bat test
```

Or open the folder in Android Studio and run **Build > Make Project**.

The first run of the included lightweight wrapper downloads Gradle 8.13. AGP 8.13.2 is used with Kotlin 2.3.21 and compile/target SDK 36. If your local Android Studio/SDK is older, update it before building.

APK output (after a successful build): `app/build/outputs/apk/debug/app-debug.apk`.

## Add a configuration

1. Open Tornex VPN.
2. Tap **Добавить сервер / подписку**.
3. Paste a supported share link, multiple links (one per line), an HTTPS subscription URL, a WireGuard `.conf` file, or choose a text/JSON file. You can also share text to Tornex from another app.
4. Choose the imported server on the **Серверы** tab. You can also use **Поделиться** in another app and select Tornex VPN to import shared text.

Supported share-link schemes: `vless://`, `vmess://`, `trojan://`, `ss://`, `socks://`, `socks5://`, `hy2://`, `hysteria2://`, `tuic://`, `anytls://`. WireGuard is imported from standard INI `.conf` files, not a URI scheme.

The app stores imported raw configurations and subscription URLs in the encrypted vault because credentials are part of the config. Exported sing-box JSON is not encrypted by the app and includes authentication material. Avoid sharing the exported file, the vault file or screenshots of credential-bearing links.

## Architecture

- `data/Models.kt` — profile, subscription and settings models.
- `data/EncryptedProfileStore.kt` — encrypted local vault.
- `importer/ProfileParser.kt` — share-link and JSON parser.
- `importer/WireGuardConfigParser.kt` — validated WireGuard INI parser, including peer sections.
- `importer/SubscriptionFetcher.kt` — HTTPS-only subscription loader.
- `subscription/SubscriptionManager.kt` — testable refresh, node matching, and safe removal transformations.
- `diagnostics/EndpointProbe.kt` — DNS/TCP reachability probe with UDP-aware result semantics; it is not a VPN latency measurement.
- `engine/VpnEngine.kt` — explicit engine boundary and fail-closed placeholder.
- `engine/config/SingBoxConfigBuilder.kt` — share-link and WireGuard INI to sing-box 1.14+ JSON conversion; no network calls or engine lifecycle.
- `MainActivity.kt` — Compose UI, import flow, subscription refresh/removal and view state.

The upstream Android libbox artifact currently documents the JitPack coordinate `com.github.singbox-android:libbox:1.14.0`. It is not yet included in this archive: the matching native `PlatformInterface` bridge (TUN, network monitoring, socket protection, notifications and shutdown) must be implemented against the exact generated API before enabling the dependency. See `ENGINE_INTEGRATION.md`. The current config builder is not a substitute for that runtime bridge. The UI should only receive verified engine states (starting/connected/reconnecting/failed/disconnected) from that layer.

## Security boundaries

- The application does not send profiles to a Tornex-operated backend; no backend is included.
- Subscription requests are made from the device directly to the HTTPS URL entered by the user.
- The encrypted vault is local, with key material managed by Android Keystore.
- The app currently does not implement a VPN tunnel, so it does not protect device traffic. Do not rely on this prototype for privacy-critical use until the engine, routing and leak tests are finished.
- No device-identity spoofing, HWID spoofing, multi-device limit evasion or hiding simultaneous sessions is included. The app must respect provider-side account and device limits.

## License and native engine

The project source in this archive is an independent prototype. No third-party VPN core binary is bundled. A future sing-box/libbox integration must comply with the applicable upstream license (sing-box/libbox is distributed under GPL-3.0) and include the corresponding notices and source obligations before distribution. Confirm the exact license and version of every native dependency at integration time.

## Iteration 0.7.0 — VPN lifecycle groundwork

The project now declares a protected Android `VpnService` entry point and includes a platform-independent connection state machine. Permission, startup, connected, stopping, disconnected and failure states are explicit; stale callbacks from previous attempts are ignored. The app cannot move to `CONNECTED` unless the native engine confirms startup. The Android service is deliberately fail-closed while libbox is not present: it refuses start requests and does not create an empty TUN interface. This is groundwork only, not a working VPN tunnel.

The 0.7.0 release candidate still cannot be used to protect device traffic. The libbox `PlatformInterface` bridge, Android TUN descriptor setup, socket protection, network monitoring, actual routing and physical-device validation are mandatory remaining work.

See [`RELEASE_READINESS.md`](RELEASE_READINESS.md) for the weighted estimate, outstanding release gates and current blockers. The present engineering estimate is 27% complete for a first public release; it is not a guarantee or a test metric.
