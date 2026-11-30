# Tornex VPN — Android project (prototype 0.11.0)

Tornex is an original Android client project inspired by the common workflows of HAPP, v2rayTun and INCY: profile import, subscription management, server selection, routing settings and privacy-first local storage. It does not reuse their names, branding or proprietary assets.

> **Important status notice:** this archive is an Android Studio source-project prototype, not a finished production VPN. The UI, configuration import, encrypted local vault, routing compiler and a pinned libbox Gradle dependency are present. The complete Android `PlatformInterface` bridge and real TUN lifecycle are **not** implemented yet. The Connect control remains fail-closed and does not display a false “Connected” state or claim to protect traffic.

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
- Portable encrypted backup and restore for nodes, subscriptions and settings. The `.nxb` container uses PBKDF2-HMAC-SHA256 (310,000 iterations) to derive an AES-256-GCM key, random 16-byte salt, random 12-byte IV and an authenticated header. The passphrase is never stored; restore validates authentication and the complete snapshot before replacing the local vault.
- File import through Android's Storage Access Framework.
- Deep-link intent filters for supported share-link schemes, plus Android Share / Process Text import for text sent from other apps (browsers, messengers and clipboard helpers).
- Routing preferences for all apps / selected apps only / selected apps excluded. Generated TUN inbounds now carry Android `include_package` / `exclude_package` filters (not only route rules), with an empty include-only selection rejected to avoid accidentally capturing all apps.
- Direct and Reject domain rules, IDN normalization, wildcard suffix handling and bounded lists; domain rules are preceded by sing-box `sniff` so SNI / HTTP Host can be available for matching; private/LAN bypass configuration.
- Cloudflare, Google and Quad9 DNS-over-HTTPS presets for generated share-link and WireGuard configs where app DNS is used.
- Imported sing-box JSON with a TUN inbound receives Tornex package and domain policies while retaining the user's existing route rules after generated rules.
- Settings saved in AES-GCM vault schema v2 with backward read support for v1.
- Gradle pins the upstream `1.14.6` JitPack tag for libbox. The upstream tag currently has a packaging-version discrepancy: its checked-in `build.gradle` sets `1.14.4` for the separately downloaded AAR. The archive documents this mismatch; verify the resolved artifact and checksum before any release.
- Added one-time `LibboxRuntimeInitializer` using app-private base/working/temp paths and `SetupOptions`; config export initializes libbox and calls native `CheckConfig` before exporting. This is native core setup/config validation only; it does not start a tunnel.

## Not implemented yet

- Real VPN tunnel / packet forwarding. The full Android libbox `PlatformInterface` adapter (TUN descriptor, socket protection, network monitor, DNS/platform callbacks and service lifecycle) must still be implemented and tested on physical Android devices. `CheckConfig` validates config shape but does not activate a tunnel.
- AmneziaWG, MTProto and other protocols not listed in the supported import parser. WireGuard config conversion is available, but a working tunnel is not.
- QR camera scanner and QR code generation.
- Applying per-app/domain/DNS rules to live device traffic; the compiler now writes Android TUN filters and sing-box route rules into generated/custom configs, but they do not affect device traffic until the TUN bridge is implemented.
- Kill Switch, IPv6 leak control, operational auto-reconnect, Always-on integration, speed tests and real traffic counters.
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
- `engine/LibboxRuntimeInitializer.kt` — one-time reflected `Libbox.setup(SetupOptions)` using app-private directories.
- `engine/LibboxConfigValidator.kt` — bounded wrapper for the generated libbox `CheckConfig` API; the actual AAR/native method must be verified by Android build/device testing.
- `engine/config/SingBoxConfigBuilder.kt` — share-link, WireGuard and custom sing-box JSON conversion; adds Android TUN package filters and merges routing preferences.
- `engine/config/RoutingPolicyCompiler.kt` — sing-box sniff/domain/package/LAN route-rule generation; config only, not active traffic routing.
- `MainActivity.kt` — Compose UI, import flow, subscription refresh/removal, routing controls and view state.

