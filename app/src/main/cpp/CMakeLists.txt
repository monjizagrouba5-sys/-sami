cmake_minimum_required(VERSION 3.22.1)
project(eni_oxide_overlay LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(SRC_DIR "${CMAKE_CURRENT_SOURCE_DIR}/src")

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
)

target_include_directories(menu PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}" "${SRC_DIR}")
target_link_libraries(menu log GLESv3 EGL vulkan)
