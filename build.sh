#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
VERSION="1.0.0"

export ANDROID_HOME="${ANDROID_HOME:-/root/work/android-sdk}"
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-$ANDROID_HOME}"

# 本机默认的 Java 21 目录只有运行时而没有 javac，Gradle 工具链会报缺少 JAVA_COMPILER。
if [ -z "${JAVA_HOME:-}" ] || [ ! -x "$JAVA_HOME/bin/javac" ]; then
    export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-arm64
fi

GRADLE_BIN="${GRADLE_BIN:-/root/work/gradle-9.9.0/bin/gradle}"
"$GRADLE_BIN" -p "$ROOT" :assembleRelease --no-daemon

APK="$ROOT/build/outputs/apk/release/islandhook-release.apk"
mkdir -p "$ROOT/out"
cp -f "$APK" "$ROOT/out/superisland-tool-$VERSION.apk"
echo "built: $ROOT/out/superisland-tool-$VERSION.apk"
sha256sum "$ROOT/out/superisland-tool-$VERSION.apk"
ls -lh "$ROOT/out/superisland-tool-$VERSION.apk"
