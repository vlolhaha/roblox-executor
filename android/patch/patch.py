#!/usr/bin/env python3
"""patch.py - ghép executor vào APK Roblox.

Quy trình:
  1. apktool decode APK Roblox
  2. sửa AndroidManifest.xml: thêm ConsoleActivity + extractNativeLibs
  3. thêm libexecutor.so (arm64-v8a)
  4. apktool build
  5. thêm classes2.dex (UI)
  6. zipalign + apksigner

Ví dụ:
  python3 patch.py --apk Roblox.apk --lib build/libexecutor.so \
      --dex classes2.dex --keystore executor.jks --ks-pass matkhau
"""
import argparse
import os
import re
import shutil
import subprocess
import sys
import zipfile

ACTIVITY = "com.roblox.client.executor.ConsoleActivity"


def run(*cmd):
    print("+", " ".join(cmd))
    subprocess.check_call(cmd)


def next_dex_name(apk_path):
    with zipfile.ZipFile(apk_path) as z:
        names = set(z.namelist())
    i = 2
    while f"classes{i}.dex" in names:
        i += 1
    return f"classes{i}.dex"


def patch_manifest(path, label):
    text = open(path, encoding="utf-8").read()

    # thêm icon Executor thứ hai (cùng app, cùng process với Roblox)
    if ACTIVITY not in text:
        activity = (
            f'<activity android:name="{ACTIVITY}" android:exported="true" '
            f'android:label="{label}" '
            'android:theme="@android:style/Theme.NoTitleBar">'
            "<intent-filter>"
            '<action android:name="android.intent.action.MAIN" />'
            '<category android:name="android.intent.category.LAUNCHER" />'
            "</intent-filter>"
            "</activity>"
        )
        text = text.replace("</application>", activity + "</application>", 1)

    # để Android extract .so ra disk -> System.loadLibrary luôn chạy
    if "android:extractNativeLibs" in text:
        text = re.sub(r'android:extractNativeLibs="[^"]*"',
                      'android:extractNativeLibs="true"', text)
    else:
        text = re.sub(r"<application\b",
                      '<application android:extractNativeLibs="true"', text, count=1)

    # cho phép ghi script vào thư mục Executor ở bộ nhớ ngoài (Android 11+)
    if "MANAGE_EXTERNAL_STORAGE" not in text:
        text = text.replace(
            "</manifest>",
            '<uses-permission android:name="android.permission.MANAGE_EXTERNAL_STORAGE"/>'
            "</manifest>", 1)

    # menu nổi (overlay) + service của executor
    if "SYSTEM_ALERT_WINDOW" not in text:
        text = text.replace(
            "</manifest>",
            '<uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW"/>'
            "</manifest>", 1)
    if "OverlayService" not in text:
        text = text.replace(
            "</application>",
            '<service android:name="com.roblox.client.executor.OverlayService" '
            'android:exported="false" /></application>', 1)

    # provider tự khởi động -> gắn menu vào Activity Roblox (kiểu Delta)
    m = re.search(r'package="([^"]+)"', text)
    pkg = m.group(1) if m else "com.roblox.client"
    if "ExecutorInitProvider" not in text:
        text = text.replace(
            "</application>",
            '<provider android:name="com.roblox.client.executor.ExecutorInitProvider" '
            f'android:authorities="{pkg}.executor.init" android:exported="false" '
            'android:initOrder="1000" /></application>', 1)

    open(path, "w", encoding="utf-8").write(text)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--apk", required=True, help="APK Roblox gốc (đã merge split)")
    ap.add_argument("--lib", required=True, help="libexecutor.so (đúng ABI)")
    ap.add_argument("--dex", required=True, help="classes2.dex chứa ConsoleActivity")
    ap.add_argument("--keystore", required=True, help="file .jks")
    ap.add_argument("--ks-pass", required=True)
    ap.add_argument("--key-alias", default="executor")
    ap.add_argument("--abi", default="arm64-v8a", help="ABI của lib (mặc định arm64-v8a)")
    ap.add_argument("--label", default="Executor", help="tên icon Executor")
    ap.add_argument("--out", default="RobloxExecutor.apk")
    ap.add_argument("--apktool", default="apktool")
    ap.add_argument("--zipalign", default="zipalign")
    ap.add_argument("--apksigner", default="apksigner")
    args = ap.parse_args()

    work = "work"
    decoded = os.path.join(work, "decoded")
    if os.path.exists(decoded):
        shutil.rmtree(decoded)
    os.makedirs(work, exist_ok=True)

    run(args.apktool, "d", "-f", "-o", decoded, args.apk)

    patch_manifest(os.path.join(decoded, "AndroidManifest.xml"), args.label)

    # APK quốc tế hay VNG đều OK: chọn đúng thư mục ABI có sẵn trong APK
    libroot = os.path.join(decoded, "lib")
    abis = sorted(os.listdir(libroot)) if os.path.isdir(libroot) else []
    if args.abi not in abis:
        sys.exit(f"APK không có ABI {args.abi}. ABI có sẵn: {', '.join(abis) or 'không có'}")
    shutil.copy(args.lib, os.path.join(libroot, args.abi, "libexecutor.so"))

    unsigned = os.path.join(work, "unsigned.apk")
    run(args.apktool, "b", decoded, "-o", unsigned)

    dexname = next_dex_name(unsigned)
    with zipfile.ZipFile(unsigned, "a") as z:
        z.write(args.dex, dexname)
    print("+ thêm", dexname)

    aligned = os.path.join(work, "aligned.apk")
    run(args.zipalign, "-f", "-p", "4", unsigned, aligned)
    run(args.apksigner, "sign",
        "--ks", args.keystore,
        "--ks-pass", f"pass:{args.ks_pass}",
        "--key-pass", f"pass:{args.ks_pass}",
        "--ks-key-alias", args.key_alias,
        "--out", args.out,
        aligned)

    print("xong:", args.out)


if __name__ == "__main__":
    sys.exit(main())
