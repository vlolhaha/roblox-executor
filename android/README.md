# Executor Android (không root)

> **Trạng thái (đã build):** APK đã patch + ký sẵn cho Roblox 2.750.2046:
> - `../apk/Roblox-Executor-2.750.2046.apk` (quốc tế)
> - `../apk/Roblox-Executor-VNG-2.750.2046.apk` (VNG - Roblox VN)
>
> Cài: gỡ Roblox gốc trước, bật "cài từ nguồn không xác định", cài APK này.
> Giới hạn: `offsets.hpp` + `kSigs` chưa có giá trị cho phiên bản này nên script chưa chạy được - icon Executor mở console nhưng cần offset/signature đúng mới execute được. Xem mục "Cập nhật offset & signature".

## Cách hoạt động

Trên Android không root, app này không thể inject vào process của app khác (SELinux + UID isolation chặn). Vì vậy executor Android thực chất là **APK Roblox đã patch**:

- thêm `libexecutor.so` vào APK Roblox,
- thêm `classes2.dex` chứa UI console (`ConsoleActivity`),
- ký lại bằng key riêng và cài như app thường.

Vì chạy **cùng process** với game, executor đọc thẳng Luau state của Roblox - không cần root, không cần inject. Delta / DeltaX / Fluxus đều đi theo hướng này.

## Thành phần

```text
android/
├─ native/                 # thư viện C++ arm64 chạy trong process Roblox
│  ├─ executor.cpp         # resolve hàm Luau, lấy state, chạy script, JNI
│  ├─ offsets.hpp          # offset theo phiên bản Roblox  <-- cần cập nhật
│  └─ CMakeLists.txt
├─ java/.../ConsoleActivity.java   # UI: editor + log
└─ patch/patch.py          # pipeline ghép executor vào APK
```

## Chuẩn bị

- Android SDK + NDK, JDK, `apktool`, `zipalign`, `apksigner`
- APK Roblox (base). Nếu là split APK: merge trước (ví dụ APKEditor `m`)
- keystore riêng:

```bash
keytool -genkeypair -keystore executor.jks -alias executor \
  -keyalg RSA -keysize 2048 -validity 10000 -storepass matkhau -keypass matkhau
```

## Build

### 1. Native lib

```bash
cd roblox-executor/android/native
cmake -B build \
  -DCMAKE_TOOLCHAIN_FILE=$ANDROID_NDK/build/cmake/android.toolchain.cmake \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26
cmake --build build
```

### 2. UI dex

```bash
cd roblox-executor/android
javac --release 8 -cp $ANDROID_HOME/platforms/android-34/android.jar \
  -d classes java/com/roblox/client/executor/ConsoleActivity.java
d8 --lib $ANDROID_HOME/platforms/android-34/android.jar --release \
  --output . classes/com/roblox/client/executor/ConsoleActivity.class
mv classes.dex classes2.dex
```

### 3. Ghép vào APK

```bash
python3 patch/patch.py --apk Roblox.apk --lib native/build/libexecutor.so \
  --dex classes2.dex --keystore executor.jks --ks-pass matkhau \
  --out RobloxExecutor.apk
adb install -r RobloxExecutor.apk
```

Trong app có 2 icon: Roblox và **Executor**. Mở game trước, rồi mở Executor để gõ script.

## API trong script

| Hàm | Mô tả |
|-----|-------|
| `print(...)` | in ra console UI + print gốc của Roblox |
| `getgenv()` | bảng globals chia sẻ giữa các script |
| `request({ url, method, headers, body })` | HTTP qua Java `HttpBridge`, trả `{ status, ok, body }` |
| `http_get(url)` | GET nhanh, trả body |
| `loadstring(src)` | compile + trả function; nếu `src` bắt đầu bằng `http(s)://` thì tải script từ URL trước |

Script lưu trong thư mục `Executor/scripts`, auto-exec trong `Executor/autoexec` (xem `ScriptStore.java`).

## Full cú pháp Luau

Executor là full Luau vì dùng chính VM của Roblox. Có 2 cách để có compiler cho `loadstring` và console:

1. **Mặc định:** resolve `luau_compile` trong `libroblox.so` - đúng phiên bản, full cú pháp (thêm signature vào `kSigs`).
2. **Tuỳ chọn:** đặt mã nguồn Luau khớp phiên bản vào `roblox-executor/third_party/luau` rồi build lại.

## Cập nhật offset & signature

Roblox cập nhật thường xuyên, các bảng sau cần điền lại:

- `native/offsets.hpp`: `dataModel`, `findService`, `scriptContextState`, `identity` (tính từ base `libroblox.so`).
- `native/executor.cpp`: bảng `kSigs` (pattern định dạng IDA, ví dụ `"48 8B ?? E8"`).

Cách dò tương tự bản Windows (xem `../README.md`), nhưng dùng IDA/Ghidra trên `libroblox.so` bản arm64.

## Bản quốc tế và VNG

Pipeline giống nhau cho **mọi bản Roblox** (quốc tế, VNG, ...): `patch.py` chỉ cần APK đúng.

- Class UI của executor dùng tên đầy đủ `com.roblox.client.executor.ConsoleActivity` nằm trong dex riêng của mình, **không phụ thuộc package của Roblox** - bản VNG có package khác bản quốc tế vẫn patch được.
- Bản VNG thường chậm phiên bản hơn bản quốc tế, nên offset/signature phải khớp đúng bản đang patch. Nếu 2 bản khác phiên bản: build `libexecutor.so` riêng cho từng bản (điền `offsets.hpp` + `kSigs` tương ứng rồi build 2 lần).
- Muốn phân biệt icon: `--label "Executor VNG"` / `--label "Executor Intl"`.
- Phải **gỡ Roblox gốc trước khi cài bản patch** (khác chữ ký). Gỡ app sẽ mất dữ liệu đăng nhập - cần đăng nhập lại.
- Nếu APK chỉ có `armeabi-v7a`: build lib với `-DANDROID_ABI=armeabi-v7a` và chạy patch với `--abi armeabi-v7a`.

## Ghi chú

- Code này chưa test trên thiết bị thật; phần native đã được compile-check.
- Nếu Roblox đổi tên thư viện, sửa `"libroblox.so"` trong `executor.cpp`.
- `identity = 7` (RobloxScript) cần offset đúng, sai sẽ bị "not allowed".
- Script chạy trên thread UI của app, một số API cần scheduler của Roblox.
- Roblox có thể kiểm tra chữ ký APK ở một số tính năng; nếu bị chặn, thử bản Roblox cũ hơn hoặc bản VNG.
