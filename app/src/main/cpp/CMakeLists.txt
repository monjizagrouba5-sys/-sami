cmake_minimum_required(VERSION 3.22.1)
project(oxide_overlay LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(LOCAL_IMGUI_DIR "${CMAKE_CURRENT_SOURCE_DIR}/third_party/imgui")

if(EXISTS "${LOCAL_IMGUI_DIR}/imgui.cpp")
    set(IMGUI_DIR "${LOCAL_IMGUI_DIR}")
else()
    include(FetchContent)
    set(FETCHCONTENT_QUIET OFF)
    FetchContent_Declare(
        imgui
        GIT_REPOSITORY https://github.com/ocornut/imgui.git
        GIT_TAG v1.91.0
        GIT_SHALLOW TRUE
    )
    FetchContent_MakeAvailable(imgui)
    set(IMGUI_DIR "${imgui_SOURCE_DIR}")
endif()

set(IMGUI_SOURCES
    "${IMGUI_DIR}/imgui.cpp"
    "${IMGUI_DIR}/imgui_draw.cpp"
    "${IMGUI_DIR}/imgui_tables.cpp"
    "${IMGUI_DIR}/imgui_widgets.cpp"
    "${IMGUI_DIR}/imgui_demo.cpp"
)

add_library(
    oxide_overlay
    SHARED
    "${CMAKE_CURRENT_SOURCE_DIR}/native_overlay.cpp"
    ${IMGUI_SOURCES}
)

target_include_directories(
    oxide_overlay
    PRIVATE
        "${CMAKE_CURRENT_SOURCE_DIR}"
        "${IMGUI_DIR}"
        "${IMGUI_DIR}/backends"
)

find_library(log-lib log)
find_library(android-lib android)

target_link_libraries(
    oxide_overlay
    PRIVATE
        ${log-lib}
        ${android-lib}
)
