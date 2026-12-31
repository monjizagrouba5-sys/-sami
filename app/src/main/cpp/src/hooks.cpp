#include <shadowhook.h>

static void *g_hook_stub = nullptr;
static orig_fn_t g_orig_fn = nullptr; // استبدلها بنوع الدالة الحقيقي لديك

void install_hooks() {
    // في ShadowHook يتم تهيئة المكتبة مرة واحدة (يفضل في JNI_OnLoad أو قبل أول hook)
    shadowhook_init(SHADOWHOOK_MODE_SHARED, false);

    // مثال استبدال DobbyHook(target, replacement, &orig):
    g_hook_stub = shadowhook_hook_func_addr(
        target_addr,
        reinterpret_cast<void *>(replacement_fn),
        reinterpret_cast<void **>(&g_orig_fn)
    );
}

void remove_hooks() {
    if (g_hook_stub != nullptr) {
        shadowhook_unhook(g_hook_stub);
        g_hook_stub = nullptr;
    }
}
