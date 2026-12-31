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
    VkCommandBuffer cmd = VK_NULL_HANDLE;
    if (ok) {
        VkCommandPoolCreateInfo cpc = {};
        cpc.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
        cpc.queueFamilyIndex = family_for_queue(queue);
        cpc.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
        if (vkCreateCommandPool(dev, &cpc, nullptr, &pool) != VK_SUCCESS) ok = false;
    }
    if (ok) {
        VkCommandBufferAllocateInfo cba = {};
        cba.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
        cba.commandPool = pool;
        cba.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
        cba.commandBufferCount = 1;
        if (vkAllocateCommandBuffers(dev, &cba, &cmd) != VK_SUCCESS) ok = false;
    }

    if (ok) {
        if (!ensure_imgui_context()) ok = false;
    }
    if (ok) {
        ImGui_ImplVulkan_InitInfo ii = {};
#if defined(IMGUI_VERSION_NUM) && (IMGUI_VERSION_NUM >= 19200)
        ii.ApiVersion = VK_API_VERSION_1_0;
        ii.DescriptorPoolSize = 16;
#endif
        ii.Instance = g_cap.instance;
        ii.PhysicalDevice = g_cap.phys;
        ii.Device = dev;
        ii.QueueFamily = family_for_queue(queue);
        ii.Queue = queue;
        ii.DescriptorPool = descPool;
        ii.RenderPass = rp;
        ii.MinImageCount = 2;
        ii.ImageCount = cnt;
        ii.MSAASamples = VK_SAMPLE_COUNT_1_BIT;
        ii.Subpass = 0;
        ii.CheckVkResultFn = vk_check_result;
        if (!ImGui_ImplVulkan_Init(&ii)) ok = false;
    }

    if (!ok) {
        if (g_ov.imguiBackendInited) {
            ImGui_ImplVulkan_Shutdown();
            g_ov.imguiBackendInited = false;
        }
        for (uint32_t i = 0; i < cnt && i < 8; i++) {
            if (fbs[i]) vkDestroyFramebuffer(dev, fbs[i], nullptr);
            if (views[i]) vkDestroyImageView(dev, views[i], nullptr);
        }
        if (pool) vkDestroyCommandPool(dev, pool, nullptr);
        if (rp) vkDestroyRenderPass(dev, rp, nullptr);
        if (descPool) vkDestroyDescriptorPool(dev, descPool, nullptr);
        LOGE("Vulkan overlay rebuild failed");
        return false;
    }

    for (uint32_t i = 0; i < cnt; i++) {
        g_ov.view[i] = views[i];
        g_ov.fb[i] = fbs[i];
        g_ov.images[i] = imgs[i];
    }
    g_ov.imageCount = cnt;
    g_ov.extent = g_cap.extent;
    g_ov.format = g_cap.format;
    g_ov.descPool = descPool;
    g_ov.renderPass = rp;
    g_ov.cmdPool = pool;
    g_ov.cmd = cmd;
    g_ov.builtSc = sc;
    g_ov.builtGen = g_cap.generation;
    g_ov.active = true;
    g_ov.imguiBackendInited = true;
    LOGI("Vulkan overlay built: %ux%u fmt=%d images=%u", g_ov.extent.width, g_ov.extent.height,
         (int)g_ov.format, cnt);
    return true;
}

static void vk_image_barrier(VkCommandBuffer cmd, VkImage img, VkImageLayout oldL, VkImageLayout newL,
                             VkAccessFlags srcA, VkAccessFlags dstA, VkPipelineStageFlags srcS,
                             VkPipelineStageFlags dstS) {
    VkImageMemoryBarrier b = {};
    b.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    b.srcAccessMask = srcA;
    b.dstAccessMask = dstA;
    b.oldLayout = oldL;
    b.newLayout = newL;
    b.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    b.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    b.image = img;
    b.subresourceRange.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
    b.subresourceRange.levelCount = 1;
    b.subresourceRange.layerCount = 1;
    vkCmdPipelineBarrier(cmd, srcS, dstS, 0, 0, nullptr, 0, nullptr, 1, &b);
}

