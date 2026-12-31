#include <windows.h>
#include <wchar.h>
#ifdef COSTS
#define NAME L"Cost Editor"
#define START L"\"%s\" -cp \"%s\\launcher\\launcher.jar\" apoc.CostEditor \"%s\""
#else
#define NAME L"DowCraft Apocalypse"
#define START L"\"%s\" -jar \"%s\\launcher\\launcher.jar\" \"%s\""
#endif
/* Finds Melty's own Java and opens the launcher window with it. */
static int look(wchar_t *out, const wchar_t *base, const wchar_t *mask) {
    wchar_t p[1024]; WIN32_FIND_DATAW f; int ok = 0;
    _snwprintf(p, 1023, L"%s\\%s", base, mask);
    HANDLE h = FindFirstFileW(p, &f);
    if (h == INVALID_HANDLE_VALUE) return 0;
    do {
        if (!(f.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY) || f.cFileName[0] == L'.') continue;
        wchar_t d[1024], j[1024];
        _snwprintf(d, 1023, L"%s\\%s", base, f.cFileName);
        _snwprintf(j, 1023, L"%s\\bin\\javaw.exe", d);
        if (GetFileAttributesW(j) != INVALID_FILE_ATTRIBUTES) { wcscpy(out, j); ok = 1; }
        else if (wcscmp(mask, L"*jdk-21*") != 0 && look(out, d, L"*jdk-21*")) ok = 1;
    } while (!ok && FindNextFileW(h, &f));
    FindClose(h);
    return ok;
}
int WINAPI wWinMain(HINSTANCE a, HINSTANCE b, PWSTR c, int d) {
    static wchar_t me[1024], app[1024], base[1024], java[1024], cmd[4096];
    GetModuleFileNameW(NULL, me, 1023);
    wchar_t *s = wcsrchr(me, L'\\'); if (s) *s = 0;
    GetEnvironmentVariableW(L"APPDATA", app, 1023);
    _snwprintf(base, 1023, L"%s\\Melty\\mods\\shared\\minecraft\\runtimes", app);
    if (!look(java, base, L"temurin-21*")) {
        MessageBoxW(NULL, L"Melty's Minecraft files were not found.\nStart Dawn of War once from Melty, then try again.", NAME, MB_ICONWARNING);
        return 1;
    }
    _snwprintf(cmd, 4095, START, java, me, me);
    STARTUPINFOW si; PROCESS_INFORMATION pi; ZeroMemory(&si, sizeof si); si.cb = sizeof si;
    if (!CreateProcessW(NULL, cmd, NULL, NULL, FALSE, 0, NULL, me, &si, &pi)) {
        MessageBoxW(NULL, L"Java could not be started.", NAME, MB_ICONWARNING);
        return 1;
    }
    return 0;
}
