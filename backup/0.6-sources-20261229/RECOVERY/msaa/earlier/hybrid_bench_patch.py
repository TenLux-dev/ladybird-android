from pathlib import Path
p = Path("/root/lb-msaa/Services/Compositor/CompositorState.cpp")
s = p.read_text(encoding="utf-8")

# 1) includes (Android-only)
old = "#ifdef AK_OS_ANDROID\nnamespace AndroidVulkan { bool adaptive_cadence_should_skip(); }\n#endif\n"
assert s.count(old) == 1
s = s.replace(old, """#ifdef AK_OS_ANDROID
#    include <algorithm>
#    include <chrono>
#    include <thread>
#    include <vector>
#    include <core/SkBitmap.h>
#    include <core/SkCanvas.h>
#    include <core/SkFont.h>
#    include <core/SkFontMgr.h>
#    include <core/SkImage.h>
#    include <core/SkPaint.h>
#    include <core/SkSurface.h>
#    include <core/SkTextBlob.h>
#    include <core/SkTypeface.h>
#    include <gpu/ganesh/GrDirectContext.h>
#    include <gpu/ganesh/SkSurfaceGanesh.h>
#    include <ports/SkFontMgr_empty.h>
namespace AndroidVulkan { bool adaptive_cadence_should_skip(); }
#endif
""", 1)

