// api.cpp - API dành cho script Luau:
// print, warn, getgenv, request, http_get, loadstring
#include "api.hpp"

#include <windows.h>
#include <winhttp.h>

#include <cstdio>
#include <exception>
#include <map>
#include <string>

#include "luau.hpp"

#ifdef EXECUTOR_HAS_LUAU_COMPILER
#include <Luau/Compiler.h>
#endif

namespace {

// ---------- tiện ích stack ----------

std::string argString(lua_State* L, int idx) {
    size_t len = 0;
    const char* s = lua_tolstring(L, idx, &len);
    return s ? std::string(s, len) : std::string();
}

// đẩy globals[name] lên stack
void pushGlobal(lua_State* L, const char* name) {
    lua_rawgeti(L, LUA_REGISTRYINDEX, LUA_RIDX_GLOBALS);
    lua_getfield(L, -1, name);
    lua_remove(L, -2);
}

// ---------- HTTP qua WinHTTP ----------

struct HttpResponse {
    int status = 0;
    std::string body;
};

std::wstring widen(const std::string& s) {
    if (s.empty()) return L"";
    int n = MultiByteToWideChar(CP_UTF8, 0, s.data(), (int)s.size(), nullptr, 0);
    std::wstring w(n, L'\0');
    MultiByteToWideChar(CP_UTF8, 0, s.data(), (int)s.size(), w.data(), n);
    return w;
}

bool httpRequest(const std::string& url, const std::string& method, const std::string& body,
                 const std::map<std::string, std::string>& headers, HttpResponse& out) {
    std::wstring wurl = widen(url);
    URL_COMPONENTS uc{};
    uc.dwStructSize = sizeof(uc);
    uc.dwSchemeLength = uc.dwHostNameLength = uc.dwUrlPathLength = uc.dwExtraInfoLength = (DWORD)-1;
    if (!WinHttpCrackUrl(wurl.c_str(), 0, 0, &uc)) return false;

    std::wstring host(uc.lpszHostName, uc.dwHostNameLength);
    std::wstring path(uc.lpszUrlPath, uc.dwUrlPathLength);
    if (uc.dwExtraInfoLength) path.append(uc.lpszExtraInfo, uc.dwExtraInfoLength);
    if (path.empty()) path = L"/";
    const bool https = uc.nScheme == INTERNET_SCHEME_HTTPS;

    HINTERNET session = WinHttpOpen(L"RobloxExecutor/1.0", WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY,
                                    WINHTTP_NO_PROXY_NAME, WINHTTP_NO_PROXY_BYPASS, 0);
    if (!session) return false;

    bool ok = false;
    HINTERNET connect = WinHttpConnect(session, host.c_str(), uc.nPort, 0);
    if (connect) {
        std::wstring wmethod = widen(method);
        HINTERNET request = WinHttpOpenRequest(connect, wmethod.c_str(), path.c_str(), nullptr,
                                               WINHTTP_NO_REFERER, WINHTTP_DEFAULT_ACCEPT_TYPES,
                                               https ? WINHTTP_FLAG_SECURE : 0);
        if (request) {
            std::wstring headerBlock;
            for (const auto& [k, v] : headers) headerBlock += widen(k) + L": " + widen(v) + L"\r\n";

            ok = WinHttpSendRequest(request,
                                    headerBlock.empty() ? WINHTTP_NO_ADDITIONAL_HEADERS
                                                        : headerBlock.c_str(),
                                    (DWORD)headerBlock.size(),
                                    body.empty() ? WINHTTP_NO_REQUEST_DATA : (LPVOID)body.data(),
                                    (DWORD)body.size(), (DWORD)body.size(), 0) &&
                 WinHttpReceiveResponse(request, nullptr);

            if (ok) {
                DWORD status = 0, len = sizeof(status);
                WinHttpQueryHeaders(request, WINHTTP_QUERY_STATUS_CODE | WINHTTP_QUERY_FLAG_NUMBER,
                                    WINHTTP_HEADER_NAME_BY_INDEX, &status, &len,
                                    WINHTTP_NO_HEADER_INDEX);
                out.status = (int)status;
                DWORD avail = 0;
                do {
                    if (!WinHttpQueryDataAvailable(request, &avail) || avail == 0) break;
                    std::string chunk(avail, '\0');
                    DWORD read = 0;
                    if (!WinHttpReadData(request, chunk.data(), avail, &read)) break;
                    chunk.resize(read);
                    out.body += chunk;
                } while (true);
            }
            WinHttpCloseHandle(request);
        }
        WinHttpCloseHandle(connect);
    }
    WinHttpCloseHandle(session);
    return ok;
}

// ---------- hàm expose cho script ----------

int api_print(lua_State* L) {
    const int n = lua_gettop(L);
    std::string line;
    for (int i = 1; i <= n; ++i) {
        if (i > 1) line += '\t';
        switch (lua_type(L, i)) {
        case LUA_TSTRING:
            line += argString(L, i);
            break;
        case LUA_TNUMBER: {
            char buf[64];
            std::snprintf(buf, sizeof buf, "%g", lua_tonumber(L, i));
            line += buf;
            break;
        }
        case LUA_TBOOLEAN:
            line += lua_toboolean(L, i) ? "true" : "false";
            break;
        case LUA_TNIL:
            line += "nil";
            break;
        default:
            line += "<value>";
            break;
        }
    }
    std::printf("[script] %s\n", line.c_str());

    // chuyển tiếp cho print gốc của Roblox (đã lưu ở _print)
    pushGlobal(L, "_print");
    if (lua_type(L, -1) == LUA_TFUNCTION) {
        lua_insert(L, 1);
        lua_pcall(L, n, 0, 0);
    } else {
        lua_settop(L, 0);
    }
    return 0;
}

int api_warn(lua_State* L) {
    const int n = lua_gettop(L);
    std::string line;
    for (int i = 1; i <= n; ++i) {
        if (i > 1) line += '\t';
        line += argString(L, i);
    }
    std::fprintf(stderr, "[warn] %s\n", line.c_str());
    lua_settop(L, 0);
    return 0;
}

int api_getgenv(lua_State* L) {
    lua_rawgeti(L, LUA_REGISTRYINDEX, LUA_RIDX_GLOBALS);
    return 1;
}

int api_request(lua_State* L) {
    if (lua_type(L, 1) != LUA_TTABLE) {
        lua_pushstring(L, "request: cần table { url = ... }");
        return lua_error(L);
    }
    lua_getfield(L, 1, "url");
    std::string url = argString(L, -1);
    lua_settop(L, 1);

    lua_getfield(L, 1, "method");
    std::string method = argString(L, -1);
    lua_settop(L, 1);
    if (method.empty()) method = "GET";

    lua_getfield(L, 1, "body");
    std::string body = argString(L, -1);
    lua_settop(L, 1);

    std::map<std::string, std::string> headers;
    lua_getfield(L, 1, "headers");
    if (lua_type(L, -1) == LUA_TTABLE) {
        lua_pushnil(L);
        while (lua_next(L, -2) != 0) {
            headers[argString(L, -2)] = argString(L, -1);
            lua_settop(L, -2); // bỏ value, giữ key
        }
    }
    lua_settop(L, 0);

    if (url.empty()) {
        lua_pushnil(L);
        lua_pushstring(L, "request: thiếu url");
        return 2;
    }

    HttpResponse res;
    if (!httpRequest(url, method, body, headers, res)) {
        lua_pushnil(L);
        lua_pushstring(L, "request: lỗi kết nối HTTP");
        return 2;
    }

    lua_createtable(L, 0, 3);
    lua_pushnumber(L, res.status);
    lua_setfield(L, -2, "status");
    lua_pushboolean(L, res.status >= 200 && res.status < 300);
    lua_setfield(L, -2, "ok");
    lua_pushlstring(L, res.body.data(), res.body.size());
    lua_setfield(L, -2, "body");
    return 1;
}

int api_http_get(lua_State* L) {
    std::string url = argString(L, 1);
    HttpResponse res;
    if (url.empty() || !httpRequest(url, "GET", "", {}, res)) {
        lua_pushnil(L);
        lua_pushstring(L, "http_get: lỗi HTTP");
        return 2;
    }
    lua_pushlstring(L, res.body.data(), res.body.size());
    return 1;
}

bool compileSource(const char* src, size_t len, std::string& bytecode, std::string& err) {
#ifdef EXECUTOR_HAS_LUAU_COMPILER
    try {
        bytecode = Luau::compile(std::string(src, len));
        return true;
    } catch (const std::exception& e) {
        err = e.what();
    } catch (...) {
        err = "lỗi compile Luau";
    }
    return false;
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

int api_loadstring(lua_State* L) {
    size_t len = 0;
    const char* src = lua_tolstring(L, 1, &len);
    if (!src) {
        lua_pushnil(L);
        lua_pushstring(L, "loadstring: cần string");
        return 2;
    }
    std::string bytecode, err;
    if (!compileSource(src, len, bytecode, err)) {
        lua_pushnil(L);
        lua_pushstring(L, err.c_str());
        return 2;
    }
    if (luau_load(L, "@executor", bytecode.data(), bytecode.size(), 0) != LUA_OK) {
        // luau_load đã đẩy thông báo lỗi; đổi thành (nil, err)
        lua_pushnil(L);
        lua_insert(L, 1);
        return 2;
    }
    return 1;
}

void setFn(lua_State* L, const char* name, lua_CFunction fn) {
    lua_pushcclosure(L, fn, 0);
    lua_setfield(L, -2, name);
}

} // namespace

namespace api {

void registerFunctions(lua_State* L) {
    lua_rawgeti(L, LUA_REGISTRYINDEX, LUA_RIDX_GLOBALS); // [G]

    // giữ print gốc, thay bằng bản log ra console ngoài
    lua_getfield(L, -1, "print");
    lua_setfield(L, -2, "_print");

    setFn(L, "print", api_print);
    setFn(L, "warn", api_warn);
    setFn(L, "getgenv", api_getgenv);
    setFn(L, "request", api_request);
    setFn(L, "http_get", api_http_get);
    setFn(L, "loadstring", api_loadstring);

    lua_settop(L, 0);
}

bool compileScript(const char* src, size_t len, std::string& bytecode, std::string& err) {
    return compileSource(src, len, bytecode, err);
}

} // namespace api
