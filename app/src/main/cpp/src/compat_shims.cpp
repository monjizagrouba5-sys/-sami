#include "features.hpp"
#include "state.hpp"
#include "il2cpp.hpp"

#include <pthread.h>
#include <cstdint>

#ifndef WEAPON_NAME_LEN
#define WEAPON_NAME_LEN 64
#endif

#ifndef MAX_WEAPONS
#define MAX_WEAPONS 128
#endif

// ---- Config & pending state ----
__attribute__((weak)) decltype(g_cfg) g_cfg{};
__attribute__((weak)) decltype(g_pending) g_pending{};

// ---- UI & IL2CPP fallback state ----
__attribute__((weak)) pthread_mutex_t g_ui_mtx = PTHREAD_MUTEX_INITIALIZER;
__attribute__((weak)) UiState g_ui{};
__attribute__((weak)) bool g_il2cpp_ready = false;

// ---- Weapons & Aim HUD state ----
__attribute__((weak)) int g_weapon_count = 0;
__attribute__((weak)) char g_weapon_names[MAX_WEAPONS][WEAPON_NAME_LEN] = {{0}};
__attribute__((weak)) bool g_aim_valid = false;
__attribute__((weak)) char g_aim_name[64] = {0};

// ---- Hook entrypoints referenced by entry.cpp ----
__attribute__((weak)) void install_vk_hooks() {}
__attribute__((weak)) void install_il2cpp_hooks() {}