static int g_frameNo = 0;
static int g_presentCalls = 0;

static bool vk_render_frame(VkQueue queue, uint32_t imgIdx) {
    if (!g_ov.active || imgIdx >= g_ov.imageCount) return false;
    if (!ImGui::GetCurrentContext()) return false;
    VkDevice dev = g_cap.device;
    g_frameNo++;
    bool vb = g_frameNo <= 6;
    if (vb) LOGI("vk frame %d: enter img=%u/%u q=%p", g_frameNo, imgIdx, g_ov.imageCount, (void*)queue);

    ImGuiIO& io = ImGui::GetIO();
    io.DisplaySize = ImVec2((float)g_ov.extent.width, (float)g_ov.extent.height);
    io.DisplayFramebufferScale = ImVec2(1.f, 1.f);
    ImGui_ImplVulkan_NewFrame();
    if (vb) LOGI("vk frame %d: backend NewFrame ok", g_frameNo);
    ui_prepare((int)g_ov.extent.width, (int)g_ov.extent.height);
    ImGui::NewFrame();
    draw_frame((int)g_ov.extent.width, (int)g_ov.extent.height);
    ImGui::Render();
    if (vb) LOGI("vk frame %d: imgui render ok", g_frameNo);

    VkCommandBuffer cmd = g_ov.cmd;
    vkQueueWaitIdle(queue);
    vkResetCommandPool(dev, g_ov.cmdPool, 0);
    VkCommandBufferBeginInfo bi = {};
    bi.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
    bi.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    if (vkBeginCommandBuffer(cmd, &bi) != VK_SUCCESS) return false;
    if (vb) LOGI("vk frame %d: cmd begin ok", g_frameNo);

    vk_image_barrier(cmd, g_ov.images[imgIdx], VK_IMAGE_LAYOUT_PRESENT_SRC_KHR,
                     VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, 0, VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT,
                     VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT);

    VkRenderPassBeginInfo rpbi = {};
    rpbi.sType = VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO;
    rpbi.renderPass = g_ov.renderPass;
    rpbi.framebuffer = g_ov.fb[imgIdx];
    rpbi.renderArea.offset.x = 0;
    rpbi.renderArea.offset.y = 0;
    rpbi.renderArea.extent = g_ov.extent;
    vkCmdBeginRenderPass(cmd, &rpbi, VK_SUBPASS_CONTENTS_INLINE);
    if (vb) LOGI("vk frame %d: renderpass begin ok", g_frameNo);
    ImGui_ImplVulkan_RenderDrawData(ImGui::GetDrawData(), cmd);
    if (vb) LOGI("vk frame %d: drawdata ok", g_frameNo);
    vkCmdEndRenderPass(cmd);

    if (vkEndCommandBuffer(cmd) != VK_SUCCESS) return false;
    if (vb) LOGI("vk frame %d: cmd end, submitting", g_frameNo);

    VkSubmitInfo si = {};
    si.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
    si.commandBufferCount = 1;
    si.pCommandBuffers = &cmd;
    VkResult sr = vkQueueSubmit(queue, 1, &si, VK_NULL_HANDLE);
    if (vb) LOGI("vk frame %d: submit=%d", g_frameNo, (int)sr);
    if (sr == VK_SUCCESS) vkQueueWaitIdle(queue);
    if (vb) LOGI("vk frame %d: done", g_frameNo);
    return sr == VK_SUCCESS;
}

