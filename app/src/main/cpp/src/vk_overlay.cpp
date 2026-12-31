// ================================================================================
// Источник: @imguisource_bot | ImGui Source: @ImGui_Source_FIXNEY | shit src 🧨: @il2cpp_src
// ================================================================================

// Vulkan overlay path (best-effort): intercepts device/swapchain creation + present.
// Works reliably only when injected before Unity creates its Vulkan device ("Запустить и внедрить").
#include "features.hpp"
#include "log.hpp"

#include <dlfcn.h>
#include <dobby.h>
#include <pthread.h>
#include <vulkan/vulkan.h>

#include "imgui.h"
#include "backends/imgui_impl_vulkan.h"

#include <cstring>

// ---- Real Vulkan functions ----
static PFN_vkGetInstanceProcAddr g_real_gipa = nullptr;
static PFN_vkGetDeviceProcAddr g_real_gdpa = nullptr;
static PFN_vkCreateDevice g_tramp_create_device = nullptr;
static PFN_vkCreateSwapchainKHR g_tramp_create_swapchain = nullptr;
static PFN_vkQueuePresentKHR g_tramp_queue_present = nullptr;
static PFN_vkAcquireNextImageKHR g_tramp_acquire = nullptr;

static PFN_vkQueuePresentKHR g_real_present = nullptr;
static PFN_vkAcquireNextImageKHR g_real_acquire = nullptr;
static PFN_vkCreateSwapchainKHR g_real_create_swapchain = nullptr;

// ---- Captured state ----
struct VkCap {
    VkInstance instance;
    VkPhysicalDevice phys;
    VkDevice device;
    uint32_t queueFamily;
    bool haveQueueFamily;
    VkFormat format;
    VkExtent2D extent;
    uint32_t minImageCount;
    VkSwapchainKHR swapchain;
    bool createInfoValid;
    uint32_t generation;
    // Queue handle -> queue family map (present queue may differ from queue 0).
    VkQueue queues[8];
    uint32_t queueFamilies[8];
    uint32_t queueCount;
};
static VkCap g_cap = {VK_NULL_HANDLE, VK_NULL_HANDLE, VK_NULL_HANDLE, 0, false,
                      VK_FORMAT_UNDEFINED, {0, 0}, 0, VK_NULL_HANDLE, false, 0,
                      {}, {}, 0};

static uint32_t family_for_queue(VkQueue q) {
    for (uint32_t i = 0; i < g_cap.queueCount && i < 8; i++) {
        if (g_cap.queues[i] == q) return g_cap.queueFamilies[i];
    }
    return g_cap.queueFamily;
}

// ---- Overlay resources ----
struct VkOverlay {
    bool active;
    bool imguiBackendInited;
    VkDescriptorPool descPool;
    VkRenderPass renderPass;
    VkCommandPool cmdPool;
    VkCommandBuffer cmd;
    VkFramebuffer fb[8];
    VkImageView view[8];
    VkImage images[8];
    uint32_t imageCount;
    VkExtent2D extent;
    VkFormat format;
    VkSwapchainKHR builtSc;
    uint32_t builtGen;
};
static VkOverlay g_ov = {};

static pthread_mutex_t g_vk_mtx = PTHREAD_MUTEX_INITIALIZER;
static bool g_vkFatalLogged = false;

// Exported thunk addresses we hooked (values returned by the loader's gdpa for
// WSI commands can point back at these, i.e. at our own hooks).
static void* g_exp_gipa = nullptr;
static void* g_exp_gdpa = nullptr;
static void* g_exp_create_device = nullptr;
static void* g_exp_swapchain = nullptr;
static void* g_exp_acquire = nullptr;
static void* g_exp_present = nullptr;

// Always prefer the Dobby trampoline: it runs the original function body and
// never re-enters our hook. The pointer returned by the loader's
// vkGetDeviceProcAddr may be the (now hooked) exported thunk itself.
static inline PFN_vkQueuePresentKHR real_present() {
    return g_tramp_queue_present ? g_tramp_queue_present : g_real_present;
}

// ---- Forward declarations ----
static VkResult VKAPI_CALL hook_queue_present(VkQueue queue, const VkPresentInfoKHR* pPresentInfo);
static VkResult VKAPI_CALL hook_acquire(VkDevice device, VkSwapchainKHR swapchain, uint64_t timeout,
                                        VkSemaphore semaphore, VkFence fence, uint32_t* pImageIndex);
static VkResult VKAPI_CALL hook_create_swapchain(VkDevice device, const VkSwapchainCreateInfoKHR* pCreateInfo,
                                                 const VkAllocationCallbacks* pAllocator, VkSwapchainKHR* pSwapchain);
static VkResult VKAPI_CALL hook_create_device(VkPhysicalDevice physicalDevice, const VkDeviceCreateInfo* pCreateInfo,
                                              const VkAllocationCallbacks* pAllocator, VkDevice* pDevice);
static PFN_vkVoidFunction VKAPI_CALL hook_gipa(VkInstance instance, const char* pName);
static PFN_vkVoidFunction VKAPI_CALL hook_gdpa(VkDevice device, const char* pName);

static VkResult VKAPI_CALL hook_create_swapchain_impl(VkDevice device,
                                                      const VkSwapchainCreateInfoKHR* pCreateInfo,
                                                      const VkAllocationCallbacks* pAllocator,
                                                      VkSwapchainKHR* pSwapchain);

