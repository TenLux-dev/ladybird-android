from pathlib import Path
p = Path("/root/lb-msaa/UI/Android/src/main/java/tech/tenlux/ladybird/WebView.kt")
s = p.read_text(encoding="utf-8")

# 1) cadence-adapt fields (after spQuad / carry fields block, before carriedFlingVx)
old = """    private val spCarryCap: Float by lazy { scrollTune("scroll-carry-cap.flag", 22000f) }
    private var carriedFlingVx = 0f
"""
assert s.count(old) == 1
new = """    private val spCarryCap: Float by lazy { scrollTune("scroll-carry-cap.flag", 22000f) }
    // 5b-3: АВТО-ПОПРАВКА k ПО ФАКТИЧЕСКОЙ КАДЕНЦИИ ФЛИНГА (решение владельца «единая физика + поправка по каденции»):
    // k_eff = k_base * (dtAvg / 8.33 мс)^alpha, alpha=0.31; dtAvg — среднее фактическое dt кадров нашего
    // fling-цикла (EMA, мс), НЕ deviceName и НЕ refresh-mode (на Tecno refresh 120, но present shared отдаёт
    // ~60 fps → dtAvg≈16.7 → k_eff≈1.25*2^0.31≈1.55 ≈ FF Tecno; на Moto 120 fps dtAvg≈8.33 → k_eff=1.25).
    // Формула гладкая; выкл: scroll-cadence-off.flag; alpha: scroll-cadence-alpha.flag; ref: scroll-cadence-ref.flag.
    private val spCadenceAdapt: Boolean by lazy { !flagExists("scroll-cadence-off.flag") }
    private val spCadenceAlpha: Float by lazy { scrollTune("scroll-cadence-alpha.flag", 0.31f) }
    private val spCadenceRefMs: Float by lazy { scrollTune("scroll-cadence-ref.flag", 8.33f) }
    private var carriedFlingVx = 0f
"""
s = s.replace(old, new, 1)

# 2) startFling: per-fling cadence accumulators before callback
old = """        val centerX = width / 2f
        val centerY = height / 2f
        val callback = object : android.view.Choreographer.FrameCallback {
"""
assert s.count(old) == 1
new = """        val centerX = width / 2f
        val centerY = height / 2f
        // 5b-3 cadence: статистика кадров этого флинга (для k_eff и лога).
        var flingFrames = 0
        var flingDtSum = 0f
        var flingStartMs = 0L
        var dtEmaMs = 0f
        var flingKEff = spDecayK
        val callback = object : android.view.Choreographer.FrameCallback {
"""
s = s.replace(old, new, 1)

# 3) in doFrame: cadence EMA + k_eff + decay
old = """                val dtSeconds = if (last == 0L) 0.016f else ((now - last).coerceAtMost(50L)) / 1000f
                val dx = flingVelocityX * dtSeconds
"""
assert s.count(old) == 1
new = """                val dtSeconds = if (last == 0L) 0.016f else ((now - last).coerceAtMost(50L)) / 1000f
                // 5b-3 cadence: фактический dt кадров флинга → EMA → k_eff = k_base*(dtEma/8.33)^alpha.
                flingFrames += 1
                flingDtSum += dtSeconds
                if (flingFrames == 1) {
                    flingStartMs = now
                    dtEmaMs = dtSeconds * 1000f
                } else if (flingFrames == 2) {
                    dtEmaMs = dtSeconds * 1000f // посев по первому реальному интервалу (первый кадр — фикс 16 мс)
                } else {
                    dtEmaMs = dtEmaMs * 0.8f + dtSeconds * 1000f * 0.2f
                }
                flingKEff = if (scrollPhysicsEnabled && spCadenceAdapt) {
                    val ratio = (dtEmaMs / spCadenceRefMs).coerceIn(0.5f, 4f)
                    spDecayK * Math.pow(ratio.toDouble(), spCadenceAlpha.toDouble()).toFloat()
                } else {
                    spDecayK
                }
                val dx = flingVelocityX * dtSeconds
"""
s = s.replace(old, new, 1)

# 4) decay uses k_eff
old = """                val decay = if (scrollPhysicsEnabled)
                    Math.exp(-spDecayK.toDouble() * dtSeconds.toDouble()).toFloat()
                else
                    Math.pow(0.975, dtSeconds * displayRefreshRate.toDouble()).toFloat()
"""
assert s.count(old) == 1
new = """                val decay = if (scrollPhysicsEnabled)
                    Math.exp(-flingKEff.toDouble() * dtSeconds.toDouble()).toFloat()
                else
                    Math.pow(0.975, dtSeconds * displayRefreshRate.toDouble()).toFloat()
"""
s = s.replace(old, new, 1)

# 5) log at natural end (inside stop branch, before clearing callback)
old = """                if (kotlin.math.hypot(flingVelocityX, flingVelocityY) < (if (scrollPhysicsEnabled) spStop else 25f)) {
                    flingCallback = null
"""
assert s.count(old) == 1
new = """                if (kotlin.math.hypot(flingVelocityX, flingVelocityY) < (if (scrollPhysicsEnabled) spStop else 25f)) {
                    if (scrollPhysicsEnabled) {
                        val dtAvg = if (flingFrames > 0) 1000f * flingDtSum / flingFrames else 0f
                        android.util.Log.i(
                            "LadybirdScroll",
                            "SCROLL-PHYS: fling end frames=$flingFrames dtAvg=${"%.2f".format(dtAvg)}ms dur=${now - flingStartMs}ms kBase=$spDecayK kEff=${"%.3f".format(flingKEff)} alpha=$spCadenceAlpha adapt=$spCadenceAdapt",
                        )
                    }
                    flingCallback = null
"""
s = s.replace(old, new, 1)

p.write_text(s, encoding="utf-8")
print("1b cadence-adapt applied: k_eff = kBase*(dtEma/8.33)^alpha; log fling end dtAvg/kEff")
