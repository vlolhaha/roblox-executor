#pragma once
#include <cstddef>
#include <string>

struct lua_State;

namespace api {
// Đăng ký API executor vào bảng globals của Luau state.
void registerFunctions(lua_State* L);

// Compile script Luau -> bytecode (cần Luau compiler, xem README).
bool compileScript(const char* src, size_t len, std::string& bytecode, std::string& err);
} // namespace api
