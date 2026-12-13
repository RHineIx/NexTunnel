#!/usr/bin/env bash
# Build the five NexTunnel engine binaries into app/src/main/jniLibs/arm64-v8a/.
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
build "$GO127" tun2socks libnextun2socks.so

ls -lh "$OUT"
echo "Engines built. Now: ./gradlew assembleDebug"
