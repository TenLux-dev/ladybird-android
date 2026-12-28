from pathlib import Path
R = Path("/root/lb-msaa")

h = R / "Services/Compositor/AndroidHardwareBufferSurface.h"
s = h.read_text(encoding="utf-8")
old = "void request_surface_control_layer(ANativeWindow* window);\n"
assert s.count(old) == 1
s = s.replace(old, old + "// ASurface v2e: ждать onComplete предыдущего кадра (backpressure перед перерисовкой AHB-стора).\nvoid sc_wait_held_buffer(int max_iterations);\n", 1)
h.write_text(s, encoding="utf-8")

p = R / "Services/Compositor/AndroidHardwareBufferSurface.cpp"
s = p.read_text(encoding="utf-8")

# 1) canvas(): wait for previous onComplete before returning canvas (avoid overwriting AHB while SF reads)
old = """SkCanvas& HardwareBufferSurface::canvas()
{
    return *m_surface->getCanvas();
}
"""
assert s.count(old) == 1
s = s.replace(old, """SkCanvas& HardwareBufferSurface::canvas()
{
    // ASurface v2e: перед перерисовкой AHB-стора ждём, пока SF отпустит предыдущий кадр (onComplete),
    // иначе Skia пишет в тот же AHB, который ещё читает дисплей → Mali-драйвер падал (SIGSEGV/abort).
    if (surface_control_layer_enabled())
        sc_wait_held_buffer(500);
    return *m_surface->getCanvas();
}
""", 1)

# 2) try_present: sync GPU (kYes) before handoff to SF (no fence fd available)
old = """    // ASurface v2c: flushAndSubmit(kNo) отсюда убран (v2: после него — SIGABRT/ANR в :Compositor на кадре №1).
    // Кадр в AHB-сторе к этому моменту уже нарисован Skia; синхронизация — прежняя (MVP).
"""
assert s.count(old) == 1
s = s.replace(old, """    // ASurface v2e: fence-fd экспорт недоступен → синхронизируем CPU-ожиданием GPU (kYes) перед передачей
    // AHB в SF (без fence SF читал бы недорисованный буфер → падение Mali-драйвера). Замер покажет GPU-время.
    if (m_backend_context && m_backend_context->sk_context() && m_surface)
        m_backend_context->sk_context()->flushAndSubmit(m_surface.get(), GrSyncCpu::kYes);
""", 1)

# 3) define sc_wait_held_buffer before sc_present_frame
old = "static bool sc_present_frame(AHardwareBuffer* buffer, int acquire_fd, Gfx::IntSize size)\n"
assert s.count(old) == 1
s = s.replace(old, """// ASurface v2e: спин-ожидание onComplete предыдущего кадра (sc_on_complete обнуляет held_buffer).
void sc_wait_held_buffer(int max_iterations)
{
    for (int i = 0; i < max_iterations && s_surface_control_held_buffer; ++i)
        usleep(100);
}

static bool sc_present_frame(AHardwareBuffer* buffer, int acquire_fd, Gfx::IntSize size)
""", 1)

p.write_text(s, encoding="utf-8")
print("v2e patch applied: canvas wait + kYes GPU sync")
