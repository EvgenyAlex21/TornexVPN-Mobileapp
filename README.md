# Tornex VPN — Android project (prototype 0.1.0)

Tornex is an original Android client project inspired by the common workflows of HAPP, v2rayTun and INCY: profile import, subscription management, server selection, routing settings and privacy-first local storage. It does not reuse their names, branding or proprietary assets.

> **Important status notice:** this archive is a buildable source-project starting point, not a finished production VPN. The UI, configuration import and encrypted local vault are implemented. A real network tunnel is **not** implemented yet: the sing-box/libbox native engine and its Android `VpnService` bridge are not included. The Connect control deliberately explains this instead of displaying a false “Connected” state or routing traffic through an incomplete tunnel.

## Included now

- Kotlin + Jetpack Compose application with a custom dark interface and four sections: Home, Servers, Routing and Settings.
- Import of VLESS, VMess, Trojan, Shadowsocks, SOCKS5 and Hysteria2 share links.
- Import of multiline subscriptions containing supported share links; basic Xray/sing-box JSON profile storage.
- HTTPS subscription fetch with TLS validation, redirect limits, connection/read timeouts and a 1.5 MB response cap. HTTP subscription URLs and redirects to HTTP are rejected.
- Server list, search, favourites and selected profile.
- Local vault encrypted with AES-256-GCM. The key is generated and retained by Android Keystore; ciphertext is stored in `noBackupFilesDir` and Android backup is disabled.
- File import through Android's Storage Access Framework.
- Deep-link intent filters for supported share-link schemes.
- Basic parser unit tests.

## Not implemented yet

- Real VPN tunnel / packet forwarding. `VpnService` and sing-box/libbox integration must be added and tested on physical Android devices.
- WireGuard, TUIC, AmneziaWG, MTProto and other protocols not listed in the supported import parser.
- QR camera scanner and QR code generation.
- Actual per-app routing, domain/IP rules, DNS routing, Kill Switch, IPv6 leak control, auto-reconnect, Always-on integration, speed tests and real traffic counters. The current Routing screen describes these planned engine-backed functions; it does not pretend they are active.
- Subscription scheduler and server latency probing.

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
3. Paste a supported share link, multiple links (one per line), an HTTPS subscription URL, or choose a text/JSON file.
4. Choose the imported server on the **Серверы** tab.

Supported share-link schemes: `vless://`, `vmess://`, `trojan://`, `ss://`, `socks://`, `socks5://`, `hy2://`, `hysteria2://`.

The app stores imported raw configurations and subscription URLs in the encrypted vault because credentials are part of the config. Avoid sharing the vault file or screenshots of credential-bearing links.

## Architecture

- `data/Models.kt` — profile, subscription and settings models.
- `data/EncryptedProfileStore.kt` — encrypted local vault.
- `importer/ProfileParser.kt` — share-link and JSON parser.
- `importer/SubscriptionFetcher.kt` — HTTPS-only subscription loader.
- `engine/VpnEngine.kt` — explicit engine boundary and fail-closed placeholder.
- `MainActivity.kt` — Compose UI, import flow and view state.

The next implementation step is a `VpnEngine` interface and a sing-box/libbox adapter, then a `VpnService` lifecycle bridge. The UI should only receive verified engine states (starting/connected/reconnecting/failed/disconnected) from that layer.

## Security boundaries

- The application does not send profiles to a Tornex-operated backend; no backend is included.
- Subscription requests are made from the device directly to the HTTPS URL entered by the user.
- The encrypted vault is local, with key material managed by Android Keystore.
- The app currently does not implement a VPN tunnel, so it does not protect device traffic. Do not rely on this prototype for privacy-critical use until the engine, routing and leak tests are finished.
- No device-identity spoofing, HWID spoofing, multi-device limit evasion or hiding simultaneous sessions is included. The app must respect provider-side account and device limits.

## License and native engine

The project source in this archive is an independent prototype. No third-party VPN core binary is bundled. A future sing-box/libbox integration must comply with the applicable upstream license (sing-box/libbox is distributed under GPL-3.0) and include the corresponding notices and source obligations before distribution. Confirm the exact license and version of every native dependency at integration time.
