#!/usr/bin/env bash
set -euo pipefail

# Closest open-source equivalent to the APK's Go/Android libgojni.so build.
engine_dir="$(cd "$(dirname "$0")" && pwd)"
project_dir="$(dirname "$engine_dir")"
: "${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK directory}"
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to Android NDK r28b}"
if [[ "$(go version)" != *"go1.21."* ]]; then
  echo "Use Go 1.21.x for Xray-core v1.8.4 (current: $(go version))" >&2
  exit 1
fi

export GOTOOLCHAIN=local
export PATH="$(go env GOPATH)/bin:$PATH"
mkdir -p "$project_dir/out"
cd "$engine_dir"
go install golang.org/x/mobile/cmd/gomobile@v0.0.0-20230301163155-e0f57694e12c
gomobile init
gomobile bind -target=android/arm64 -androidapi 24 \
  -o "$project_dir/out/rhine-engine.aar" ./bridge

echo "Built $project_dir/out/rhine-engine.aar"
unzip -l "$project_dir/out/rhine-engine.aar" | grep -E 'classes.jar|libgojni.so'
sha256sum "$project_dir/out/rhine-engine.aar"
