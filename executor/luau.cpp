// luau.cpp - tìm địa chỉ các hàm Luau C API trong binary Roblox
// bằng quét signature.
#include <cstdio>
#include <string>
#include <vector>

#include "luau.hpp"
#include "memory.hpp"

extern "C" {
lua_State* (*lua_newthread)(lua_State*) = nullptr;
void (*lua_settop)(lua_State*, int) = nullptr;
int (*lua_gettop)(lua_State*) = nullptr;
void (*lua_pushnil)(lua_State*) = nullptr;
void (*lua_pushnumber)(lua_State*, double) = nullptr;
void (*lua_pushboolean)(lua_State*, int) = nullptr;
const char* (*lua_pushlstring)(lua_State*, const char*, size_t) = nullptr;
const char* (*lua_pushstring)(lua_State*, const char*) = nullptr;
void (*lua_pushcclosure)(lua_State*, lua_CFunction, int) = nullptr;
int (*lua_pcall)(lua_State*, int, int, int) = nullptr;
int (*lua_type)(lua_State*, int) = nullptr;
const char* (*lua_tolstring)(lua_State*, int, size_t*) = nullptr;
double (*lua_tonumber)(lua_State*, int) = nullptr;
int (*lua_toboolean)(lua_State*, int) = nullptr;
void (*lua_rawgeti)(lua_State*, int, int) = nullptr;
void (*lua_getfield)(lua_State*, int, const char*) = nullptr;
void (*lua_setfield)(lua_State*, int, const char*) = nullptr;
void (*lua_createtable)(lua_State*, int, int) = nullptr;
int (*lua_next)(lua_State*, int) = nullptr;
int (*lua_error)(lua_State*) = nullptr;
void (*lua_remove)(lua_State*, int) = nullptr;
void (*lua_insert)(lua_State*, int) = nullptr;
int (*luau_load)(lua_State*, const char*, const char*, size_t, int) = nullptr;
size_t (*luau_compile)(const char*, size_t, void*, char**) = nullptr;
}

namespace {

struct Sig {
    const char* name;
    void** target;
    const char* pattern;
};

// ------------------------------------------------------------
//  MẪU BYTE (SIGNATURE) PHỤ THUỘC PHIÊN BẢN ROBLOX
//  Định dạng IDA: "48 8B ?? E8".
//  Điền pattern tìm được bằng x64dbg/IDA cho từng dòng.
//  Pattern rỗng = bỏ qua (báo thiếu).
// ------------------------------------------------------------
Sig kSigs[] = {
    {"lua_newthread", (void**)&lua_newthread, ""},
    {"lua_settop", (void**)&lua_settop, ""},
    {"lua_gettop", (void**)&lua_gettop, ""},
    {"lua_pushnil", (void**)&lua_pushnil, ""},
    {"lua_pushnumber", (void**)&lua_pushnumber, ""},
    {"lua_pushboolean", (void**)&lua_pushboolean, ""},
    {"lua_pushlstring", (void**)&lua_pushlstring, ""},
    {"lua_pushstring", (void**)&lua_pushstring, ""},
    {"lua_pushcclosure", (void**)&lua_pushcclosure, ""},
    {"lua_pcall", (void**)&lua_pcall, ""},
    {"lua_type", (void**)&lua_type, ""},
    {"lua_tolstring", (void**)&lua_tolstring, ""},
    {"lua_tonumber", (void**)&lua_tonumber, ""},
    {"lua_toboolean", (void**)&lua_toboolean, ""},
    {"lua_rawgeti", (void**)&lua_rawgeti, ""},
    {"lua_getfield", (void**)&lua_getfield, ""},
    {"lua_setfield", (void**)&lua_setfield, ""},
    {"lua_createtable", (void**)&lua_createtable, ""},
    {"lua_next", (void**)&lua_next, ""},
    {"lua_error", (void**)&lua_error, ""},
    {"lua_remove", (void**)&lua_remove, ""},
    {"lua_insert", (void**)&lua_insert, ""},
    {"luau_load", (void**)&luau_load, ""},
    {"luau_compile", (void**)&luau_compile, ""},
};

std::vector<std::string> g_missing;

} // namespace

namespace luau {

bool resolve() {
    g_missing.clear();
    const uintptr_t base = mem::base();
    const size_t size = mem::size(base);

    for (auto& sig : kSigs) {
        if (!sig.pattern[0]) {
            g_missing.push_back(std::string(sig.name) + " (chưa có pattern)");
            continue;
        }
        uintptr_t addr = mem::scan(base, size, sig.pattern);
        if (!addr) {
            g_missing.push_back(std::string(sig.name) + " (không tìm thấy)");
            continue;
        }
        *sig.target = reinterpret_cast<void*>(addr);
    }
    return g_missing.empty();
}

void reportMissing() {
    for (auto& m : g_missing) std::printf("[luau] thiếu: %s\n", m.c_str());
}

} // namespace luau
