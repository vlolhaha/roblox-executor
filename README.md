# ASYNCTAS - Roblox Executor

by [@hhquan888](https://github.com/hhquan888) - executor cho Roblox: Windows x64 (inject DLL) và Android arm64 (APK patch, không root).

Executor tự build cho Roblox Player: inject một DLL vào Roblox, mở console ngoài game và chạy script Luau với API executor cơ bản.

> **Quan trọng:** phần phụ thuộc phiên bản Roblox (offset + signature) phải cập nhật sau mỗi lần Roblox update. Các bảng đó để trống sẵn - executor vẫn build và chạy, console sẽ báo thiếu gì. Mọi phần còn lại đã hoàn chỉnh.

## Tính năng

- Inject vào `RobloxPlayerBeta.exe` bằng injector riêng.
- Console ngoài game: gõ script trực tiếp, `exec <file>`, `clear`, `exit`.
- API cho script: `print`, `warn`, `getgenv`, `request`, `http_get`, `loadstring`.
- HTTP qua WinHTTP (HTTPS, proxy hệ thống).

## Cấu trúc

```text
roblox-executor/
├─ injector/injector.cpp   # tìm Roblox + inject DLL
├─ executor/
│  ├─ executor.cpp         # DLL: console, lấy Luau state, chạy script
│  ├─ api.cpp              # API cho script: request, http_get, loadstring...
│  ├─ luau.cpp             # resolve hàm Luau C API bằng signature
│  ├─ luau.hpp
│  ├─ memory.hpp           # đọc/ghi bộ nhớ, quét pattern
│  ├─ offsets.hpp          # offset theo phiên bản Roblox  <-- cần cập nhật
│  └─ CMakeLists.txt
├─ scripts/example.lua
└─ CMakeLists.txt
```

## Yêu cầu

- Windows 10/11 x64, Roblox Player đang mở.
- Visual Studio 2022 (MSVC) hoặc MinGW-w64, CMake ≥ 3.20.

## Build

```bat
cmake -B build -A x64
cmake --build build --config Release
```

Kết quả: `build/injector/Release/injector.exe` và `build/executor/Release/executor.dll`.

## Chạy

1. Mở Roblox trước.
2. `injector.exe <đường dẫn executor.dll>` (chạy as admin nếu Roblox chạy quyền cao).
3. Console "Roblox Executor" xuất hiện trong Roblox.

## API trong script

| Hàm | Mô tả |
|-----|-------|
| `print(...)` | in ra console + print gốc của Roblox |
| `warn(...)` | in cảnh báo ra console |
| `getgenv()` | bảng globals chia sẻ giữa các script |
| `request({ url, method, headers, body })` | HTTP request, trả `{ status, ok, body }` |
| `http_get(url)` | GET nhanh, trả body |
| `loadstring(src)` | compile + trả function (cần Luau compiler) |

Ví dụ: `scripts/example.lua`.

## Cập nhật offset & signature

`executor/offsets.hpp`:

| Field | Ý nghĩa |
|-------|---------|
| `dataModel` | RVA nơi chứa con trỏ `DataModel*` trong module |
| `findService` | RVA hàm `DataModel::FindService(const char*)` |
| `scriptContextState` | offset trong `ScriptContext` trỏ tới `lua_State*` |
| `identity` | offset `identity` trong `lua_State` (extra space) |

`executor/luau.cpp` - bảng `kSigs`: điền pattern cho từng hàm C API Luau (định dạng IDA, ví dụ `"48 8B ?? E8"`).

Cách dò tóm tắt: attach `RobloxPlayerBeta.exe` bằng x64dbg, tìm string `"ScriptContext"`, đặt breakpoint đoạn code truy cập service, rồi lần ngược ra con trỏ `DataModel` / `lua_State`. Hàm Luau thường được dò bằng pattern matching từ các hàm gọi nhau nội bộ (Roblox không publish symbol). Nếu có sẵn offset cho phiên bản đang dùng từ executor open-source khác, chỉ cần điền số tương ứng.

## loadstring (tuỳ chọn)

Đặt mã nguồn Luau khớp phiên bản Roblox vào `third_party/luau` (https://github.com/luau-lang/luau) rồi build lại. Bytecode version của Luau phải khớp VM trong Roblox, nếu không `luau_load` sẽ báo lỗi.

## Ghi chú kỹ thuật

- Script chạy trên thread riêng của DLL nhưng dùng chung global state với game.
- Identity 7 (RobloxScript) mới gọi được đa số API game; offset `identity` sai sẽ bị "not allowed".
- Roblox update thường xuyên nên offset/signature cũ sẽ hỏng ngay sau update.
