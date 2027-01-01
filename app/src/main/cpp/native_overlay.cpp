#include <jni.h>
#include <android/native_window_jni.h>
#include <android/input.h>
#include <memory>
#include "vulkan_context.h"

namespace {
std::unique_ptr<VulkanContext> g_ctx;
ANativeWindow* g_window = nullptr;
bool g_show_menu = true;
bool g_needs_resize = false;
uint32_t g_pending_w = 0;
uint32_t g_pending_h = 0;
}

extern "C" {

JNIEXPORT void JNICALL
Java_com_eni_oxide_overlay_FloatingService_nativeInit(JNIEnv* env, jobject, jobject surface) {
    g_window = ANativeWindow_fromSurface(env, surface);
    g_ctx = std::make_unique<VulkanContext>();
    if (!g_ctx->initialize(g_window)) {
        LOGE("Vulkan + ImGui initialization failed!");
        g_ctx.reset();
    }
}

JNIEXPORT void JNICALL
Java_com_eni_oxide_overlay_FloatingService_nativeResize(JNIEnv*, jobject, jint width, jint height) {
    if (width <= 0 || height <= 0) return;
    g_pending_w = static_cast<uint32_t>(width);
    g_pending_h = static_cast<uint32_t>(height);
    g_needs_resize = true;
}

JNIEXPORT void JNICALL
Java_com_eni_oxide_overlay_FloatingService_nativeTouch(JNIEnv*, jobject, jint action, jfloat x, jfloat y) {
    if (!g_ctx || !g_ctx->imguiInitialized) return;
    ImGuiIO& io = ImGui::GetIO();
    io.AddMousePosEvent(x, y);
    if (action == AMOTION_EVENT_ACTION_DOWN || action == AMOTION_EVENT_ACTION_POINTER_DOWN) {
        io.AddMouseButtonEvent(0, true);
    } else if (action == AMOTION_EVENT_ACTION_UP || action == AMOTION_EVENT_ACTION_POINTER_UP || action == AMOTION_EVENT_ACTION_CANCEL) {
        io.AddMouseButtonEvent(0, false);
    }
}

JNIEXPORT void JNICALL
Java_com_eni_oxide_overlay_FloatingService_nativeRenderFrame(JNIEnv*, jobject) {
    if (!g_ctx || !g_ctx->imguiInitialized || !g_window) return;

    if (g_needs_resize) {
        g_needs_resize = false;
        g_ctx->createSwapchainAndRenderPass(g_window, g_pending_w, g_pending_h);
    }

    uint32_t imageIndex = 0;
    VkResult res = vkAcquireNextImageKHR(
        g_ctx->device, g_ctx->swapchain, UINT64_MAX, VK_NULL_HANDLE, VK_NULL_HANDLE, &imageIndex);
    if (res == VK_ERROR_OUT_OF_DATE_KHR) {
        g_needs_resize = true;
        return;
    }
    if (res != VK_SUCCESS && res != VK_SUBOPTIMAL_KHR) return;

    VkCommandBuffer cmd = g_ctx->commandBuffers[imageIndex];
    vkResetCommandBuffer(cmd, 0);

    VkCommandBufferBeginInfo beginInfo{};
    beginInfo.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
    vkBeginCommandBuffer(cmd, &beginInfo);

    ImGui_ImplVulkan_NewFrame();
    ImGui_ImplAndroid_NewFrame();
    ImGui::NewFrame();

    if (g_show_menu) {
        ImGui::Begin("Oxide Overlay", &g_show_menu);
        ImGui::Text("Vulkan + ImGui Active");
        ImGui::End();
    }

    ImGui::Render();

    VkClearValue clearValue{};
    clearValue.color = { {0.0f, 0.0f, 0.0f, 0.0f} };

    VkRenderPassBeginInfo rpBegin{};
    rpBegin.sType = VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO;
    rpBegin.renderPass = g_ctx->renderPass;
    rpBegin.framebuffer = g_ctx->framebuffers[imageIndex];
    rpBegin.renderArea.offset = { 0, 0 };
    rpBegin.renderArea.extent = g_ctx->swapchainExtent;
    rpBegin.clearValueCount = 1;
    rpBegin.pClearValues = &clearValue;

    vkCmdBeginRenderPass(cmd, &rpBegin, VK_SUBPASS_CONTENTS_INLINE);
    ImGui_ImplVulkan_RenderDrawData(ImGui::GetDrawData(), cmd);
    vkCmdEndRenderPass(cmd);
    vkEndCommandBuffer(cmd);

    VkSubmitInfo submitInfo{};
    submitInfo.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
    submitInfo.commandBufferCount = 1;
    submitInfo.pCommandBuffers = &cmd;
    vkQueueSubmit(g_ctx->graphicsQueue, 1, &submitInfo, VK_NULL_HANDLE);
    vkQueueWaitIdle(g_ctx->graphicsQueue);

    VkPresentInfoKHR presentInfo{};
    presentInfo.sType = VK_STRUCTURE_TYPE_PRESENT_INFO_KHR;
    presentInfo.swapchainCount = 1;
    presentInfo.pSwapchains = &g_ctx->swapchain;
    presentInfo.pImageIndices = &imageIndex;
    VkResult presentRes = vkQueuePresentKHR(g_ctx->graphicsQueue, &presentInfo);
    if (presentRes == VK_ERROR_OUT_OF_DATE_KHR || presentRes == VK_SUBOPTIMAL_KHR) {
        g_needs_resize = true;
    }
}

JNIEXPORT void JNICALL
Java_com_eni_oxide_overlay_FloatingService_nativeDestroy(JNIEnv*, jobject) {
    g_ctx.reset();
    if (g_window) {
        ANativeWindow_release(g_window);
        g_window = nullptr;
    }
}

}