The project pins the upstream Android libbox tag `com.github.singbox-android:libbox:1.14.6` through JitPack; the large AAR is resolved during Gradle sync and is not copied into this source archive. **Upstream packaging caveat:** the 1.14.6 release commit's checked-in `build.gradle` currently sets its internal project/download version to 1.14.4, even though the GitHub tag is 1.14.6. Resolve this mismatch and verify the fetched AAR checksum/source before release. `LibboxRuntimeInitializer` runs `Libbox.setup(SetupOptions)` reflectively in app-private storage; `LibboxConfigValidator` then invokes `CheckConfig`. Neither setup nor config validation starts a tunnel. The native Android `PlatformInterface` bridge (TUN, socket protection, network monitoring, notifications and deterministic shutdown) is still missing. See `ENGINE_INTEGRATION.md` and `THIRD_PARTY_NOTICES.md`.

## Security boundaries

- The application does not send profiles to a Tornex-operated backend; no backend is included.
- Subscription requests are made from the device directly to the HTTPS URL entered by the user.
- The encrypted vault is local, with key material managed by Android Keystore.
- The app currently does not implement a working VPN tunnel, so it does not protect device traffic. A Gradle dependency and config check are not a functional VPN. Do not rely on this prototype for privacy-critical use until the platform bridge, tunnel and leak tests are finished.
- No device-identity spoofing, HWID spoofing, multi-device limit evasion or hiding simultaneous sessions is included. The app must respect provider-side account and device limits.

## License and native engine

The project source in this archive is an independent prototype. The pinned libbox AAR is fetched by Gradle from JitPack and is not bundled into the ZIP. The `singbox-android/libbox` repository declares GPL-3.0. Before distributing an APK/AAB, complete a license compatibility review, provide required notices and corresponding source/access obligations, and retain the exact AAR checksum/SBOM. See `THIRD_PARTY_NOTICES.md`.

## Iteration 0.9.0 — encrypted portable backup

- Added password-protected backup export and restore for the full profile snapshot (nodes, subscription URLs, favourites, selected node and settings).
- Backup format `.nxb`: PBKDF2-HMAC-SHA256 with 310,000 iterations; AES-256-GCM with authenticated metadata; fresh 16-byte salt and 12-byte IV per backup.
- Requires a passphrase of at least 12 characters, confirms the passphrase at creation, caps backup size at 4 MiB plaintext and rejects unsupported KDF parameters.
- Restores only after successful GCM authentication and snapshot parsing; a wrong password, corrupted file or malformed snapshot does not replace the existing vault.
- Added bounded SAF import/export and seven standalone cryptographic smoke checks. The Gradle/JUnit task has not run in this environment.

## Iteration 0.8.0 — routing policy groundwork

The Routing screen now lets the user choose all-app, include-selected or exclude-selected routing, select launchable apps, configure Direct / Reject domain suffixes and choose a Cloudflare, Google or Quad9 DoH preset. Settings are persisted in the encrypted vault (schema v2; schema v1 remains readable). The routing compiler emits sing-box 1.14 rule actions and Android package-name rules for generated share-link and WireGuard configurations. User-supplied JSON is preserved as-is. None of these policies affects live traffic until the native libbox engine and Android platform bridge are implemented and tested.

## Iteration 0.7.0 — VPN lifecycle groundwork

The project now declares a protected Android `VpnService` entry point and includes a platform-independent connection state machine. Permission, startup, connected, stopping, disconnected and failure states are explicit; stale callbacks from previous attempts are ignored. The app cannot move to `CONNECTED` unless the native engine confirms startup. The Android service is deliberately fail-closed while libbox is not present: it refuses start requests and does not create an empty TUN interface. This is groundwork only, not a working VPN tunnel.

The 0.11.0 prototype still cannot be used to protect device traffic. The libbox `PlatformInterface` bridge, Android TUN descriptor setup, socket protection, network monitoring, actual routing and physical-device validation are mandatory remaining work.

See [`RELEASE_READINESS.md`](RELEASE_READINESS.md) for the weighted estimate, outstanding release gates and current blockers. The present weighted engineering estimate is 51% complete for a first public release; it is not a guarantee or a test metric.
