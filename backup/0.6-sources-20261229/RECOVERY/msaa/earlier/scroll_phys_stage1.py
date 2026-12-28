from pathlib import Path
p = Path("/root/lb-msaa/UI/Android/src/main/java/tech/tenlux/ladybird/WebView.kt")
s = p.read_text(encoding="utf-8")

# 1) flag semantics + tunables: default ON, scroll-physics-off.flag disables, scroll-physics.flag force-on
old = """    // 0.57 scroll-physics (флаг scroll-physics.flag, default OFF): параметры инерции и перенос импульса
    // при повторном флике. Флаг читается один раз при первом касании (после смены флага — перезапуск).
    private val scrollPhysics: Boolean by lazy {
        try {
            java.io.File(context.getExternalFilesDir(null) ?: context.filesDir, "scroll-physics.flag").exists()
        } catch (_: Exception) {
            false
        }
    }
    // Остаточная скорость инерции на момент ACTION_DOWN (для повторного флика).
    private var carriedFlingVx = 0f
    private var carriedFlingVy = 0f
"""
assert s.count(old) == 1
new = """    // 5b-3 scroll-physics (этап 1): инерция «как Firefox/Vedalia» — мягче затухание по ВРЕМЕНИ
    // (exp(-k*dt), единая физика 60/120 Гц) + перенос остатка импульса при повторном флике.
    // ВКЛЮЧЕНО ПО УМОЛЧАНИЮ; scroll-physics-off.flag — выключить (A/B-контроль = поведение 0.5.6);
    // scroll-physics.flag — принудительно включить (совместимость с прототипом 0.57).
    // Тюнинг без пересборки (файлы в files/, читаются один раз при первом касании → перезапуск):
    //   scroll-decay-k.flag (1/с), scroll-carry-factor.flag, scroll-carry-min-gesture.flag (px/s),
    //   scroll-carry-min-carried.flag (px/s), scroll-cap.flag (px/s), scroll-stop.flag (px/s).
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
    // k затухания, 1/с: 2.0/с ≈ 0.9835/кадр при 120 Гц; при 60 Гц — 0.967/кадр, дистанция та же.
    private val spDecayK: Float by lazy { scrollTune("scroll-decay-k.flag", 2.0f) }
    private val spCarryFactor: Float by lazy { scrollTune("scroll-carry-factor.flag", 1.0f) }
    private val spCarryMinGesture: Float by lazy { scrollTune("scroll-carry-min-gesture.flag", 1200f) }
    private val spCarryMinCarried: Float by lazy { scrollTune("scroll-carry-min-carried.flag", 600f) }
    private val spCap: Float by lazy { scrollTune("scroll-cap.flag", 18000f) }
    private val spStop: Float by lazy { scrollTune("scroll-stop.flag", 10f) }
    // Остаточная скорость инерции на момент ACTION_DOWN (для повторного флика).
    private var carriedFlingVx = 0f
    private var carriedFlingVy = 0f
"""
s = s.replace(old, new, 1)

# 2) decay: time-based exp(-k*dt) when physics on; old per-frame formula when off
old = """                // Затухание инерции: 0.975 за кадр реальной частоты дисплея (120 Гц на Moto G60s
                // в 120 Гц режиме; fallback 60 Гц, пока значение не прочитано из DisplayManager).
                // 0.57 scroll-physics (флаг): 0.982/кадр (~τ 0.46 с вместо ~0.33 с) и порог остановки
                // 12 px/s вместо 25 — инерция едет дальше и затухает мягче; без флага — как в 0.5.6.
                val decayBase = if (scrollPhysics) 0.982 else 0.975
                val decay = Math.pow(decayBase, dtSeconds * displayRefreshRate.toDouble()).toFloat()
                flingVelocityX *= decay
                flingVelocityY *= decay
                if (kotlin.math.hypot(flingVelocityX, flingVelocityY) < (if (scrollPhysics) 12f else 25f)) {
"""
assert s.count(old) == 1
new = """                // Затухание инерции. Без физики (scroll-physics-off.flag) — как в 0.5.6: 0.975 за кадр
                // реальной частоты (pow(0.975, dt*refresh): на 120 Гц k≈3.04/с, на 60 Гц k≈1.52/с —
                // один и тот же флик на 60-Гц телефоне летел почти вдвое дальше).
                // 5b-3 scroll-physics: decay = exp(-k*dt) с постоянным k — одинаковая дистанция и
                // профиль на 60 и 120 Гц («как Firefox/Vedalia», без зависимости от бренда/частоты).
                val decay = if (scrollPhysicsEnabled)
                    Math.exp(-spDecayK.toDouble() * dtSeconds.toDouble()).toFloat()
                else
                    Math.pow(0.975, dtSeconds * displayRefreshRate.toDouble()).toFloat()
                flingVelocityX *= decay
                flingVelocityY *= decay
                if (kotlin.math.hypot(flingVelocityX, flingVelocityY) < (if (scrollPhysicsEnabled) spStop else 25f)) {
"""
s = s.replace(old, new, 1)

