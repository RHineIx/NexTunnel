# Rhine Tunnel: engine research and build kit

This directory prepares a small, independent Xray engine for **VLESS or VMess
over TCP without TLS**. It is not an Android app or a built APK. The engine
source, pinned dependencies, example configs and build script are ready for you
to build yourself.

## What the attached DarkTunnel APK proves

`libgojni.so` is a 30,781,048-byte arm64 Go shared library. Its Go build info
reports Go **1.20.7**, `-buildmode=c-shared`, `-trimpath=true`, CGO enabled,
Android arm64, and `gobind/gobind` as the entry package. The `Java_go_Seq_*`
symbols also indicate **gomobile bind**. The app's custom module was under a
local path (`app/src/main/go`); its Xray dependency was replaced by
`github.com/aztecrabbit/xray-core` at commit `96c953beb7b0`. The exact source
and build command cannot be recovered from the stripped APK. As of this
inspection, those two custom GitHub repositories are unavailable, and the
specified module ZIPs are not in the public Go proxy.

The Android shell uses Gradle 8.13, Android Gradle Plugin 8.11.0, Kotlin 2.2.0,
Compose 1.8.3, Material3 1.2.1 and compile/target SDK 36. These are UI/build
versions; they do not decide whether a VLESS server can use `security=none`.
The observed versions relevant to a future Android app are collected in
[android-versions.toml](android-versions.toml); use Gradle 8.13 with it.

## Chosen open-source engine

The kit pins **[Xray-core v1.8.4](https://github.com/XTLS/Xray-core/releases/tag/v1.8.4)**
from August 2023. Its official Linux executable accepted both example configs
with `xray run -test -c FILE`. Its official Android arm64 executable is
26,935,296 bytes before APK compression and is a PIE executable. For
comparison, Xray 26.11.9 rejected the example VLESS public server because it
prohibits VLESS without TLS or another encryption layer, although it accepted
the VMess example. This is why the older version is pinned here.

The source in [engine/main.go](engine/main.go) imports only the Xray features
needed for a local SOCKS listener, VLESS/VMess outbound and TCP/UDP transport.
It omits the full Xray command suite and optional protocols. The size of this
custom binary **has not been measured**, because you asked to build it yourself.
No `geoip.dat` or `geosite.dat` files are needed by the included configs.
Go 1.21 successfully resolved and verified the pinned modules and listed both
source packages; compilation and on-device operation remain untested.

The [gomobile bridge](engine/bridge/bridge.go) exposes `Start(configJSON)` and
`Stop()` to Android and is closer to the APK's `libgojni.so` layout. It uses
the same minimal Xray imports. Neither variant has been compiled here.

## Build it yourself on Linux

Install Go **1.21.x** (1.21.0 matches the official v1.8.4 build) and Android
NDK **r28b**. Set `ANDROID_NDK_HOME` to the NDK directory and put the Go binary
first on `PATH`, then run:

```bash
cd /workspace/rhine-tunnel
ANDROID_NDK_HOME=/path/to/android-sdk/ndk/28.2.13676358 \
  ./engine/build-android.sh
```

The script fetches locked Go dependencies and writes `out/librhineengine.so`.
It uses Android arm64/API 24, PIE, `-trimpath` and stripped symbol/debug tables.
Check the output size and ELF page alignment printed by the script. The source
dependencies and their checksums are pinned in [go.mod](engine/go.mod) and
[go.sum](engine/go.sum). The engine uses Xray's MPL-2.0 license; include the
upstream license and notices when distributing it.

To package the engine as an Android AAR with `libgojni.so`, set both
`ANDROID_HOME` and `ANDROID_NDK_HOME`, then run
[`engine/build-aar.sh`](engine/build-aar.sh). That recipe pins `gomobile` to
the commit observed in the DarkTunnel APK. It produces
`out/rhine-engine.aar`, with no app UI or APK. An Android app should call the
generated bridge `Start`/`Stop` methods on a background thread.

## Try the configs

Copy [VLESS](config/vless-tcp-none.example.json) or
[VMess](config/vmess-tcp-none.example.json) and replace `example.com`, port 80,
and the example UUID with your own server details. The SOCKS listener binds to
`127.0.0.1:10808` only. With the custom engine, the intended command is:

```bash
./librhineengine.so config.json --check
./librhineengine.so config.json
```

`--check` only parses and creates a local engine; a real server connection has
not been tested. VLESS with `security=none` sends its payload without transport
encryption. VMess without TLS still has its own protocol cipher. Only use a
server whose settings match the chosen config.

For a complete Android VPN app, an Android `VpnService` and a TUN-to-SOCKS
adapter are still needed. The APK's BadVPN `tun2socks`/`pdnsd` are separate
components and are not part of this source kit. An open-source TUN-to-SOCKS
option is [xjasonlyu/tun2socks](https://github.com/xjasonlyu/tun2socks)
(MIT), whose `fd://` device driver accepts an Android VPN TUN file descriptor.
Do not expose the unauthenticated SOCKS listener to the LAN.
