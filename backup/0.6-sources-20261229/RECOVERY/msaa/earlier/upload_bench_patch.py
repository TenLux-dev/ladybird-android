from pathlib import Path
R = Path("/root/lb-msaa")
p = R / "Services/Compositor/AndroidHardwareBufferSurface.cpp"
s = p.read_text(encoding="utf-8")

# --- includes ---
old = "#include <gpu/ganesh/vk/GrVkTypes.h>\n"
assert s.count(old) == 1
s = s.replace(old, old + "#include <core/SkBitmap.h>\n#include <core/SkImage.h>\n#include <gpu/ganesh/SkImageGanesh.h>\n#include <algorithm>\n#include <chrono>\n#include <cstring>\n#include <vector>\n", 1)

code = r'''
namespace AndroidVulkan {
namespace {

static long long ub_now_us()
{
    return std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now().time_since_epoch()).count();
}

static void ub_log_stats(char const* label, std::vector<long long> v)
{
    if (v.empty()) {
        warnln("UPLOAD-BENCH: {} — нет данных", label);
        return;
    }
    std::sort(v.begin(), v.end());
    long long sum = 0;
    for (auto x : v)
        sum += x;
    warnln("UPLOAD-BENCH: {}: p50={} p95={} mean={} мкс (n={})", label, v[v.size() / 2], v[(v.size() * 95) / 100], sum / static_cast<long long>(v.size()), v.size());
}

static void ub_draw_text(SkCanvas& c, sk_sp<SkTypeface> const& tf, int W, int H)
{
    static char const* const lines[] = {
        "Secure DNS: HaGeZi Root и AdGuard DNS — поиск и секции",
        "Что добавилось. В Secure DNS — два новых DoH-пресета",
        "рекламы и трекеров: AdGuard DNS и HaGeZi Root.",
        "https://dns.adguard-dns.com/dns-query",
        "Меню. Шторка Secure DNS переделана на LucentDialogs:",
        "«Выкл», затем поиск и секции: «Без фильтрации» — Cloudflare",
        "Google DoH, Quad9 DoH; «Блокировка рекламы и трекеров»",
        "+7 (999) 123-45-67  example@tenlux.tech  0.5.7",
    };
    c.clear(SkColorSetRGB(0x11, 0x11, 0x11));
    SkPaint paint;
    paint.setColor(SkColorSetRGB(0xee, 0xee, 0xee));
    paint.setAntiAlias(true);
    SkFont font(tf, 19.0f);
    font.setSubpixel(true);
    font.setEdging(SkFont::Edging::kAntiAlias);
    float y = 26.0f;
    int i = 0;
    while (y < static_cast<float>(H) - 4.0f) {
        auto blob = SkTextBlob::MakeFromString(lines[i % 8], font);
        if (blob)
            c.drawTextBlob(blob.get(), 12.0f, y, paint);
        y += 26.0f;
        ++i;
    }
}

static uint32_t ub_memory_type(VkPhysicalDevice pd, uint32_t bits, VkMemoryPropertyFlags want)
{
    auto lib = dlopen("libvulkan.so.1", RTLD_NOW | RTLD_LOCAL);
    if (!lib)
        lib = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    if (!lib)
        return UINT32_MAX;
    using Fn = void (*)(VkPhysicalDevice, VkPhysicalDeviceMemoryProperties*);
    auto fn = reinterpret_cast<Fn>(dlsym(lib, "vkGetPhysicalDeviceMemoryProperties"));
    if (!fn)
        return UINT32_MAX;
    VkPhysicalDeviceMemoryProperties mp {};
    fn(pd, &mp);
    for (uint32_t i = 0; i < mp.memoryTypeCount; ++i) {
        if ((bits & (1u << i)) && (mp.memoryTypes[i].propertyFlags & want) == want)
            return i;
    }
    return UINT32_MAX;
}

// (c) staging VkBuffer -> VkImage (TRANSFER_DST|SAMPLED), barrier, submit, fence wait.
static void ub_staging_bench(Device& device, int W, int H)
{
    VkDevice dev = device.device();
    VkQueue queue = device.queue();
    auto gdp = device.get_device_proc();
    auto load = [&](char const* name) { return gdp ? gdp(dev, name) : nullptr; };
    auto create_image = reinterpret_cast<PFN_vkCreateImage>(load("vkCreateImage"));
    auto destroy_image = reinterpret_cast<PFN_vkDestroyImage>(load("vkDestroyImage"));
    auto get_image_reqs = reinterpret_cast<PFN_vkGetImageMemoryRequirements>(load("vkGetImageMemoryRequirements"));
    auto allocate_memory = reinterpret_cast<PFN_vkAllocateMemory>(load("vkAllocateMemory"));
    auto free_memory = reinterpret_cast<PFN_vkFreeMemory>(load("vkFreeMemory"));
    auto bind_image_memory = reinterpret_cast<PFN_vkBindImageMemory>(load("vkBindImageMemory"));
    auto create_buffer = reinterpret_cast<PFN_vkCreateBuffer>(load("vkCreateBuffer"));
    auto destroy_buffer = reinterpret_cast<PFN_vkDestroyBuffer>(load("vkDestroyBuffer"));
    auto get_buffer_reqs = reinterpret_cast<PFN_vkGetBufferMemoryRequirements>(load("vkGetBufferMemoryRequirements"));
    auto bind_buffer_memory = reinterpret_cast<PFN_vkBindBufferMemory>(load("vkBindBufferMemory"));
    auto map_memory = reinterpret_cast<PFN_vkMapMemory>(load("vkMapMemory"));
    auto create_pool = reinterpret_cast<PFN_vkCreateCommandPool>(load("vkCreateCommandPool"));
    auto destroy_pool = reinterpret_cast<PFN_vkDestroyCommandPool>(load("vkDestroyCommandPool"));
    auto alloc_cmds = reinterpret_cast<PFN_vkAllocateCommandBuffers>(load("vkAllocateCommandBuffers"));
    auto begin_cmd = reinterpret_cast<PFN_vkBeginCommandBuffer>(load("vkBeginCommandBuffer"));
    auto end_cmd = reinterpret_cast<PFN_vkEndCommandBuffer>(load("vkEndCommandBuffer"));
    auto reset_cmd = reinterpret_cast<PFN_vkResetCommandBuffer>(load("vkResetCommandBuffer"));
    auto barrier = reinterpret_cast<PFN_vkCmdPipelineBarrier>(load("vkCmdPipelineBarrier"));
    auto copy_buf_img = reinterpret_cast<PFN_vkCmdCopyBufferToImage>(load("vkCmdCopyBufferToImage"));
    auto queue_submit = reinterpret_cast<PFN_vkQueueSubmit>(load("vkQueueSubmit"));
    auto create_fence = reinterpret_cast<PFN_vkCreateFence>(load("vkCreateFence"));
    auto destroy_fence = reinterpret_cast<PFN_vkDestroyFence>(load("vkDestroyFence"));
    auto wait_fences = reinterpret_cast<PFN_vkWaitForFences>(load("vkWaitForFences"));
    auto reset_fences = reinterpret_cast<PFN_vkResetFences>(load("vkResetFences"));
    if (!create_image || !get_image_reqs || !allocate_memory || !create_buffer || !get_buffer_reqs || !create_pool || !barrier || !copy_buf_img || !queue_submit || !create_fence || !wait_fences) {
        warnln("UPLOAD-BENCH: staging — не хватает Vulkan-функций");
        return;
    }
    VkImageCreateInfo ici {};
    ici.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
    ici.imageType = VK_IMAGE_TYPE_2D;
    ici.format = VK_FORMAT_R8G8B8A8_UNORM;
    ici.extent = { static_cast<uint32_t>(W), static_cast<uint32_t>(H), 1 };
    ici.mipLevels = 1;
    ici.arrayLayers = 1;
    ici.samples = VK_SAMPLE_COUNT_1_BIT;
    ici.tiling = VK_IMAGE_TILING_OPTIMAL;
    ici.usage = VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
    ici.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    ici.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    VkImage image = VK_NULL_HANDLE;
    if (create_image(dev, &ici, nullptr, &image) != VK_SUCCESS) { warnln("UPLOAD-BENCH: staging — vkCreateImage fail"); return; }
    VkMemoryRequirements ireq {};
    get_image_reqs(dev, image, &ireq);
    auto itype = ub_memory_type(device.physical_device(), ireq.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
    if (itype == UINT32_MAX) { warnln("UPLOAD-BENCH: staging — нет DEVICE_LOCAL memory type"); return; }
    VkMemoryAllocateInfo iai { VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO };
    iai.allocationSize = ireq.size;
    iai.memoryTypeIndex = itype;
    VkDeviceMemory imem = VK_NULL_HANDLE;
    if (allocate_memory(dev, &iai, nullptr, &imem) != VK_SUCCESS || bind_image_memory(dev, image, imem, 0) != VK_SUCCESS) { warnln("UPLOAD-BENCH: staging — image memory fail"); return; }

    size_t const bytes = static_cast<size_t>(W) * H * 4;
    VkBufferCreateInfo bci {};
    bci.sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO;
    bci.size = bytes;
    bci.usage = VK_BUFFER_USAGE_TRANSFER_SRC_BIT;
    bci.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    VkBuffer buffer = VK_NULL_HANDLE;
    if (create_buffer(dev, &bci, nullptr, &buffer) != VK_SUCCESS) { warnln("UPLOAD-BENCH: staging — vkCreateBuffer fail"); return; }
    VkMemoryRequirements breq {};
    get_buffer_reqs(dev, buffer, &breq);
    auto btype = ub_memory_type(device.physical_device(), breq.memoryTypeBits, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
    if (btype == UINT32_MAX) { warnln("UPLOAD-BENCH: staging — нет HOST_VISIBLE|COHERENT memory"); return; }
    VkMemoryAllocateInfo bai { VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO };
    bai.allocationSize = breq.size;
    bai.memoryTypeIndex = btype;
    VkDeviceMemory bmem = VK_NULL_HANDLE;
    if (allocate_memory(dev, &bai, nullptr, &bmem) != VK_SUCCESS || bind_buffer_memory(dev, buffer, bmem, 0) != VK_SUCCESS) { warnln("UPLOAD-BENCH: staging — buffer memory fail"); return; }
    void* mapped = nullptr;
    if (map_memory(dev, bmem, 0, breq.size, 0, &mapped) != VK_SUCCESS || !mapped) { warnln("UPLOAD-BENCH: staging — vkMapMemory fail"); return; }
    std::memset(mapped, 0x33, bytes);

    VkCommandPoolCreateInfo pci {};
    pci.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
    pci.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
    pci.queueFamilyIndex = device.graphics_queue_family();
    VkCommandPool pool = VK_NULL_HANDLE;
    if (create_pool(dev, &pci, nullptr, &pool) != VK_SUCCESS) { warnln("UPLOAD-BENCH: staging — pool fail"); return; }
    VkCommandBufferAllocateInfo cai { VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO };
    cai.commandPool = pool;
    cai.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
    cai.commandBufferCount = 1;
    VkCommandBuffer cmd = VK_NULL_HANDLE;
    if (alloc_cmds(dev, &cai, &cmd) != VK_SUCCESS) { warnln("UPLOAD-BENCH: staging — cmd alloc fail"); return; }
    VkFenceCreateInfo fci { VK_STRUCTURE_TYPE_FENCE_CREATE_INFO };
    VkFence fence = VK_NULL_HANDLE;
    if (create_fence(dev, &fci, nullptr, &fence) != VK_SUCCESS) { warnln("UPLOAD-BENCH: staging — fence fail"); return; }

    std::vector<long long> t_total, t_memcpy, t_cmd, t_wait;
    auto one = [&](bool record, int idx) {
        auto t0 = ub_now_us();
        std::memcpy(mapped, mapped, 0); // no-op keep
        auto t1 = ub_now_us();
        reset_cmd(cmd, 0);
        VkCommandBufferBeginInfo cbi { VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO };
        cbi.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
        begin_cmd(cmd, &cbi);
        VkImageMemoryBarrier b1 { VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER };
        b1.srcAccessMask = 0;
        b1.dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
        b1.oldLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        b1.newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
        b1.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        b1.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        b1.image = image;
        b1.subresourceRange = { VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1 };
        barrier(cmd, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 0, nullptr, 0, nullptr, 1, &b1);
        VkBufferImageCopy region {};
        region.bufferOffset = 0;
        region.bufferRowLength = 0;
        region.bufferImageHeight = 0;
        region.imageSubresource = { VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1 };
        region.imageOffset = { 0, 0, 0 };
        region.imageExtent = { static_cast<uint32_t>(W), static_cast<uint32_t>(H), 1 };
        copy_buf_img(cmd, buffer, image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &region);
        VkImageMemoryBarrier b2 { VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER };
        b2.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
        b2.dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
        b2.oldLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
        b2.newLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
        b2.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        b2.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        b2.image = image;
        b2.subresourceRange = { VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1 };
        barrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, 0, 0, nullptr, 0, nullptr, 1, &b2);
        end_cmd(cmd);
        VkSubmitInfo si { VK_STRUCTURE_TYPE_SUBMIT_INFO };
        si.commandBufferCount = 1;
        si.pCommandBuffers = &cmd;
        reset_fences(dev, 1, &fence);
        auto t2 = ub_now_us();
        auto sr = queue_submit(queue, 1, &si, fence);
        auto t3 = ub_now_us();
        auto wr = wait_fences(dev, 1, &fence, VK_TRUE, 2000000000ull);
        auto t4 = ub_now_us();
        if (record && idx < 3)
            warnln("UPLOAD-BENCH: staging warm {} ({}): memcpy={} submit={} wait={} total={} мкс sr={} wr={}", W, H, t1 - t0, t3 - t2, t4 - t3, t4 - t0, static_cast<int>(sr), static_cast<int>(wr));
        if (sr == VK_SUCCESS && wr == VK_SUCCESS) {
            t_total.push_back(t4 - t0);
            t_memcpy.push_back(t1 - t0);
            t_cmd.push_back(t3 - t2);
            t_wait.push_back(t4 - t3);
        }
    };
    for (int i = 0; i < 3; ++i)
        one(true, i);
    t_total.clear(); t_memcpy.clear(); t_cmd.clear(); t_wait.clear();
    for (int i = 0; i < 40; ++i)
        one(false, i);
    ub_log_stats(W == 512 ? "staging->VkImage 512x256 total (memcpy+cmd+submit+wait)" : "staging->VkImage 256x256 total (memcpy+cmd+submit+wait)", t_total);
    ub_log_stats("  из них memcpy", t_memcpy);
    ub_log_stats("  из них cmd+submit", t_cmd);
    ub_log_stats("  из них wait fence", t_wait);
    destroy_fence(dev, fence, nullptr);
    destroy_pool(dev, pool, nullptr);
    free_memory(dev, bmem, nullptr);
    destroy_buffer(dev, buffer, nullptr);
    free_memory(dev, imem, nullptr);
    destroy_image(dev, image, nullptr);
}

// (d) AHB CPU_WRITE_OFTEN|GPU_SAMPLED: allocate + lock/memcpy/unlock.
static void ub_ahb_bench(Device& device, RefPtr<Gfx::SkiaBackendContext> backend, int W, int H)
{
    AHardwareBuffer_Desc desc {};
    desc.width = static_cast<uint32_t>(W);
    desc.height = static_cast<uint32_t>(H);
    desc.layers = 1;
    desc.format = AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
    desc.usage = AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN | AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE;
    AHardwareBuffer* ahb = nullptr;
    auto t0 = ub_now_us();
    auto st = AHardwareBuffer_allocate(&desc, &ahb);
    auto t1 = ub_now_us();
    if (st != 0 || !ahb) {
        warnln("UPLOAD-BENCH: AHB_CPU_WRITE — allocate fail ({})", static_cast<int>(st));
        return;
    }
    AHardwareBuffer_Desc got {};
    AHardwareBuffer_describe(ahb, &got);
    std::vector<long long> t_total, t_memcpy;
    for (int i = 0; i < 45; ++i) {
        void* px = nullptr;
        auto a = ub_now_us();
        if (AHardwareBuffer_lock(ahb, AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN, -1, nullptr, &px) != 0 || !px) {
            warnln("UPLOAD-BENCH: AHB_CPU_WRITE — lock fail");
            break;
        }
        auto b = ub_now_us();
        for (int y = 0; y < H; ++y)
            std::memcpy(static_cast<uint8_t*>(px) + static_cast<size_t>(y) * got.stride * 4, static_cast<uint8_t*>(px) + static_cast<size_t>(y) * got.stride * 4, 0);
        std::memset(px, 0x44, static_cast<size_t>(got.stride) * H * 4);
        auto c = ub_now_us();
        AHardwareBuffer_unlock(ahb, nullptr);
        auto d = ub_now_us();
        if (i >= 5) {
            t_total.push_back(d - a);
            t_memcpy.push_back(c - b);
        }
    }
    ub_log_stats(W == 512 ? "AHB_CPU_WRITE 512x256 lock+memset+unlock" : "AHB_CPU_WRITE 256x256 lock+memset+unlock", t_total);
    ub_log_stats("  из них memset (запись пикселей)", t_memcpy);
    // import в VkImage/Skia: время разовое
    auto i0 = ub_now_us();
    auto imported = HardwareBufferSurface::create_with_external_buffer(device, backend, Gfx::IntSize { W, H }, ahb, Gfx::PaintingSurface::Origin::TopLeft);
    auto i1 = ub_now_us();
    warnln("UPLOAD-BENCH: AHB_CPU_WRITE {}x{} allocate={} мкс, import(create_with_external_buffer)={} {} мкс", W, H, t1 - t0, (i1 - i0), imported.is_error() ? "FAIL" : "ok");
    AHardwareBuffer_release(ahb);
}

} // namespace

void run_upload_bench(void* backend_ptr)
{
    auto& backend = *static_cast<Gfx::SkiaBackendContext*>(backend_ptr);
    auto* device = shared_device();
    if (!device) {
        warnln("UPLOAD-BENCH: нет Vulkan-устройства");
        return;
    }
    auto* gpu_ctx = backend.sk_context();
    if (!gpu_ctx) {
        warnln("UPLOAD-BENCH: нет GrDirectContext");
        return;
    }
    static sk_sp<SkFontMgr> fm = SkFontMgr_New_Custom_Empty();
    sk_sp<SkTypeface> tf;
    for (auto const* path : { "/system/fonts/Roboto-Regular.ttf", "/system/fonts/RobotoStatic-Regular.ttf", "/system/fonts/Roboto-Medium.ttf" }) {
        tf = fm->makeFromFile(path);
        if (tf)
            break;
    }
    if (!tf) {
        warnln("UPLOAD-BENCH: нет шрифта Roboto");
        return;
    }
    struct Sz { int w, h; };
    Sz sizes[] = { { 512, 256 }, { 256, 256 } };
    for (auto sz : sizes) {
        int const W = sz.w;
        int const H = sz.h;
        SkImageInfo info = SkImageInfo::Make(W, H, kRGBA_8888_SkColorType, kPremul_SkAlphaType);
        auto cpu = SkSurfaces::Raster(info);
        if (!cpu) { warnln("UPLOAD-BENCH: CPU surface fail {}x{}", W, H); continue; }
        ub_draw_text(*cpu->getCanvas(), tf, W, H);
        auto cpu_img = cpu->makeImageSnapshot();

        // (a) TextureFromImage — свежий снимок каждый раз (как новый тайл)
        {
            std::vector<long long> t;
            for (int i = 0; i < 42; ++i) {
                auto img = cpu->makeImageSnapshot();
                auto a = ub_now_us();
                auto tex = SkImages::TextureFromImage(gpu_ctx, img.get(), skgpu::Mipmapped::kNo, skgpu::Budgeted::kYes);
                auto b = ub_now_us();
                if (tex && i >= 2)
                    t.push_back(b - a);
            }
            ub_log_stats(W == 512 ? "(a) TextureFromImage 512x256 (fresh snapshot)" : "(a) TextureFromImage 256x256 (fresh snapshot)", t);
        }
        // (b) drawImage(raster)+flush kYes (неявный upload)
        {
            auto gpu = SkSurfaces::RenderTarget(gpu_ctx, skgpu::Budgeted::kYes, info, 1, kTopLeft_GrSurfaceOrigin, nullptr);
            std::vector<long long> t;
            if (gpu) {
                for (int i = 0; i < 42; ++i) {
                    auto img = cpu->makeImageSnapshot();
                    auto a = ub_now_us();
                    gpu->getCanvas()->drawImage(img, 0, 0);
                    gpu_ctx->flushAndSubmit(gpu.get(), GrSyncCpu::kYes);
                    auto b = ub_now_us();
                    if (i >= 2)
                        t.push_back(b - a);
                }
                ub_log_stats(W == 512 ? "(b) drawImage(raster)+flush kYes 512x256" : "(b) drawImage(raster)+flush kYes 256x256", t);
            }
        }
        // (c) staging -> VkImage
        ub_staging_bench(*device, W, H);
        // (d) AHB_CPU_WRITE
        ub_ahb_bench(*device, backend, W, H);
    }
    warnln("UPLOAD-BENCH: done");
}

} // namespace AndroidVulkan
'''
idx = s.rindex("#endif")
s = s[:idx] + code + "\n" + s[idx:]
p.write_text(s, encoding="utf-8")

# --- CompositorState: trigger ---
q = R / "Services/Compositor/CompositorState.cpp"
c = q.read_text(encoding="utf-8")
old = "namespace AndroidVulkan { bool adaptive_cadence_should_skip(); }\n"
assert c.count(old) == 1
c = c.replace(old, "namespace AndroidVulkan { bool adaptive_cadence_should_skip(); void run_upload_bench(void*); }\n", 1)
old = """        if (!s_hybrid_bench_done && m_skia_backend_context && access("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/hybrid-bench.flag", F_OK) == 0) {
            s_hybrid_bench_done = true;
            HybridBench::run(*m_skia_backend_context);
        }
"""
assert c.count(old) == 1
c = c.replace(old, old + """        static bool s_upload_bench_done = false;
        if (!s_upload_bench_done && m_skia_backend_context && access("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/hybrid-bench-upload.flag", F_OK) == 0) {
            s_upload_bench_done = true;
            AndroidVulkan::run_upload_bench(m_skia_backend_context.ptr());
        }
""", 1)
q.write_text(c, encoding="utf-8")
print("upload bench patch applied")
