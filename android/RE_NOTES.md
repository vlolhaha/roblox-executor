# Ghi chú Reverse Engineering - Roblox Android 2.750.2046 (arm64)

Binary: `libroblox.so` (112MB), lấy từ APK Roblox. VNG và quốc tế **giống hệt nhau**
(cùng SHA-256: `5249f241...44bf28`) nên một bộ offset dùng cho cả hai.

## Công cụ

`/tmp/re/rbx_re.py` (máy dev Railway):
- `refs <addr>` / `taint <addr>` - tìm code tham chiếu tới địa chỉ dữ liệu
- `callers <addr>` - tìm lệnh BL gọi tới hàm
- `func <addr>` - đầu hàm chứa địa chỉ + callers
- `dis <addr> [n]` - disassemble

Khác: apktool 3.0.3 (`/opt/tools/apktool_3.0.3.jar`), aapt2/objdump arm64.

## Hàm Luau C API đã xác định (pattern đã nhúng vào `native/executor.cpp`)

| Hàm | Địa chỉ | Pattern trong kSigs |
|-----|---------|---------------------|
| `lua_newthread` | 0x2353b34 | có |
| `lua_settop` | 0x2276d68 | có |
| `lua_gettop` | 0x235d984 | có |
| `lua_pcall` | 0x23bef10 | có |
| `lua_tolstring` | 0x235c754 | có |
| `luau_load` | 0x2356308 | có (chữ ký `(L, chunkname, data, size, env)`, closure tag 7 ở top) |

Các hàm lapi khác đã xác định + pattern duy nhất trong `kSigs`:
`lua_pushnil` 0x2278700, `lua_pushnumber` 0x22781ec, `lua_pushboolean` 0x235ec88,
`lua_pushlstring` 0x2276b88, `lua_pushstring` 0x2277fb4, `lua_pushcclosure` 0x2277348,
`lua_type` 0x2276cfc, `lua_tonumber` 0x23ba8b8, `lua_toboolean` 0x235dbdc,
`lua_rawgeti` 0x2359214, `lua_getfield` 0x2276ff8, `lua_setfield` 0x22761f8,
`lua_createtable` 0x2276e10, `lua_next` 0x23c0bbc, `lua_error` 0x31b8140,
`lua_remove` 0x2276f64, `lua_insert` 0x23f4b6c.

Lưu ý: `lua_pushcclosure` thực ra là biến thể 5 tham số `lua_pushcclosurek(L, fn, debugname, nup, cont)`
- gọi thiếu tham số sẽ dùng rác trong x3/x4. Code đã gọi đủ 5.
Anchor phụ: `luaV_gettable` 0x2277140, `luaV_settable` 0x22762e4, `luaS_newlstr` 0x227595c,
`luaH_getnum` 0x2280ba8, `luaH_next` 0x23c0cac, `lua_rawget` 0x2276c50, `lua_settable` 0x2276ed8.

Hàm phụ trợ đã nhận diện (chưa có pattern):
- `luaE_newthread` @0x2353c04, `luaD_pcall` @0x23575bc, `luaD_seterrorobj` @0x23f5c34
- `luaG_typeerror` @0x26de94c, `index2addr` @0x31b9614, `luaF_close` @0x23b9fe8
- Bytecode reader @0x31bd27c (chứa string version mismatch), gọi từ 0x31bc784 và 0x31bcd04

## Bảng global base library @0x66ae070 (name -> C function)

print=0x419ecc8, tick=0x23c76d0, time=0x419ef18, elapsedTime/ElapsedTime=0x419e8e4,
wait/Wait=0x2607748, delay/Delay=0x419e6f8, spawn/Spawn=0x23ffe48,
printidentity=0x419ed18, loadstring=0x419e910, settings=0x23c7a3c, UserSettings=0x23c248c,
PluginManager=0x419ebe8, warn=0x269b3e0, require=0x235efa4, stats/Stats=0x419edbc,
version/Version=0x419ef88, collectgarbage=0x419e478, getfenv=0x419f014, setfenv=0x419f1ac

## Mạch loadstring @0x419e910

Bên trong: dựng std::string source -> gọi `0x22b6fa0` (nghi compiler, trả bytecode qua
hidden sret x8) -> gọi `0x2355d5c` (nghi loader: L, bytecode, chunkname, env...) ->
`0x2356308` (lõi load). `0x22b6fa0` được gọi từ nhiều nơi (0x2351ac0, 0x2352e50,
0x4196ed8...) và `0x2355d5c` từ cả vùng ScriptContext lẫn Luau core (0x2355670) -
phù hợp với cặp compiler/loader trung tâm.

## Layout `lua_State` (đã đối chiếu với code thật)

```
global=24  base=32  stack_last=40  ci=48  top=56  stack=64
end_ci=72  base_ci=80  gt=104  openupval=112  nCcalls=120
baseCcalls=122  stacksize=128  size_ci=132  sizeof=136
```

