#!/usr/bin/env bash
# Build the NexTunnel engine binaries into app/src/main/jniLibs/arm64-v8a/.
# They are gitignored (85 MB); a fresh clone needs this before assembleDebug.
#
# Toolchains:
#   legacy  -> Go 1.21   (Xray v1.8.4; modern Xray rejects security=none)
#   others  -> Go 1.27+  (modern engine pins go 1.27.5 in its go.mod)
# Override with GO121=/path/to/go1.21/bin/go GO127=/path/to/go/bin/go
set -euo pipefail
cd "$(dirname "$0")/.."

GO121="${GO121:-go1.21}"
GO127="${GO127:-go}"
OUT="app/src/main/jniLibs/arm64-v8a"
mkdir -p "$OUT"

export GOOS=android GOARCH=arm64 CGO_ENABLED=0 GOTOOLCHAIN=local

build() { # <go-binary> <engine-dir> <output.so> [extra ldflags] [package]
  echo "==> $3  ($2, $($1 version))"
  (cd "engine/$2" && "$1" build -trimpath -buildmode=pie \
      -ldflags="-s -w ${4:-}" -o "../../$OUT/$3" "${5:-.}")
}

build "$GO121" legacy    libnexlegacy.so
# -checklinkname=0: a modern-engine dependency uses go:linkname,
# which Go 1.27's linker rejects without it.
build "$GO127" modern    libnexmodern.so    "-checklinkname=0"
build "$GO127" ssh       libnexssh.so
# engine/dnstt has no main.go of its own: the binary is the upstream
# dnstt-client package, pinned in engine/dnstt/go.mod.
build "$GO127" dnstt     libnexdnstt.so     "" \
  "www.bamsoftware.com/git/dnstt.git/dnstt-client"
# hev-socks5-tunnel: C/lwIP tun2socks, built as a JNI shared library
# with the Android NDK (override with NDK=/path/to/ndk). Pinned source
# is cloned next to the repo if HEV_SRC is not set.
HEV_SRC="${HEV_SRC:-}"
if [ -z "$HEV_SRC" ]; then
  HEV_SRC="$(mktemp -d)/hev-socks5-tunnel"
  # Pinned upstream commit (HEAD as of 2026-12-18) so every release
  # builds the same reviewed source instead of whatever HEAD is today.
  # Bump deliberately after reviewing upstream changes.
  HEV_COMMIT="f07a24852ef48b90173d2621633e798db0365e75"
  git clone https://github.com/heiher/hev-socks5-tunnel.git "$HEV_SRC"
  git -C "$HEV_SRC" checkout --quiet "$HEV_COMMIT"
  git -C "$HEV_SRC" submodule update --init --recursive
fi
HEV_BUILD="$(mktemp -d)"
ln -s "$HEV_SRC" "$HEV_BUILD/jni"
echo "==> libhev-socks5-tunnel.so  (hev-socks5-tunnel, NDK)"
(cd "$HEV_BUILD" && "${NDK:?set NDK=/path/to/android-ndk}/ndk-build" \
  APP_ABI=arm64-v8a -j"$(nproc)" >/dev/null)
cp "$HEV_BUILD/libs/arm64-v8a/libhev-socks5-tunnel.so" "$OUT/"
# libnexfile.so: .nex key shares (JNI, NDK clang). The master key is
# injected via NEXFILE_MASTER_KEY (CI secret) and turned into scattered
# XOR shares by the generator; generated sources are deleted right
# after compiling so key material never lingers in the tree. Without
# the env var a development key is used (see gen-nexfile-key.py).
echo "==> libnexfile.so  (nexfile, NDK)"
# Delete generated key-share sources even if generation/compile fails,
# so key material never lingers in the tree.
cleanup_nexfile_generated() {
  if [ -z "${NEXFILE_KEEP_GENERATED:-}" ]; then
    rm -rf engine/nexfile/generated
  fi
}
trap cleanup_nexfile_generated EXIT
python3 tools/gen-nexfile-key.py
"$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android24-clang" \
  -shared -fPIC -O3 -fvisibility=hidden -s -Wl,-z,max-page-size=16384 \
  -o "$OUT/libnexfile.so" \
  engine/nexfile/nexfile.c engine/nexfile/generated/part0.c \
  engine/nexfile/generated/part1.c engine/nexfile/generated/part2.c
cleanup_nexfile_generated
trap - EXIT

ls -lh "$OUT"
echo "Engines built. Now: ./gradlew assembleDebug"
