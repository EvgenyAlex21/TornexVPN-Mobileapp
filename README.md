# Tornex VPN — Android project (source project 0.22.2)

Tornex is an original Android client project inspired by the common workflows of HAPP, v2rayTun and INCY: profile import, subscription management, server selection, routing settings and privacy-first local storage. It does not reuse their names, branding or proprietary assets.

> **Important status notice (30 November 2026):** this archive is an Android Studio source project, not a verified production VPN or APK. It now includes source for subscription quota/expiry headers, native sing-box status and URL-test callbacks, conservative Xray JSON conversion and sing-box JSON import. However, the Gradle wrapper could not download Gradle in this environment because external DNS/network access failed; the pinned libbox AAR is resolved at build time and is not embedded in this ZIP. No Android compilation, unit-test run or device test is claimed. The project is **not yet verified to pass traffic or protect privacy**. “TUN СОЗДАН” confirms only that Android created a TUN descriptor, not that the remote server authenticated or packets flow end to end.

## Iteration 0.22.2 — Kotlin compiler fixes

- Fixed `IpPrefix` default-route creation for Android 13+ using validated numeric `InetAddress` values and explicit prefix lengths.
- Fixed ZXing `QRCodeWriter` package import; the previous unresolved type caused the QR matrix Boolean condition error as a cascade.
- Made the Android 14+ system-exempted-to-special-use fallback compile without referencing a hidden/unavailable SDK exception symbol; only the exact platform exception activates the fallback, while unrelated runtime failures are rethrown.
- Updated source metadata to version `0.22.2` / versionCode `24`; Android minimum API remains 26 and compile/target APIs remain 36.

## Included now

- The service lifecycle is guarded by a platform-independent state machine with per-attempt IDs. Runtime phases distinguish permission pending, startup, confirmed Android TUN creation, stopping and failure; stale callbacks cannot move a newer attempt. `TUN_READY` is not a claim that the remote VPN connection is authenticated or passing traffic.
- Auto-reconnect now has up to five bounded retries (1/2/4/8/16 seconds) after unexpected engine stop/start failure, and sticky-service recovery regenerates configuration from the encrypted vault when enabled. This source path still requires device verification.
- The Routing tab opens Android VPN settings and explains how to enable Always-on VPN and “Block connections without VPN”. The user must enable this OS-level Lockdown manually; Tornex cannot enable or verify it.

