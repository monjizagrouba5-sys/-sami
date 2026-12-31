#include "features.hpp"
#include "state.hpp"
#include "il2cpp.hpp"
#include "config.hpp"

#include <pthread.h>
#include <cstdint>

// ---- Config & pending state ----
__attribute__((weak)) decltype(g_cfg) g_cfg{};
__attribute__((weak)) decltype(g_pending) g_pending{};

// ---- UI & IL2CPP fallback state ----
__attribute__((weak)) pthread_mutex_t g_ui_mtx = PTHREAD_MUTEX_INITIALIZER;
__attribute__((weak)) UiState g_ui{};
__attribute__((weak)) bool g_il2cpp_ready = false;

// ---- ESP HUD state ----
__attribute__((weak)) decltype(g_esp_idx) g_esp_idx = 0;
__attribute__((weak)) decltype(g_esp) g_esp{};

// ---- Weapons & Aim HUD state ----
__attribute__((weak)) int g_weapon_count = 0;
__attribute__((weak)) char g_weapon_names[MAX_WEAPONS][WEAPON_NAME_LEN] = {{0}};
__attribute__((weak)) bool g_aim_valid = false;
__attribute__((weak)) char g_aim_name[28] = {0};

// ---- Hook entrypoints referenced by entry.cpp ----
__attribute__((weak)) bool install_vk_hooks() { return false; }
__attribute__((weak)) bool install_il2cpp_hooks() { return false; }
