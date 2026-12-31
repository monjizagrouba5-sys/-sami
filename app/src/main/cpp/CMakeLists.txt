cmake_minimum_required(VERSION 3.22.1)
project(eni_oxide_overlay LANGUAGES CXX C)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

include(FetchContent)

# جلب ImGui تلقائياً إذا لم يكن موجوداً محلياً
FetchContent_Declare(
    imgui
    GIT_REPOSITORY https://github.com/ocornut/imgui.git
    GIT_TAG v1.90.4
)
FetchContent_MakeAvailable(imgui)

set(SRC_DIR "${CMAKE_CURRENT_SOURCE_DIR}/src")

# ملفات ImGui الأساسية + Backend لـ Android و OpenGL ES 3
set(IMGUI_SOURCES
    ${imgui_SOURCE_DIR}/imgui.cpp
    ${imgui_SOURCE_DIR}/imgui_draw.cpp
    ${imgui_SOURCE_DIR}/imgui_tables.cpp
    ${imgui_SOURCE_DIR}/imgui_widgets.cpp
    ${imgui_SOURCE_DIR}/backends/imgui_impl_android.cpp
    ${imgui_SOURCE_DIR}/backends/imgui_impl_opengl3.cpp
)

add_library(menu SHARED
    ${SRC_DIR}/entry.cpp
    ${SRC_DIR}/hooks.cpp
    ${SRC_DIR}/il2cpp.cpp
    ${SRC_DIR}/menu.cpp
    ${SRC_DIR}/render_gl.cpp
    ${SRC_DIR}/vk_overlay.cpp
    ${SRC_DIR}/aimbot.cpp
    ${SRC_DIR}/esp.cpp
    ${SRC_DIR}/font_data.cpp
    ${IMGUI_SOURCES}
)

# مسارات الـ headers
target_include_directories(menu PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${SRC_DIR}"
    "${imgui_SOURCE_DIR}"
    "${imgui_SOURCE_DIR}/backends"
    "${CMAKE_CURRENT_SOURCE_DIR}/third_party/dobby/include"
)

find_library(log-lib log)
find_library(android-lib android)
find_library(glesv3-lib GLESv3)
find_library(egl-lib EGL)
find_library(vulkan-lib vulkan)

target_link_libraries(menu
    ${log-lib}
    ${android-lib}
    ${glesv3-lib}
    ${egl-lib}
    ${vulkan-lib}
)
