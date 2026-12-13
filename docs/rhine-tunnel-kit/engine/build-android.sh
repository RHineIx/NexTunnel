#!/usr/bin/env bash
set -euo pipefail

# Build only the open-source engine. Run this script yourself after installing
# Go 1.21.0 and Android NDK r28b. It does not build an Android app or APK.
engine_dir="$(cd "$(dirname "$0")" && pwd)"
project_dir="$(dirname "$engine_dir")"
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to your Android NDK r28b directory}"
if [[ "$(go version)" != *"go1.21."* ]]; then
  echo "Use Go 1.21.x for Xray-core v1.8.4 (current: $(go version))" >&2
  exit 1
fi

compiler="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android24-clang"
if [[ ! -x "$compiler" ]]; then
  echo "Android arm64 compiler not found: $compiler" >&2
  exit 1
fi

mkdir -p "$project_dir/out"
cd "$engine_dir"
export GOOS=android GOARCH=arm64 CGO_ENABLED=1 CC="$compiler" GOTOOLCHAIN=local
go mod download
go build -trimpath -buildmode=pie \
  -ldflags='-s -w -buildid=' \
  -o "$project_dir/out/librhineengine.so" .

echo "Built $project_dir/out/librhineengine.so"
file "$project_dir/out/librhineengine.so"
readelf -lW "$project_dir/out/librhineengine.so" | grep LOAD
sha256sum "$project_dir/out/librhineengine.so"