// ---- Hook implementations ----
static VkResult VKAPI_CALL hook_create_device(VkPhysicalDevice physicalDevice, const VkDeviceCreateInfo* pCreateInfo,
                                              const VkAllocationCallbacks* pAllocator, VkDevice* pDevice) {
    PFN_vkCreateDevice real = g_tramp_create_device;
    if (!real && g_real_gipa && g_cap.instance)
        real = (PFN_vkCreateDevice)g_real_gipa(g_cap.instance, "vkCreateDevice");
    if (!real) return VK_ERROR_INITIALIZATION_FAILED;
    VkResult r = real(physicalDevice, pCreateInfo, pAllocator, pDevice);
    if (r == VK_SUCCESS && pDevice) {
        g_cap.phys = physicalDevice;
        g_cap.device = *pDevice;
        g_cap.queueCount = 0;
        g_cap.haveQueueFamily = false;
        if (pCreateInfo) {
            for (uint32_t qi = 0; qi < pCreateInfo->queueCreateInfoCount && qi < 8; qi++) {
                const VkDeviceQueueCreateInfo& qci = pCreateInfo->pQueueCreateInfos[qi];
                if (qi == 0) {
                    g_cap.queueFamily = qci.queueFamilyIndex;
                    g_cap.haveQueueFamily = true;
                }
                for (uint32_t j = 0; j < qci.queueCount && g_cap.queueCount < 8; j++) {
                    VkQueue q = VK_NULL_HANDLE;
                    vkGetDeviceQueue(*pDevice, qci.queueFamilyIndex, j, &q);
                    if (q) {
                        g_cap.queues[g_cap.queueCount] = q;
                        g_cap.queueFamilies[g_cap.queueCount] = qci.queueFamilyIndex;
                        g_cap.queueCount++;
                    }
                }
            }
        }
        LOGI("vkCreateDevice: dev=%p phys=%p qfam=%u queues=%u", (void*)*pDevice, (void*)physicalDevice,
             g_cap.queueFamily, g_cap.queueCount);
    }
    return r;
}

static VkResult VKAPI_CALL hook_create_swapchain_impl(VkDevice device,
                                                      const VkSwapchainCreateInfoKHR* pCreateInfo,
                                                      const VkAllocationCallbacks* pAllocator,
                                                      VkSwapchainKHR* pSwapchain) {
    PFN_vkCreateSwapchainKHR real = g_tramp_create_swapchain ? g_tramp_create_swapchain : g_real_create_swapchain;
    if (!real && g_real_gdpa && device)
        real = (PFN_vkCreateSwapchainKHR)g_real_gdpa(device, "vkCreateSwapchainKHR");
    if (!real) return VK_ERROR_INITIALIZATION_FAILED;
    VkResult r = real(device, pCreateInfo, pAllocator, pSwapchain);
    if (r == VK_SUCCESS && pCreateInfo && pSwapchain) {
        g_cap.device = device;
        g_cap.format = pCreateInfo->imageFormat;
        g_cap.extent = pCreateInfo->imageExtent;
        g_cap.minImageCount = pCreateInfo->minImageCount;
        g_cap.swapchain = *pSwapchain;
        g_cap.createInfoValid = true;
        g_cap.generation++;
        LOGI("vkCreateSwapchainKHR: sc=%p fmt=%d %ux%u min=%u gen=%u", (void*)*pSwapchain,
             (int)pCreateInfo->imageFormat, pCreateInfo->imageExtent.width, pCreateInfo->imageExtent.height,
             pCreateInfo->minImageCount, g_cap.generation);
    }
    return r;
}

static VkResult VKAPI_CALL hook_create_swapchain(VkDevice device, const VkSwapchainCreateInfoKHR* pCreateInfo,
                                                 const VkAllocationCallbacks* pAllocator, VkSwapchainKHR* pSwapchain) {
    return hook_create_swapchain_impl(device, pCreateInfo, pAllocator, pSwapchain);
}

static VkResult VKAPI_CALL hook_acquire(VkDevice device, VkSwapchainKHR swapchain, uint64_t timeout,
                                        VkSemaphore semaphore, VkFence fence, uint32_t* pImageIndex) {
    static int acqNo = 0;
    int an = ++acqNo;
    PFN_vkAcquireNextImageKHR real = g_tramp_acquire ? g_tramp_acquire : g_real_acquire;
    if (!real && g_real_gdpa && device) real = (PFN_vkAcquireNextImageKHR)g_real_gdpa(device, "vkAcquireNextImageKHR");
    if (device) { g_cap.device = device; g_cap.swapchain = swapchain; }
    VkResult ar = real ? real(device, swapchain, timeo
