#!/usr/bin/env bash
# Compila whatsmeow (Go) como librería Android (.aar) con gomobile.
# Requisitos: Go 1.26+, Android SDK + NDK r26+ (ANDROID_HOME / ANDROID_NDK_HOME), JDK 17.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
: "${ANDROID_HOME:=$HOME/Android/Sdk}"
: "${ANDROID_NDK_HOME:=$(ls -d "$ANDROID_HOME"/ndk/* 2>/dev/null | sort -r | head -1)}"
export ANDROID_HOME ANDROID_NDK_HOME PATH="$PATH:$HOME/go/bin"

command -v gomobile >/dev/null || {
  go install golang.org/x/mobile/cmd/gomobile@latest
  go install golang.org/x/mobile/cmd/gobind@latest
  gomobile init
}

cd "$ROOT/waclient-go-wrapper"
go mod tidy
gomobile bind -target=android/arm64,android/arm,android/amd64 -androidapi 26 -javapkg com.replyai \
  -o "$ROOT/features/waclient/libs/wabridge.aar" ./wabridge
echo "OK -> features/waclient/libs/wabridge.aar"