# 2) bench code, inserted before begin_painting
marker = "Compositing::RustFFI::FfiRasterPainter CompositorState::begin_painting("
assert s.count(marker) == 1
bench = r'''
#ifdef AK_OS_ANDROID
// E-hybrid microbench: CPU-текст (Skia raster) vs GPU-тайл (Skia Ganesh→Vulkan) + upload + потоки + качество.
// Результат — строки HYBRID-BENCH: в logcat; raw RGBA дампы — files/hybrid-bench-*.rgba.
namespace HybridBench {

static char const* const s_lines[] = {
    "Secure DNS: HaGeZi Root и AdGuard DNS — поиск и секции",
    "Что добавилось. В Secure DNS — два новых DoH-пресета с блокировкой",
    "рекламы и трекеров: AdGuard DNS и HaGeZi Root.",
    "https://dns.adguard-dns.com/dns-query",
    "Меню. Шторка Secure DNS переделана на LucentDialogs.searchSheet:",
    "«Выкл», затем поиск и секции: «Без фильтрации» — Cloudflare DoH,",
    "Google DoH, Quad9 DoH; «Блокировка рекламы и трекеров» — AdGuard DNS",
    "Официального логотипа у HaGeZi нет — это наш щит-знак.",
    "+7 (999) 123-45-67  example@tenlux.tech  0.5.7",
};

static void draw_tile(SkCanvas& c, sk_sp<SkTypeface> const& tf, int W, int H, bool lcd)
{
    c.clear(SkColorSetRGB(0x11, 0x11, 0x11));
    SkPaint paint;
    paint.setColor(SkColorSetRGB(0xee, 0xee, 0xee));
    paint.setAntiAlias(true);
    SkFont font(tf, 19.0f);
    font.setSubpixel(true);
    font.setEdging(lcd ? SkFont::Edging::kSubpixelAntiAlias : SkFont::Edging::kAntiAlias);
    float y = 26.0f;
    int i = 0;
    while (y < static_cast<float>(H) - 4.0f) {
        auto blob = SkTextBlob::MakeFromString(s_lines[i % 9], font);
        if (blob)
            c.drawTextBlob(blob.get(), 12.0f, y, paint);
        if (i % 4 == 3) {
            SkPaint rp;
            rp.setColor(SkColorSetRGB(0x2a, 0x2a, 0x2a));
            c.drawRect(SkRect::MakeXYWH(10.0f, y - 18.0f, static_cast<float>(W) - 20.0f, 1.0f), rp);
        }
        y += 26.0f;
        ++i;
    }
}

static bool read_image(SkImage* image, int W, int H, SkBitmap& out)
{
    SkImageInfo info = SkImageInfo::Make(W, H, kRGBA_8888_SkColorType, kPremul_SkAlphaType);
    if (!image || !out.tryAllocPixels(info))
        return false;
    return image->readPixels(info, out.getPixels(), out.rowBytes(), 0, 0);
}

static void dump(char const* name, SkImage* image, int W, int H)
{
    SkBitmap bm;
    if (!read_image(image, W, H, bm))
        return;
    char path[512];
    snprintf(path, sizeof(path), "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/hybrid-bench-%s.rgba", name);
    if (FILE* f = fopen(path, "wb")) {
        fwrite(bm.getPixels(), 1, static_cast<size_t>(bm.rowBytes()) * static_cast<size_t>(H), f);
        fclose(f);
    }
}

static void diff(char const* label, SkImage* a, SkImage* b, int W, int H)
{
    SkBitmap ba, bb;
    if (!read_image(a, W, H, ba) || !read_image(b, W, H, bb)) {
        warnln("HYBRID-BENCH: diff {} — не удалось прочитать", label);
        return;
    }
    auto const* pa = static_cast<uint8_t const*>(ba.getPixels());
    auto const* pb = static_cast<uint8_t const*>(bb.getPixels());
    size_t n = static_cast<size_t>(W) * H * 4;
    double sum = 0;
    size_t over16 = 0;
    size_t over48 = 0;
    for (size_t i = 0; i < n; ++i) {
        int d = static_cast<int>(pa[i]) - static_cast<int>(pb[i]);
        if (d < 0)
            d = -d;
        sum += d;
        if (d > 16)
            ++over16;
        if (d > 48)
            ++over48;
    }
    warnln("HYBRID-BENCH: diff {}: mean_abs={:.2} канала, >16: {:.2}%, >48: {:.2}% байт", label, sum / static_cast<double>(n), 100.0 * static_cast<double>(over16) / static_cast<double>(n), 100.0 * static_cast<double>(over48) / static_cast<double>(n));
}

static void run(Gfx::SkiaBackendContext& backend)
{
    auto* gpu_ctx = backend.sk_context();
    if (!gpu_ctx) {
        warnln("HYBRID-BENCH: нет GrDirectContext");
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
        warnln("HYBRID-BENCH: нет шрифта (Roboto)");
        return;
    }
    auto us = [] { return std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now().time_since_epoch()).count(); };
    struct Sz { int w, h; };
    Sz sizes[] = { { 512, 256 }, { 256, 256 } };
    for (auto sz : sizes) {
        int const W = sz.w;
        int const H = sz.h;
        SkImageInfo info = SkImageInfo::Make(W, H, kRGBA_8888_SkColorType, kPremul_SkAlphaType);

        // ---- CPU raster (grayscale AA) ----
        auto cpu = SkSurfaces::Raster(info);
        if (!cpu) { warnln("HYBRID-BENCH: CPU surface fail {}x{}", W, H); continue; }
        for (int i = 0; i < 5; ++i)
            draw_tile(*cpu->getCanvas(), tf, W, H, false);
        std::vector<long long> t;
        for (int i = 0; i < 60; ++i) {
            auto t0 = us();
            draw_tile(*cpu->getCanvas(), tf, W, H, false);
            t.push_back(us() - t0);
        }
        std::sort(t.begin(), t.end());
        long long sum = 0; for (auto v : t) sum += v;
        warnln("HYBRID-BENCH: CPU {}x{} текст AA: p50={} p95={} mean={} мкс (n=60, 1 поток)", W, H, t[t.size() / 2], t[(t.size() * 95) / 100], sum / static_cast<long long>(t.size()));
        auto cpu_img = cpu->makeImageSnapshot();

        // ---- CPU raster LCD (subpixel) ----
        auto cpu_lcd = SkSurfaces::Raster(info);
        std::vector<long long> tl;
        if (cpu_lcd) {
            for (int i = 0; i < 5; ++i)
                draw_tile(*cpu_lcd->getCanvas(), tf, W, H, true);
            for (int i = 0; i < 40; ++i) {
                auto t0 = us();
                draw_tile(*cpu_lcd->getCanvas(), tf, W, H, true);
                tl.push_back(us() - t0);
            }
            std::sort(tl.begin(), tl.end());
            long long s2 = 0; for (auto v : tl) s2 += v;
            warnln("HYBRID-BENCH: CPU {}x{} текст LCD-AA: p50={} p95={} mean={} мкс (n=40, 1 поток)", W, H, tl[tl.size() / 2], tl[(tl.size() * 95) / 100], s2 / static_cast<long long>(tl.size()));
        }

        // ---- GPU tile: draw text + flushAndSubmit(kYes) ----
        auto gpu = SkSurfaces::RenderTarget(gpu_ctx, skgpu::Budgeted::kYes, info, 1, kTopLeft_GrSurfaceOrigin, nullptr);
        if (!gpu) { warnln("HYBRID-BENCH: GPU surface fail {}x{}", W, H); continue; }
        for (int i = 0; i < 4; ++i) {
            draw_tile(*gpu->getCanvas(), tf, W, H, false);
            gpu_ctx->flushAndSubmit(gpu.get(), GrSyncCpu::kYes);
        }
        std::vector<long long> tg;
        std::vector<long long> tf_only;
        for (int i = 0; i < 30; ++i) {
            auto t0 = us();
            draw_tile(*gpu->getCanvas(), tf, W, H, false);
            auto t1 = us();
            gpu_ctx->flushAndSubmit(gpu.get(), GrSyncCpu::kYes);
            auto t2 = us();
            tg.push_back(t2 - t0);
            tf_only.push_back(t2 - t1);
        }
        std::sort(tg.begin(), tg.end());
        std::sort(tf_only.begin(), tf_only.end());
        long long sg = 0; for (auto v : tg) sg += v;
        warnln("HYBRID-BENCH: GPU {}x{} текст AA (draw+flush+wait kYes): p50={} p95={} mean={} мкс (n=30); только flush+wait p50={} мкс", W, H, tg[tg.size() / 2], tg[(tg.size() * 95) / 100], sg / static_cast<long long>(tg.size()), tf_only[tf_only.size() / 2]);

        // ---- upload: raster image -> texture ----
        {
            auto t0 = us();
            auto tex1 = SkImages::TextureFromImage(gpu_ctx, cpu_img.get(), skgpu::Mipmapped::kNo, skgpu::Budgeted::kYes);
            auto t1 = us();
            auto tex2 = SkImages::TextureFromImage(gpu_ctx, cpu_img.get(), skgpu::Mipmapped::kNo, skgpu::Budgeted::kYes);
            auto t2 = us();
            warnln("HYBRID-BENCH: upload TextureFromImage {}x{}: first={} мкс, second={} мкс (tex1={} tex2={})", W, H, t1 - t0, t2 - t1, tex1 ? "ok" : "null", tex2 ? "ok" : "null");
            // draw raster image into GPU surface (implicit upload path): first и повтор
            if (tex1) {
                auto t3 = us();
                gpu->getCanvas()->drawImage(tex1, 0, 0);
                gpu_ctx->flushAndSubmit(gpu.get(), GrSyncCpu::kYes);
                auto t4 = us();
                warnln("HYBRID-BENCH: drawImage(texture) {}x{} + flush kYes: {} мкс", W, H, t4 - t3);
            }
            auto t5 = us();
            gpu->getCanvas()->drawImage(cpu_img, 0, 0);
            gpu_ctx->flushAndSubmit(gpu.get(), GrSyncCpu::kYes);
            auto t6 = us();
            auto t7 = us();
            gpu->getCanvas()->drawImage(cpu_img, 0, 0);
            gpu_ctx->flushAndSubmit(gpu.get(), GrSyncCpu::kYes);
            auto t8 = us();
            warnln("HYBRID-BENCH: drawImage(raster) {}x{} + flush kYes: first={} мкс, second={} мкс", W, H, t6 - t5, t8 - t7);
        }

        // ---- multicore CPU raster ----
        for (int nt : { 2, 4 }) {
            std::vector<std::thread> threads;
            std::vector<std::vector<long long>> per(nt);
            auto w0 = us();
            for (int k = 0; k < nt; ++k) {
                threads.emplace_back([&, k] {
                    auto surf = SkSurfaces::Raster(info);
                    if (!surf)
                        return;
                    for (int i = 0; i < 3; ++i)
                        draw_tile(*surf->getCanvas(), tf, W, H, false);
                    for (int i = 0; i < 25; ++i) {
                        auto t0 = us();
                        draw_tile(*surf->getCanvas(), tf, W, H, false);
                        per[k].push_back(us() - t0);
                    }
                });
            }
            for (auto& th : threads)
                th.join();
            auto w1 = us();
            long long total = 0; int cnt = 0; long long worst = 0;
            for (auto& v : per) for (auto x : v) { total += x; ++cnt; if (x > worst) worst = x; }
            warnln("HYBRID-BENCH: CPU {}x{} x{} потока: wall={} мкс на {} тайлов => {:.1} тайлов/с, среднее/тайл={} мкс, max={} мкс", W, H, nt, w1 - w0, cnt, cnt ? 1000000.0 * static_cast<double>(cnt) / static_cast<double>(w1 - w0) : 0.0, cnt ? total / cnt : 0, worst);
            if (W == 512 && nt == 4) {
                // нагрев/частота не тут — грубо: 4 потока * 25 тайлов
            }
        }

        // ---- quality: CPU-AA / CPU-LCD vs GPU ----
        draw_tile(*gpu->getCanvas(), tf, W, H, false);
        gpu_ctx->flushAndSubmit(gpu.get(), GrSyncCpu::kYes);
        auto gpu_img = gpu->makeImageSnapshot();
        dump(W == 512 ? "cpu-aa-512x256" : "cpu-aa-256x256", cpu_img.get(), W, H);
        dump(W == 512 ? "gpu-512x256" : "gpu-256x256", gpu_img.get(), W, H);
        if (cpu_lcd) {
            auto lcd_img = cpu_lcd->makeImageSnapshot();
            dump(W == 512 ? "cpu-lcd-512x256" : "cpu-lcd-256x256", lcd_img.get(), W, H);
            diff(W == 512 ? "CPU-LCD vs GPU 512x256" : "CPU-LCD vs GPU 256x256", lcd_img.get(), gpu_img.get(), W, H);
        }
        diff(W == 512 ? "CPU-AA vs GPU 512x256" : "CPU-AA vs GPU 256x256", cpu_img.get(), gpu_img.get(), W, H);
    }
    warnln("HYBRID-BENCH: done");
}

} // namespace HybridBench
#endif

'''
s = s.replace(marker, bench + marker, 1)