## ScriptContext

- typeinfo @0x6648a18, **vtable @0x6649078** (79 entry), ctor @0x226f1a0, dtor @0x41637bc, size 0x1550
- Không có `lua_State*` thô: con trỏ bị MÃ HOÁ trong VM slot:
  - `A = SC+0x180` (hàm 0x235344c trả x+0x180; 0x2275b78 trả A-0x180)
  - `slot = A+0xE0+0x320*i` (i=0/1, chọn qua 0x232186c)
  - `key = (uint32)(slot+0x210)`; `lo=[slot+0x210]`, `hi=[slot+0x214]`
  - `L = ((hi-key)<<32) | (lo-key)` (encoder 0x2273ed4, decoder 0x4164bc4)
  - Offset tuyệt đối: SC+0x470 (slot 0), SC+0x790 (slot 1)
- Đã verify từng mắt xích bằng disassembly. Vị trí VM slot chọn slot nào (0/1) phụ thuộc runtime.

## Định dạng relocation APS2 (quan trọng)

`.rela.dyn` dùng Android packed relocations (`APS2`). Lưu ý: **addend được lưu dạng delta cộng dồn**
(cộng dồn theo thứ tự relocation mới ra địa chỉ đích thật) - khác với một số tài liệu mô tả.
Group flags là bitmask: 1=grouped info, 2=grouped offset delta, 4=grouped addend, 8=has addend.
Decoder: `android/tools/rbx_re.py` (xem lệnh `taint`, `refs`...) và script APS2 đã dùng trong phiên.

## Identity - câu hỏi mở

Bằng chứng cho thấy identity **không** nằm trực tiếp trong `lua_State` (136 byte đã map đủ):
- `luaE_newthread` không copy identity khi tạo thread
- Có RTTI `RobloxExtraSpace` / `RobloxExtraSpace::Shared`
- Có thể ở `RobloxExtraSpace` hoặc TLS security context
- String neo: `Current identity is %d` @0x5f5834 (hàm 0x419ed18 đọc identity từ object), `Execute script in new thread, name: %s, identity: %u` @0x3b8ee2 (không có ref trực tiếp)

### Security object
- Printidentity @0x419ed18: `O = 0x2363880(L)`; identity = `[O]`; `[O+24] = L`; `[O+48] = 0x4162d48`.
- `0x4162d48(x19, L)`: đọc `[L+96]` -> object, mask = `[obj+64]`; gọi `0x227fcb8(L)`; AND các mask.
  => `[L+96]` là object bảo mật chứa capability bitmask. Giả thuyết: identity nằm trong `[L+96] + offset`
  (bản Windows cũ từng thấy `userdata + 0x30`).
- Chuỗi factory `0x2363880` -> `0x2207c30` -> `0x29d8d40` có dấu hiệu thread-local/singleton.

### Đã loại trừ (kết quả âm tính)
- Offset `0xb8` không phải state: không chỗ nào chảy vào `x0` của hàm Luau.
- `[L+96][0]` không phải identity trực tiếp: không có mẫu `ldr xD,[L+96]; ldr wE,[xD]; cmp wE,#hằng`.
- `[L+96]` là object tạo lazy (`0x26b14c8`: nếu null thì new 0x200 byte, lưu vào `[ctx+96]`),
  có count ở `[obj]`, array entry từ `+0x1c` (`0x21f7b18`), tra nhị phân theo id (`0x20afc30`).
- `coroutine.create` @0x415ac28: `luaL_checktype(L,1,LUA_TFUNCTION)` rồi `lua_newthread` + `lua_xmove` -
  không set identity cho thread mới.

### Identity - kết quả chốt
- Factory `0x2363880(L)` trả context TLS (arena); `[O]` = identity hiện hành, `[O+8]` = asset id.
  `printidentity` @0x419ed18 đọc đúng `[O]` -> executor elevate/restore `[O]` quanh mỗi script
  (`identityFactory` trong offsets.hpp = 0x2363880).
- `SecurityIdentity` = 24 byte `{int id, pad, ptr, ptr2}`:
  ctor `0x2353f24(obj, ptr, id)` ghi id ở `[obj]` (verify bằng disasm),
  ctor `0x30e7614(obj, id, ptr)`, tra bảng tên @0x656c180 / mask @0x822b48 (giới hạn id <= 14).
- `[L+96] + 0x78` là SecurityIdentity gốc của thread (độ tin cậy trung bình - 8 chỗ truy cập
  `[x+96]` rồi `+0x78` toàn binary; `securityObject`/`identityInSecurity` trong offsets.hpp).
- Bảng tên identity: 0 Anonymous, 1 LocalGUI, 2 GameScript, 3 ElevatedGameScript, 4 CommandBar,
  5 StudioPlugin, 6 ElevatedStudioPlugin, 7 COM, 8 WebService, 9 Replicator, 10 Assistant,
  11 OpenCloudSession, 12 TestingGameScript, 13 UndoStack, 14 PlayerScript.