- Kotlin + Jetpack Compose application with a custom dark interface and four sections: Home, Servers, Routing and Settings.
- Import of VLESS, VMess, Trojan, Shadowsocks, SOCKS5, Hysteria2, TUIC and AnyTLS share links, plus standard WireGuard `.conf` files (multiple peers, AllowedIPs, keepalive, preshared key and Reserved bytes).
- Import of multiline subscriptions containing supported share links; conservative Xray JSON subset conversion (VLESS/VMess/Trojan/Shadowsocks/SOCKS with supported transports/TLS/Reality/routing), and full sing-box JSON preservation within the parser limits. Unsupported Xray fields and route semantics are rejected rather than silently discarded. Single sing-box outbound JSON is wrapped with an Android TUN; an inbounds-only JSON is rejected.
- Share-link to sing-box JSON conversion for VLESS (including TLS/Reality + WS/gRPC/HTTP), VMess, Trojan, Shadowsocks, SOCKS5, Hysteria2, TUIC and AnyTLS; WireGuard `.conf` files are converted to the current sing-box WireGuard endpoint schema.
- Export of the selected profile as a sing-box JSON file through Android's Storage Access Framework. Exported JSON contains credentials in plaintext; the export action is user-initiated and the file must be stored securely.
- HTTPS subscription fetch with TLS validation, redirect limits, connection/read timeouts and a 1.5 MB response cap. HTTP subscription URLs and redirects to HTTP are rejected. The `subscription-userinfo` upload/download/total/expire and `profile-web-page-url` headers are parsed and stored in the encrypted vault; absent headers do not erase previously known metadata.
- Server list, search, favourites and selected profile; individual nodes can be removed with confirmation.
- On-demand endpoint preflight: DNS resolution plus a short TCP connect check for TCP-based protocols. Hysteria2, TUIC and WireGuard only receive a DNS result because a normal TCP socket cannot validate their UDP endpoint. When connected, supported generated proxy configs use a sing-box `urltest` group for an HTTPS reachability RTT via the proxy; this is not ICMP ping, does not prove general Internet availability and is not available for every imported selector/WireGuard configuration.
- Manual HTTPS subscription refresh from Settings; matching nodes retain their IDs/favourites, the selected node is preserved when it still exists, and a subscription can be removed together with its imported nodes.
- Local vault encrypted with AES-256-GCM. The key is generated and retained by Android Keystore; ciphertext is stored in `noBackupFilesDir` and Android backup is disabled.
- Portable encrypted backup and restore for nodes, subscriptions and settings. The `.nxb` container uses PBKDF2-HMAC-SHA256 (310,000 iterations) to derive an AES-256-GCM key, random 16-byte salt, random 12-byte IV and an authenticated header. The passphrase is never stored; restore validates authentication and the complete snapshot before replacing the local vault.
- File import through Android's Storage Access Framework.
- Deep-link intent filters for supported share-link schemes, plus Android Share / Process Text import for text sent from other apps (browsers, messengers and clipboard helpers).
- Routing preferences for all apps / selected apps only / selected apps excluded. Generated TUN inbounds now carry Android `include_package` / `exclude_package` filters (not only route rules), with an empty include-only selection rejected to avoid accidentally capturing all apps.
- Direct and Reject domain rules, IDN normalization, wildcard suffix handling and bounded lists; domain rules are preceded by sing-box `sniff` so SNI / HTTP Host can be available for matching; private/LAN bypass configuration.
- Cloudflare, Google and Quad9 DNS-over-HTTPS presets for generated share-link and WireGuard configs where app DNS is used.
- Imported sing-box JSON receives Tornex package and domain policies while retaining existing route rules after generated rules. A TUN inbound is added at import when absent; one selected plain proxy outbound gets a URL-test group around it where safe.
- Settings and subscription metadata are saved in AES-GCM vault schema v4 with backward read support for schemas v1–v3; automatic subscription refresh defaults to off for migrated vaults.
- Gradle pins `com.github.singbox-android:libbox:1.14.4` per the requested integration target. As of 2026-11-29, upstream Releases labels 1.14.6 as latest, but raw build.gradle at both the 1.14.4 and 1.14.6 tags declares version 1.14.4. The selected AAR still needs to be resolved, hashed and checked against its ABI set and generated source before release.
- Added reflected `LibboxRuntimeInitializer`, `LibboxConfigValidator` and `LibboxCommandRuntime`. The service creates a `CommandServer`, starts it and passes the selected sing-box JSON to `startOrReloadService`.
- Added `AndroidLibboxPlatform`: Android `VpnService.Builder.establish()` TUN creation with addresses/routes/DNS/app filters, socket protection through `VpnService.protect()`, connection-owner lookup, interface enumeration, network change callbacks, physical underlying-network binding and asynchronous platform DNS lookups with cancellation.
- Added Android notification delivery for libbox platform notifications when the user has granted Android notification permission; unsupported shell/bridge/neighbor-table capabilities fail explicitly.
- Libbox setup pins the command server to port 0 (private Unix-domain socket) rather than opening a TCP listener.

## Not yet verified / not implemented

