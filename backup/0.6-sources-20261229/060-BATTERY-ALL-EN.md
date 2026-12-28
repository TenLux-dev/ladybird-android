# Limes 0.5.10 — battery & thermals on two phones: 120 Hz vs 60 Hz

**What was measured.** 10 minutes of continuous fast scrolling of a **local wiki copy** (`The_X-Files.html`, served on localhost; **no network involved**) in each refresh-rate mode, with the phone **unplugged**, screen on and `dumpsys batterystats --reset` before every phase. Same scroll script on both phones (`input swipe 540 1900 540 700 160` + 0.8 s, ping-pong). Limes **0.5.10 (vc58)**, Tecno KL7 (Mali-G57) and Moto G60s (Mali-G76; battery cycle count 512). Brightness: Tecno 16/255, Moto 53/255 — therefore compare **120 vs 60 within each phone**, not absolute numbers across phones.

| Metric | Tecno 120 Hz | Tecno 60 Hz | Moto 120 Hz | Moto 60 Hz |
|---|---:|---:|---:|---:|
| Battery level, % | 99 → 97 (**−2**) | 97 → 95 (**−2**) | 100 → 98 (**−2**) | 98 → 96 (**−2**) |
| Charge counter, mAh | 4950 → 4850 (**−100**) | 4850 → 4750 (**−100**) | 5064.0 → 4962.72 (**−101.28**) | 4962.72 → 4861.44 (**−101.28**) |
| batterystats Discharge, mAh | **100** | **100** | **101** | **101** |
| Battery temperature, °C | 34.6 → **38.5** (**+3.9**) | 38.5 → 37.3 (−1.2) | 31.8 → **35.2** (**+3.4**) | 35.7 → 35.4 (−0.3) |
| CPU / GPU temperature, °C | 40.0 → **53.9** (**+13.9**) | 47.1 → 46.2 (−0.9) | 40.3 → **50.0** (**+9.6**) | 44.0 → 44.5 (+0.5) |
| SKIN / body temperature, °C | 36.9 → **44.7** (**+7.8**) | 42.8 → 40.7 (−2.1) | 37.0 → **45.0** (**+8.0**) | 41.0 → 41.0 (0) |
| Swipes / duration | 541 / 600.5 s | 542 / 600.4 s | 566 / 600.9 s | 568 / 600.7 s |
| Battery voltage, mV | 4381 → 4275 *(whole test)* | — | 4298 → 4217 | 4288 → 4244 |

**Conclusion — the same on both phones.**
- **10-minute drain is identical between 120 Hz and 60 Hz:** **−2%** and **100 mAh (Tecno) / 101 mAh (Moto)** in both modes.
- **120 Hz runs noticeably hotter on both phones.** Battery **+3.9 °C** (Tecno) and **+3.4 °C** (Moto); CPU/GPU **+13.9 °C** and **+9.6 °C**; body/SKIN **+7.8 °C** and **+8.0 °C**. In 60 Hz the phones cooled down or stayed flat (Tecno 37.3 / 46.2 / 40.7 °C; Moto 35.4 / 44.5 / 41.0 °C).

**Caveats.**
- In both phones the **60 Hz phase started warm** (right after 120 Hz), so ΔT is asymmetric; the final temperatures and the direction of change (120 heating vs 60 cooling/flat) still favour "120 Hz heats more".
- **One run per mode**, one brightness per phone, short 10-minute window: the 1–2% battery counter step is too coarse to claim a small drain difference; a longer test (30–60 min from full charge) would be needed for an accurate mAh comparison.
- Moto battery is worn (cycle count **512**, full/design 5064 mAh); Tecno brightness 16 vs Moto 53 — do not compare absolute temperatures/drain across phones, only 120 vs 60 within a phone.
- Moto's 120 Hz rendering has a known visual glitch at fast scroll (see `060-MOTO120-FOLLOWUP.md`); it does not affect the battery/thermal measurement, but it is a separate open issue.
- Tecno settings restored to `tran=120/peak=120/min=60`; Moto restored to 120/120. Reports: `060-TECNO-BATTERY.md`, `060-MOTO-BATTERY.md`. QA: q4-qa · 29 Dec 2026 · Limes 0.5.10 (vc58).

*Rendered card for GitHub: `design/battery-060-both.png` (attach/upload to an issue, comment or release).*
