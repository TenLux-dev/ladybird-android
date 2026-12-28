#!/usr/bin/env python3
"""Landscape FIFO: on a landscape swapchain (window width > height) force VK_PRESENT_MODE_FIFO_KHR instead of the
Mali-G57/Tecno vendor shared-continuous mode (1000111001, images=1), which shows only the first frame after rotation
(physical display frozen while internal frames render). Portrait keeps the vendor mode."""
from pathlib import Path

p = Path("/root/lb-landscape/Services/Compositor/AndroidHardwareBufferSurface.cpp")
s = p.read_text()

old = '''        warnln("SWAPCHAIN: presentMode auto -> {} ({}; gpu vendor=0x{} device=\\"{}\\"'''
idx = s.index(old)
line_end = s.index("\n", idx) + 1
block_end = s.index("    }\n", line_end) + len("    }\n")
insert = '''
    // Landscape on Mali-G57/Tecno: vendor shared-continuous (1000111001, images=1) shows only the first frame after a
    // rotation (physical display stops updating while internal frames still render — E1/E2 test). FIFO (presentMode=2)
    // updates correctly in landscape; portrait keeps the vendor mode.
    if (ANativeWindow_getWidth(window) > ANativeWindow_getHeight(window) && present_mode != VK_PRESENT_MODE_FIFO_KHR) {
        warnln("SWAPCHAIN: landscape (окно {}x{}) → presentMode=FIFO вместо {}", ANativeWindow_getWidth(window), ANativeWindow_getHeight(window), static_cast<int>(present_mode));
        present_mode = VK_PRESENT_MODE_FIFO_KHR;
    }
'''
s = s[:block_end] + insert + s[block_end:]
p.write_text(s)
print("landscape FIFO patch applied")
