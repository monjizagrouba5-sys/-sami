cmake_minimum_required(VERSION 3.22.1)
project(eni_oxide_overlay LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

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

target_include_directories(menu PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${SRC_DIR}"
)

find_library(log-lib log)
find_library(glesv3-lib GLESv3)
find_library(egl-lib EGL)
find_library(vulkan-lib vulkan)

target_link_libraries(menu
    ${log-lib}
    ${glesv3-lib}
    ${egl-lib}
    ${vulkan-lib}
)
