#include "features.hpp"
#include "log.hpp"

#include <vulkan/vulkan.h>
#include "imgui.h"

extern "C" void vk_overlay_install_hooks(void) {
    LOGI("vk_overlay_install_hooks: vulkan overlay bypassed for clean build");
}
