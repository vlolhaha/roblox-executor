#pragma once
#include <cstdint>

// ============================================================
//  OFFSET PHỤ THUỘC PHIÊN BẢN ROBLOX
//  Roblox cập nhật -> các số này đổi. Xem README mục
//  "Cập nhật offset & signature".
//  0 = chưa cấu hình; executor sẽ báo thiếu ra console.
// ============================================================
struct VersionOffsets {
    uintptr_t dataModel;          // RVA nơi chứa con trỏ DataModel* trong module
    uintptr_t findService;        // RVA hàm DataModel::FindService(const char*)
    uintptr_t scriptContextState; // offset trong ScriptContext -> lua_State*
    uintptr_t identity;           // offset "identity" trong lua_State (extra space)
};

// Ví dụ ĐỊNH DẠNG (số minh hoạ, KHÔNG dùng được):
//   dataModel = 0x08A1C3D0; findService = 0x1E2F40;
//   scriptContextState = 0x168; identity = 0x48;
inline VersionOffsets g_offsets{
    0, // dataModel
    0, // findService
    0, // scriptContextState
    0, // identity
};
