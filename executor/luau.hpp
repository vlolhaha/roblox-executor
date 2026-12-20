#pragma once
#include <cstddef>
#include <cstdint>

struct lua_State;

// C API Luau - các con trỏ hàm được resolve từ binary Roblox lúc runtime
// (xem bảng signature trong luau.cpp).
extern "C" {
using lua_CFunction = int (*)(lua_State*);

extern lua_State* (*lua_newthread)(lua_State*);
extern void (*lua_settop)(lua_State*, int);
extern int (*lua_gettop)(lua_State*);
extern void (*lua_pushnil)(lua_State*);
extern void (*lua_pushnumber)(lua_State*, double);
extern void (*lua_pushboolean)(lua_State*, int);
extern const char* (*lua_pushlstring)(lua_State*, const char*, size_t);
extern const char* (*lua_pushstring)(lua_State*, const char*);
extern void (*lua_pushcclosure)(lua_State*, lua_CFunction, int);
extern int (*lua_pcall)(lua_State*, int, int, int);
extern int (*lua_type)(lua_State*, int);
extern const char* (*lua_tolstring)(lua_State*, int, size_t*);
extern double (*lua_tonumber)(lua_State*, int);
extern int (*lua_toboolean)(lua_State*, int);
extern void (*lua_rawgeti)(lua_State*, int, int);
extern void (*lua_getfield)(lua_State*, int, const char*);
extern void (*lua_setfield)(lua_State*, int, const char*);
extern void (*lua_createtable)(lua_State*, int, int);
extern int (*lua_next)(lua_State*, int);
extern int (*lua_error)(lua_State*);
extern void (*lua_remove)(lua_State*, int);
extern void (*lua_insert)(lua_State*, int);
extern int (*luau_load)(lua_State*, const char*, const char*, size_t, int);
extern size_t (*luau_compile)(const char*, size_t, void*, char**);
}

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

namespace luau {
bool resolve();       // true nếu tìm đủ tất cả hàm
void reportMissing(); // in các hàm còn thiếu ra console
} // namespace luau