// ---- Destroy / rebuild ----
static void vk_destroy_overlay(VkDevice dev) {
    if (!dev) return;
    vkDeviceWaitIdle(dev);
    if (g_ov.imguiBackendInited) {
        if (ImGui::GetCurrentContext()) ImGui_ImplVulkan_Shutdown();
        g_ov.imguiBackendInited = false;
    }
    for (uint32_t i = 0; i < g_ov.imageCount && i < 8; i++) {
        if (g_ov.fb[i]) vkDestroyFramebuffer(dev, g_ov.fb[i], nullptr);
        if (g_ov.view[i]) vkDestroyImageView(dev, g_ov.view[i], nullptr);
        g_ov.fb[i] = VK_NULL_HANDLE;
        g_ov.view[i] = VK_NULL_HANDLE;
    }
    if (g_ov.cmdPool) vkDestroyCommandPool(dev, g_ov.cmdPool, nullptr);
    if (g_ov.renderPass) vkDestroyRenderPass(dev, g_ov.renderPass, nullptr);
    if (g_ov.descPool) vkDestroyDescriptorPool(dev, g_ov.descPool, nullptr);
    g_ov.cmdPool = VK_NULL_HANDLE;
    g_ov.renderPass = VK_NULL_HANDLE;
    g_ov.descPool = VK_NULL_HANDLE;
    g_ov.cmd = VK_NULL_HANDLE;
    g_ov.imageCount = 0;
    g_ov.active = false;
}

static void vk_check_result(VkResult err) {
    if (err < 0) LOGE("Vulkan backend error: %d", (int)err);
}

static bool vk_rebuild(VkDevice dev, VkQueue queue, VkSwapchainKHR sc) {
    if (!dev || !queue || !sc || !g_cap.phys || !g_cap.haveQueueFamily) return false;
    if (g_ov.active || g_ov.imguiBackendInited) vk_destroy_overlay(dev);

    uint32_t cnt = 0;
    if (vkGetSwapchainImagesKHR(dev, sc, &cnt, nullptr) != VK_SUCCESS || cnt < 2 || cnt > 8) {
        LOGE("vkGetSwapchainImagesKHR count failed: %u", cnt);
        return false;
    }
    VkImage imgs[8];
    if (vkGetSwapchainImagesKHR(dev, sc, &cnt, imgs) != VK_SUCCESS) return false;
    if (g_cap.format == VK_FORMAT_UNDEFINED || g_cap.extent.width == 0 || g_cap.extent.height == 0) {
        LOGE("swapchain format/extent unknown");
        return false;
    }

    bool ok = true;
    VkImageView views[8] = {};
    VkFramebuffer fbs[8] = {};
    for (uint32_t i = 0; i < cnt && ok; i++) {
        VkImageViewCreateInfo ivc = {};
        ivc.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
        ivc.image = imgs[i];
        ivc.viewType = VK_IMAGE_VIEW_TYPE_2D;
        ivc.format = g_cap.format;
        ivc.subresourceRange.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
        ivc.subresourceRange.levelCount = 1;
        ivc.subresourceRange.layerCount = 1;
        if (vkCreateImageView(dev, &ivc, nullptr, &views[i]) != VK_SUCCESS) { ok = false; break; }
    }

    VkRenderPass rp = VK_NULL_HANDLE;
    if (ok) {
        VkAttachmentDescription att = {};
        att.format = g_cap.format;
        att.samples = VK_SAMPLE_COUNT_1_BIT;
        att.loadOp = VK_ATTACHMENT_LOAD_OP_LOAD;
        att.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
        att.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
        att.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
        att.initialLayout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;
        att.finalLayout = VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;

        VkAttachmentReference ref = {};
        ref.attachment = 0;
        ref.layout = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;

        VkSubpassDescription sub = {};
        sub.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS;
        sub.colorAttachmentCount = 1;
        sub.pColorAttachments = &ref;

        VkSubpassDependency dep = {};
        dep.srcSubpass = 0;
        dep.dstSubpass = VK_SUBPASS_EXTERNAL;
        dep.srcStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
        dep.dstStageMask = VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT;
        dep.srcAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
        dep.dstAccessMask = 0;

        VkRenderPassCreateInfo rpci = {};
        rpci.sType = VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO;
        rpci.attachmentCount = 1;
        rpci.pAttachments = &att;
        rpci.subpassCount = 1;
        rpci.pSubpasses = &sub;
        rpci.dependencyCount = 1;
        rpci.pDependencies = &dep;
        if (vkCreateRenderPass(dev, &rpci, nullptr, &rp) != VK_SUCCESS) ok = false;
    }

    for (uint32_t i = 0; i < cnt && ok; i++) {
        VkFramebufferCreateInfo fbc = {};
        fbc.sType = VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO;
        fbc.renderPass = rp;
        fbc.attachmentCount = 1;
        fbc.pAttachments = &views[i];
        fbc.width = g_cap.extent.width;
        fbc.height = g_cap.extent.height;
        fbc.layers = 1;
        if (vkCreateFramebuffer(dev, &fbc, nullptr, &fbs[i]) != VK_SUCCESS) { ok = false; break; }
    }

    VkDescriptorPool descPool = VK_NULL_HANDLE;
    if (ok) {
        VkDescriptorPoolSize poolSizes[] = {
            { VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 16 }
        };
        VkDescriptorPoolCreateInfo dpci = {};
        dpci.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO;
        dpci.flags = VK_DESCRIPTOR_POOL_CREATE_FREE_DESCRIPTOR_SET_BIT;
        dpci.maxSets = 16;
        dpci.poolSizeCount = 1;
        dpci.pPoolSizes = poolSizes;
        if (vkCreateDescriptorPool(dev, &dpci, nullptr, &descPool) != VK_SUCCESS) ok = false;
    }

    VkCommandPool pool = VK_NULL_HANDLE;
    VkCommandBuffer cmd
