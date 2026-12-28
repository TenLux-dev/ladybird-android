from pathlib import Path
R = Path("/root/lb-msaa")

# ---------- AHBSurface.cpp ----------
p = R / "Services/Compositor/AndroidHardwareBufferSurface.cpp"
s = p.read_text(encoding="utf-8")

# 1) enable VK_KHR_external_fence_fd if available
old = """        { "VK_KHR_external_semaphore", false },
        { "VK_KHR_external_semaphore_fd", false },
    };
"""
assert s.count(old) == 1
s = s.replace(old, """        { "VK_KHR_external_semaphore", false },
        { "VK_KHR_external_semaphore_fd", false },
        // ASurface-120 (v2): экспорт acquire-fence (sync_fd) для SF-слоя.
        { "VK_KHR_external_fence", false },
        { "VK_KHR_external_fence_fd", false },
    };
""", 1)

# 2) in try_present_surface_control_layer: flush AHB Skia surface first (submit, non-blocking)
old = """    if (!surface_control_layer_enabled() || !m_buffer)
        return false;

    // Экспорт acquire-fence из последнего submit-а: создаём VkFence, сабмитим с ней, vkGetFenceFdKHR.
"""
assert s.count(old) == 1
s = s.replace(old, """    if (!surface_control_layer_enabled() || !m_buffer)
        return false;

    // ASurface v2: кадр в AHB-сторе рисует Skia; до экспорта fence надо отправить его GPU-работу.
    // flushAndSubmit(kNo) — только submit в очередь, без CPU-ожидания (fence/семафор ниже сигналят по завершении).
    if (m_backend_context && m_backend_context->sk_context() && m_surface)
        m_backend_context->sk_context()->flushAndSubmit(m_surface.get(), GrSyncCpu::kNo);

    // Экспорт acquire-fence из последнего submit-а: создаём VkFence, сабмитим с ней, vkGetFenceFdKHR.
""", 1)

# 3) after fence attempt, add semaphore-fd fallback (sync_fd)
old = """    if (acquire_fd < 0 && !s_export_warned) {
        s_export_warned = true;
        warnln("SC-PRESENT: acquire-fence export не удался (нет vkGetFenceFdKHR/сабмита) — кадр идёт без нашего fence");
    }
"""
assert s.count(old) == 1
s = s.replace(old, """    // ASurface v2: fallback — экспорт sync_fd через VkSemaphore (VK_KHR_external_semaphore_fd, уже включён):
    // пустой submit с signalSemaphore после submit-а Skia (та же очередь) → vkGetSemaphoreFdKHR(SYNC_FD).
    if (acquire_fd < 0 && m_queue != VK_NULL_HANDLE) {
        auto* device2 = shared_device();
        if (device2) {
            auto gdp = device2->get_device_proc();
            auto get_sem_fd = reinterpret_cast<PFN_vkGetSemaphoreFdKHR>(gdp ? gdp(device2->device(), "vkGetSemaphoreFdKHR") : nullptr);
            auto create_sem = reinterpret_cast<PFN_vkCreateSemaphore>(gdp ? gdp(device2->device(), "vkCreateSemaphore") : nullptr);
            auto destroy_sem = reinterpret_cast<PFN_vkDestroySemaphore>(gdp ? gdp(device2->device(), "vkDestroySemaphore") : nullptr);
            if (get_sem_fd && create_sem && destroy_sem) {
                VkSemaphore sem = VK_NULL_HANDLE;
                VkSemaphoreCreateInfo sci {};
                sci.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
                if (create_sem(device2->device(), &sci, nullptr, &sem) == VK_SUCCESS) {
                    VkSubmitInfo si {};
                    si.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
                    si.signalSemaphoreCount = 1;
                    si.pSignalSemaphores = &sem;
                    if (vkQueueSubmit(m_queue, 1, &si, VK_NULL_HANDLE) == VK_SUCCESS) {
                        VkSemaphoreGetFdInfoKHR gi {};
                        gi.sType = VK_STRUCTURE_TYPE_SEMAPHORE_GET_FD_INFO_KHR;
                        gi.semaphore = sem;
                        gi.handleType = VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT;
                        int fd = -1;
                        if (get_sem_fd(device2->device(), &gi, &fd) == VK_SUCCESS)
                            acquire_fd = fd;
                    }
                    destroy_sem(device2->device(), sem, nullptr);
                }
            }
        }
    }
    if (acquire_fd < 0 && !s_export_warned) {
        s_export_warned = true;
        warnln("SC-PRESENT: acquire-fence export не удался (нет vkGetFenceFdKHR/семафора) — кадр идёт без нашего fence");
    } else if (acquire_fd >= 0 && !s_export_warned) {
        s_export_warned = true;
        warnln("SC-PRESENT: acquire-fence экспортирован (fd) — кадр уходит в слой с синхронизацией");
    }
""", 1)
p.write_text(s, encoding="utf-8")
print("AHBSurface.cpp patched (ext + flush + semaphore fence fallback)")

# ---------- PaintingSurface.cpp ----------
p2 = R / "Services/Compositor/PaintingSurface.cpp"
t = p2.read_text(encoding="utf-8")
old = """    bool const is_ahb_store = impl().ahb_store;
    if (is_ahb_store || AndroidVulkan::shared_swapchain_surface() || AndroidVulkan::has_pending_swapchain_surface() || impl().on_flush) {
"""
assert t.count(old) == 1
t = t.replace(old, """    bool const is_ahb_store = impl().ahb_store;
    // ASURFACE-120HZ v2: кадр через слой-компаньон БЕЗ Vulkan-swapchain present (он на Mali-G57
    // блокирует ~26–31 мс). true -> кадр ушёл в SF-слой, swapchain-путь (snapshot/draw/present) НЕ зовём.
    if (is_ahb_store && impl().present_on_flush && impl().ahb_surface && AndroidVulkan::surface_control_layer_enabled()) {
        if (impl().ahb_surface->try_present_surface_control_layer())
            return;
    }
    if (is_ahb_store || AndroidVulkan::shared_swapchain_surface() || AndroidVulkan::has_pending_swapchain_surface() || impl().on_flush) {
""", 1)
old2 = """                if (is_ahb_store && impl().ahb_surface) {
                    (void)impl().ahb_surface->try_present_surface_control_layer();
                }
"""
assert t.count(old2) == 1
t = t.replace(old2, """                // (ASurface v2: слой-компаньон уже попробован выше — при успехе сюда не попадаем;
                //  при false/выкл — обычный swapchain-путь, 1-в-1.)
""", 1)
p2.write_text(t, encoding="utf-8")
print("PaintingSurface.cpp patched (early ASurface return, old call removed)")
