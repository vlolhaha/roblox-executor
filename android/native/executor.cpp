// executor.cpp - executor cho Roblox Android (arm64, không root)
// Được load từ ConsoleActivity trong APK Roblox đã patch, chạy cùng process
// với game nên không cần inject. Đọc Luau state qua offset + signature.
#include <jni.h>
#include <android/log.h>
#include <link.h>
#include <sys/mman.h>
#include <unistd.h>

#include <algorithm>
#include <csetjmp>
#include <csignal>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <exception>
#include <fstream>
#include <string>
#include <vector>

#include "offsets.hpp"

#ifdef EXECUTOR_HAS_SHADOWHOOK
#include <shadowhook.h>
#endif

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "executor", __VA_ARGS__)

// ---------- Luau C API (resolve lúc runtime từ libroblox.so) ----------
struct lua_State;
using lua_CFunction = int (*)(lua_State*);

static lua_State* (*lua_newthread)(lua_State*) = nullptr;
static void (*lua_settop)(lua_State*, int) = nullptr;
static int (*lua_gettop)(lua_State*) = nullptr;
static void (*lua_pushnil)(lua_State*) = nullptr;
static void (*lua_pushnumber)(lua_State*, double) = nullptr;
static void (*lua_pushboolean)(lua_State*, int) = nullptr;
static const char* (*lua_pushlstring)(lua_State*, const char*, size_t) = nullptr;
static const char* (*lua_pushstring)(lua_State*, const char*) = nullptr;
static void (*lua_pushcclosure)(lua_State*, lua_CFunction, const char* debugname, int nup, void* cont) = nullptr; // lua_pushcclosurek
static int (*lua_pcall)(lua_State*, int, int, int) = nullptr;
static int (*lua_type)(lua_State*, int) = nullptr;
static const char* (*lua_tolstring)(lua_State*, int, size_t*) = nullptr;
static double (*lua_tonumber)(lua_State*, int) = nullptr;
static int (*lua_toboolean)(lua_State*, int) = nullptr;
static void (*lua_rawgeti)(lua_State*, int, int) = nullptr;
static void (*lua_getfield)(lua_State*, int, const char*) = nullptr;
static void (*lua_setfield)(lua_State*, int, const char*) = nullptr;
static void (*lua_createtable)(lua_State*, int, int) = nullptr;
static int (*lua_next)(lua_State*, int) = nullptr;
static int (*lua_error)(lua_State*) = nullptr;
static void (*lua_remove)(lua_State*, int) = nullptr;
static void (*lua_insert)(lua_State*, int) = nullptr;
static int (*luau_load)(lua_State*, const char*, const char*, size_t, int) = nullptr;
// compiler Luau có sẵn trong libroblox.so -> full cú pháp đúng phiên bản
static size_t (*luau_compile)(const char*, size_t, void*, char**) = nullptr;

// Hằng số Luau
constexpr int LUA_OK = 0;
constexpr int LUA_TNIL = 0;
constexpr int LUA_TBOOLEAN = 1;
constexpr int LUA_TNUMBER = 3;
constexpr int LUA_TSTRING = 4;
constexpr int LUA_TTABLE = 5;
constexpr int LUA_TFUNCTION = 6;
constexpr int LUA_REGISTRYINDEX = -10000;
constexpr int LUA_RIDX_GLOBALS = 2;

// ---------- chuyển chuỗi UTF-8 <-> UTF-16 (JNI) ----------
static std::u16string toUtf16(const std::string& s) {
    std::u16string out;
    size_t i = 0;
    while (i < s.size()) {
        const unsigned char c = (unsigned char)s[i];
        uint32_t cp;
        size_t n;
        if (c < 0x80) { cp = c; n = 1; }
        else if ((c >> 5) == 0x6) { cp = c & 0x1F; n = 2; }
        else if ((c >> 4) == 0xE) { cp = c & 0x0F; n = 3; }
        else if ((c >> 3) == 0x1E) { cp = c & 0x07; n = 4; }
        else { cp = 0xFFFD; n = 1; }
        if (i + n > s.size()) { cp = 0xFFFD; n = 1; }
        else
            for (size_t k = 1; k < n; ++k) cp = (cp << 6) | (s[i + k] & 0x3F);
        i += n;
        if (cp >= 0x10000) {
            cp -= 0x10000;
            out.push_back((char16_t)(0xD800 + (cp >> 10)));
            out.push_back((char16_t)(0xDC00 + (cp & 0x3FF)));
        } else {
            out.push_back((char16_t)cp);
        }
    }
    return out;
}

