from pathlib import Path
p = Path("/root/lb-msaa/UI/Android/src/main/java/tech/tenlux/ladybird/WebView.kt")
s = p.read_text(encoding="utf-8")

# 1) helpers + flags (1b prep; default OFF so 1a behavior is unchanged without flag files)
old = """    // k затухания, 1/с: 3.04 = прежнее 0.975/кадр@120 Гц; меньше k — дольше едет (меньше торможение).
    // Default 1.25 — эталон FF 162 на Moto (см. 5B3-SCROLL-RESULT.md); для Tecno≈FF — scroll-decay-k.flag=1.55.
    private val spDecayK: Float by lazy { scrollTune("scroll-decay-k.flag", 1.25f) }
    private val spStop: Float by lazy { scrollTune("scroll-stop.flag", 25f) }
"""
assert s.count(old) == 1
new = """    private fun flagExists(name: String): Boolean {
        return try {
            java.io.File(context.getExternalFilesDir(null) ?: context.filesDir, name).exists()
        } catch (_: Exception) {
            false
        }
    }
    // k затухания, 1/с: 3.04 = прежнее 0.975/кадр@120 Гц; меньше k — дольше едет (меньше торможение).
    // Default 1.25 — эталон FF 162 на Moto (см. 5B3-SCROLL-RESULT.md); для Tecno≈FF — scroll-decay-k.flag=1.55.
    private val spDecayK: Float by lazy { scrollTune("scroll-decay-k.flag", 1.25f) }
    private val spStop: Float by lazy { scrollTune("scroll-stop.flag", 25f) }
    // --- этап 1b (ПОДГОТОВКА; всё за флагами, default OFF — поведение 1a не меняется): ---
    // Medium-фикс «Scroller-подобная» нормировка скорости: v_eff = v0 * (v0/vref)^(exp-1) (exp≈2.4, vref≈10000):
    // single (v≈vref) не меняется; medium (v≈4000 → ratio 0.4 → ×0.4^1.4≈0.277) ≈ FF/Vedalia; с carry сумма
    // скоростей растёт квадратично → repeat ближе к FF ×3.6–3.85. Включается scroll-quad.flag.
    private val spQuadEnabled: Boolean by lazy { flagExists("scroll-quad.flag") }
    private val spQuadExp: Float by lazy { scrollTune("scroll-quad-exp.flag", 2.4f) }
    private val spQuadVref: Float by lazy { scrollTune("scroll-quad-vref.flag", 10000f) }
    // Альтернатива для medium: жёсткий порог старта флинга (px/s): scroll-min-fling.flag (напр. 4500 → medium
    // не флиит вовсе: 217 px драга ≈ FF/Vedalia 570–586? нет — короче; для эксперимента).
    private val spMinFling: Float by lazy { scrollTune("scroll-min-fling.flag", 120f) }
    // Carry (повторный флик, как Vedalia/Firefox): scroll-carry.flag; пороги: жест >=1500, остаток >=1500 px/s,
    // то же направление, factor 1.0, кап 22000 px/s.
    private val spCarryEnabled: Boolean by lazy { flagExists("scroll-carry.flag") }
    private val spCarryFactor: Float by lazy { scrollTune("scroll-carry-factor.flag", 1.0f) }
    private val spCarryMinGesture: Float by lazy { scrollTune("scroll-carry-min-gesture.flag", 1500f) }
    private val spCarryMinCarried: Float by lazy { scrollTune("scroll-carry-min-carried.flag", 1500f) }
    private val spCarryCap: Float by lazy { scrollTune("scroll-carry-cap.flag", 22000f) }
    private var carriedFlingVx = 0f
    private var carriedFlingVy = 0f
"""
s = s.replace(old, new, 1)

