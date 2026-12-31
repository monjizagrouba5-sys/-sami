#include "hooks.h"

#include <android/log.h>
#include <shadowhook.h>
#include <cstdint>

#define HOOK_LOG_TAG "OxideShadowHook"
#define HOOK_LOGI(...) __android_log_print(ANDROID_LOG_INFO, HOOK_LOG_TAG, __VA_ARGS__)
#define HOOK_LOGE(...) __android_log_print(ANDROID_LOG_ERROR, HOOK_LOG_TAG, __VA_ARGS__)

namespace {

struct HookEntry {
    void *stub = nullptr;
    void *target = nullptr;
    void *replacement = nullptr;
    void **orig_out = nullptr;
};

constexpr int kMaxHooks = 32;
HookEntry g_hooks[kMaxHooks];
int g_hook_count = 0;
bool g_shadowhook_initialized = false;

} // namespace

extern "C" {

void oxide_hook_init(void) {
    if (g_shadowhook_initialized) {
        return;
    }
    const int mode = SHADOWHOOK_MODE_SHARED;
    const bool debug = false;
    const int result = shadowhook_init(mode, debug);
    if (result == 0) {
        g_shadowhook_initialized = true;
        HOOK_LOGI("ShadowHook initialized (shared mode)");
    } else {
        HOOK_LOGE("ShadowHook init failed with code: %d", result);
    }
}

bool oxide_hook_install(void *target, void *replacement, void **orig_out) {
    if (target == nullptr || replacement == nullptr) {
        HOOK_LOGE("Invalid hook target or replacement pointer");
        return false;
    }

    oxide_hook_init();

    if (g_hook_count >= kMaxHooks) {
        HOOK_LOGE("Hook table full (%d)", kMaxHooks);
        return false;
    }

    void *orig_fn = nullptr;
    void *stub = shadowhook_hook_func_addr(target, replacement, &orig_fn);
    if (stub == nullptr) {
        const int err = shadowhook_get_errno();
        HOOK_LOGE("shadowhook_hook_func_addr failed for %p (errno=%d)", target, err);
        return false;
    }

    if (orig_out != nullptr) {
        *orig_out = orig_fn;
    }

    g_hooks[g_hook_count++] = HookEntry{stub, target, replacement, orig_out};
    return true;
}

void oxide_hook_remove_all(void) {
    for (int i = 0; i < g_hook_count; ++i) {
        if (g_hooks[i].stub != nullptr) {
            shadowhook_unhook(g_hooks[i].stub);
            g_hooks[i].stub = nullptr;
        }
    }
    g_hook_count = 0;
}

} // extern "C"
