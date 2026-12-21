#!/usr/bin/env bash
# smali_patch.sh - patch smali Roblox: gọi MenuBootstrap.attach() trong onCreate
# của MainGameActivity và ActivityNativeMain (giống Delta gọi Loader.startLib).
# Dùng: ./smali_patch.sh <Roblox.xapk> <out_dir>
# Kết quả: <out_dir>/base_patched.apk - dùng với PATCHED_BASE=... ./rebuild_apk.sh
# Cần: baksmali, smali (gói smali của Debian), python3, unzip
set -euo pipefail

XAPK="$(realpath "${1:?cách dùng: $0 <Roblox.xapk> <out_dir>}")"
OUT="${2:?}"
WORK="$OUT/smali"
mkdir -p "$OUT" "$WORK"
cd "$WORK"

rm -f ./*.apk ./*.dex
unzip -o -q "$XAPK" 'com.*.apk'
BASE=$(ls com.*.apk | head -1)
unzip -o -q "$BASE" classes.dex

rm -rf out && baksmali d classes.dex -o out

python3 - <<'PY'
files = [
    'out/com/roblox/client/startup/MainGameActivity.smali',
    'out/com/roblox/client/ActivityNativeMain.smali',
]
call = [
    '    move-object/from16 v0, p0',
    '    invoke-static {v0}, Lcom/roblox/client/executor/MenuBootstrap;->attach(Landroid/app/Activity;)V',
    '',
]
for path in files:
    lines = open(path).read().split('\n')
    out = []
    inside = inserted = False
    for line in lines:
        out.append(line)
        if line.startswith('.method public final onCreate(Landroid/os/Bundle;)V'):
            inside = True
            inserted = False
            continue
        if inside and not inserted and line.strip().startswith('.registers'):
            out.extend(call)
            inserted = True
        if inside and line.startswith('.end method'):
            inside = False
    open(path, 'w').write('\n'.join(out))
    print(path, 'OK' if inserted else 'FAIL')
PY

smali a out -o classes_patched.dex

python3 - "$BASE" "$OUT/base_patched.apk" <<'PY'
import sys, zipfile
src, dst = sys.argv[1], sys.argv[2]
patched = open('classes_patched.dex', 'rb').read()
with zipfile.ZipFile(src) as zin, zipfile.ZipFile(dst, 'w') as zout:
    for item in zin.infolist():
        data = zin.read(item)
        if item.filename == 'classes.dex':
            data = patched
        zout.writestr(item, data)
print('xong:', dst)
PY