# 2) startFling: min-fling threshold, quad normalization, logs
old = """    private fun startFling(velocityX: Float, velocityY: Float) {
        if (kotlin.math.hypot(velocityX, velocityY) < 120f)
            return
        cancelFling()
        if (scrollPhysicsEnabled) {
            android.util.Log.i(
                "LadybirdScroll",
                "SCROLL-PHYS: fling v=${kotlin.math.hypot(velocityX, velocityY).toInt()} px/s k=$spDecayK stop=$spStop",
            )
        }
        flingVelocityX = velocityX
        flingVelocityY = velocityY
"""
assert s.count(old) == 1
new = """    private fun startFling(velocityX: Float, velocityY: Float) {
        val v0 = kotlin.math.hypot(velocityX, velocityY)
        if (v0 < (if (scrollPhysicsEnabled) spMinFling else 120f))
            return
        cancelFling()
        var vx = velocityX
        var vy = velocityY
        if (scrollPhysicsEnabled && spQuadEnabled && v0 > 0f) {
            val ratio = (v0 / spQuadVref).coerceIn(0.05f, 3.2f)
            val scale = Math.pow(ratio.toDouble(), (spQuadExp - 1f).toDouble()).toFloat()
            vx *= scale
            vy *= scale
            android.util.Log.i(
                "LadybirdScroll",
                "SCROLL-PHYS: quad v=$v0 -> ${kotlin.math.hypot(vx, vy).toInt()} px/s (exp=$spQuadExp vref=$spQuadVref)",
            )
        }
        if (scrollPhysicsEnabled) {
            android.util.Log.i(
                "LadybirdScroll",
                "SCROLL-PHYS: fling v=${v0.toInt()} -> ${kotlin.math.hypot(vx, vy).toInt()} px/s k=$spDecayK stop=$spStop",
            )
        }
        flingVelocityX = vx
        flingVelocityY = vy
"""
s = s.replace(old, new, 1)

# 3) ACTION_DOWN: capture residual when carry enabled
old = """                flingWasActiveAtDown = flingCallback != null
                cancelFling()
"""
assert s.count(old) == 1
new = """                flingWasActiveAtDown = flingCallback != null
                if (scrollPhysicsEnabled && spCarryEnabled) {
                    carriedFlingVx = if (flingWasActiveAtDown) flingVelocityX else 0f
                    carriedFlingVy = if (flingWasActiveAtDown) flingVelocityY else 0f
                }
                cancelFling()
"""
s = s.replace(old, new, 1)

# 4) ACTION_UP: carry before startFling
old = """                        // заставляла инерцию крутить страницу обратно к началу.
                        startFling(flingVx, flingVy)
"""
assert s.count(old) == 1
new = """                        // заставляла инерцию крутить страницу обратно к началу.
                        if (scrollPhysicsEnabled && spCarryEnabled) {
                            val carried = kotlin.math.hypot(carriedFlingVx, carriedFlingVy)
                            val gesture = kotlin.math.hypot(flingVx, flingVy)
                            if (carried >= spCarryMinCarried && gesture >= spCarryMinGesture) {
                                val dot = flingVx * carriedFlingVx + flingVy * carriedFlingVy
                                if (dot > 0f) {
                                    var nx = flingVx + carriedFlingVx * spCarryFactor
                                    var ny = flingVy + carriedFlingVy * spCarryFactor
                                    val mag = kotlin.math.hypot(nx, ny)
                                    if (mag > spCarryCap) {
                                        nx = nx / mag * spCarryCap
                                        ny = ny / mag * spCarryCap
                                    }
                                    flingVx = nx
                                    flingVy = ny
                                    android.util.Log.i(
                                        "LadybirdScroll",
                                        "SCROLL-PHYS: carry gesture=${gesture.toInt()} carried=${carried.toInt()} -> ${kotlin.math.hypot(nx, ny).toInt()} px/s",
                                    )
                                }
                            }
                        }
                        carriedFlingVx = 0f
                        carriedFlingVy = 0f
                        startFling(flingVx, flingVy)
"""
s = s.replace(old, new, 1)

p.write_text(s, encoding="utf-8")
print("1b prep applied: quad (scroll-quad.flag), min-fling (scroll-min-fling.flag), carry (scroll-carry.flag) — defaults OFF")
