from pathlib import Path
p = Path("/root/lb-msaa/Services/Compositor/AndroidHardwareBufferSurface.cpp")
s = p.read_text(encoding="utf-8")

# 1) include chrono + debug counters
old = "namespace AndroidVulkan {\n"
assert s.count(old) == 1
s = s.replace(old, """#include <chrono>

namespace AndroidVulkan {
namespace {
long long g_sc_dbg_wait_us = 0;
long long g_sc_dbg_gpu_us = 0;
int g_sc_dbg_frames = 0;
}
""", 1)

# 2) canvas(): time the onComplete wait
old = """    if (surface_control_layer_enabled())
        sc_wait_held_buffer(500);
    return *m_surface->getCanvas();
"""
assert s.count(old) == 1
s = s.replace(old, """    if (surface_control_layer_enabled()) {
        auto const wt0 = std::chrono::steady_clock::now();
        sc_wait_held_buffer(500);
        g_sc_dbg_wait_us += std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now() - wt0).count();
    }
    return *m_surface->getCanvas();
""", 1)

# 3) try_present: time GPU kYes, log averages every 30 frames
old = """    if (m_backend_context && m_backend_context->sk_context() && m_surface)
        m_backend_context->sk_context()->flushAndSubmit(m_surface.get(), GrSyncCpu::kYes);
"""
assert s.count(old) == 1
s = s.replace(old, """    if (m_backend_context && m_backend_context->sk_context() && m_surface) {
        auto const gt0 = std::chrono::steady_clock::now();
        m_backend_context->sk_context()->flushAndSubmit(m_surface.get(), GrSyncCpu::kYes);
        g_sc_dbg_gpu_us += std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now() - gt0).count();
    }
    g_sc_dbg_frames += 1;
    if (g_sc_dbg_frames % 30 == 0)
        warnln("SC-TIME: frames={} waitOnComplete avg={}мкс gpuSync(kYes) avg={}мкс", g_sc_dbg_frames, g_sc_dbg_wait_us / g_sc_dbg_frames, g_sc_dbg_gpu_us / g_sc_dbg_frames);
""", 1)

p.write_text(s, encoding="utf-8")
print("v2f timing instrumentation applied")
