from pathlib import Path
p = Path("/root/lb-msaa/UI/Android/src/main/java/tech/tenlux/ladybird/WebView.kt")
s = p.read_text(encoding="utf-8")

# 1) defaults: quad/carry ON by default (off-flags to disable), exp 2.33, carry factor 0.68
old = """    private val spQuadEnabled: Boolean by lazy { flagExists("scroll-quad.flag") }
    private val spQuadExp: Float by lazy { scrollTune("scroll-quad-exp.flag", 2.4f) }
"""
assert s.count(old) == 1
s = s.replace(old, """    // ПОСЛЕ QA (этап 1b, tuned на Moto): quad и carry ВКЛЮЧЕНЫ по умолчанию; выкл: scroll-quad-off.flag /
    // scroll-carry-off.flag (старые scroll-quad.flag / scroll-carry.flag оставлены force-on для совместимости).
    // exp=2.33, carry-factor=0.68 — подобраны под FF 162 на Moto (single 3499–3510, medium 562–572, repeat 12847–12871).
    private val spQuadEnabled: Boolean by lazy { !flagExists("scroll-quad-off.flag") }
    private val spQuadExp: Float by lazy { scrollTune("scroll-quad-exp.flag", 2.33f) }
""", 1)

old = """    private val spCarryEnabled: Boolean by lazy { flagExists("scroll-carry.flag") }
    private val spCarryFactor: Float by lazy { scrollTune("scroll-carry-factor.flag", 1.0f) }
"""
assert s.count(old) == 1
s = s.replace(old, """    private val spCarryEnabled: Boolean by lazy { !flagExists("scroll-carry-off.flag") }
    private val spCarryFactor: Float by lazy { scrollTune("scroll-carry-factor.flag", 0.68f) }
""", 1)

# 2) cadence: present-fps fallback metric (scroll-cadence-src.flag=present) + fields
old = """    private val spCadenceAdapt: Boolean by lazy { !flagExists("scroll-cadence-off.flag") }
    private val spCadenceAlpha: Float by lazy { scrollTune("scroll-cadence-alpha.flag", 0.31f) }
    private val spCadenceRefMs: Float by lazy { scrollTune("scroll-cadence-ref.flag", 8.33f) }
"""
assert s.count(old) == 1
s = s.replace(old, """    private val spCadenceAdapt: Boolean by lazy { !flagExists("scroll-cadence-off.flag") }
    private val spCadenceAlpha: Float by lazy { scrollTune("scroll-cadence-alpha.flag", 0.31f) }
    private val spCadenceRefMs: Float by lazy { scrollTune("scroll-cadence-ref.flag", 8.33f) }
    // Fallback-метрика каденции: фактическая PRESENT-каденция (HUD-148: WebViewImplementation.presentedCount()/
    // presentedFps() — PresentStats композитора по IPC, те же числа, что `LBSwap fps=/count=` в logcat).
    // Включается файлом scroll-cadence-src.flag со значением "present": k_eff = kBase*(fpsRef/presentRate)^alpha,
    // fpsRef = scroll-cadence-fpsref.flag (калибруется по Moto, чтобы там k_eff=kBase=1.25). По умолчанию — dt-метрика.
    private val spCadenceSrcPresent: Boolean by lazy {
        try {
            java.io.File(context.getExternalFilesDir(null) ?: context.filesDir, "scroll-cadence-src.flag").readText().trim().lowercase() == "present"
        } catch (_: Exception) {
            false
        }
    }
    private val spCadenceFpsRef: Float by lazy { scrollTune("scroll-cadence-fpsref.flag", 120f) }
""", 1)

# 3) startFling captured vars: presented counters
old = """        var dtEmaMs = 0f
        var flingKEff = spDecayK
        val callback = object : android.view.Choreographer.FrameCallback {
"""
assert s.count(old) == 1
s = s.replace(old, """        var dtEmaMs = 0f
        var flingKEff = spDecayK
        // present-каденция (HUD-148): копим счётчик presented-кадров композитора от старта флинга.
        var presentedStart = -1L
        var presentedRate = 0f
        var presentedWin = -1f
        if (spCadenceSrcPresent) {
            presentedStart = try {
                WebViewImplementation.presentedCount()
            } catch (_: Throwable) {
                -1L
            }
        }
        val callback = object : android.view.Choreographer.FrameCallback {
""", 1)

# 4) doFrame: presented rate + kEff selection
old = """                flingKEff = if (scrollPhysicsEnabled && spCadenceAdapt) {
                    val ratio = (dtEmaMs / spCadenceRefMs).coerceIn(0.5f, 4f)
                    spDecayK * Math.pow(ratio.toDouble(), spCadenceAlpha.toDouble()).toFloat()
                } else {
                    spDecayK
                }
"""
assert s.count(old) == 1
s = s.replace(old, """                if (presentedStart >= 0L) {
                    try {
                        val pc = WebViewImplementation.presentedCount()
                        val el = now - flingStartMs
                        if (el >= 50L && pc >= presentedStart) {
                            presentedRate = (pc - presentedStart) * 1000f / el
                            presentedWin = WebViewImplementation.presentedFps().toFloat()
                        }
                    } catch (_: Throwable) {
                    }
                }
                flingKEff = if (scrollPhysicsEnabled && spCadenceAdapt) {
                    if (spCadenceSrcPresent && presentedRate > 1f) {
                        val ratio = (spCadenceFpsRef / presentedRate).coerceIn(0.5f, 4f)
                        spDecayK * Math.pow(ratio.toDouble(), spCadenceAlpha.toDouble()).toFloat()
                    } else {
                        val ratio = (dtEmaMs / spCadenceRefMs).coerceIn(0.5f, 4f)
                        spDecayK * Math.pow(ratio.toDouble(), spCadenceAlpha.toDouble()).toFloat()
                    }
                } else {
                    spDecayK
                }
""", 1)

# 5) end log: append present stats
old = """                            "SCROLL-PHYS: fling end frames=$flingFrames dtAvg=${"%.2f".format(dtAvg)}ms dur=${now - flingStartMs}ms kBase=$spDecayK kEff=${"%.3f".format(flingKEff)} alpha=$spCadenceAlpha adapt=$spCadenceAdapt",
"""
assert s.count(old) == 1
s = s.replace(old, """                            "SCROLL-PHYS: fling end frames=$flingFrames dtAvg=${"%.2f".format(dtAvg)}ms dur=${now - flingStartMs}ms kBase=$spDecayK kEff=${"%.3f".format(flingKEff)} alpha=$spCadenceAlpha adapt=$spCadenceAdapt src=${if (spCadenceSrcPresent) "present" else "dt"} presRate=${"%.1f".format(presentedRate)} presWin=${"%.1f".format(presentedWin)} presRef=$spCadenceFpsRef",
""", 1)

p.write_text(s, encoding="utf-8")
print("defaults + present-cadence fallback applied")
