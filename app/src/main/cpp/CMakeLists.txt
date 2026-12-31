cmake_minimum_required(VERSION 3.22.1)
project(menu LANGUAGES C CXX ASM)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

if(POLICY CMP0135)
    cmake_policy(SET CMP0135 NEW)
endif()

include(FetchContent)

# ---- ImGui ----
FetchContent_Declare(
    imgui
    GIT_REPOSITORY https://github.com/ocornut/imgui.git
    GIT_TAG v1.91.9b
    GIT_SHALLOW TRUE
)
FetchContent_MakeAvailable(imgui)

# ---- Dobby ----
set(DOBBY_DEBUG OFF CACHE BOOL "" FORCE)
set(DOBBY_GENERATE_SHARED OFF CACHE BOOL "" FORCE)
set(DOBBY_BUILD_EXAMPLE OFF CACHE BOOL "" FORCE)
set(DOBBY_BUILD_TEST OFF CACHE BOOL "" FORCE)
set(NEAR_BRANCH_TRAMPOLINE ON CACHE BOOL "" FORCE)
set(FULL_FLOATING_POINT_REGISTER_TRAMPOLINE ON CACHE BOOL "" FORCE)

FetchContent_Declare(
    dobby
    GIT_REPOSITORY https://github.com/jmpews/Dobby.git
    GIT_TAG master
    GIT_SHALLOW TRUE
)
FetchContent_MakeAvailable(dobby)
FetchContent_GetProperties(dobby SOURCE_DIR DOBBY_SRC_DIR POPULATED DOBBY_POPULATED)

# ---- Patch Dobby ClosureTrampolineARM64.cc for Android ELF arm64-v8a ----
if(ANDROID AND CMAKE_ANDROID_ARCH_ABI STREQUAL "arm64-v8a" AND DOBBY_POPULATED)
    find_package(Python3 COMPONENTS Interpreter QUIET)
    if(Python3_Interpreter_FOUND)
        execute_process(
            COMMAND "${Python3_EXECUTABLE}" -c [=[
import pathlib, re, sys

root = pathlib.Path(sys.argv[1])
targets = list(root.rglob("ClosureTrampolineARM64.cc"))
patched_files = 0

for p in targets:
    src = p.read_text(encoding="utf-8", errors="ignore")
    orig = src

    # Replace Mach-O @PAGE / @PAGEOFF inside inline asm strings
    src = re.sub(r'adrp\s+(x\d+)\s*,\s*([^@\s"\\]+)@PAGE', r'adrp \1, \2', src)
    src = re.sub(r'add\s+(x\d+)\s*,\s*(x\d+)\s*,\s*([^@\s"\\]+)@PAGEOFF', r'add \1, \2, :lo12:\3', src)
    src = src.replace("@PAGEOFF", "").replace("@PAGE", "")

    if src != orig:
        p.write_text(src, encoding="utf-8")
        patched_files += 1
        print(f"[dobby-patch] patched {p}")

if patched_files == 0:
    print(f"[dobby-patch] no @PAGE/@PAGEOFF replaced in {len(targets)} ClosureTrampolineARM64.cc file(s)")
]=] "${DOBBY_SRC_DIR}"
            RESULT_VARIABLE _dobby_patch_res
        )
    endif()
endif()

# ---- Sources ----
set(MENU_SOURCES
    src/entry.cpp
    src/hooks.cpp
    src/menu.cpp
    src/render_gl.cpp
    src/vk_overlay.cpp
    ${imgui_SOURCE_DIR}/imgui.cpp
    ${imgui_SOURCE_DIR}/imgui_draw.cpp
    ${imgui_SOURCE_DIR}/imgui_tables.cpp
    ${imgui_SOURCE_DIR}/imgui_widgets.cpp
    ${imgui_SOURCE_DIR}/backends/imgui_impl_android.cpp
    ${imgui_SOURCE_DIR}/backends/imgui_impl_opengl3.cpp
    ${imgui_SOURCE_DIR}/backends/imgui_impl_vulkan.cpp
)

add_library(menu SHARED ${MENU_SOURCES})

target_include_directories(menu PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/include
    ${CMAKE_CURRENT_SOURCE_DIR}/src
    ${imgui_SOURCE_DIR}
    ${imgui_SOURCE_DIR}/backends
)

find_library(log-lib log)
find_library(android-lib android)
find_library(egl-lib EGL)
find_library(glesv3-lib GLESv3)
find_library(vulkan-lib vulkan)

target_link_libraries(menu PRIVATE
    dobby
    ${log-lib}
    ${android-lib}
    ${egl-lib}
    ${glesv3-lib}
    ${vulkan-lib}
)
