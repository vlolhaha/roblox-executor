// hook.cpp - inline hook arm64 đơn giản (4 lệnh đầu = 16 byte)
#include "hook.hpp"

#include <sys/mman.h>
#include <unistd.h>

#include <cstring>

extern "C" {
__attribute__((visibility("hidden"))) void* g_capturedL = nullptr;
__attribute__((visibility("hidden"))) void* g_tramp = nullptr;
}

// Handler: x0 = lua_State* (tham số đầu của lua_pcall)
asm(R"(
.text
.global hook_lua_pcall_entry
.type hook_lua_pcall_entry, %function
hook_lua_pcall_entry:
    adrp x17, g_capturedL
    add  x17, x17, :lo12:g_capturedL
    str  x0, [x17]
    adrp x17, g_tramp
    add  x17, x17, :lo12:g_tramp
    ldr  x16, [x17]
    br   x16
.size hook_lua_pcall_entry, .-hook_lua_pcall_entry
)");

namespace hook {

// Ghi đè 16 byte đầu của target:
//   ldr x16, #8 ; br x16 ; .quad handler
// Trampoline: 4 lệnh gốc ; ldr x16, #8 ; br x16 ; .quad target+16
bool install(uintptr_t target, void* handler) {
    if (!target || !handler) return false;
    const long page = sysconf(_SC_PAGESIZE);

    // 1) trampoline trong bộ nhớ riêng, cuối cùng chuyển sang R-X
    void* tramp = mmap(nullptr, (size_t)page, PROT_READ | PROT_WRITE,
                       MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    if (tramp == MAP_FAILED) return false;

    auto* t = static_cast<uint32_t*>(tramp);
    std::memcpy(t, reinterpret_cast<void*>(target), 16); // 4 lệnh gốc
    t[4] = 0x58000050;                                   // ldr x16, #8
    t[5] = 0xD61F0200;                                   // br x16
    const uint64_t cont = target + 16;
    std::memcpy(&t[6], &cont, 8);

    if (mprotect(tramp, (size_t)page, PROT_READ | PROT_EXEC) != 0) return false;
    __builtin___clear_cache(reinterpret_cast<char*>(tramp),
                            reinterpret_cast<char*>(tramp) + page);
    g_tramp = tramp;

    // 2) ghi hook vào đầu hàm (RW rồi trả về R-X)
    const uintptr_t pageStart = target & ~(uintptr_t)(page - 1);
    void* pagePtr = reinterpret_cast<void*>(pageStart);
    if (mprotect(pagePtr, (size_t)page, PROT_READ | PROT_WRITE) != 0) return false;

    uint32_t code[4] = {0x58000050, 0xD61F0200}; // ldr x16, #8 ; br x16
    const uint64_t h = reinterpret_cast<uint64_t>(handler);
    std::memcpy(&code[2], &h, 8);
    std::memcpy(reinterpret_cast<void*>(target), code, 16);
    __builtin___clear_cache(reinterpret_cast<char*>(target), reinterpret_cast<char*>(target) + 16);

    mprotect(pagePtr, (size_t)page, PROT_READ | PROT_EXEC);
    return true;
}

} // namespace hook
