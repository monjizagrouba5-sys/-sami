#include "oxide_test_overlay.hpp"
#include "imgui.h"

#include <cmath>
#include <cstdio>

pthread_mutex_t g_test_ui_mtx = PTHREAD_MUTEX_INITIALIZER;
OxideTestState g_test_ui{};
OxideTestConfig g_test_cfg{};

namespace {

pthread_mutex_t g_ctx_mtx = PTHREAD_MUTEX_INITIALIZER;
bool g_ctx_ready = false;
float g_scale = 1.0f;

void apply_scale(float target) {
    if (target <= 0.25f || std::fabs(target - g_scale) < 0.01f) return;
    ImGui::GetStyle().ScaleAllSizes(target / g_scale);
    g_scale = target;
}

void draw_fab(ImDrawList* dl, float s) {
    const float x = 16.0f * s;
    const float y = 16.0f * s;
    const float w = 132.0f * s;
    const float h = 58.0f * s;

    dl->AddRectFilled(ImVec2(x, y), ImVec2(x + w, y + h),
                      IM_COL32(20, 26, 40, 235), 12.0f * s);
    dl->AddRect(ImVec2(x, y), ImVec2(x + w, y + h),
                IM_COL32(80, 175, 255, 255), 12.0f * s, 0, 2.5f * s);

    ImFont* font = ImGui::GetFont();
    if (font) {
        const char* label = "OXIDE";
        const float fs = 24.0f * s;
        ImVec2 ts = font->CalcTextSizeA(fs, 1000.0f, 0.0f, label);
        dl->AddText(font, fs,
                    ImVec2(x + (w - ts.x) * 0.5f, y + (h - ts.y) * 0.5f),
                    IM_COL32(255, 255, 255, 255), label);
    }
}

void draw_demo_esp(ImDrawList* dl, int dispW, int dispH, float s) {
    // صندوق وهمي في منتصف الشاشة لاختبار الشفافية والـ clipping فقط
    const float boxW = 120.0f * s * g_test_cfg.demo_box_scale;
    const float boxH = 220.0f * s * g_test_cfg.demo_box_scale;
    const float cx = dispW * 0.5f;
    const float cy = dispH * 0.5f;

    ImVec2 p0(cx - boxW * 0.5f, cy - boxH * 0.5f);
    ImVec2 p1(cx + boxW * 0.5f, cy + boxH * 0.5f);

    dl->AddRect(p0, p1, IM_COL32(0, 255, 160, 220), 4.0f * s, 0, 2.0f * s);
    dl->AddText(ImVec2(p0.x, p0.y - 22.0f * s),
                IM_COL32(180, 255, 210, 255), "TEST TARGET [NO GAME DATA]");
}

void draw_fov_circle(ImDrawList* dl, int dispW, int dispH, float s) {
    const float r = g_test_cfg.fov_radius * s;
    dl->AddCircle(ImVec2(dispW * 0.5f, dispH * 0.5f), r,
                  IM_COL32(90, 190, 255, 170), 64, 2.0f * s);
}

} // namespace

bool oxide_test_ensure_imgui() {
    pthread_mutex_lock(&g_ctx_mtx);
    if (!g_ctx_ready) {
        if (ImGui::GetCurrentContext() == nullptr) {
            ImGui::CreateContext();
            ImGuiIO& io = ImGui::GetIO();
            io.IniFilename = nullptr;
            io.LogFilename = nullptr;
            io.BackendPlatformName = "oxide_test_android";
            io.Fonts->AddFontDefault();
            io.Fonts->Build();
            ImGui::StyleColorsDark();
            g_scale = 1.0f;
        }
        g_ctx_ready = true;
    }
    pthread_mutex_unlock(&g_ctx_mtx);
    return g_ctx_ready;
}

void oxide_test_prepare(int dispW, int dispH) {
    ImGuiIO& io = ImGui::GetIO();
    io.DisplaySize = ImVec2((float)dispW, (float)dispH);
    io.DisplayFramebufferScale = ImVec2(1.0f, 1.0f);

    float s = (float)dispH / 1080.0f;
    if (s < 0.6f) s = 0.6f;
    apply_scale(s);

    OxideTestState snap{};
    pthread_mutex_lock(&g_test_ui_mtx);
    snap = g_test_ui;
    pthread_mutex_unlock(&g_test_ui_mtx);

    const float sx = snap.screenW > 0 ? (float)dispW / (float)snap.screenW : 1.0f;
    const float sy = snap.screenH > 0 ? (float)dispH / (float)snap.screenH : 1.0f;
    const float mx = snap.uiX * sx;
    const float my = (float)dispH - snap.uiY * sy;

    static bool prevDown = false;
    if (snap.menuOpen || snap.uiDown || prevDown) {
        io.AddMousePosEvent(mx, my);
    }
    if (snap.uiDown != prevDown) {
        io.AddMouseButtonEvent(0, snap.uiDown);
        prevDown = snap.uiDown;
    }
}

void oxide_test_draw_frame(int dispW, int dispH) {
    if (dispW <= 0 || dispH <= 0) return;

    float s = (float)dispH / 1080.0f;
    if (s < 0.6f) s = 0.6f;

    ImDrawList* bg = ImGui::GetBackgroundDrawList();
    draw_fab(bg, s);

    if (g_test_cfg.esp_demo.load(std::memory_order_relaxed)) {
        draw_demo_esp(bg, dispW, dispH, s);
    }
    if (g_test_cfg.fov_circle.load(std::memory_order_relaxed)) {
        draw_fov_circle(bg, dispW, dispH, s);
    }

    if (g_test_cfg.menu_open.load(std::memory_order_relaxed)) {
        ImGui::SetNextWindowPos(ImVec2(24.0f * s, 90.0f * s), ImGuiCond_FirstUseEver);
        ImGui::SetNextWindowSize(ImVec2(440.0f * s, 320.0f * s), ImGuiCond_FirstUseEver);

        ImGui::Begin("Oxide Overlay Sandbox", nullptr, ImGuiWindowFlags_NoCollapse);
        ImGui::TextColored(ImVec4(0.45f, 0.85f, 1.0f, 1.0f),
                           "Mode: SANDBOX / NO IL2CPP HOOKS");
        ImGui::Separator();

        bool espOn = g_test_cfg.esp_demo.load();
        if (ImGui::Checkbox("Draw Test Box (ESP UI)", &espOn)) {
            g_test_cfg.esp_demo.store(espOn);
        }

        bool fovOn = g_test_cfg.fov_circle.load();
        if (ImGui::Checkbox("Draw FOV Circle", &fovOn)) {
            g_test_cfg.fov_circle.store(fovOn);
        }

        ImGui::SliderFloat("FOV Radius", &g_test_cfg.fov_radius, 40.0f, 420.0f, "%.0f");
        ImGui::SliderFloat("Test Box Scale", &g_test_cfg.demo_box_scale, 0.5f, 1.8f, "%.2f");

        ImGui::Separator();
        ImGui::Text("Display: %dx%d", dispW, dispH);
        if (ImGui::Button("Hide Menu")) {
            g_test_cfg.menu_open.store(false);
        }
        ImGui::End();
    }
}