- Live traffic counters prefer sing-box `CommandClient` status (`Uplink`, `Downlink`, cumulative totals). Where the native status stream is unavailable, the UI labels Android per-UID byte counts as an **estimate**; those counts may include app control traffic and do not reliably represent all traffic captured by TUN. Native status reflection/API compatibility is not verified against the AAR in this environment.
- The displayed connected latency is sing-box URL-test RTT for `https://www.gstatic.com/generate_204` through the selected proxy group, not ICMP echo ping. It may be unavailable for WireGuard endpoints, selectors or imported configs without the generated group.
- Device-limit bypass, device-ID/HWID spoofing, session masking and hiding simultaneous connections are intentionally not implemented. When an upstream/provider error text clearly indicates a device/session cap, the app displays a corrective explanation; provider-side enforcement remains authoritative.
- The Android bridge and runtime are **source implementations only** at this checkpoint. The AAR resolution, generated gomobile class names, JNI calls, `CommandServer` startup, TUN callback and packet flow still require a successful Gradle build and Android-device validation. Do not treat this source code as a proven working VPN.
- The runtime state `TUN_READY` means that the native engine created a TUN file descriptor; the visible status is “TUN СОЗДАН”. It does not confirm successful authentication/handshake with the remote VPN server or verified Internet traffic.
- Android neighbor-table monitoring is unsupported; shell, platform bridge, Tailscale and system HTTP proxy control are unavailable. Wi-Fi SSID/BSSID reporting is intentionally not requested because it requires additional privacy-sensitive permissions.
- AmneziaWG, MTProto and other protocols not listed in the supported import parser are not included. Imported profile support does not by itself guarantee the selected upstream core build supports every transport combination.
- QR scanning and per-profile QR PNG export are implemented in source (1,800-byte payload limit); device-level behavior is unverified. Scanning needs compatible Google Play services; larger configs use JSON export.
- Verified IPv6/DNS leak prevention, verified Android Lockdown operation, auto-reconnect runtime validation, accurate end-to-end tunnel speed measurement and device QA remain outstanding. UID fallback traffic values are estimates, not authoritative tunnel counters.

## Iteration 0.22.1 — Gradle and Compose compatibility fix

- Compose BOM pinned to `2026.06.01` (Compose 1.11.4) so the selected Compose artifacts do not require API 37 / AGP 9.1+; this project remains on compileSdk 36 / AGP 8.13.2.
- Kotlin JVM target migrated to `compilerOptions` DSL for Kotlin 2.3.
- Source metadata: `0.22.1` / versionCode `23`; minSdk 26 unchanged.
- This fixes the reported AAR metadata version conflict at the configuration level. Compilation and tests still require a local Gradle run and are not claimed as passed.

## Iteration 0.22.0 — subscription metadata, traffic telemetry and JSON import

- Parsed common `subscription-userinfo` upload/download/total/expire and `profile-web-page-url` HTTPS headers and persisted these details in encrypted vault schema v4, retaining previous values when the provider omits headers on a refresh.
- Added live traffic sampling through sing-box `CommandClient` status callbacks. Per-UID Android counters are a clearly labelled fallback estimate, not a complete tunnel-byte counter.
- Added sing-box URL-test latency group for generated share-link profiles and supported plain JSON outbounds. UI identifies it as HTTPS RTT via VPN, not ICMP ping.
- Added a conservative Xray JSON converter for common VLESS/VMess/Trojan/Shadowsocks/SOCKS outbounds, selected transports, TLS/Reality and a bounded routing subset. Unsupported parameters, balancers, geo-database-dependent rules, local inbounds and unsupported semantics fail with explicit errors.
- Expanded sing-box JSON import to accept a single outbound or full `outbounds` profile, add a default Android TUN inbound when missing, and reject unusable inbound-only JSON.
- Added provider device/session-limit error messaging. Device identity spoofing or provider limit evasion remains intentionally out of scope.
- Updated source version to 0.22.0 / versionCode 22. Gradle/JUnit and device tests could not run in this environment because the Gradle distribution/dependencies could not be resolved over the network. No APK is included.

## Iteration 0.17.0 — DNS and route fail-closed hardening

- Added dual-stack IPv4/IPv6 address completion and strict CIDR checks for imported TUN inbounds.
- Changed bootstrap DNS for generated configs to DoT and routed regular DoH DNS through the VPN outbound.
- Hardened imported JSON against plaintext external DNS transports, forced encrypted resolver detours through the VPN, and forced VPN as the default route.
- Fixed duplicate-start TUN-ready reporting and made manual stop interrupt an in-progress TUN wait.
- This is still a source-only checkpoint: the pinned libbox AAR/JNI and real traffic remain unverified. Compilation and tests were not run.

