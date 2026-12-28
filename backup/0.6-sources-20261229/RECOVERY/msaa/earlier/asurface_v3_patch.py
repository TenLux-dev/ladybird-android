from pathlib import Path
R = Path("/root/lb-msaa")

# ---------- header ----------
h = R / "Services/Compositor/AndroidHardwareBufferSurface.h"
s = h.read_text(encoding="utf-8")
old = "bool surface_control_layer_enabled();\n"
assert s.count(old) == 1
s = s.replace(old, old + "// ASurface v3: raster-scale AHB-стора (permille от полного размера; 1000 = выкл).\nvoid set_ahb_store_paint_permille(int permille);\nint ahb_store_paint_permille();\n", 1)
h.write_text(s, encoding="utf-8")

# ---------- AHBSurface.cpp ----------
p = R / "Services/Compositor/AndroidHardwareBufferSurface.cpp"
s = p.read_text(encoding="utf-8")
old = "int g_sc_dbg_frames = 0;\n}\n"
assert s.count(old) == 1
s = s.replace(old, "int g_sc_dbg_frames = 0;\nAK::Atomic<int> s_ahb_store_paint_permille { 1000 };\n}\nvoid set_ahb_store_paint_permille(int permille) { s_ahb_store_paint_permille.store(permille); }\nint ahb_store_paint_permille() { return s_ahb_store_paint_permille.load(); }\n", 1)

old = """    ARect rect {};
    rect.left = 0;
    rect.top = 0;
    rect.right = static_cast<int32_t>(size.width());
    rect.bottom = static_cast<int32_t>(size.height());
    s_sc.transaction_set_geometry(txn, s_surface_control_layer, &rect, &rect, 0 /* IDENTITY */);
"""
assert s.count(old) == 1
s = s.replace(old, """    // ASurface v3: AHB-стор может быть уменьшен (raster-scale); source = размер буфера, destination = полный (логический) размер.
    ARect src_rect {};
    src_rect.left = 0;
    src_rect.top = 0;
    src_rect.right = static_cast<int32_t>(size.width());
    src_rect.bottom = static_cast<int32_t>(size.height());
    ARect dst_rect = src_rect;
    if (int const permille = ahb_store_paint_permille(); permille != 1000) {
        dst_rect.right = static_cast<int32_t>((static_cast<long long>(size.width()) * 1000 + permille / 2) / permille);
        dst_rect.bottom = static_cast<int32_t>((static_cast<long long>(size.height()) * 1000 + permille / 2) / permille);
    }
    s_sc.transaction_set_geometry(txn, s_surface_control_layer, &src_rect, &dst_rect, 0 /* IDENTITY */);
""", 1)
p.write_text(s, encoding="utf-8")

