#!/usr/bin/env bash
# rebuild_apk.sh - dựng lại APK executor từ XAPK Roblox (base + split arm64).
# Dùng: ./rebuild_apk.sh apk/Roblox-2.750.2046.xapk Executor
# Cần trước: native/build/libexecutor.so và classes2.dex (xem README).
set -euo pipefail

XAPK="${1:?cách dùng: $0 <Roblox.xapk> [nhãn]}"
XAPK="$(realpath "$XAPK")"
LABEL="${2:-Executor}"

DIR="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(dirname "$DIR")"
APKTOOL="${APKTOOL_JAR:-/opt/tools/apktool_3.0.3.jar}"
BT="${BUILD_TOOLS:-/opt/android-sdk/build-tools/34.0.0}"
WORK="${WORK:-/tmp/rbx-rebuild}"
KS="${KS:-$ROOT/apk/executor.jks}"
KS_PASS="${KS_PASS:-matkhau}"
LIB="$DIR/native/build/libexecutor.so"
DEX="$DIR/classes2.dex"
OUT="$ROOT/apk/Roblox-Executor-${LABEL}.apk"

[ -f "$LIB" ] || { echo "thiếu $LIB - build native trước"; exit 1; }
[ -f "$DEX" ] || { echo "thiếu $DEX - build dex trước"; exit 1; }

rm -rf "$WORK"
mkdir -p "$WORK"
cd "$WORK"
unzip -q "$XAPK"
BASE=$(ls com.*.apk 2>/dev/null | head -1)
SPLIT=$(ls config.arm64_v8a.apk 2>/dev/null | head -1)
[ -n "$BASE" ] || { echo "không thấy base APK trong XAPK"; exit 1; }

java -jar "$APKTOOL" d -s -f -o decoded "$BASE" >/dev/null

python3 - "$LABEL" <<'PY'
import re, sys
label = sys.argv[1]
path = 'decoded/AndroidManifest.xml'
text = open(path, encoding='utf-8').read()
text = re.sub(r' android:(requiredSplitTypes|splitTypes|isSplitRequired)="[^"]*"', '', text)
activity = ('<activity android:name="com.roblox.client.executor.ConsoleActivity" '
            f'android:exported="true" android:label="{label}" '
            'android:theme="@android:style/Theme.NoTitleBar">'
            '<intent-filter><action android:name="android.intent.action.MAIN" />'
            '<category android:name="android.intent.category.LAUNCHER" />'
            '</intent-filter></activity>')
if 'ConsoleActivity' not in text:
    text = text.replace('</application>', activity + '</application>', 1)
if 'MANAGE_EXTERNAL_STORAGE' not in text:
    text = text.replace('</manifest>',
        '<uses-permission android:name="android.permission.MANAGE_EXTERNAL_STORAGE"/></manifest>', 1)
if 'SYSTEM_ALERT_WINDOW' not in text:
    text = text.replace('</manifest>',
        '<uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW"/></manifest>', 1)
if 'OverlayService' not in text:
    text = text.replace('</application>',
        '<service android:name="com.roblox.client.executor.OverlayService" '
        'android:exported="false" /></application>', 1)
m = re.search(r'package="([^"]+)"', text)
pkg = m.group(1) if m else 'com.roblox.client'
if 'ExecutorInitProvider' not in text:
    text = text.replace('</application>',
        '<provider android:name="com.roblox.client.executor.ExecutorInitProvider" '
        f'android:authorities="{pkg}.executor.init" android:exported="false" '
        'android:initOrder="1000" /></application>', 1)
open(path, 'w', encoding='utf-8').write(text)
print('manifest OK')
PY

# native libs từ split arm64
if [ -n "$SPLIT" ]; then
  mkdir -p decoded/lib/arm64-v8a
  unzip -j -o "$SPLIT" 'lib/arm64-v8a/*' -d decoded/lib/arm64-v8a/ >/dev/null
fi

# giải phóng chỗ: base/split đã nằm trong decoded/
rm -f "$BASE" "$SPLIT"

# fix private framework resources (aapt2)
if [ -f decoded/res/values-v34/colors.xml ]; then
  sed -i 's/@android:color\//@*android:color\//g' decoded/res/values-v34/colors.xml
fi

java -Xmx4g -jar "$APKTOOL" b decoded -o patched-unsigned.apk >/dev/null

python3 - "$LIB" "$DEX" <<'PY'
import sys, zipfile
lib, dex = sys.argv[1], sys.argv[2]
apk = 'patched-unsigned.apk'
with zipfile.ZipFile(apk) as z:
    names = set(z.namelist())
i = 2
while f'classes{i}.dex' in names:
    i += 1
with zipfile.ZipFile(apk, 'a') as z:
    z.write(lib, 'lib/arm64-v8a/libexecutor.so')
    z.write(dex, f'classes{i}.dex')
print('dex:', f'classes{i}.dex')
PY

"$BT/zipalign" -f -p 4 patched-unsigned.apk aligned.apk
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --ks-key-alias executor --out "$OUT" aligned.apk

cd /tmp
rm -rf "$WORK"
echo "xong: $OUT"
