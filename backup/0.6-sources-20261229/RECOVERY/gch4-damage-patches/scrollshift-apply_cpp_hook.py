#!/usr/bin/env python3
"""Scroll-shift MVP (feat/vc53-scroll-shift): C++ presenter uses the actual viewport scroll offset published by
the Rust presenting path (fallback: UI-accumulated position), forces a full frame for sticky content, makes the
per-frame max shift tunable through scroll-shift.flag's content, and logs the band fraction."""
from pathlib import Path

CPP = Path("/root/lb-scrollshift/Services/Compositor/AndroidHardwareBufferSurface.cpp")
H = Path("/root/lb-scrollshift/Services/Compositor/AndroidHardwareBufferSurface.h")

s = CPP.read_text(encoding="utf-8")

# 0) include + extern declarations for the Rust exports (cbindgen header does not parse presenting/mod.rs).
old = "#include <gpu/ganesh/vk/GrVkTypes.h>\n\nnamespace AndroidVulkan {\n"
new = "#include <gpu/ganesh/vk/GrVkTypes.h>\n\n#include <stdint.h>\n\n// 5c (scroll-shift MVP): the compositor's Rust presenting path publishes the viewport scroll offset (device px,\n// positive = scrolled down) and sticky presence of the frame it is painting; see Services/Compositor/Rust/src/\n// presenting/mod.rs (publish_scroll_shift_actual_offset). The header cbindgen writes does not parse that module,\n// so the C linkage symbols are declared here.\nextern \"C\" int64_t compositor_scroll_shift_actual_offset_um();\nextern \"C\" uint8_t compositor_scroll_shift_actual_sticky();\n\nnamespace AndroidVulkan {\n"
assert s.count(old) == 1, s.count(old)
s = s.replace(old, new, 1)

# 1) max delta static next to the flag statics.
old = "static bool s_scroll_shift_enabled = false;\nstatic bool s_scroll_shift_flag_read = false;\n"
new = "static bool s_scroll_shift_enabled = false;\nstatic bool s_scroll_shift_flag_read = false;\n// 5c: максимальный сдвиг за кадр (device px); по умолчанию 420, можно задать числом в scroll-shift.flag.\nstatic int s_scroll_shift_max_delta_px = 420;\n"
assert s.count(old) == 1, s.count(old)
s = s.replace(old, new, 1)

# 2) flag init block: read optional numeric max delta from the flag file.
old = """    if (!s_scroll_shift_flag_read) {
        s_scroll_shift_flag_read = true;
        s_scroll_shift_enabled = diag_flag_exists("scroll-shift.flag");
        if (s_scroll_shift_enabled)
            warnln("SCROLL-SHIFT: enabled (fallback: full frame; maxDelta=420px; gap<150ms; same direction)");
    }
"""
new = """    if (!s_scroll_shift_flag_read) {
        s_scroll_shift_flag_read = true;
        s_scroll_shift_enabled = diag_flag_exists("scroll-shift.flag");
        if (s_scroll_shift_enabled) {
            // Необязательное содержимое scroll-shift.flag: максимум сдвига за кадр в device px (по умолчанию 420).
            char shift_flag_buf[512];
            if (FILE* shift_flag_file = fopen(diag_flag_path("scroll-shift.flag", shift_flag_buf, sizeof(shift_flag_buf)), "r")) {
                int shift_flag_value = 0;
                if (fscanf(shift_flag_file, "%d", &shift_flag_value) == 1 && shift_flag_value >= 64 && shift_flag_value <= 2000)
                    s_scroll_shift_max_delta_px = shift_flag_value;
                fclose(shift_flag_file);
            }
            warnln("SCROLL-SHIFT: enabled (fallback: full frame; maxDelta={}px; gap<150ms; same direction; offset=rust+ui fallback)", s_scroll_shift_max_delta_px);
        }
    }
"""
assert s.count(old) == 1, s.count(old)
s = s.replace(old, new, 1)

