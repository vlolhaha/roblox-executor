#pragma once
#include <cstdint>

// ============================================================
//  OFFSET PHỤ THUỘC PHIÊN BẢN ROBLOX ANDROID (arm64)
//  Giá trị tính từ base của libroblox.so.
//  Field chưa xác định = 0.
// ============================================================
struct VersionOffsets {
    uintptr_t dataModel;          // RVA nơi chứa con trỏ DataModel* trong libroblox.so
    uintptr_t findService;        // RVA hàm DataModel::FindService(const char*)

    // Đường dẫn tới lua_State* trong ScriptContext (con trỏ bị MÃ HOÁ):
    //   A    = SC + vmContainer
    //   slot = A + vmSlotBase + vmSlotStride * i   (i = 0 hoặc 1)
    //   key  = (uint32)(slot + stateLo)
    //   lo = [slot+stateLo], hi = [slot+stateLo+4]
    //   L    = ((hi - key) << 32) | (lo - key)
    uintptr_t vmContainer;        // 0x180
    uintptr_t vmSlotBase;         // 0xE0
    uintptr_t vmSlotStride;       // 0x320
    uintptr_t stateLo;            // 0x210

    uintptr_t securityObject;     // offset tới security object trong lua_State (0x60)
    uintptr_t identityInSecurity; // offset identity (int) trong security object (0x78)
    uintptr_t identityFactory;    // RVA factory 0x2363880(L) -> context có identity tại [ctx]
    uintptr_t luaPcall;           // RVA lua_pcall (dùng để bắt lua_State)
    uintptr_t compiler;           // RVA compile source -> bytecode (chưa xác nhận chữ ký)
    uintptr_t loader;             // RVA load bytecode vào L (chưa xác nhận chữ ký)
};

inline VersionOffsets g_offsets{
    0,         // dataModel
    0,         // findService
    0x180,     // vmContainer
    0xE0,      // vmSlotBase
    0x320,     // vmSlotStride
    0x210,     // stateLo
    96,        // securityObject (0x60)
    120,       // identityInSecurity (0x78) - trung bình, xem RE_NOTES
    0x2363880, // identityFactory - đã xác định (printidentity dùng)
    0x23bef10, // luaPcall  - đã xác định (2.750.2046)
    0x22b6fa0, // compiler  - nghi vấn
    0x2355d5c, // loader    - wrapper loadstring (không phải primitive)
};
