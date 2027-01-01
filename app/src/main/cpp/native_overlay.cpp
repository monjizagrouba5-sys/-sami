#include <jni.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <algorithm>
#include "imgui.h"

namespace {

struct OverlayState {
    ANativeWindow* window = nullptr;
    int width = 0;
    int height = 0;
    float density = 2.0f;
    bool initialized = false;
    bool espEnabled = false;
    bool aimAssist = false;
    float fov = 90.0f;
};

OverlayState g_state;

void ApplyMobileTheme(float density) {
    float clampedDensity = std::clamp(density, 1.5f, 4.0f);

    ImGuiIO& io = ImGui::GetIO();
    io.DisplaySize = ImVec2(
        static_cast<float>(std::max(g_state.width, 1)),
        static_cast<float>(std::max(g_state.height, 1))
    );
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

    ImGui::Begin("Oxide Mod Menu", nullptr, ImGuiWindowFlags_AlwaysAutoResize | ImGuiWindowFlags_NoCollapse);
    ImGui::Text("Renderer: Vulkan Backend");
    ImGui::Text("Resolution: %d x %d | Density: %.2fx", g_state.width, g_state.height, g_state.density);
    ImGui::Separator();

    ImGui::Checkbox("ESP Overlay", &g_state.espEnabled);
    ImGui::Checkbox("Aim Assist", &g_state.aimAssist);
    ImGui::SliderFloat("FOV", &g_state.fov, 60.0f, 140.0f, "%.0f");

    ImGui::Separator();
    ImGui::Text("Status: %s", (g_state.espEnabled || g_state.aimAssist) ? "Active" : "Standby");
    ImGui::End();
}

} // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_com_eni_oxide_overlay_FloatingService_nativeInit(
    JNIEnv* env,
    jobject /* thiz */,
    jobject surface,
    jfloat density
) {
    if (g_state.window) {
        ANativeWindow_release(g_state.window);
        g_state.window = nullptr;
    }

    g_state.window = ANativeWindow_fromSurface(env, surface);
    if (!g_state.window) {
        return JNI_FALSE;
    }

    g_state.width = std::max(ANativeWindow_getWidth(g_state.window), 1);
    g_state.height = std::max(ANativeWindow_getHeight(g_state.window), 1);
    g_state.density = density > 0.0f ? density : 2.0f;

    if (!ImGui::GetCurrentContext()) {
        ImGui::CreateContext();
    }

    ApplyMobileTheme(g_state.density);
    g_state.initialized = true;
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_eni_oxide_overlay_FloatingService_nativeResize(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jint width,
    jint height
) {
    g_state.width = std::max(width, 1);
    g_state.height = std::max(height, 1);
    if (g_state.initialized) {
        ApplyMobileTheme(g_state.density);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_eni_oxide_overlay_FloatingService_nativeRender(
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

    // هنا يتم تمرير ImGui::GetDrawData() إلى حلقة Vulkan الفعلية في vulkan_context.h
}

extern "C" JNIEXPORT void JNICALL
Java_com_eni_oxide_overlay_FloatingService_nativeShutdown(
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
}
