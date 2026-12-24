<div align="center">

# NexTunnel

A clean, fast Android VPN tunnel client, built from scratch in Kotlin.

[![Release](https://img.shields.io/github/v/release/RHineIx/NexTunnel?color=2ea043)](https://github.com/RHineIx/NexTunnel/releases)
[![Android](https://img.shields.io/badge/Android-7.0%2B-3ddc84)](#)
[![ABI](https://img.shields.io/badge/ABI-arm64--v8a-blue)](#)

</div>

## Features

- **Protocols** — VLESS, VMess, Trojan, Shadowsocks, SSH, DNSTT
- **Dual Xray cores** — legacy core for `security=none`, modern core for Reality/TLS
- **Real VPN** — full-device tunnel via `VpnService` + tun2socks, per-app routing, kill switch
- **Import** — share links, QR codes, files, and encrypted `.nex` configs
- **Locked configs** — share a config that cannot be viewed or edited, with optional expiry from minutes to days
- **Self-healing** — upstream health checks with automatic reconnect
- **Clean UI** — dark/light themes, live logs, in-app updates
- No ads, no analytics, no sample configs

## Download

Get the latest APK from [**Releases**](https://github.com/RHineIx/NexTunnel/releases).
The app can also update itself from Settings.

## Build

Requires JDK 17+, Android SDK with NDK, Go 1.21 (legacy engine) and Go 1.27+ (other engines).

```bash
export NDK=/path/to/android-ndk
tools/build-engines.sh   # build the arm64 engine binaries
./gradlew assembleDebug  # build the APK
```

## Stack

Kotlin · Jetpack Compose · Material 3 · Go engines · arm64-v8a · minSdk 24
