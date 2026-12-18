# NexTunnel

A clean, fast Android VPN tunnel client. Built from scratch in Kotlin.

## Features

- **Dual Xray cores** — legacy core for `security=none` configs, modern core for Reality/TLS
- **Protocols** — VLESS, VMess, Trojan, Shadowsocks, SSH, DNSTT
- **Real VPN** — full-device tunnel via `VpnService` + tun2socks
- **Import** — by link, QR code, or file; full config editor
- **Clean UI** — dark/light themes, live speed, real proxy logs
- No ads, no analytics, no sample configs

## Build

Requires JDK 21, Go 1.21 (legacy engine) and Go 1.27+ (other engines).

```bash
tools/build-engines.sh   # build the arm64 engine binaries
./gradlew assembleDebug  # build the APK
```

The .nex master key is not in this repository: release builds inject
it from the `NEXFILE_MASTER_KEY` CI secret and compile it into
`libnexfile.so` as scattered native shares. Local builds without that
environment variable use a development key, so .nex files exported
from a local build do not open in release builds and vice versa.

## Stack

Kotlin · Jetpack Compose · Material 3 · Go engines · arm64-v8a · minSdk 24
