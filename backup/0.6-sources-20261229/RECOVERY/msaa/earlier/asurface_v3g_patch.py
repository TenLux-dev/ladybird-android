from pathlib import Path
R = Path("/root/lb-msaa")

# A) header
h = R / "Services/Compositor/PaintingSurface.h"
s = h.read_text(encoding="utf-8")
old = "    AndroidVulkan::HardwareBufferSurface* android_hardware_buffer_surface() const;\n"
assert s.count(old) == 1
s = s.replace(old, old + "    // ASurface v3g: масштаб отрисовки этого стора (1.0 — обычный; 0.5/0.67 — уменьшенный root AHB-стор).\n    float android_paint_scale() const;\n", 1)
h.write_text(s, encoding="utf-8")

# B) PaintingSurface.cpp
p = R / "Services/Compositor/PaintingSurface.cpp"
s = p.read_text(encoding="utf-8")
old = "    bool ahb_store { false };\n"
assert s.count(old) == 1
s = s.replace(old, "    bool ahb_store { false };\n    float ahb_store_scale { 1.0f };\n", 1)

old = """    AndroidVulkan::set_ahb_store_paint_permille(ahb_permille);
    Gfx::IntSize store_size = size;
    if (ahb_permille != 1000) {
        int sw = (size.width() * ahb_permille + 500) / 1000;
        int sh = (size.height() * ahb_permille + 500) / 1000;
        store_size = { sw > 0 ? sw : 1, sh > 0 ? sh : 1 };
        warnln("AHB-STORE: raster-scale — AHB {}x{} (логический {}x{}, permille={})", store_size.width(), store_size.height(), size.width(), size.height(), ahb_permille);
    }
    auto ahb = AndroidVulkan::HardwareBufferSurface::create(*device, backend_context, store_size);
"""
assert s.count(old) == 1
s = s.replace(old, """    // ASurface v3g: масштабируем ТОЛЬКО root/presented AHB-стор (ширина <= 1100 — экранный стор 1080×2328);
    // page/child-сторы (1336×2585) и тайлы — 1:1; композитинг page→root Skia масштабирует при отрисовке в root.
    bool const scale_this_store = ahb_permille != 1000 && size.width() <= 1100;
    if (scale_this_store)
        AndroidVulkan::set_ahb_store_paint_permille(ahb_permille);
    Gfx::IntSize store_size = size;
    if (scale_this_store) {
        int sw = (size.width() * ahb_permille + 500) / 1000;
        int sh = (size.height() * ahb_permille + 500) / 1000;
        store_size = { sw > 0 ? sw : 1, sh > 0 ? sh : 1 };
        warnln("AHB-STORE: raster-scale (root) — AHB {}x{} (логический {}x{}, permille={})", store_size.width(), store_size.height(), size.width(), size.height(), ahb_permille);
    }
    auto ahb = AndroidVulkan::HardwareBufferSurface::create(*device, backend_context, store_size);
""", 1)

old = """    auto impl = make<Impl>(backend_context, ahb_surface->sk_surface_ptr(), nullptr);
    impl->ahb_surface = move(ahb_surface);
    impl->ahb_store = true;
    dbgln("AHB-STORE: создан zero-copy AHB-стор {}x{} (импорт AHB в VkImage выполнен)", size.width(), size.height());
"""
assert s.count(old) == 1
s = s.replace(old, """    auto impl = make<Impl>(backend_context, ahb_surface->sk_surface_ptr(), nullptr);
    impl->ahb_surface = move(ahb_surface);
    impl->ahb_store = true;
    impl->ahb_store_scale = scale_this_store ? static_cast<float>(ahb_permille) / 1000.0f : 1.0f;
    dbgln("AHB-STORE: создан zero-copy AHB-стор {}x{} (импорт AHB в VkImage выполнен)", size.width(), size.height());
""", 1)

old = """AndroidVulkan::HardwareBufferSurface* PaintingSurface::android_hardware_buffer_surface() const
{
#ifdef AK_OS_ANDROID
    if (impl().ahb_store)
        return &*impl().ahb_surface;
#endif
    return nullptr;
}
"""
assert s.count(old) == 1
s = s.replace(old, old + """
float PaintingSurface::android_paint_scale() const
{
#ifdef AK_OS_ANDROID
    if (impl().ahb_store)
        return impl().ahb_store_scale;
#endif
    return 1.0f;
}
""", 1)
p.write_text(s, encoding="utf-8")

# C) CompositorState.cpp
p3 = R / "Services/Compositor/CompositorState.cpp"
u = p3.read_text(encoding="utf-8")
old = """static float surface_paint_scale(Gfx::PaintingSurface const* surface)
{
#ifdef AK_OS_ANDROID
    if (!surface || !surface->android_hardware_buffer_surface())
        return 1.0f;
    int const permille = AndroidVulkan::ahb_store_paint_permille();
    return permille == 1000 ? 1.0f : static_cast<float>(permille) / 1000.0f;
#else
    (void)surface;
    return 1.0f;
#endif
}
"""
assert u.count(old) == 1
u = u.replace(old, """static float surface_paint_scale(Gfx::PaintingSurface const* surface)
{
#ifdef AK_OS_ANDROID
    if (!surface || !surface->android_hardware_buffer_surface())
        return 1.0f;
    return surface->android_paint_scale();
#else
    (void)surface;
    return 1.0f;
#endif
}
""", 1)
p3.write_text(u, encoding="utf-8")

# D) SkiaPainter.cpp draw_surface -> per-surface scale
p4 = R / "Services/Compositor/SkiaPainter.cpp"
v = p4.read_text(encoding="utf-8")
old = """    if (auto* source_surface = static_cast<Gfx::PaintingSurface*>(draw.surface); source_surface->android_hardware_buffer_surface()) {
        if (int const permille = AndroidVulkan::ahb_store_paint_permille(); permille != 1000) {
            float const sc = static_cast<float>(permille) / 1000.0f;
            src_rect = SkRect::MakeXYWH(src_rect.x() * sc, src_rect.y() * sc, src_rect.width() * sc, src_rect.height() * sc);
        }
    }
"""
assert v.count(old) == 1
v = v.replace(old, """    if (auto* source_surface = static_cast<Gfx::PaintingSurface*>(draw.surface); source_surface->android_hardware_buffer_surface()) {
        if (float const sc = source_surface->android_paint_scale(); sc != 1.0f) {
            src_rect = SkRect::MakeXYWH(src_rect.x() * sc, src_rect.y() * sc, src_rect.width() * sc, src_rect.height() * sc);
        }
    }
""", 1)
p4.write_text(v, encoding="utf-8")
print("v3g patch applied: per-surface paint scale; only root (width<=1100) AHB store scaled")
