#pragma once
#include <cstdint>

// Inline hook arm64: ghi đè 4 lệnh đầu hàm bằng nhảy tuyệt đối tới handler.
// handler phải tự chạy prologue gốc (qua trampoline) rồi quay lại target+16.
namespace hook {
bool install(uintptr_t target, void* handler);
}

// lua_State* bắt được từ hook lua_pcall
extern "C" {
__attribute__((visibility("hidden"))) extern void* g_capturedL;
// vùng trampoline (được set bởi hook::install)
__attribute__((visibility("hidden"))) extern void* g_tramp;
// handler asm: lưu x0 vào g_capturedL rồi nhảy vào trampoline
extern void hook_lua_pcall_entry();
}