## Iteration 0.16.0 — reconnect recovery and Android Lockdown guidance

- Added bounded auto-reconnect after unexpected native service stop/start error: five retries with 1/2/4/8/16 second backoff; manual disconnect, disabled setting or revoked VPN permission cancels retries.
- Added sticky VPN service recovery from the encrypted profile vault after process recreation; plaintext profile JSON is not stored in ordinary preferences.
- Connected the in-app auto-reconnect switch to the running service.
- Replaced the Kill Switch placeholder with a link to Android VPN settings and instructions for Always-on VPN / “Block connections without VPN”; the user must activate Lockdown in Android.
- Added Android 14+ foreground service type fallback (`systemExempted` to declared `specialUse`) when the system rejects the VPN exemption before TUN activation.
- Added JVM test source for reconnect bounds; tests and Gradle compilation were not run for this iteration.

## Iteration 0.15.0 — service lifecycle state machine

- Wired the platform-independent `ConnectionStateMachine` into `TornexVpnService` with per-attempt IDs and guarded permission/start/TUN-ready/stop/failure transitions.
- `TUN_READY` is emitted only after the platform runtime reports an established TUN descriptor. It is not a claim that the remote server authenticated or that traffic is flowing.
- Duplicate starts and stale callbacks are rejected; failed attempts can be retried. The process-aware persisted state guard from 0.14.0 remains in place.
- Standalone Kotlin smoke checks passed 16/16 combined assertions. Full Gradle/JUnit and Android/native execution remain unverified because Gradle/JitPack and Android SDK are unavailable here.

## Iteration 0.14.0 — truthful tunnel status and process recovery

- The service/UI state is now `TUN_READY`, not `CONNECTED`: it means the native callback created the Android TUN descriptor only. No remote handshake or packet-flow success is implied.
- Active persisted states are associated with the process ID. If the application process died and restarted, stale `STARTING` / `TUN_READY` preferences are normalized to `DISCONNECTED` rather than showing a false active tunnel.
- Orderly service teardown resets active state; the explanatory dialog now describes the source-level integration and current verification limits accurately.
- Added six JVM tests for runtime-state normalization; the standalone smoke runner passed 7/7 checks.
- Aligned the libbox coordinate to upstream release/build version 1.14.4; actual AAR retrieval and digest verification remain pending.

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
- `engine/LibboxRuntimeInitializer.kt` — one-time reflected `Libbox.setup(SetupOptions)` using app-private directories and a local Unix command socket.
- `engine/LibboxConfigValidator.kt` — bounded wrapper for the generated libbox `CheckConfig` API; the actual AAR/native method must be verified by Android build/device testing.
- `engine/IpLiteralParser.kt` — strict, no-DNS IPv4/IPv6 parser for route and interface addresses, including mapped IPv6 preservation.
- `engine/LibboxCommandRuntime.kt` — reflected `CommandServer` creation, start/reload and shutdown lifecycle.
- `platform/AndroidLibboxPlatform.kt` — gomobile `PlatformInterface` proxy: TUN, socket protection, interface/network monitoring, owner lookup, local resolver and notifications.
- `platform/TornexVpnService.kt` — foreground VPN service, permission gate, config handoff and native lifecycle.
- `engine/config/SingBoxConfigBuilder.kt` — share-link, WireGuard and custom sing-box JSON conversion; adds Android TUN package filters and merges routing preferences.
- `engine/config/RoutingPolicyCompiler.kt` — sing-box sniff/domain/package/LAN route-rule generation; config only, not active traffic routing.
- `MainActivity.kt` — Compose UI, import flow, subscription refresh/removal, routing controls and view state.

The project pins the current upstream Android libbox release `com.github.singbox-android:libbox:1.14.4` through JitPack; the large AAR is resolved during Gradle sync and is not copied into this source archive. **Dependency verification still required:** resolve the AAR, verify its source correspondence and record its SHA-256 before release. The source now includes a reflected `PlatformInterface` and `CommandServer` runtime, but it has not been compiled against the resolved AAR or tested on Android hardware. See `ENGINE_INTEGRATION.md` and `THIRD_PARTY_NOTICES.md`.