# 3) offset source: actual Rust viewport offset when published, else the UI's accumulated position.
old = """        long long const off = s_scroll_offset_um.load();
        auto const now = MonotonicTime::now();
        bool const ok = m_history_valid && m_history_surface && m_history_scale == scale_now
            && m_history_width == cur_w && m_history_height == cur_h
            && off != -9223372036854775807LL && m_last_painted_offset_um != -9223372036854775807LL;
        long long const delta = ok ? off - m_last_painted_offset_um : 0;
        bool const gap_ok = m_has_shift_time && (now - m_last_shift_time).to_microseconds() < 150000;
        bool const dir_ok = m_last_shift_um == 0 || (delta > 0) == (m_last_shift_um > 0);
        bool shifted = false;
        if (ok && delta != 0 && gap_ok && dir_ok && delta <= 420000 && delta >= -420000) {
"""
new = """        // 5c (пробел «а»): фактический scroll offset движка из Rust-презентера (device px, + = вниз) вместо
        // накопленной UI-дельты (она врёт на clamp/overscroll/программном скролле). Пока Rust не опубликовал ни
        // одного кадра, работаем по-старому — по абсолютной позиции из UI. Флаг scroll-shift.flag default OFF.
        long long const rust_off = compositor_scroll_shift_actual_offset_um();
        if (rust_off != INT64_MIN)
            m_rust_scroll_seen = true;
        bool const use_rust = m_rust_scroll_seen;
        bool const sticky = use_rust && compositor_scroll_shift_actual_sticky() != 0;
        long long const off = use_rust ? rust_off : s_scroll_offset_um.load();
        auto const now = MonotonicTime::now();
        bool const ok = m_history_valid && m_history_surface && m_history_scale == scale_now
            && m_history_width == cur_w && m_history_height == cur_h
            && off != -9223372036854775807LL && m_last_painted_offset_um != -9223372036854775807LL && !sticky;
        long long const delta = ok ? off - m_last_painted_offset_um : 0;
        bool const gap_ok = m_has_shift_time && (now - m_last_shift_time).to_microseconds() < 150000;
        bool const dir_ok = m_last_shift_um == 0 || (delta > 0) == (m_last_shift_um > 0);
        long long const max_delta_um = static_cast<long long>(s_scroll_shift_max_delta_px) * 1000LL;
        bool shifted = false;
        if (ok && delta != 0 && gap_ok && dir_ok && delta <= max_delta_um && delta >= -max_delta_um) {
"""
assert s.count(old) == 1, s.count(old)
s = s.replace(old, new, 1)

# 4) shifted log: band fraction.
old = """                        warnln("SCROLL-SHIFT: shifted={} shiftPx={} delta={}мкс scale={}", s_ss_shifted, shift_px, delta, scale_now);
"""
new = """                        warnln("SCROLL-SHIFT: shifted={} shiftPx={} delta={}мкс scale={} band={}% rust={}", s_ss_shifted, shift_px, delta, scale_now,
                            static_cast<int>(llround(100.0 * static_cast<double>(shift_px) / static_cast<double>(cur_h > 0 ? cur_h : 1))), use_rust ? 1 : 0);
"""
assert s.count(old) == 1, s.count(old)
s = s.replace(old, new, 1)

# 5) fallback log: sticky + offset source.
old = """                warnln("SCROLL-SHIFT: fallback={} delta={}мкс ok={} gap={} dir={}", s_ss_fallback, delta, ok ? 1 : 0, gap_ok ? 1 : 0, dir_ok ? 1 : 0);
"""
new = """                warnln("SCROLL-SHIFT: fallback={} delta={}мкс ok={} gap={} dir={} sticky={} rust={}", s_ss_fallback, delta, ok ? 1 : 0, gap_ok ? 1 : 0, dir_ok ? 1 : 0, sticky ? 1 : 0, use_rust ? 1 : 0);
"""
assert s.count(old) == 1, s.count(old)
s = s.replace(old, new, 1)

CPP.write_text(s, encoding="utf-8")

h = H.read_text(encoding="utf-8")
old = "    bool m_shift_active { false };\n    int m_shift_px { 0 };\n"
new = "    bool m_shift_active { false };\n    int m_shift_px { 0 };\n    // 5c: Rust-презентер уже публиковал фактический viewport offset (переходим с UI-дельты на него).\n    bool m_rust_scroll_seen { false };\n"
assert h.count(old) == 1, h.count(old)
h = h.replace(old, new, 1)
H.write_text(h, encoding="utf-8")
print("patched cpp + h")