### Bytecode version (quan trọng cho loadstring)
- VM Roblox chấp nhận bytecode version `[3..14]` hoặc `100` (hằng số ngay trong undump:
  `cmp w8,#0x64`; `sub w8,w8,#3; cmp w8,#0xc`).
- Luau mới nhất: `LBC_VERSION_MIN=3, MAX=14, TARGET=14, CLASSES=100` - khớp chính xác.
  => bundle official Luau compiler (third_party/luau, gitignore) và build là chạy được.

### Hướng dự phòng đã code
- `native/hook.cpp`: inline hook arm64 (16 byte đầu hàm, trampoline R-X).
- `native/executor.cpp`: nếu thiếu offset ScriptContext, gắn hook `lua_pcall` (0x23bef10) để bắt `lua_State*` từ game thread.
- Compile-check bằng NDK: OK; asm handler đã kiểm tra bằng objdump (adr/str/ldr/br đúng).

### Kết quả test hook (quan trọng)
- Test logic hook bằng qemu-aarch64 (cross-compile gcc-aarch64-linux-gnu): **HOOK_OK** -
  handler bắt đúng x0, trampoline chạy đúng prologue, hàm gốc trả đúng kết quả.
- Trên máy thật: crash khi hook chạy -> Android chặn thi hành code đã sửa trong `libroblox.so`
  (execmod / W^X), không phải bug hook. => KHÔNG dùng inline hook text; đã bỏ khỏi executor.
- Hướng còn lại: tìm offset `dataModel`/`findService` để lấy state qua ScriptContext (không sửa code Roblox).

## loadstring nội bộ / bytecode auth (2.750.2046)

- `0x419e910`: C closure `loadstring()` của Roblox. Prologue:
  `sub sp,sp,#0x1a0`, `adrp x23,0x69e6000; ldr x23,[x23,#2216]` (con trỏ stack canary),
  `stur *x23, [x29,#-8]` với `x29=sp+0x160`.
- `0x419e93c`: `2363880(L)` lấy identity object; `w0 bit3` báo lỗi
  `"loadstring() is not available in RobloxScript context."` @`0x33d008`.
- `0x419ea54`: capability check `2207c3c(identityObj, 0x20000, "call", "loadstring")`,
  báo `"loadstring() is not available."` @`0x3b7040`.
- **`0x419ea70`**: thân sau mọi check. Đây là đường thực thi chính:
  1. `235c71c(L, 1, &len)` = `luaL_checklstring` -> `x22 = src`, `[sp+8] = len`
  2. `23cf730(L, 2, src, 0)` = `lua_pushlstring`
  3. `23551f0(L, -10001, 0)` -> chunkname/env
  4. `1d71fe8(sp+0x10, src, len)` + `22b6fa0` = **compiler nội bộ Roblox**
     (xuất std::string bytecode tại `sp+0xb0`)
  5. `2355d5c(L, sp+0xb0, ..., 0, 0)` = `lua_load` có check magic
     `0xe009325b4a107a52` (`\x50\x1a\x0a...`) + bytecode auth
  6. `23557ec` + `2358a80(L, -1, ...)` = gán identity lên closure, trả 1 giá trị
  7. `419eb4c`: so sánh `[x29-8]` với `*x23`, epilogue khôi phục x19/x20/x21/x22/x23/x28/x29/x30 rồi `ret`.
- Bytecode do chính compiler Roblox sinh ra nên luôn khớp auth; không cần signing key.
- `native/roblox_body.S` dựng frame y hệt `0x419e910` (canary + epilogue slots),
  đặt `x19=L`, `x20=23557d0(L)`, `x23=canaryPtr`, `x29=sp+0x160`, rồi `br` tới
  `0x419ea70`. Không sửa một byte nào của `libroblox.so` (data-only, không W^X).
- `native/executor.cpp`: `resolve()` tìm `0x419ea70` bằng pattern 4 lệnh đầu
  (`E2 23 00 91 E0 03 13 AA 21 00 80 52 28 F7 86 97`) và canaryPtr tại
  `base + 0x69e6000 + 2216`; `robloxCompileLoad()` đẩy source vào stack index 1
  rồi gọi stub; `executeScript` + `api_loadstring` dùng đường này trước,
  `compileSource` + `luau_load` chỉ là dự phòng.
- `0x2356308` (`kSigs["luau_load"]`) là `lua_load` nhận **bytecode**, không tự compile
  source. `0x2355d5c` cũng là `lua_load` (có check magic/auth); không gọi trực tiếp
  với source thô.

## Việc còn lại

1. Test trên máy thật: log `loadstringBody=... canaryPtr=...`, thử `print("hello")`
2. Nếu `canaryPtr` lệch trên bản VNG/Intl, kiểm tra pattern APS2 tại `0x69e6a08`
3. Cập nhật pattern `0x419ea70` khi Roblox đổi bản