# 3) trigger at the top of begin_painting
old = "Compositing::RustFFI::FfiRasterPainter CompositorState::begin_painting(Web::CompositorContextId context_id, Gfx::PaintingSurface& surface, RustFFI::TargetState const& target_state, RustFFI::PaintingResources resources, bool allows_lcd_text, Optional<float> gain_map_headroom)\n{\n"
if old not in s:
    # find the function signature line and insert after its opening brace
    idx = s.index(marker)
    brace = s.index("{\n", idx) + 2
    ins = """#ifdef AK_OS_ANDROID
    {
        static bool s_hybrid_bench_done = false;
        if (!s_hybrid_bench_done && m_skia_backend_context && FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/hybrid-bench.flag"sv)) {
            s_hybrid_bench_done = true;
            HybridBench::run(*m_skia_backend_context);
        }
    }
#endif
"""
    s = s[:brace] + ins + s[brace:]
else:
    ins = old + """#ifdef AK_OS_ANDROID
    {
        static bool s_hybrid_bench_done = false;
        if (!s_hybrid_bench_done && m_skia_backend_context && FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/hybrid-bench.flag"sv)) {
            s_hybrid_bench_done = true;
            HybridBench::run(*m_skia_backend_context);
        }
    }
#endif
"""
    s = s.replace(old, ins, 1)

p.write_text(s, encoding="utf-8")
print("hybrid bench patch applied")
