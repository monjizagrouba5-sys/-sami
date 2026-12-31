// ================================================================================
// Original upload at: @imguisource_bot
// Channels: @ImGui_Source_FIXNEY (ImGui Source), @il2cpp_src (shit src 🧨)
// ================================================================================

// OpenGL ES overlay path: hooks eglSwapBuffers and draws ImGui on top of the game frame.
#include "features.hpp"
#include "log.hpp"

#include <EGL/egl.h>
#include <GLES3/gl3.h>
#include <dlfcn.h>
#include <shadowhook.h>

#include "imgui.h"
#include "backends/imgui_impl_opengl3.h"

typedef EGLBoolean (*PFN_eglSwapBuffers_t)(EGLDisplay, EGLSurface);

static PFN_eglSwapBuffers_t orig_eglSwapBuffers = nullptr;
static void* g_eglSwapStub = nullptr;
static bool g_glInited = false;
static bool g_glFailed = false;
static void* g_eglHandle = nullptr;

static int g_glSwapCalls = 0;

// IMPORTANT: the overlay is intentionally NOT gated on g_il2cpp_ready.
// The «CG» button/menu only needs ImGui + a GL context; gameplay hooks are
// irrelevant for showing it. A single failed IL2CPP hook must never hide the menu.
static EGLBoolean hook_eglSwapBuffers(EGLDisplay dpy, EGLSurface surface) {
    int call = ++g_glSwapCalls;
    if (!g_glFailed) {
        EGLContext ctx = eglGetCurrentContext();
        EGLint w = 0, h = 0;
        bool ok = ctx != EGL_NO_CONTEXT && surface != EGL_NO_SURFACE && dpy != EGL_NO_DISPLAY &&
                  eglQuerySurface(dpy, surface, EGL_WIDTH, &w) && eglQuerySurface(dpy, surface, EGL_HEIGHT, &h) &&
                  w > 0 && h > 0;
        if (call <= 2) {
            LOGI("GL swap #%d: dpy=%p surf=%p ctx=%p %dx%d inited=%d il2cpp=%d", call, (void*)dpy,
                 (void*)surface, (void*)ctx, (int)w, (int)h, (int)g_glInited, (int)g_il2cpp_ready);
        }
        if (ok) {
            if (!g_glInited) {
                if (ensure_imgui_context()) {
                    if (ImGui_ImplOpenGL3_Init("#version 300 es")) {
                        g_glInited = true;
                        LOGI("GL overlay: ImGui OpenGL3 (ES3) initialized %dx%d", (int)w, (int)h);
                    } else {
                        g_glFailed = true;
                        LOGE("GL overlay: ImGui_ImplOpenGL3_Init failed");
                    }
                } else {
                    g_glFailed = true;
                }
            }

            if (g_glInited) {
                ImGuiIO& io = ImGui::GetIO();
                io.DisplaySize = ImVec2((float)w, (float)h);
                io.DisplayFramebufferScale = ImVec2(1.f, 1.f);
                ImGui_ImplOpenGL3_NewFrame();
                ui_prepare((int)w, (int)h);
                ImGui::NewFrame();
                draw_frame((int)w, (int)h);
                ImGui::Render();

                GLint prevFbo = 0;
                glGetIntegerv(GL_FRAMEBUFFER_BINDING, &prevFbo);
                if (prevFbo != 0) glBindFramebuffer(GL_FRAMEBUFFER, 0);
                glViewport(0, 0, w, h);
                ImGui_ImplOpenGL3_RenderDrawData(ImGui::GetDrawData());
                if (prevFbo != 0) glBindFramebuffer(GL_FRAMEBUFFER, prevFbo);
            }
        }
    }
    return orig_eglSwapBuffers ? orig_eglSwapBuffers(dpy, surface) : EGL_FALSE;
}

bool install_gl_hook() {
    if (orig_eglSwapBuffers) return true;

    static bool s_hookInitDone = false;
    if (!s_hookInitDone) {
        int init_rc = shadowhook_init(SHADOWHOOK_MODE_SHARED, false);
        s_hookInitDone = (init_rc == 0 || init_rc == 1); // 0 = ok, already initialized in some builds
        if (!s_hookInitDone) {
            LOGE("shadowhook_init failed: rc=%d errno=%d", init_rc, shadowhook_get_errno());
        }
    }

    if (!g_eglHandle) g_eglHandle = dlopen("libEGL.so", RTLD_NOW | RTLD_NOLOAD);
    if (!g_eglHandle) g_eglHandle = dlopen("libEGL.so", RTLD_NOW);
    void* sym = g_eglHandle ? dlsym(g_eglHandle, "eglSwapBuffers") : nullptr;
    if (!sym) sym = dlsym(RTLD_DEFAULT, "eglSwapBuffers");
    if (!sym) {
        LOGE("eglSwapBuffers not found");
        return false;
    }

    void* orig_fn = nullptr;
    void* stub = shadowhook_hook_func_addr(sym, (void*)hook_eglSwapBuffers, &orig_fn);
    if (!stub) {
        LOGE("eglSwapBuffers hook failed: sym=%p errno=%d", sym, shadowhook_get_errno());
        return false;
    }

    g_eglSwapStub = stub;
    orig_eglSwapBuffers = reinterpret_cast<PFN_eglSwapBuffers_t>(orig_fn);
    LOGI("eglSwapBuffers hook: sym=%p stub=%p tramp=%p", sym, stub, (void*)orig_eglSwapBuffers);
    return true;
}
