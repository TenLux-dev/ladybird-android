from pathlib import Path
p = Path("/root/lb-msaa/UI/Android/src/main/java/tech/tenlux/ladybird/WebView.kt")
s = p.read_text(encoding="utf-8")

old = """    // k по умолчанию 3.04/с == прежнее 0.975/кадр при 120 Гц (A/B-база). Градации «меньше торможения» —
    // файлом scroll-decay-k.flag (1/с): 2.28 (−25%), 1.82 (−40%), 1.37 (−55%); без пересборки.
    // Без carry/порогов/повторного импульса — это этап 1b (после оценки 1a).
"""
assert s.count(old) == 1
new = """    // k по умолчанию 1.25/с — подобрано под эталон оригинального Firefox 162 на Moto (single ~3500 CSS px
    // ≈ FF 3418–3620). A/B-база = k 3.04/с (прежнее поведение Moto, 0.975/кадр@120Гц); градации файлом
    // scroll-decay-k.flag (1/с) без пересборки: 3.04 (база), 2.28 (−25%), 1.82 (−40%), 1.37 (−55%),
    // 1.25 (по умолчанию, ≈FF Moto), 1.55 (≈FF Tecno: на Tecno наш флик на ~18% короче при том же k).
    // Без carry/порогов/повторного импульса — это этап 1b (после оценки 1a).
"""
s = s.replace(old, new, 1)

old = """    // k затухания, 1/с: 3.04 = прежнее 0.975/кадр@120 Гц; меньше k — дольше едет (меньше торможение).
    private val spDecayK: Float by lazy { scrollTune("scroll-decay-k.flag", 3.04f) }
"""
assert s.count(old) == 1
new = """    // k затухания, 1/с: 3.04 = прежнее 0.975/кадр@120 Гц; меньше k — дольше едет (меньше торможение).
    // Default 1.25 — эталон FF 162 на Moto (см. 5B3-SCROLL-RESULT.md); для Tecno≈FF — scroll-decay-k.flag=1.55.
    private val spDecayK: Float by lazy { scrollTune("scroll-decay-k.flag", 1.25f) }
"""
s = s.replace(old, new, 1)

p.write_text(s, encoding="utf-8")
print("default k -> 1.25 (FF Moto); comments updated")
