# Xray UID Routing Android

Kotlin + Jetpack Compose Android VPN MVP based on `VpnService` and the current `2dust/AndroidLibXrayLite` binding.

## Implemented

- Compose + Material 3 home/detail UI
- `VpnService` foreground lifecycle
- Android TUN FD passed to Xray through `xray.tun.fd`
- Android `ConnectivityManager.getConnectionOwnerUid()` ProcessFinder bridge
- UID -> package/label/icon resolution
- observed-app `StateFlow`
- UID -> Direct/Proxy DataStore persistence
- Xray routing rule generation from observed UID policies
- runtime routing reload by restarting only Xray while keeping the VPN TUN
- debug APK builds successfully

## Current upstream findings

The current AndroidLibXrayLite release is v26.5.19. Its generated API exposes `CoreController.startLoop(config, tunFd)`, `stopLoop()`, and `registerProcessFinder()`. Its `ProcessFinder` callback returns the Android connection-owner UID. Xray's current routing documentation uses the Android process finder hook for process matching, and current v2rayNG converts selected Android package names to UIDs before putting them into Xray routing rules.

The native Xray TUN implementation consumes the Android `VpnService` file descriptor through `xray.tun.fd` / `XRAY_TUN_FD`.

## Build

```powershell
.\gradlew.bat :app:assembleDebug
```

The local machine uses `D:\android-sdk`; `local.properties` points Gradle at that SDK.

## Device smoke test

A connected Android API 36 / arm64-v8a device was detected. The debug APK was built and installed successfully using Android's package manager. The launcher activity starts and the app process remains alive.

## Known MVP limitation

The `proxy` outbound currently uses a placeholder `freedom` outbound rather than a user-configurable remote proxy server. The UID routing plumbing is implemented, but a real proxy endpoint/configuration must be supplied before the final acceptance test can prove different external exits for Direct vs Proxy. A full proxy/subscription editor is intentionally outside the first-stage scope.

## Not yet proven on device

- Android VPN consent + Start button end-to-end
- real third-party app connection observed through Xray
- real UID returned by ProcessFinder under device traffic
- external IP difference between Direct and Proxy
- production-grade crash recovery / automatic Xray restart

These require a device-side network test with an actual proxy endpoint.
