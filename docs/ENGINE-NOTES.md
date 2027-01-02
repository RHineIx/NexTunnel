# Engine phase notes (from rhine-tunnel build kit, 2026-12-12)

Historical notes from the original engine research kit (removed 2027-01-02). Key points for wiring the UI
to a real tunnel engine:

## What the kit gives us

- Minimal Go engine around **Xray-core v1.8.4** (Aug 2023), pinned in
  `engine/go.mod`/`go.sum`, MPL-2.0 license included.
- `engine/bridge/bridge.go`: gomobile API `Start(configJSON)` / `Stop()`,
  with a guard that inbounds must listen on localhost only. This maps
  directly to our Connect/Disconnect button on a background thread.
- `engine/build-aar.sh`: builds `rhine-engine.aar` (libgojni.so) with
  gomobile pinned to the commit observed in DarkTunnel's APK,
  Go 1.21.x + Android NDK r28b, android/arm64, API 24.
- `engine/build-android.sh`: alternative PIE executable build.
- Example configs: VLESS/VMess over TCP, `security: none`, local SOCKS
  inbound `127.0.0.1:10808` (matches our Settings screen default).

## Critical decision: Xray version

v1.8.4 is pinned **because modern Xray rejects VLESS without TLS**
(`security=none`). DarkTunnel-style configs (VLESS TCP none, port 80,
inject/SNI setups) need the older core. Trade-off: 2023 core misses years
of security/Reality/uTLS updates. Decide per target servers:
- If user configs are VLESS/VMess TCP none -> keep v1.8.4 line.
- If Reality/TLS configs -> modern Xray-core, drop none support.

## Gaps to fill for NexTunnel scope

- Kit imports only SOCKS inbound + VLESS/VMess outbound + TCP/UDP.
  Trojan, Shadowsocks, WebSocket, gRPC, TLS/Reality transports need
  additional Xray imports in the bridge.
- No SSH, Inject payload/SNI, or DNSTT in the kit — separate Go modules.
- No Android `VpnService` or TUN-to-SOCKS yet. Kit suggests
  xjasonlyu/tun2socks (MIT) with `fd://` driver for the VPN TUN fd,
  instead of DarkTunnel's BadVPN + pdnsd.
- Kit is uncompiled/untested per its README: first engine task is to
  install Go 1.21 + NDK r28b, build the AAR, and verify size/alignment.
- Never expose the unauthenticated SOCKS inbound to LAN (our LAN sharing
  setting must add auth or stay off by default).

## Versions cross-check

Kit's android-versions.toml matches our AGP 8.11.0 / Gradle 8.13 /
SDK 36. Our Kotlin 2.4.21 is newer than the kit's observed 2.2.0 — keep ours.
Room 2.7.2 / DataStore 1.1.7 from the kit are candidates for config storage.

## Decision 2026-12-12: support BOTH none and Reality/TLS

User needs VLESS/VMess `security=none` AND modern Reality/TLS configs.
Strategy: dual-engine build.
- Legacy engine: Xray-core v1.8.4 (kit) for security=none configs.
- Modern engine: current Xray-core for Reality/TLS/WS/gRPC configs.
- Ship as two separate gomobile AARs / native libs with distinct package
  names, or two PIE executables; route by config security type at connect
  time. Never load both cores' JNI bridges under the same class names.
- UI must expose security type per config so routing is explicit.
