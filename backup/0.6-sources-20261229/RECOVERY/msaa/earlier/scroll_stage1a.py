from pathlib import Path
p = Path("/root/lb-msaa/UI/Android/src/main/java/tech/tenlux/ladybird/WebView.kt")
s = p.read_text(encoding="utf-8")

# 1) fields: stage 1a = only reduced braking (k gradient), no carry at all
i0 = s.index("    // 5b-3 scroll-physics (этап 1): инерция «как Firefox/Vedalia»")
i1 = s.index("    private var carriedFlingVy = 0f\n") + len("    private var carriedFlingVy = 0f\n")
new_fields = '''    // 5b-3 scroll-physics — ЭТАП 1a (решение владельца): только СНИЖЕНИЕ ТОРМОЖЕНИЯ инерции.
    // База — затухание по ВРЕМЕНИ decay = exp(-k*dt): k не зависит от частоты экрана → одинаковая
    // дистанция/профиль на 60 и 120 Гц (старая формула pow(0.975, dt*refresh) давала на 60 Гц k≈1.52/с
    // против 3.04/с на 120 Гц — один и тот же флик на 60-Гц телефоне летел почти вдвое дальше).
    // k по умолчанию 3.04/с == прежнее 0.975/кадр при 120 Гц (A/B-база). Градации «меньше торможения» —
    // файлом scroll-decay-k.flag (1/с): 2.28 (−25%), 1.82 (−40%), 1.37 (−55%); без пересборки.
    // Без carry/порогов/повторного импульса — это этап 1b (после оценки 1a).
    // scroll-physics-off.flag — выключить физику целиком (старая формула 0.975/кадр); scroll-physics.flag — force-on.
    // Тюнинг: scroll-decay-k.flag, scroll-stop.flag (px/s; по умолчанию 25 — как раньше). Читаются один раз
    // при первом касании → после смены файла перезапустить браузер.
    private val scrollPhysicsEnabled: Boolean by lazy {
        try {
            val dir = context.getExternalFilesDir(null) ?: context.filesDir
            when {
                java.io.File(dir, "scroll-physics-off.flag").exists() -> false
                java.io.File(dir, "scroll-physics.flag").exists() -> true
                else -> true
            }
        } catch (_: Exception) {
            true
        }
    }
    private fun scrollTune(name: String, default: Float): Float {
        return try {
            val dir = context.getExternalFilesDir(null) ?: context.filesDir
            val f = java.io.File(dir, name)
            if (f.exists()) f.readText().trim().toFloatOrNull()?.takeIf { it > 0f && it.isFinite() } ?: default else default
        } catch (_: Exception) {
            default
        }
    }
    // k затухания, 1/с: 3.04 = прежнее 0.975/кадр@120 Гц; меньше k — дольше едет (меньше торможение).
    private val spDecayK: Float by lazy { scrollTune("scroll-decay-k.flag", 3.04f) }
    private val spStop: Float by lazy { scrollTune("scroll-stop.flag", 25f) }
'''
s = s[:i0] + new_fields + s[i1:]

# 2) ACTION_DOWN: drop carried capture
old = """                flingWasActiveAtDown = flingCallback != null
                // 0.57 scroll-physics: запоминаем остаток инерции до cancelFling — его подхватит
                // повторный флик (ACTION_UP), если флаг включён.
                carriedFlingVx = if (flingWasActiveAtDown) flingVelocityX else 0f
                carriedFlingVy = if (flingWasActiveAtDown) flingVelocityY else 0f
                cancelFling()
"""
assert s.count(old) == 1
s = s.replace(old, """                flingWasActiveAtDown = flingCallback != null
                cancelFling()
""", 1)

# 3) ACTION_UP: drop carry block entirely
a = s.index("                        if (scrollPhysicsEnabled) {\n                            // 5b-3: повторный флик")
b = s.index("                        startFling(flingVx, flingVy)\n", a) + len("                        startFling(flingVx, flingVy)\n")
s = s[:a] + "                        startFling(flingVx, flingVy)\n" + s[b:]

# 4) decay comment -> stage1a; log fling velocity once at startFling
old = """                // Затухание инерции. Без физики (scroll-physics-off.flag) — как в 0.5.6: 0.975 за кадр
                // реальной частоты (pow(0.975, dt*refresh): на 120 Гц k≈3.04/с, на 60 Гц k≈1.52/с —
                // один и тот же флик на 60-Гц телефоне летел почти вдвое дальше).
                // 5b-3 scroll-physics: decay = exp(-k*dt) с постоянным k — одинаковая дистанция и
                // профиль на 60 и 120 Гц («как Firefox/Vedalia», без зависимости от бренда/частоты).
                val decay = if (scrollPhysicsEnabled)
"""
assert s.count(old) == 1
s = s.replace(old, """                // Затухание инерции. 5b-3 этап 1a: decay = exp(-k*dt), k постоянно (по умолчанию 3.04/с —
                // как прежнее 0.975/кадр при 120 Гц) → дистанция/профиль одинаковы на 60 и 120 Гц.
                // Меньшее k (scroll-decay-k.flag: 2.28/−25%, 1.82/−40%, 1.37/−55%) — меньше торможения.
                // Без физики (scroll-physics-off.flag) — старая формула pow(0.975, dt*refresh) как в 0.5.6.
                val decay = if (scrollPhysicsEnabled)
""", 1)

old = """        cancelFling()
        flingVelocityX = velocityX
        flingVelocityY = velocityY
        flingLastFrameMillis = 0L
"""
assert s.count(old) == 1
s = s.replace(old, """        cancelFling()
        if (scrollPhysicsEnabled) {
            android.util.Log.i(
                "LadybirdScroll",
                "SCROLL-PHYS: fling v=${kotlin.math.hypot(velocityX, velocityY).toInt()} px/s k=$spDecayK stop=$spStop",
            )
        }
        flingVelocityX = velocityX
        flingVelocityY = velocityY
        flingLastFrameMillis = 0L
""", 1)

p.write_text(s, encoding="utf-8")
print("stage1a applied: carry removed, k default 3.04 (gradient via scroll-decay-k.flag), stop 25")