# 3) carry: tunables (factor 1.0, Vedalia-like thresholds)
old = """                        if (scrollPhysics) {
                            // 0.57: повторный флик подхватывает остаточную инерцию (как Firefox/Vedalia):
                            // если новое движение в ту же сторону и достаточно энергичное (>=300 px/s),
                            // складываем скорость жеста с 90% остатка (кап 16000 px/s); иначе — новый флик.
                            val carried = kotlin.math.hypot(carriedFlingVx, carriedFlingVy)
                            val gesture = kotlin.math.hypot(flingVx, flingVy)
                            if (carried > 120f && gesture >= 300f) {
                                val dot = flingVx * carriedFlingVx + flingVy * carriedFlingVy
                                if (dot > 0f) {
                                    val nx = flingVx + carriedFlingVx * 0.9f
                                    val ny = flingVy + carriedFlingVy * 0.9f
                                    val mag = kotlin.math.hypot(nx, ny)
                                    if (mag > 16000f) {
                                        flingVx = nx / mag * 16000f
                                        flingVy = ny / mag * 16000f
                                    } else {
                                        flingVx = nx
                                        flingVy = ny
                                    }
                                }
                            }
                        }
"""
assert s.count(old) == 1
new = """                        if (scrollPhysicsEnabled) {
                            // 5b-3: повторный флик подхватывает остаточную инерцию (как Firefox/Vedalia):
                            // только то же направление (dot>0), новое движение достаточно энергичное
                            // (>= spCarryMinGesture, 1200 px/s — тап/медленный драг остаток не берут) и
                            // остаток заметный (>= spCarryMinCarried, 600 px/s). Складываем скорость жеста
                            // с factor (1.0) остатка, кап spCap (18000 px/s). Иначе — обычный новый флик.
                            val carried = kotlin.math.hypot(carriedFlingVx, carriedFlingVy)
                            val gesture = kotlin.math.hypot(flingVx, flingVy)
                            if (carried > spCarryMinCarried && gesture >= spCarryMinGesture) {
                                val dot = flingVx * carriedFlingVx + flingVy * carriedFlingVy
                                if (dot > 0f) {
                                    val nx = flingVx + carriedFlingVx * spCarryFactor
                                    val ny = flingVy + carriedFlingVy * spCarryFactor
                                    val mag = kotlin.math.hypot(nx, ny)
                                    if (mag > spCap) {
                                        flingVx = nx / mag * spCap
                                        flingVy = ny / mag * spCap
                                    } else {
                                        flingVx = nx
                                        flingVy = ny
                                    }
                                    // лог переноса (виден в logcat: LadybirdScroll)
                                    android.util.Log.i(
                                        "LadybirdScroll",
                                        "SCROLL-PHYS: carry gesture=${gesture.toInt()} carried=${carried.toInt()} -> ${kotlin.math.hypot(flingVx, flingVy).toInt()} px/s (k=$spDecayK)",
                                    )
                                }
                            }
                        }
"""
s = s.replace(old, new, 1)

p.write_text(s, encoding="utf-8")
print("scroll physics stage1 patch applied")
