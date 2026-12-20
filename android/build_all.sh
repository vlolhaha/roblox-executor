#!/usr/bin/env bash
# build_all.sh - build lib + dex + patch APK trong 1 lệnh.
# Dùng: ./build_all.sh <Roblox.apk> [nhãn icon]
# Cần: ANDROID_NDK, ANDROID_HOME, apktool (zipalign/apksigner/d8 lấy từ build-tools)
set -euo pipefail

APK="${1:?cách dùng: $0 <Roblox.apk> [nhãn]}"
LABEL="${2:-Executor}"

if [ -z "${ANDROID_NDK:-}" ] || [ ! -d "${ANDROID_NDK}" ]; then
  echo "thiếu ANDROID_NDK" >&2
  exit 1
fi
if [ -z "${ANDROID_HOME:-}" ] || [ ! -d "${ANDROID_HOME}" ]; then
  echo "thiếu ANDROID_HOME" >&2
  exit 1
fi

DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$DIR"

ANDROID_JAR="$(ls "$ANDROID_HOME"/platforms/android-*/android.jar | sort -V | tail -1)"
BT="$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)"
ZIPALIGN="$(command -v zipalign || echo "$BT/zipalign")"
APKSIGNER="$(command -v apksigner || echo "$BT/apksigner")"
D8="$(command -v d8 || echo "$BT/d8")"

# 1) native lib
cmake -B native/build \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 >/dev/null
cmake --build native/build -j

# 2) UI dex
rm -rf classes classes.dex classes2.dex
javac --release 8 -cp "$ANDROID_JAR" -d classes \
  java/com/roblox/client/executor/ConsoleActivity.java
"$D8" --lib "$ANDROID_JAR" --release --output . \
  classes/com/roblox/client/executor/ConsoleActivity.class
mv classes.dex classes2.dex

# 3) keystore (tạo nếu chưa có)
KS=executor.jks
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -alias executor -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass matkhau -keypass matkhau \
    -dname "CN=Executor" >/dev/null
fi

# 4) patch + ký
python3 patch/patch.py --apk "$APK" --lib native/build/libexecutor.so \
  --dex classes2.dex --keystore "$KS" --ks-pass matkhau \
  --label "$LABEL" --out "RobloxExecutor-${LABEL}.apk" \
  --zipalign "$ZIPALIGN" --apksigner "$APKSIGNER"

echo "xong: RobloxExecutor-${LABEL}.apk"