static std::string fromUtf16(const jchar* data, jsize len) {
    std::string out;
    for (jsize i = 0; i < len; ++i) {
        uint32_t c = data[i];
        if (c >= 0xD800 && c <= 0xDBFF && i + 1 < len) {
            uint32_t lo = data[i + 1];
            if (lo >= 0xDC00 && lo <= 0xDFFF) {
                c = 0x10000 + ((c - 0xD800) << 10) + (lo - 0xDC00);
                ++i;
            }
        }
        if (c < 0x80) {
            out += (char)c;
        } else if (c < 0x800) {
            out += (char)(0xC0 | (c >> 6));
            out += (char)(0x80 | (c & 0x3F));
        } else if (c < 0x10000) {
            out += (char)(0xE0 | (c >> 12));
            out += (char)(0x80 | ((c >> 6) & 0x3F));
            out += (char)(0x80 | (c & 0x3F));
        } else {
            out += (char)(0xF0 | (c >> 18));
            out += (char)(0x80 | ((c >> 12) & 0x3F));
            out += (char)(0x80 | ((c >> 6) & 0x3F));
            out += (char)(0x80 | (c & 0x3F));
        }
    }
    return out;
}

static std::string getStr(JNIEnv* env, jstring js) {
    if (!js) return "";
    const jchar* chars = env->GetStringChars(js, nullptr);
    const jsize len = env->GetStringLength(js);
    std::string out = chars ? fromUtf16(chars, len) : "";
    if (chars) env->ReleaseStringChars(js, chars);
    return out;
}

static jstring newJString(JNIEnv* env, const std::string& s) {
    std::u16string u = toUtf16(s);
    return env->NewString(reinterpret_cast<const jchar*>(u.data()), (jsize)u.size());
}

// ---------- HTTP qua Java (HttpBridge) ----------
static JNIEnv* g_env = nullptr;
static jclass g_httpClass = nullptr;
static jmethodID g_httpMethod = nullptr;

static bool httpRequest(const std::string& url, const std::string& method,
                        const std::string& headers, const std::string& body,
                        int& status, std::string& out) {
    if (!g_env || !g_httpClass || !g_httpMethod) return false;
    JNIEnv* env = g_env;

    jstring jurl = newJString(env, url);
    jstring jmethod = newJString(env, method);
    jstring jheaders = newJString(env, headers);
    jstring jbody = newJString(env, body);
    auto result = (jstring)env->CallStaticObjectMethod(g_httpClass, g_httpMethod,
                                                      jurl, jmethod, jheaders, jbody);
    env->DeleteLocalRef(jurl);
    env->DeleteLocalRef(jmethod);
    env->DeleteLocalRef(jheaders);
    env->DeleteLocalRef(jbody);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return false;
    }
    if (!result) return false;

    const std::string text = getStr(env, result);
    env->DeleteLocalRef(result);
    const size_t nl = text.find('\n');
    status = std::atoi(text.substr(0, nl).c_str());
    out = nl == std::string::npos ? std::string() : text.substr(nl + 1);
    return true;
}

// ---------- tìm module & quét bộ nhớ ----------
static uintptr_t g_robloxBase = 0;
static size_t g_robloxSize = 0;
static lua_State* g_thread = nullptr;

// Thân loadstring nội bộ của Roblox @base+0x419ea70 và stack canary slot
extern "C" int robloxLoadstringBody(void* L, uintptr_t globalState,
                                    uintptr_t body, uintptr_t canary,
                                    uintptr_t canaryPtr);
static uintptr_t g_loadstringBody = 0;
static uintptr_t g_canaryPtr = 0;

// thread bắt được từ hook lua_newthread (Dobby)
static void* g_capturedThread = nullptr;
static lua_State* (*g_origNewthread)(lua_State*) = nullptr;

static lua_State* hookNewthread(lua_State* L) {
    g_capturedThread = L;
    if (g_origNewthread) return g_origNewthread(L);
    return L;
}

static int phdrCallback(struct dl_phdr_info* info, size_t, void*) {
    if (!info->dlpi_name || !strstr(info->dlpi_name, "libroblox.so")) return 0;
    g_robloxBase = info->dlpi_addr;
    for (int i = 0; i < info->dlpi_phnum; ++i) {
        const ElfW(Phdr)& ph = info->dlpi_phdr[i];
        if (ph.p_type == PT_LOAD)
            g_robloxSize = std::max(g_robloxSize, (size_t)(ph.p_vaddr + ph.p_memsz));
    }
    return 1;
}

