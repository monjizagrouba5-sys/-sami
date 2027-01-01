#include <jni.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <android/log.h>
#include "imgui.h"

#define LOG_TAG "OxideNative"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

template <typename T>
T ClampValue(T value, T low, T high) {
    if (value < low) return low;
    if (value > high) return high;
    return value;
}

struct OverlayState {
    ANativeWindow* window = nullptr;
    int width = 0;
    int height = 0;
    float density = 2.0f;
    bool initialized = false;
    bool aimBotEnabled = false;
    bool espEnabled = false;
    float fov = 90.0f;
};

OverlayState g_state;

void ApplyMobileTheme(float density) {
    float clampedDensity = ClampValue(density, 1.5f, 4.0f);
    int safeWidth = g_state.width > 1 ? g_state.width : 1;
    int safeHeight = g_state.height > 1 ? g_state.height : 1;

    ImGuiIO& io = ImGui::GetIO();
    io.DisplaySize = ImVec2(static_cast<float>(safeWidth), static_cast<float>(safeHeight));
    io.FontGlobalScale = clampedDensity * 0.72f;

    ImGuiStyle& style = ImGui::GetStyle();
    ImGui::StyleColorsDark(&style);
    style.ScaleAllSizes(clampedDensity * 0.65f);
    style.WindowRounding = 12.0f;
    style.FrameRounding = 10.0f;
    style.GrabRounding = 10.0f;
    style.WindowPadding = ImVec2(18.0f, 18.0f);
    style.FramePadding = ImVec2(14.0f, 12.0f);
    style.ItemSpacing = ImVec2(12.0f, 12.0f);
}

void DrawOxideMenu() {
    ImGui::SetNextWindowPos(ImVec2(24.0f, 24.0f), ImGuiCond_FirstUseEver);
    ImGui::SetNextWindowSize(ImVec2(0.0f, 0.0f), ImGuiCond_Always);

    ImGui::Begin(
        "Oxide Mod Menu",
        nullptr,
        ImGuiWindowFlags_AlwaysAutoResize | ImGuiWindowFlags_NoCollapse
    );
    ImGui::Text("Renderer: Vulkan Backend");
    ImGui::Text("Resolution: %d x %d | Density: %.2fx", g_state.width, g_state.height, g_state.density);
    ImGui::Separator();

    ImGui::Checkbox("AimBot", &g_state.aimBotEnabled);
    ImGui::Checkbox("ESP Overlay", &g_state.espEnabled);
    ImGui::SliderFloat("FOV", &g_state.fov, 60.0f, 140.0f, "%.0f");

    ImGui::Separator();
    ImGui::Text("Status: %s", (g_state.aimBotEnabled || g_state.espEnabled) ? "Active" : "Standby");
    ImGui::End();
}

} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_eni_oxide_overlay_OverlayManager_nativeInit(
    JNIEnv* env,
    jobject /* thiz */,
    jobject surface,
    jfloat density
) {
    if (g_state.window) {
        ANativeWindow_release(g_state.window);
        g_state.window = nullptr;
    }

    if (!surface) {
        LOGE("nativeInit received null surface");
        return JNI_FALSE;
    }

    g_state.window = ANativeWindow_fromSurface(env, surface);
    if (!g_state.window) {
        LOGE("ANativeWindow_fromSurface returned null");
        return JNI_FALSE;
    }

    int w = ANativeWindow_getWidth(g_state.window);
    int h = ANativeWindow_getHeight(g_state.window);
    g_state.width = w > 1 ? w : 1;
    g_state.height = h > 1 ? h : 1;
    g_state.density = density > 0.0f ? density : 2.0f;

    if (!ImGui::GetCurrentContext()) {
        ImGui::CreateContext();
    }

    ApplyMobileTheme(g_state.density);
    g_state.initialized = true;
    LOGI("nativeInit ok: %dx%d density=%.2f", g_state.width, g_state.height, g_state.density);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_eni_oxide_overlay_OverlayManager_nativeResize(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jint width,
    jint height
) {
    g_state.width = width > 1 ? width : 1;
    g_state.height = height > 1 ? height : 1;
    if (g_state.initialized) {
        ApplyMobileTheme(g_state.density);
    }
}

JNIEXPORT void JNICALL
Java_com_eni_oxide_overlay_OverlayManager_nativeRender(
    JNIEnv* /* env */,
    jobject /* thiz */
) {
    if (!g_state.initialized || !ImGui::GetCurrentContext()) {
        return;
    }

    ApplyMobileTheme(g_state.density);
    ImGui::NewFrame();
    DrawOxideMenu();
    ImGui::Render();

    // اربط ImGui_ImplVulkan_RenderDrawData(ImGui::GetDrawData(), ...) هنا عند تفعيل Swapchain
}

JNIEXPORT void JNICALL
Java_com_eni_oxide_overlay_OverlayManager_nativeSetConfig(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jboolean aimBot,
    jboolean esp,
    jfloat fov
) {
    g_state.aimBotEnabled = (aimBot == JNI_TRUE);
    g_state.espEnabled = (esp == JNI_TRUE);
    g_state.fov = ClampValue(fov, 60.0f, 140.0f);
}

JNIEXPORT void JNICALL
Java_com_eni_oxide_overlay_OverlayManager_nativeShutdown(
    JNIEnv* /* env */,
    jobject /* thiz */
) {
    g_state.initialized = false;
    if (g_state.window) {
        ANativeWindow_release(g_state.window);
        g_state.window = nullptr;
    }
    if (ImGui::GetCurrentContext()) {
        ImGui::DestroyContext();
    }
    LOGI("nativeShutdown complete");
}

} // extern "C"