## Security boundaries

- The application does not send profiles to a Tornex-operated backend; no backend is included.
- Subscription requests are made from the device directly to the HTTPS URL entered by the user.
- The encrypted vault is local, with key material managed by Android Keystore.
- The code now attempts to start libbox and establish a TUN, but the AAR/runtime and traffic flow have not been verified. Do not rely on this prototype for privacy-critical use until a successful Android build, real connection, routing and leak tests are demonstrated.
- No device-identity spoofing, HWID spoofing, multi-device limit evasion or hiding simultaneous sessions is included. The app must respect provider-side account and device limits.

## License and native engine

The project source in this archive is an independent prototype. The pinned libbox AAR is fetched by Gradle from JitPack and is not bundled into the ZIP. The `singbox-android/libbox` repository declares GPL-3.0. Before distributing an APK/AAB, complete a license compatibility review, provide required notices and corresponding source/access obligations, and retain the exact AAR checksum/SBOM. See `THIRD_PARTY_NOTICES.md`.


## Iteration 0.13.0 — strict IP parsing and Android platform adapter hardening

- Added a strict numeric IPv4/IPv6 parser for route and DNS interface addresses. It does not resolve hostnames and now preserves IPv4-mapped IPv6 literals as 16-byte IPv6 addresses, including embedded dotted IPv4 tails.
- Added parser regression cases for compressed/full IPv6, `::`, mapped IPv6, embedded IPv4 and malformed literals. Standalone Kotlin smoke checks passed 19/19 in this environment.
- Removed a duplicate package-name validation call and changed unknown libbox interface-type fallback to `Other` rather than guessing enum numeric values.
- Confirmed source dispatch coverage for all 26 `PlatformInterface` callback names and XML parsing. This is static/source validation only; the native AAR was not resolved, and the Android app was not compiled or run.
- On Android 8–12, configurations containing excluded IP routes are rejected rather than silently dropping exclusions that the platform API cannot represent.

## Iteration 0.12.0 — Android libbox platform bridge source

- Added `AndroidLibboxPlatform`, a dynamic proxy for the libbox 1.14 `PlatformInterface` contract. It maps `OpenTun` to `VpnService.Builder`, configures addresses, routes, DNS, HTTP proxy and per-app allow/deny lists, and returns the TUN file descriptor.
- Added socket protection with `VpnService.protect(fd)`, Android 10+ connection-owner UID lookup, physical interface enumeration and network-change callbacks (including `UpdateNetworkPath`). VPN networks are excluded from physical-uplink enumeration; the service binds the VPN to the actual underlying network and preserves its metered/unmetered state.
- Implemented asynchronous local DNS lookups through the selected non-VPN Android `Network`, honoring `ip`, `ip4` and `ip6` requests and `ExchangeContext.OnCancel`. Raw DNS packet exchange is deliberately disabled.
- Implemented libbox notification display/cancellation when notification permission is granted; optional notices are suppressed when denied. Unsupported shell/bridge/neighbor-table features return explicit errors rather than fake success.
- Added `LibboxCommandRuntime` for `CommandServer` construction, start, config reload, service close and platform teardown. `SetupOptions.commandServerListenPort` is set to 0 so libbox uses its private Unix socket, not a TCP listener.
- The Android `VpnService` now starts the real command server and waits for a TUN descriptor before displaying “TUN СОЗДАН”. This state confirms only TUN creation, not successful remote authentication or verified traffic.
- Added `POST_NOTIFICATIONS` manifest permission and bumped version metadata to 0.12.0 / versionCode 12. Optional libbox notices are suppressed when permission is denied; the foreground-service notification remains separate.
- **Not verified:** no Android SDK or resolved native AAR was available here, so Gradle compile, JNI class/method resolution, native CheckConfig, real TUN traffic, DNS leak, route behavior and physical-device lifecycle remain untested.

## Iteration 0.9.0 — encrypted portable backup

