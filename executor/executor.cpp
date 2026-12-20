// executor.cpp - DLL chính: mở console, lấy Luau state của Roblox,
// đăng ký API và chạy script người dùng nhập.
#include <windows.h>

#include <cstdio>
#include <fstream>
#include <iostream>
#include <sstream>
#include <string>

#include "api.hpp"
#include "luau.hpp"
#include "memory.hpp"
#include "offsets.hpp"

namespace {

lua_State* g_thread = nullptr;

// ----- lấy state từ Roblox -----

uintptr_t dataModel() {
    const uintptr_t base = mem::base();
    if (!base || !g_offsets.dataModel) return 0;
    return mem::read<uintptr_t>(base + g_offsets.dataModel);
}

uintptr_t findService(const char* name) {
    const uintptr_t dm = dataModel();
    if (!dm || !g_offsets.findService) return 0;
    using Fn = uintptr_t (*)(uintptr_t, const char*);
    auto fn = reinterpret_cast<Fn>(mem::base() + g_offsets.findService);
    return fn(dm, name);
}

lua_State* globalState() {
    if (!g_offsets.scriptContextState) return nullptr;
    const uintptr_t sc = findService("ScriptContext");
    if (!sc) return nullptr;
    return mem::read<lua_State*>(sc + g_offsets.scriptContextState);
}

void setIdentity(lua_State* L, int identity) {
    if (!L || !g_offsets.identity) return;
    mem::write<int>(reinterpret_cast<uintptr_t>(L) + g_offsets.identity, identity);
}

// ----- chạy script -----

bool runScript(const std::string& src) {
    if (!g_thread) {
        std::printf("[!] chưa kết nối với Roblox\n");
        return false;
    }
    std::string bytecode, err;
    if (!api::compileScript(src.data(), src.size(), bytecode, err)) {
        std::printf("[lỗi compile] %s\n", err.c_str());
        return false;
    }
    if (luau_load(g_thread, "@executor", bytecode.data(), bytecode.size(), 0) != LUA_OK) {
        const char* msg = lua_tolstring(g_thread, -1, nullptr);
        std::printf("[lỗi load] %s\n", msg ? msg : "?");
        lua_settop(g_thread, 0);
        return false;
    }
    if (lua_pcall(g_thread, 0, 0, 0) != LUA_OK) {
        const char* msg = lua_tolstring(g_thread, -1, nullptr);
        std::printf("[lỗi chạy] %s\n", msg ? msg : "?");
        lua_settop(g_thread, 0);
        return false;
    }
    return true;
}

// ----- console -----

void consoleLoop() {
    std::string line;
    std::printf("> ");
    std::fflush(stdout);
    while (std::getline(std::cin, line)) {
        if (line == "exit") break;
        if (line == "clear") {
            system("cls");
        } else if (line.rfind("exec ", 0) == 0) {
            std::ifstream f(line.substr(5));
            if (!f) {
                std::printf("[!] không mở được file\n");
            } else {
                std::stringstream ss;
                ss << f.rdbuf();
                runScript(ss.str());
            }
        } else if (!line.empty()) {
            runScript(line);
        }
        std::printf("> ");
        std::fflush(stdout);
    }
}

DWORD WINAPI initThread(LPVOID) {
    AllocConsole();
    (void)freopen("CONOUT$", "w", stdout);
    (void)freopen("CONOUT$", "w", stderr);
    (void)freopen("CONIN$", "r", stdin);
    SetConsoleTitleW(L"Roblox Executor");
    SetConsoleOutputCP(CP_UTF8);

    std::printf("=== Roblox Executor ===\n");

    if (!luau::resolve()) {
        std::printf("[!] Thiếu hàm Luau (signature):\n");
        luau::reportMissing();
        std::printf("[!] Xem README mục \"Cập nhật offset & signature\".\n");
        consoleLoop();
        return 0;
    }

    lua_State* L = globalState();
    if (!L) {
        std::printf("[!] Không lấy được Luau state.\n");
        std::printf("[!] Kiểm tra dataModel / findService / scriptContextState trong offsets.hpp.\n");
        consoleLoop();
        return 0;
    }

    g_thread = lua_newthread(L);
    setIdentity(g_thread, 7);
    api::registerFunctions(g_thread);

    std::printf("[ok] Đã kết nối. Gõ script, 'exec <file>', 'clear', 'exit'.\n");
    consoleLoop();
    return 0;
}

} // namespace

BOOL APIENTRY DllMain(HMODULE mod, DWORD reason, LPVOID) {
    if (reason == DLL_PROCESS_ATTACH) {
        DisableThreadLibraryCalls(mod);
        CreateThread(nullptr, 0, initThread, nullptr, 0, nullptr);
    }
    return TRUE;
}