# ---------- PaintingSurface.cpp ----------
p2 = R / "Services/Compositor/PaintingSurface.cpp"
t = p2.read_text(encoding="utf-8")
old = """    auto ahb = AndroidVulkan::HardwareBufferSurface::create(*device, backend_context, size);
    if (ahb.is_error()) {
        dbgln("AHB-STORE: AHB-поверхность не создалась ({}), остаёмся на CPU-upload пути", ahb.error());
        return ahb.release_error();
    }
"""
assert t.count(old) == 1
t = t.replace(old, """    // ASurface v3: raster-scale AHB-стора — при включённом слое-компаньоне читаем files/raster-scale.flag (0.5|0.67),
    // создаём AHB меньше (size*scale), страница рисуется через масштабирующую матрицу (CompositorState::canvas_at_start_of),
    // а слой растягивает буфер на полный экран (sc_present_frame: src=буфер, dst=логический размер).
    int ahb_permille = 1000;
    if (AndroidVulkan::surface_control_layer_enabled()) {
        if (FILE* f = fopen("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/raster-scale.flag", "r")) {
            float v = 0;
            if (fscanf(f, "%f", &v) == 1 && v > 0.2f && v < 0.99f)
                ahb_permille = static_cast<int>(v * 1000.0f + 0.5f);
            fclose(f);
        }
    }
    AndroidVulkan::set_ahb_store_paint_permille(ahb_permille);
    Gfx::IntSize store_size = size;
    if (ahb_permille != 1000) {
        int sw = (size.width() * ahb_permille + 500) / 1000;
        int sh = (size.height() * ahb_permille + 500) / 1000;
        store_size = { sw > 0 ? sw : 1, sh > 0 ? sh : 1 };
        warnln("AHB-STORE: raster-scale — AHB {}x{} (логический {}x{}, permille={})", store_size.width(), store_size.height(), size.width(), size.height(), ahb_permille);
    }
    auto ahb = AndroidVulkan::HardwareBufferSurface::create(*device, backend_context, store_size);
    if (ahb.is_error()) {
        dbgln("AHB-STORE: AHB-поверхность не создалась ({}), остаёмся на CPU-upload пути", ahb.error());
        return ahb.release_error();
    }
""", 1)
# also the "AHB-STORE: создан zero-copy AHB-стор {}x{}" log should show logical size - leave as size (logical) fine.

old2 = """    if (is_ahb_store && impl().present_on_flush && impl().ahb_surface && AndroidVulkan::surface_control_layer_enabled()) {
        if (impl().ahb_surface->try_present_surface_control_layer())
            return;
    }
"""
assert t.count(old2) == 1
t = t.replace(old2, """    if (is_ahb_store && impl().present_on_flush && impl().ahb_surface && AndroidVulkan::surface_control_layer_enabled()) {
        if (impl().ahb_surface->try_present_surface_control_layer())
            return;
        // ASurface v3: слой включён, но кадр не взят (held_buffer занят / ошибка) — ПРОПУСКАЕМ кадр,
        // НЕ уходим в swapchain (там vkQueuePresentKHR ~22–31 мс). GCH4: skip, а не fallback.
        return;
    }
""", 1)
p2.write_text(t, encoding="utf-8")

# ---------- CompositorState.cpp ----------
p3 = R / "Services/Compositor/CompositorState.cpp"
u = p3.read_text(encoding="utf-8")
old = "namespace AndroidVulkan { bool adaptive_cadence_should_skip(); }\n"
assert u.count(old) == 1
u = u.replace(old, "namespace AndroidVulkan { bool adaptive_cadence_should_skip(); int ahb_store_paint_permille(); }\n", 1)
old = """    auto matrix = Gfx::FloatMatrix4x4::identity();
    matrix[0, 0] = state.scale_x;
    matrix[1, 1] = state.scale_y;
    matrix[0, 3] = state.translate_x;
    matrix[1, 3] = state.translate_y;
    return { .matrix = matrix, .clip_bounds = state.device_clip };
"""
assert u.count(old) == 1
u = u.replace(old, """    auto matrix = Gfx::FloatMatrix4x4::identity();
    matrix[0, 0] = state.scale_x;
    matrix[1, 1] = state.scale_y;
    matrix[0, 3] = state.translate_x;
    matrix[1, 3] = state.translate_y;
#ifdef AK_OS_ANDROID
    // ASurface v3: raster-scale AHB-стора — вся отрисовка страницы в уменьшенный буфер (матрица масштабируется).
    if (int const permille = AndroidVulkan::ahb_store_paint_permille(); permille != 1000) {
        float const s = static_cast<float>(permille) / 1000.0f;
        matrix[0, 0] *= s;
        matrix[1, 1] *= s;
        matrix[0, 3] *= s;
        matrix[1, 3] *= s;
    }
#endif
    return { .matrix = matrix, .clip_bounds = state.device_clip };
""", 1)
p3.write_text(u, encoding="utf-8")
print("v3 patch applied (AHB store raster-scale, geometry src/dst, skip fallback)")