- Added password-protected backup export and restore for the full profile snapshot (nodes, subscription URLs, favourites, selected node and settings).
- Backup format `.nxb`: PBKDF2-HMAC-SHA256 with 310,000 iterations; AES-256-GCM with authenticated metadata; fresh 16-byte salt and 12-byte IV per backup.
- Requires a passphrase of at least 12 characters, confirms the passphrase at creation, caps backup size at 4 MiB plaintext and rejects unsupported KDF parameters.
- Restores only after successful GCM authentication and snapshot parsing; a wrong password, corrupted file or malformed snapshot does not replace the existing vault.
- Added bounded SAF import/export and seven standalone cryptographic smoke checks. The Gradle/JUnit task has not run in this environment.

## Iteration 0.8.0 — routing policy groundwork

The Routing screen now lets the user choose all-app, include-selected or exclude-selected routing, select launchable apps, configure Direct / Reject domain suffixes and choose a Cloudflare, Google or Quad9 DoH preset. Settings are persisted in the encrypted vault (schema v2; schema v1 remains readable). The routing compiler emits sing-box 1.14 rule actions and Android package-name rules for generated share-link and WireGuard configurations. User-supplied JSON is preserved as-is. None of these policies affects live traffic until the native libbox engine and Android platform bridge are implemented and tested.

## Iteration 0.7.0 — VPN lifecycle groundwork

At this earlier checkpoint the project declared the Android `VpnService` entry point and a platform-independent connection state machine. The later 0.12.0+ iterations added a source-level libbox platform adapter and `CommandServer` lifecycle. This historical checkpoint is not a description of the current service implementation.

The 0.22.2 source project still cannot be used to claim verified protection of device traffic until the libbox bridge is built against the resolved AAR and tested end-to-end on physical Android devices. Source paths exist for TUN creation, socket protection, DNS behavior and routing, but their operation remains unverified.

See [`RELEASE_READINESS.md`](RELEASE_READINESS.md) for the weighted estimate, outstanding release gates and current blockers. The present weighted engineering estimate is documented in `RELEASE_READINESS.md`; it excludes compilation and testing from the readiness percentage and is not a guarantee or test metric.


## Iteration 0.20.0 — QR profiles

- Added QR scanning through the Google Code Scanner API. The app does not request camera permission; Google Play services handles local scanning and may download its scanner module on first use. Devices without compatible Play services can still import by link, share sheet or file.
- Added QR preview and PNG export for individual profiles through ZXing. Payloads are capped at 1,800 UTF-8 bytes to keep QR output practical; larger configurations use JSON export.
- QR includes profile credentials and must be treated as a secret. QR generation/scanning has source implementation only and has not been exercised on an Android device.
- Added a user-triggered Android 13+ notification permission request and shortcut to the app notification settings. Optional libbox alerts are not a prerequisite for VPN startup.

## Iteration 0.19.0 — background subscription refresh and concurrency-safe vault writes

- Optional HTTPS subscription refresh is scheduled with WorkManager no more frequently than every 24 hours; jobs require network connectivity and a battery-not-low state, and Android may defer them.
- WorkManager input stores only a subscription ID. The worker reads the current HTTPS URL from the encrypted vault, follows only credential-free HTTPS redirects, and enforces time and response-size limits.
- UI and worker share a process-wide vault lock. UI changes are rebased field-by-field onto the latest persisted snapshot, preserving unrelated concurrent subscription updates instead of overwriting them with stale UI state.
- The user can disable background refresh in Settings. Existing vault schema v1/v2 data migrates with the option disabled; new writes use schema v3.
- Regression tests cover refresh/UI edit conflicts and deletion of subscriptions during a concurrent refresh. They were added but not executed.

## Iteration 0.18.0 — vault and import hardening

- Encrypted vault files (up to 16 MiB) and restored snapshots are size-bounded and structurally validated before persistence.
- WireGuard IPv4/IPv6 CIDRs and endpoint hosts receive strict local parsing with no DNS lookups during validation.
- Subscription redirects remain HTTPS-only and reject URLs that embed credentials.
- Imported logical catch-all `direct` routes are rejected; libbox version metadata follows the installed app version.
- Regression-test source was updated, but tests and Android compilation were not run for this checkpoint.

