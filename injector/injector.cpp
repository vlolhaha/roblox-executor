// injector.cpp - nạp executor.dll vào RobloxPlayerBeta.exe
// Build x64 trên Windows. Chạy sau khi đã mở Roblox.
#include <windows.h>
#include <tlhelp32.h>

#include <iostream>
#include <cstring>
#include <string>

static DWORD findProcess(const wchar_t* name) {
    HANDLE snap = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
    if (snap == INVALID_HANDLE_VALUE) return 0;
    PROCESSENTRY32W pe{};
    pe.dwSize = sizeof(pe);
    DWORD pid = 0;
    if (Process32FirstW(snap, &pe)) {
        do {
            if (_wcsicmp(pe.szExeFile, name) == 0) {
                pid = pe.th32ProcessID;
                break;
            }
        } while (Process32NextW(snap, &pe));
    }
    CloseHandle(snap);
    return pid;
}

static bool inject(DWORD pid, const std::wstring& dllPath) {
    HANDLE proc = OpenProcess(PROCESS_ALL_ACCESS, FALSE, pid);
    if (!proc) {
        std::wcerr << L"OpenProcess lỗi " << GetLastError()
                   << L" (thử chạy injector as admin)\n";
        return false;
    }

    const size_t size = (dllPath.size() + 1) * sizeof(wchar_t);
    void* remote = VirtualAllocEx(proc, nullptr, size, MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE);
    if (!remote) {
        CloseHandle(proc);
        return false;
    }

    bool ok = WriteProcessMemory(proc, remote, dllPath.c_str(), size, nullptr);
    if (ok) {
        FARPROC addr = GetProcAddress(GetModuleHandleW(L"kernel32.dll"), "LoadLibraryW");
        LPTHREAD_START_ROUTINE loadLibrary = nullptr;
        static_assert(sizeof(loadLibrary) == sizeof(addr), "kích thước con trỏ khác nhau");
        std::memcpy(&loadLibrary, &addr, sizeof(addr));
        HANDLE th = CreateRemoteThread(proc, nullptr, 0, loadLibrary, remote, 0, nullptr);
        if (th) {
            WaitForSingleObject(th, 10000);
            CloseHandle(th);
        } else {
            ok = false;
        }
    }

    VirtualFreeEx(proc, remote, 0, MEM_RELEASE);
    CloseHandle(proc);
    return ok;
}

int wmain(int argc, wchar_t** argv) {
    const wchar_t* dll = argc > 1 ? argv[1] : L"executor.dll";

    DWORD pid = findProcess(L"RobloxPlayerBeta.exe");
    if (!pid) {
        std::wcerr << L"Không thấy RobloxPlayerBeta.exe. Mở Roblox trước.\n";
        return 1;
    }

    wchar_t full[MAX_PATH]{};
    GetFullPathNameW(dll, MAX_PATH, full, nullptr);

    if (!inject(pid, full)) {
        std::wcerr << L"Inject thất bại.\n";
        return 1;
    }
    std::wcout << L"Inject xong vào PID " << pid << L".\n";
    return 0;
}
