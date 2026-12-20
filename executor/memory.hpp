#pragma once
#include <windows.h>
#include <psapi.h>

#include <cstdint>
#include <cstring>
#include <vector>

// Tiện ích bộ nhớ: module base, quét pattern, đọc/ghi an toàn.
namespace mem {

inline uintptr_t base(const wchar_t* module = L"RobloxPlayerBeta.exe") {
    return reinterpret_cast<uintptr_t>(GetModuleHandleW(module));
}

inline size_t size(uintptr_t moduleBase) {
    MODULEINFO mi{};
    if (!GetModuleInformation(GetCurrentProcess(), reinterpret_cast<HMODULE>(moduleBase),
                              &mi, sizeof(mi)))
        return 0;
    return mi.SizeOfImage;
}

// Pattern kiểu IDA: "48 8B 05 ?? ?? ?? ?? 48 85 C0" ('??' = byte bất kỳ)
inline uintptr_t scan(uintptr_t start, size_t len, const char* pattern) {
    std::vector<int> bytes;
    auto hex = [](char c) -> int {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'a' && c <= 'f') return c - 'a' + 10;
        if (c >= 'A' && c <= 'F') return c - 'A' + 10;
        return -1;
    };
    for (const char* p = pattern; *p;) {
        while (*p == ' ') ++p;
        if (!*p) break;
        if (p[0] == '?') {
            bytes.push_back(-1);
            p += (p[1] == '?') ? 2 : 1;
            continue;
        }
        int hi = hex(p[0]), lo = hex(p[1]);
        if (hi < 0 || lo < 0) return 0;
        bytes.push_back(hi * 16 + lo);
        p += 2;
    }
    if (bytes.empty()) return 0;

    auto* data = reinterpret_cast<uint8_t*>(start);
    for (size_t i = 0; i + bytes.size() <= len; ++i) {
        bool ok = true;
        for (size_t j = 0; j < bytes.size(); ++j) {
            if (bytes[j] != -1 && data[i + j] != static_cast<uint8_t>(bytes[j])) {
                ok = false;
                break;
            }
        }
        if (ok) return start + i;
    }
    return 0;
}

template <typename T>
inline T read(uintptr_t addr) {
    T value{};
    if (!addr || IsBadReadPtr(reinterpret_cast<void*>(addr), sizeof(T))) return value;
    std::memcpy(&value, reinterpret_cast<void*>(addr), sizeof(T));
    return value;
}

template <typename T>
inline bool write(uintptr_t addr, T value) {
    if (!addr) return false;
    DWORD old = 0;
    if (!VirtualProtect(reinterpret_cast<void*>(addr), sizeof(T), PAGE_EXECUTE_READWRITE, &old))
        return false;
    std::memcpy(reinterpret_cast<void*>(addr), &value, sizeof(T));
    VirtualProtect(reinterpret_cast<void*>(addr), sizeof(T), old, &old);
    return true;
}

} // namespace mem
