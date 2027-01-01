#pragma once

#include <atomic>
#include <pthread.h>

struct OxideTestState {
    int screenW = 1920;
    int screenH = 1080;
    float fps = 0.0f;
    float uiX = 0.0f;
    float uiY = 0.0f;
    int uiFinger = -1;
    bool uiDown = false;
    bool menuOpen = true;
};

struct OxideTestConfig {
    std::atomic<bool> menu_open{true};
    std::atomic<bool> esp_demo{true};
    std::atomic<bool> fov_circle{true};
    float fov_radius = 160.0f;
    float demo_box_scale = 1.0f;
};

extern pthread_mutex_t g_test_ui_mtx;
extern OxideTestState g_test_ui;
extern OxideTestConfig g_test_cfg;

bool oxide_test_ensure_imgui();
void oxide_test_prepare(int dispW, int dispH);
void oxide_test_draw_frame(int dispW, int dispH);