// Pattern kiểu IDA: "48 8B 05 ?? ?? ?? ?? 48 85 C0"
static uintptr_t scan(uintptr_t start, size_t len, const char* pattern) {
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
static T readMem(uintptr_t addr) {
    T value{};
    if (!addr) return value;
    std::memcpy(&value, reinterpret_cast<void*>(addr), sizeof(T));
    return value;
}

// ---------- dò lua_State trong bộ nhớ (không cần offset) ----------
static sigjmp_buf g_probeJmp;

static void probeSegv(int) {
    siglongjmp(g_probeJmp, 1);
}

static bool safeReadPtr(uintptr_t addr, uintptr_t& out) {
    if (sigsetjmp(g_probeJmp, 1) != 0) return false;
    out = *reinterpret_cast<volatile uintptr_t*>(addr);
    return true;
}

struct Region {
    uintptr_t start, end;
};

static std::vector<Region> readableRegions() {
    std::vector<Region> out;
    std::ifstream f("/proc/self/maps");
    std::string line;
    while (std::getline(f, line)) {
        unsigned long long s = 0, e = 0;
        char perms[8] = {0};
        if (std::sscanf(line.c_str(), "%llx-%llx %7s", &s, &e, perms) == 3 &&
            perms[0] == 'r') {
            out.push_back({(uintptr_t)s, (uintptr_t)e});
        }
    }
    return out;
}

// kiểm tra cấu trúc lua_State theo layout đã verify
static bool plausibleState(uintptr_t p) {
    const uintptr_t top = *reinterpret_cast<const uintptr_t*>(p + 56);
    const uintptr_t base = *reinterpret_cast<const uintptr_t*>(p + 32);
    const uintptr_t stack = *reinterpret_cast<const uintptr_t*>(p + 64);
    const uintptr_t last = *reinterpret_cast<const uintptr_t*>(p + 40);
    const uintptr_t ci = *reinterpret_cast<const uintptr_t*>(p + 48);
    const uintptr_t global = *reinterpret_cast<const uintptr_t*>(p + 24);
    if (stack < 0x10000 || last <= stack || last - stack > 0x400000) return false;
    if (base < stack || base > last) return false;
    if (top < base || top > last) return false;
    if (((stack | top | base | last) & 15) != 0) return false;
    if (ci < 0x10000 || global < 0x10000) return false;
    uintptr_t dummy = 0;
    if (!safeReadPtr(ci, dummy)) return false;
    if (!safeReadPtr(global, dummy)) return false;
    return true;
}

// xác thực bằng Luau thật: registry[2] (globals) phải là table và có "game"
static lua_State* probeState(uintptr_t p) {
    if (!lua_rawgeti || !lua_getfield || !lua_type || !lua_settop) return nullptr;
    if (sigsetjmp(g_probeJmp, 1) != 0) return nullptr;
    auto* L = reinterpret_cast<lua_State*>(p);
    lua_rawgeti(L, LUA_REGISTRYINDEX, LUA_RIDX_GLOBALS);
    if (lua_type(L, -1) != 6) { // 6 = table
        lua_settop(L, -2);
        return nullptr;
    }
    lua_getfield(L, -1, "game");
    const int tag = lua_type(L, -1);
    lua_settop(L, -3);
    return tag > 0 ? L : nullptr;
}

static lua_State* scanForState() {
    struct sigaction oldSegv{}, oldBus{};
    struct sigaction act{};
    act.sa_handler = probeSegv;
    sigemptyset(&act.sa_mask);
    sigaction(SIGSEGV, &act, &oldSegv);
    sigaction(SIGBUS, &act, &oldBus);

    lua_State* found = nullptr;
    for (const Region& r : readableRegions()) {
        for (uintptr_t p = (r.start + 7) & ~(uintptr_t)7; p + 136 < r.end; p += 8) {
            if (!plausibleState(p)) continue;
            found = probeState(p);
            if (found) break;
        }
        if (found) break;
    }

    sigaction(SIGSEGV, &oldSegv, nullptr);
    sigaction(SIGBUS, &oldBus, nullptr);
    return found;
}

template <typename T>
static bool writeMem(uintptr_t addr, T value) {
    if (!addr) return false;
    const long page = sysconf(_SC_PAGESIZE);
    const uintptr_t start = addr & ~(uintptr_t)(page - 1);
    const uintptr_t end = (addr + sizeof(T) + page - 1) & ~(uintptr_t)(page - 1);
    if (mprotect(reinterpret_cast<void*>(start), end - start, PROT_READ | PROT_WRITE) != 0)
        return false;
    std::memcpy(reinterpret_cast<void*>(addr), &value, sizeof(T));
    return true;
}

// ---------- bảng signature (cần cập nhật theo phiên bản Roblox) ----------
struct Sig {
    const char* name;
    void** target;
    const char* pattern;
    intptr_t adjust; // pattern nằm giữa hàm -> trừ lùi về entry
    bool optional;   // thiếu cũng không chặn init
};

static Sig kSigs[] = {
    {"lua_newthread", (void**)&lua_newthread, "FD 7B BE A9 F4 4F 01 A9 FD 03 00 91 08 0C 40 F9 F3 03 00 AA 08 25 43 A9", 0},
    {"lua_settop", (void**)&lua_settop, "FD 7B BE A9 F4 4F 01 A9 FD 03 00 91 08 1C 40 F9 F4 03 01 2A F3 03 00 AA", 0},
    {"lua_gettop", (void**)&lua_gettop, "08 1C 40 F9 09 10 40 F9 08 01 09 CB 00 FD 44 D3 C0 03 5F D6", 0},
    {"lua_pushnil", (void**)&lua_pushnil, "FD 7B BE A9 F3 0B 00 F9 FD 03 00 91 09 20 43 A9", 0},
    {"lua_pushnumber", (void**)&lua_pushnumber, "E8 0F 1E FC FD FB 00 A9 F3 0F 00 F9 FD 23 00 91 09 20 43 A9 08 40 60 1E", 0},
    {"lua_pushboolean", (void**)&lua_pushboolean, "0A 41 00 91 5F 01 09 EB C9 00 00 54 E0 03 13 AA 21 00 80 52 E8 83 01 94", 28},
    {"lua_pushlstring", (void**)&lua_pushlstring, "FD 7B BD A9 F6 57 01 A9 F4 4F 02 A9 FD 03 00 91 08 0C 40 F9 F4 03 02 AA", 0},
    {"lua_pushstring", (void**)&lua_pushstring, "FD 7B BE A9 F4 4F 01 A9 FD 03 00 91 F4 03 00 AA 41 01 00 B4 E0 03 01 AA", 0},
    {"lua_pushcclosure", (void**)&lua_pushcclosure, "F8 5F 01 A9 F6 57 02 A9 F4 4F 03 A9 FD 03 00 91 08 0C 40 F9 F6 03 04 AA", 4},
    {"lua_pcall", (void**)&lua_pcall, "FF 43 01 D1 FD 7B 02 A9 F5 1B 00 F9 F4 4F 04 A9 FD 83 00 91 54 31 02 90", 0},
    {"lua_type", (void**)&lua_type, "FD 7B BF A9 FD 03 00 91 3F 04 00 71 0B 01 00 54 08 10 40 F9 09 1C 40 F9", 0},
    {"lua_tolstring", (void**)&lua_tolstring, "FD 7B BD A9 F6 57 01 A9 F4 4F 02 A9 FD 03 00 91 F3 03 02 AA F4 03 01 2A 3F 04 00 71 F5 03 00 AA 4B 01 00 54 A8 12 40 F9 A9 1E 40 F9 08 51 34 8B", 0},
    {"lua_tonumber", (void**)&lua_tonumber, "FF 03 01 D1 FD 7B 02 A9 F4 4F 03 A9 FD 83 00 91 74 31 02 90 F3 03 02 AA", 0},
    {"lua_toboolean", (void**)&lua_toboolean, "08 10 40 F9 09 1C 40 F9 08 51 21 8B 08 41 00 D1 1F 01 09 EB 69 26 FF B0", 16},
    {"lua_rawgeti", (void**)&lua_rawgeti, "FD 7B BD A9 F6 57 01 A9 F4 4F 02 A9 FD 03 00 91 08 08 40 39 F4 03 02 2A", 0},
    {"lua_getfield", (void**)&lua_getfield, "FF 43 01 D1 FD 7B 02 A9 F6 57 03 A9 F4 4F 04 A9 FD 83 00 91 76 3B 02 F0", 0},
    {"lua_setfield", (void**)&lua_setfield, "FF 43 01 D1 FD 7B 02 A9 F6 57 03 A9 F4 4F 04 A9 FD 83 00 91 96 3B 02 90", 0},
    {"lua_createtable", (void**)&lua_createtable, "FD 7B BD A9 F6 57 01 A9 F4 4F 02 A9 FD 03 00 91 08 0C 40 F9 F4 03 02 2A", 0},
    {"lua_next", (void**)&lua_next, "F4 03 01 2A A8 00 10 36 62 42 00 91 E0 03 13 AA E1 03 13 AA 0E E3 FF 97", 20},
    {"lua_error", (void**)&lua_error, "FD 7B BF A9 FD 03 00 91 41 00 80 52 6D 9A D4 97", 0},
    {"lua_remove", (void**)&lua_remove, "8B 00 00 54 68 1E 40 F9 00 D1 21 8B 04 00 00 14 E0 03 13 AA 96 09 3D 94", 68},
    {"lua_insert", (void**)&lua_insert, "F4 03 01 2A A8 00 10 36 62 42 00 91 E0 03 13 AA E1 03 13 AA 22 13 FF 97", 20},
    {"luau_load", (void**)&luau_load, "FF C3 02 D1 FD 7B 06 A9 FA 67 07 A9 F8 5F 08 A9 F6 57 09 A9 F4 4F 0A A9 FD 83 01 91 99 34 02 90", 0},
    {"luau_compile", (void**)&luau_compile, "", 0, true},
};

static std::string g_missingSigs;

static bool resolve() {
    g_missingSigs.clear();
    bool all = true;
    for (auto& s : kSigs) {
        if (!s.pattern[0]) {
            LOGI("thiếu pattern: %s", s.name);
            if (!s.optional) {
                g_missingSigs += std::string(s.name) + " ";
                all = false;
            }
            continue;
        }
        uintptr_t addr = scan(g_robloxBase, g_robloxSize, s.pattern);
        if (!addr) {
            LOGI("không tìm thấy: %s", s.name);
            if (!s.optional) {
                g_missingSigs += std::string(s.name) + " ";
                all = false;
            }
            continue;
        }
        *s.target = reinterpret_cast<void*>((intptr_t)addr + s.adjust);
    }

    // 4 lệnh đầu của thân loadstring sau capability check (0x419ea70):
    //   add x2, sp, #8 ; mov x0, x19 ; mov w1, #1 ; bl luaL_checklstring
    g_loadstringBody = scan(g_robloxBase, g_robloxSize,
                            "E2 23 00 91 E0 03 13 AA 21 00 80 52 28 F7 86 97");
    // APS2 relocated slot chứa con trỏ tới stack canary (adrp x23, 0x69e6000; ldr x23,[x23,#2216])
    g_canaryPtr = readMem<uintptr_t>(g_robloxBase + 0x69e6000 + 2216);
    LOGI("loadstringBody=%llx canaryPtr=%llx",
         (unsigned long long)g_loadstringBody, (unsigned long long)g_canaryPtr);
    return all;
}

// ---------- lấy Luau state từ Roblox ----------
static uintptr_t dataModel() {
    if (!g_offsets.dataModel) return 0;
    return readMem<uintptr_t>(g_robloxBase + g_offsets.dataModel);
}

static uintptr_t findService(const char* name) {
    const uintptr_t dm = dataModel();
    if (!dm || !g_offsets.findService) return 0;
    using Fn = uintptr_t (*)(uintptr_t, const char*);
    auto fn = reinterpret_cast<Fn>(g_robloxBase + g_offsets.findService);
    return fn(dm, name);
}

static lua_State* globalState() {
    if (!g_offsets.vmContainer || !g_offsets.stateLo) return nullptr;
    const uintptr_t sc = findService("ScriptContext");
    if (!sc) return nullptr;

    // Thử 2 VM slot (i = 0, 1) - con trỏ lua_State* bị mã hoá
    for (int i = 0; i < 2; ++i) {
        const uintptr_t slot = sc + g_offsets.vmContainer + g_offsets.vmSlotBase
                             + g_offsets.vmSlotStride * (uintptr_t)i;
        const uint32_t lo = readMem<uint32_t>(slot + g_offsets.stateLo);
        const uint32_t hi = readMem<uint32_t>(slot + g_offsets.stateLo + 4);
        const uint32_t key = (uint32_t)(slot + g_offsets.stateLo);
        const uintptr_t L = ((uintptr_t)(uint32_t)(hi - key) << 32)
                          | (uintptr_t)(uint32_t)(lo - key);
        // hợp lệ: con trỏ đọc được và [L+24] (global_State) khác 0
        if (L > 0x10000 && L < 0x8000000000ULL && readMem<uintptr_t>(L + 24))
            return reinterpret_cast<lua_State*>(L);
    }
    return nullptr;
}

static void setIdentity(lua_State* L, int identity) {
    if (!L || !g_offsets.securityObject) return;
    // SecurityIdentity gốc nằm trong security object: { int id; ... }
    const uintptr_t sec = readMem<uintptr_t>(reinterpret_cast<uintptr_t>(L)
                                             + g_offsets.securityObject);
    if (!sec) return;
    writeMem<int>(sec + g_offsets.identityInSecurity, identity);
}

// Context identity hiện hành (TLS) - factory đã xác định qua printidentity:
// O = factory(L); identity = [O]
static uintptr_t identityContext() {
    if (!g_offsets.identityFactory || !g_thread) return 0;
    using Fn = uintptr_t (*)(uintptr_t);
    auto fn = reinterpret_cast<Fn>(g_robloxBase + g_offsets.identityFactory);
    return fn(reinterpret_cast<uintptr_t>(g_thread));
}

static int g_savedSec = -1;
static int g_savedCtx = -1;
static bool robloxCompileLoad(lua_State* L, const char* src, size_t len, std::string& err);

// nâng identity tạm thời trong lúc chạy script
static void elevateIdentity(int identity) {
    if (!g_thread) return;
    if (g_offsets.securityObject) {
        const uintptr_t sec = readMem<uintptr_t>(reinterpret_cast<uintptr_t>(g_thread)
                                                 + g_offsets.securityObject);
        if (sec) {
            g_savedSec = readMem<int>(sec + g_offsets.identityInSecurity);
            writeMem<int>(sec + g_offsets.identityInSecurity, identity);
        }
    }
    const uintptr_t ctx = identityContext();
    if (ctx) {
        g_savedCtx = readMem<int>(ctx);
        writeMem<int>(ctx, identity);
    }
}

static void restoreIdentity() {
    if (g_thread && g_savedSec >= 0 && g_offsets.securityObject) {
        const uintptr_t sec = readMem<uintptr_t>(reinterpret_cast<uintptr_t>(g_thread)
                                                 + g_offsets.securityObject);
        if (sec) writeMem<int>(sec + g_offsets.identityInSecurity, g_savedSec);
    }
    g_savedSec = -1;
    const uintptr_t ctx = identityContext();
    if (ctx && g_savedCtx >= 0) writeMem<int>(ctx, g_savedCtx);
    g_savedCtx = -1;
}

// ---------- môi trường script ----------
static std::string g_output;

static std::string valueToString(lua_State* L, int i) {
    switch (lua_type(L, i)) {
    case LUA_TSTRING: {
        size_t len = 0;
        const char* s = lua_tolstring(L, i, &len);
        return s ? std::string(s, len) : std::string();
    }
    case LUA_TNUMBER: {
        char buf[64];
        std::snprintf(buf, sizeof buf, "%g", lua_tonumber(L, i));
        return buf;
    }
    case LUA_TBOOLEAN:
        return lua_toboolean(L, i) ? "true" : "false";
    case LUA_TNIL:
        return "nil";
    default:
        return "<value>";
    }
}

// 23557d0(L): [ [L+96] + 24 ] + 40 -> global state dùng ở 419eb30
static uintptr_t robloxGlobalState(lua_State* L) {
    const uintptr_t p = readMem<uintptr_t>(reinterpret_cast<uintptr_t>(L) + 96);
    if (!p) return 0;
    const uintptr_t q = readMem<uintptr_t>(p + 24);
    if (!q) return 0;
    return readMem<uintptr_t>(q + 40);
}

// Chạy compiler + luau_load nội bộ của Roblox qua thân loadstring @0x419ea70.
// Bỏ qua check capability @0x419ea54 -> bytecode do chính Roblox sinh ra,
// nên khớp định dạng và không vướng bytecode auth. Kết quả là closure ở đỉnh stack.
static bool robloxCompileLoad(lua_State* L, const char* src, size_t len, std::string& err) {
    if (!g_loadstringBody || !g_canaryPtr) return false;
    const uintptr_t canary = readMem<uintptr_t>(g_canaryPtr);
    if (!canary) return false;
    const uintptr_t global = robloxGlobalState(L);
    lua_settop(L, 0);
    lua_pushlstring(L, src, len);
    robloxLoadstringBody(L, global, g_loadstringBody, canary, g_canaryPtr);
    const int n = lua_gettop(L);
    if (n > 0 && lua_type(L, -1) == LUA_TFUNCTION) return true;
    if (n > 0 && lua_type(L, -1) == LUA_TSTRING) err = valueToString(L, -1);
    lua_settop(L, 0);
    return false;
}

static int api_print(lua_State* L) {
    const int n = lua_gettop(L);
    std::string line;
    for (int i = 1; i <= n; ++i) {
        if (i > 1) line += '\t';
        line += valueToString(L, i);
    }
    g_output += line + "\n";
    LOGI("%s", line.c_str());

    // chuyển tiếp print gốc (đã lưu ở _print)
    lua_rawgeti(L, LUA_REGISTRYINDEX, LUA_RIDX_GLOBALS);
    lua_getfield(L, -1, "_print");
    lua_remove(L, -2);
    if (lua_type(L, -1) == LUA_TFUNCTION) {
        lua_insert(L, 1);
        lua_pcall(L, n, 0, 0);
    } else {
        lua_settop(L, 0);
    }
    return 0;
}

static int api_getgenv(lua_State* L) {
    lua_rawgeti(L, LUA_REGISTRYINDEX, LUA_RIDX_GLOBALS);
    return 1;
}

static int api_request(lua_State* L) {
    std::string url, method = "GET", body, headers;
    if (lua_type(L, 1) == LUA_TTABLE) {
        lua_getfield(L, 1, "url");
        url = valueToString(L, -1);
        lua_settop(L, 1);
        lua_getfield(L, 1, "method");
        method = valueToString(L, -1);
        lua_settop(L, 1);
        if (method.empty()) method = "GET";
        lua_getfield(L, 1, "body");
        body = valueToString(L, -1);
        lua_settop(L, 1);
        lua_getfield(L, 1, "headers");
        if (lua_type(L, -1) == LUA_TTABLE) {
            lua_pushnil(L);
            while (lua_next(L, -2) != 0) {
                headers += valueToString(L, -2) + ": " + valueToString(L, -1) + "\n";
                lua_settop(L, -2); // bỏ value, giữ key
            }
        }
        lua_settop(L, 0);
    } else {
        url = valueToString(L, 1);
        lua_settop(L, 0);
    }

    if (url.empty()) {
        lua_pushnil(L);
        lua_pushstring(L, "request: thiếu url");
        return 2;
    }

    int status = 0;
    std::string resp;
    if (!httpRequest(url, method, headers, body, status, resp)) {
        lua_pushnil(L);
        lua_pushstring(L, "request: lỗi HTTP");
        return 2;
    }

    lua_createtable(L, 0, 3);
    lua_pushnumber(L, status);
    lua_setfield(L, -2, "status");
    lua_pushboolean(L, status >= 200 && status < 300);
    lua_setfield(L, -2, "ok");
    lua_pushlstring(L, resp.data(), resp.size());
    lua_setfield(L, -2, "body");
    return 1;
}

static int api_http_get(lua_State* L) {
    const std::string url = valueToString(L, 1);
    lua_settop(L, 0);

    int status = 0;
    std::string body;
    if (url.empty() || !httpRequest(url, "GET", "", "", status, body)) {
        lua_pushnil(L);
        lua_pushstring(L, "http_get: lỗi HTTP");
        return 2;
    }
    lua_pushlstring(L, body.data(), body.size());
    return 1;
}

static int api_loadstring(lua_State* L); // định nghĩa sau compileSource

static void setFn(lua_State* L, const char* name, lua_CFunction fn) {
    lua_pushcclosure(L, fn, nullptr, 0, nullptr);
    lua_setfield(L, -2, name);
}

static void registerFunctions(lua_State* L) {
    lua_rawgeti(L, LUA_REGISTRYINDEX, LUA_RIDX_GLOBALS);
    lua_getfield(L, -1, "print");
    lua_setfield(L, -2, "_print");
    setFn(L, "print", api_print);
    setFn(L, "getgenv", api_getgenv);
    setFn(L, "request", api_request);
    setFn(L, "http_get", api_http_get);
    setFn(L, "loadstring", api_loadstring);
    lua_settop(L, 0);
}

// ---------- compile ----------
#ifdef EXECUTOR_HAS_LUAU_COMPILER
#include <Luau/Compiler.h>
#endif

static bool compileSource(const char* src, size_t len, std::string& bytecode, std::string& err) {
#ifdef EXECUTOR_HAS_LUAU_COMPILER
    try {
        bytecode = Luau::compile(std::string(src, len));
        return true;
    } catch (const std::exception& e) {
        err = e.what();
        return false;
    } catch (...) {
        err = "lỗi compile Luau";
        return false;
    }
#else
    if (!luau_compile) {
        err = "thiếu luau_compile: thêm third_party/luau hoặc signature trong kSigs";
        return false;
    }
    char* out = nullptr;
    const size_t n = luau_compile(src, len, nullptr, &out);
    if (!out || n == 0) {
        err = "compile lỗi";
        return false;
    }
    bytecode.assign(out, n);
    // cố ý không free: allocator của Luau trong Roblox không đảm bảo khớp
    return true;
#endif
}

static int api_loadstring(lua_State* L) {
    size_t len = 0;
    const char* src = lua_tolstring(L, 1, &len);
    if (!src) {
        lua_pushnil(L);
        lua_pushstring(L, "loadstring: cần string");
        return 2;
    }
    std::string code(src, len);

    // loadstring("https://...") -> tải script từ URL
    if (code.rfind("http://", 0) == 0 || code.rfind("https://", 0) == 0) {
        int status = 0;
        std::string body;
        if (!httpRequest(code, "GET", "", "", status, body)) {
            lua_pushnil(L);
            lua_pushstring(L, "loadstring: không tải được URL");
            return 2;
        }
        code = body;
    }

    // Ưu tiên: compiler + loader nội bộ của Roblox (@0x419ea70)
    std::string firstErr;
    if (robloxCompileLoad(L, code.data(), code.size(), firstErr))
        return 1;

    // Dự phòng: tự compile bằng Luau bundle rồi nạp bytecode
    std::string bytecode, err;
    if (!compileSource(code.data(), code.size(), bytecode, err)) {
        lua_pushnil(L);
        lua_pushstring(L, (firstErr + " | " + err).c_str());
        return 2;
    }
    if (luau_load(L, "@executor", bytecode.data(), bytecode.size(), 0) != LUA_OK) {
        size_t n = 0;
        const char* s = lua_tolstring(L, -1, &n);
        std::string msg = s ? std::string(s, n) : "?";
        lua_settop(L, 0);
        lua_pushnil(L);
        lua_pushstring(L, (firstErr + " | " + msg).c_str());
        return 2;
    }
    return 1;
}

// ---------- khởi tạo & chạy ----------
static std::string g_initError;

static void setupState(lua_State* L) {
    g_thread = lua_newthread(L);
    if (!g_thread) return;
    // identity: chưa xác định chắc chắn - chưa ghi để tránh crash
    registerFunctions(g_thread);
}

static bool ensureInit() {
    if (g_thread) return true;

    static int phase = 0; // 0 = chưa init, 2 = xong
    if (phase == 0) {
        dl_iterate_phdr(phdrCallback, nullptr);
        if (!g_robloxBase) {
            g_initError = "không thấy libroblox.so";
            return false;
        }
        if (!resolve()) {
            g_initError = "thiếu signature: " + g_missingSigs;
            return false;
        }
        lua_State* L = globalState();
        if (!L) {
#ifdef EXECUTOR_ENABLE_HOOK
            // dự phòng: bắt lua_State từ lua_newthread bằng ShadowHook
            if (lua_newthread) {
                if (shadowhook_init(SHADOWHOOK_MODE_UNIQUE, false) != 0) {
                    g_initError = "shadowhook init lỗi " + std::to_string(shadowhook_get_init_errno());
                    return false;
                }
                void* stub = shadowhook_hook_func_addr((void*)lua_newthread,
                                                       (void*)hookNewthread,
                                                       (void**)&g_origNewthread);
                if (stub) {
                    phase = 1;
                    g_initError = "chưa có state: đã gắn hook lua_newthread. Vào game rồi thử lại.";
                    return false;
                }
                g_initError = "hook lua_newthread lỗi mã " + std::to_string(shadowhook_get_errno());
                return false;
            }
#endif
            L = scanForState(); // dò lua_State trong bộ nhớ - không sửa code Roblox
        }
        if (!L) {
            g_initError = "không lấy được Luau state";
            return false;
        }
        setupState(L);
        phase = 2;
        return g_thread != nullptr;
    }
    if (phase == 1) {
        if (!g_capturedThread) {
            g_initError = "hook chưa bắt được state - vào game rồi thử lại.";
            return false;
        }
        setupState(reinterpret_cast<lua_State*>(g_capturedThread));
        if (g_thread) {
            phase = 2;
            g_initError.clear();
        }
        return g_thread != nullptr;
    }
    return g_thread != nullptr;
}

static std::string executeScript(const std::string& src) {
    g_output.clear();
    if (!ensureInit()) return "[!] " + g_initError;

    constexpr int kExecutorIdentity = 7;
    elevateIdentity(kExecutorIdentity);

    std::string result;
    std::string firstErr;
    // Ưu tiên: compiler + loader nội bộ Roblox (@0x419ea70)
    bool loaded = robloxCompileLoad(g_thread, src.data(), src.size(), firstErr);
    if (!loaded) {
        std::string bytecode, err;
        if (!compileSource(src.data(), src.size(), bytecode, err)) {
            result = g_output + "[lỗi compile] " + firstErr + " | " + err + "\n";
        } else if (luau_load(g_thread, "@executor", bytecode.data(), bytecode.size(), 0) != LUA_OK) {
            const char* msg = lua_tolstring(g_thread, -1, nullptr);
            result = g_output + "[lỗi load] " + firstErr + " | " + (msg ? msg : "?") + "\n";
            lua_settop(g_thread, 0);
        } else {
            loaded = true;
        }
    }
    if (loaded) {
        if (lua_pcall(g_thread, 0, 0, 0) != LUA_OK) {
            const char* msg = lua_tolstring(g_thread, -1, nullptr);
            result = g_output + "[lỗi chạy] " + (msg ? msg : "?") + "\n";
            lua_settop(g_thread, 0);
        } else {
            result = g_output.empty() ? "ok" : g_output;
        }
    }

    restoreIdentity();
    return result;
}

// ---------- JNI ----------
static jstring executeJni(JNIEnv* env, jstring script) {
    g_env = env;

    // cache class/method HTTP trong lúc còn classloader của app
    if (!g_httpClass) {
        jclass c = env->FindClass("com/roblox/client/executor/HttpBridge");
        if (c) {
            g_httpClass = (jclass)env->NewGlobalRef(c);
            g_httpMethod = env->GetStaticMethodID(
                c, "request",
                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;");
            env->DeleteLocalRef(c);
        }
        if (env->ExceptionCheck()) env->ExceptionClear();
    }

    const std::string src = getStr(env, script);
    const std::string out = executeScript(src);

    g_env = nullptr;
    return newJString(env, out);
}

extern "C" JNIEXPORT void JNICALL
Java_com_roblox_client_executor_ConsoleActivity_nativePrepare(JNIEnv*, jclass) {
    ensureInit();
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_roblox_client_executor_ConsoleActivity_nativeExecute(JNIEnv* env, jclass, jstring script) {
    return executeJni(env, script);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_roblox_client_executor_OverlayService_nativeExecute(JNIEnv* env, jclass, jstring script) {
    return executeJni(env, script);
}
