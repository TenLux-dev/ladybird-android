#!/usr/bin/env python3
"""Third scrollbar style «Минимал» (0.5.8): pill-thumb with a 2 px groove + 1 px highlight INSIDE the thumb (inset 12 px
from the pill ends), no long line across the gutter. Classic stays exactly as it is. Style setting cycles
System -> Classic -> Minimal in Настройки → «Стиль скроллбара» (Settings.json appearance.scrollbarStyle /
appearance.scrollbarStyleMinimal; live via ScrollbarBridge -> Settings::set_appearance -> compositor).

Applies to /root/lb-sb (branch feat/058-scrollbar-minimal from release code 1c33ffd58a7)."""
from pathlib import Path

ROOT = Path("/root/lb-sb")


def patch(rel, pairs):
    p = ROOT / rel
    s = p.read_text()
    for old, new in pairs:
        assert s.count(old) == 1, f"{rel}: expected 1 occurrence, got {s.count(old)} for: {old[:70]!r}"
        s = s.replace(old, new, 1)
    p.write_text(s)
    print("patched", rel)


# 1) .ipc: new message
patch("Services/Compositor/CompositorPresentationServer.ipc", [(
    "    [RustReceiver] set_classic_scrollbars(bool classic_scrollbars) =|\n",
    "    [RustReceiver] set_classic_scrollbars(bool classic_scrollbars) =|\n"
    "    [RustReceiver] set_minimal_scrollbars(bool minimal_scrollbars) =|\n",
)])

# 2) core/messages.rs: import + handler
patch("Services/Compositor/Rust/src/core/messages.rs", [
    ("SetClientGpuPresentationCapability, SetClassicScrollbars, SetReducesMotion,",
     "SetClientGpuPresentationCapability, SetClassicScrollbars, SetMinimalScrollbars, SetReducesMotion,"),
    ("""    fn set_classic_scrollbars(&mut self, message: SetClassicScrollbars) -> Result<(), Misbehavior> {
        self.core
            .set_classic_scrollbars(self.presentation_id, message.classic_scrollbars, self.now);
        Ok(())
    }
}
""",
     """    fn set_classic_scrollbars(&mut self, message: SetClassicScrollbars) -> Result<(), Misbehavior> {
        self.core
            .set_classic_scrollbars(self.presentation_id, message.classic_scrollbars, self.now);
        Ok(())
    }

    fn set_minimal_scrollbars(&mut self, message: SetMinimalScrollbars) -> Result<(), Misbehavior> {
        self.core
            .set_minimal_scrollbars(self.presentation_id, message.minimal_scrollbars, self.now);
        Ok(())
    }
}
"""),
])

# 3) core/mod.rs: setter
patch("Services/Compositor/Rust/src/core/mod.rs", [(
    """    pub fn set_classic_scrollbars(&self, presentation_id: PresentationId, classic: bool, now: MonotonicTime) {
        let _entered = self.enter();

        if let Some(capabilities) = self.presentations.borrow_mut().get_mut(&presentation_id) {
            capabilities.classic_scrollbars = classic;
        }
        self.update_scroll_capabilities(now);
        self.finish_entry(now);
    }
""",
    """    pub fn set_classic_scrollbars(&self, presentation_id: PresentationId, classic: bool, now: MonotonicTime) {
        let _entered = self.enter();

        if let Some(capabilities) = self.presentations.borrow_mut().get_mut(&presentation_id) {
            capabilities.classic_scrollbars = classic;
        }
        self.update_scroll_capabilities(now);
        self.finish_entry(now);
    }

    pub fn set_minimal_scrollbars(&self, presentation_id: PresentationId, minimal: bool, now: MonotonicTime) {
        let _entered = self.enter();

        if let Some(capabilities) = self.presentations.borrow_mut().get_mut(&presentation_id) {
            capabilities.minimal_scrollbars = minimal;
        }
        self.update_scroll_capabilities(now);
        self.finish_entry(now);
    }
""",
)])

# 4) core/presenting.rs: capability field + aggregation
patch("Services/Compositor/Rust/src/core/presenting.rs", [
    ("""    // Limes 1b: classic (track + step arrows) scrollbar style.
    pub classic_scrollbars: bool,
    pub reduces_motion: bool,
""",
     """    // Limes 1b: classic (track + step arrows) scrollbar style.
    pub classic_scrollbars: bool,
    // Limes 1b: «Минимал» — канавка и блик внутри pill-thumb (вариант classic-стиля).
    pub minimal_scrollbars: bool,
    pub reduces_motion: bool,
"""),
    ("                scroll_capabilities.classic_scrollbars |= capabilities.classic_scrollbars;\n",
     "                scroll_capabilities.classic_scrollbars |= capabilities.classic_scrollbars;\n"
     "                scroll_capabilities.minimal_scrollbars |= capabilities.minimal_scrollbars;\n"),
])

# 5) ffi.rs: defaults
patch("Services/Compositor/Rust/src/ffi.rs", [(
    "            classic_scrollbars: false,\n",
    "            classic_scrollbars: false,\n            minimal_scrollbars: false,\n",
)])

# 6) context_state/mod.rs: ScrollCapabilities field/default, state field/default
patch("Services/Compositor/Rust/src/context_state/mod.rs", [
    ("""    // Limes 1b: paint classic (track + ▲/▼ step arrows) scrollbars instead of the overlay thumb.
    pub classic_scrollbars: bool,
""",
     """    // Limes 1b: paint classic (track + ▲/▼ step arrows) scrollbars instead of the overlay thumb.
    pub classic_scrollbars: bool,
    // Limes 1b: «Минимал» — канавка и блик внутри pill-thumb.
    pub minimal_scrollbars: bool,
"""),
    ("""            scrollbars_always_shown: false,
            classic_scrollbars: false,
            user_scrolls_jump: false,
""",
     """            scrollbars_always_shown: false,
            classic_scrollbars: false,
            minimal_scrollbars: false,
            user_scrolls_jump: false,
"""),
    ("""    // Limes 1b: classic (track + step arrows) scrollbar style forwarded from the presentation capabilities.
    classic_scrollbars: bool,
""",
     """    // Limes 1b: classic (track + step arrows) scrollbar style forwarded from the presentation capabilities.
    classic_scrollbars: bool,
    // Limes 1b: «Минимал» — канавка и блик внутри pill-thumb (вариант classic-стиля).
    minimal_scrollbars: bool,
"""),
    ("            classic_scrollbars: Default::default(),\n",
     "            classic_scrollbars: Default::default(),\n            minimal_scrollbars: Default::default(),\n"),
])

# 7) frames_and_viewport.rs: forward minimal
patch("Services/Compositor/Rust/src/context_state/frames_and_viewport.rs", [(
    """        if self.classic_scrollbars != capabilities.classic_scrollbars {
            self.classic_scrollbars = capabilities.classic_scrollbars;
            self.scrollbar_controller.set_classic_scrollbars(capabilities.classic_scrollbars);
        }
""",
    """        if self.classic_scrollbars != capabilities.classic_scrollbars {
            self.classic_scrollbars = capabilities.classic_scrollbars;
            self.scrollbar_controller.set_classic_scrollbars(capabilities.classic_scrollbars);
        }
        if self.minimal_scrollbars != capabilities.minimal_scrollbars {
            self.minimal_scrollbars = capabilities.minimal_scrollbars;
            self.scrollbar_controller.set_minimal_scrollbars(capabilities.minimal_scrollbars);
        }
""",
)])

# 8) scrollbar_controller.rs: field, setter, presented flag
patch("Services/Compositor/Rust/src/scrollbar_controller.rs", [
    ("""    pub(crate) classic_scrollbars: bool,
}
""",
     """    pub(crate) classic_scrollbars: bool,
    // Limes 1b: «Минимал» — канавка и блик внутри pill-thumb (вариант classic-стиля).
    pub(crate) minimal_scrollbars: bool,
}
"""),
    ("""    pub fn set_classic_scrollbars(&mut self, classic: bool) -> bool {
        if self.classic_scrollbars == classic {
            return false;
        }
        self.classic_scrollbars = classic;
        true
    }
""",
     """    pub fn set_classic_scrollbars(&mut self, classic: bool) -> bool {
        if self.classic_scrollbars == classic {
            return false;
        }
        self.classic_scrollbars = classic;
        true
    }

    pub fn set_minimal_scrollbars(&mut self, minimal: bool) -> bool {
        if self.minimal_scrollbars == minimal {
            return false;
        }
        self.minimal_scrollbars = minimal;
        true
    }
"""),
    ("""                opacity: self.opacity(i),
                classic: self.classic_scrollbars,
            });
""",
     """                opacity: self.opacity(i),
                classic: self.classic_scrollbars,
                minimal: self.minimal_scrollbars,
            });
"""),
])

# 9) LibCompositing replay.rs
patch("Libraries/LibCompositing/Rust/src/display_list/replay.rs", [
    ("""    /// Limes 1b: classic (thin track + rounded thumb + ▲/▼ step arrows) style instead of the plain
    /// overlay thumb. System keeps the existing overlay look.
    pub classic: bool,
}
""",
     """    /// Limes 1b: classic (thin track + rounded thumb + ▲/▼ step arrows) style instead of the plain
    /// overlay thumb. System keeps the existing overlay look.
    pub classic: bool,
    /// Limes 1b: «Минимал» — the classic pill-thumb with the 2 px groove and 1 px highlight inside it
    /// instead of a line across the gutter.
    pub minimal: bool,
}
"""),
    ("""    track_color: Color,
    classic: bool,
) -> PresentedScrollbar {
""",
     """    track_color: Color,
    classic: bool,
    minimal: bool,
) -> PresentedScrollbar {
"""),
    ("""        opacity,
        classic,
    }
}
""",
     """        opacity,
        classic,
        minimal,
    }
}
"""),
    ("""                    scrollbar.classic,
                ),
""",
     """                    scrollbar.classic,
                    scrollbar.minimal,
                ),
"""),
    ("""                        opacity: 1.0,
                        classic: false,
                    }
""",
     """                        opacity: 1.0,
                        classic: false,
                        minimal: false,
                    }
"""),
])

# 10) host/replay.rs: PresentedScrollbar struct + default
patch("Libraries/LibCompositing/Rust/src/host/replay.rs", [
    ("""    /// Limes 1b: classic (thin track + rounded thumb + ▲/▼ step arrows) style.
    pub classic: bool,
}
""",
     """    /// Limes 1b: classic (thin track + rounded thumb + ▲/▼ step arrows) style.
    pub classic: bool,
    /// Limes 1b: «Минимал» — канавка и блик внутри pill-thumb (вариант classic-стиля).
    pub minimal: bool,
}
"""),
    ("""            classic: false,
        }
    }
}
""",
     """            classic: false,
            minimal: false,
        }
    }
}
"""),
])

# 11) LibWebView Settings.h
patch("Libraries/LibWebView/Settings.h", [(
    """    // Mirrored to the compositor as the classic_scrollbars capability.
    bool classic_scrollbars { false };
""",
    """    // Mirrored to the compositor as the classic_scrollbars capability.
    bool classic_scrollbars { false };
    // Limes 1b: «Минимал» — classic pill-thumb with the 2 px groove + 1 px highlight inside the thumb
    // (no line across the gutter). A sub-style of classic: requires classic_scrollbars too.
    // Mirrored to the compositor as the minimal_scrollbars capability.
    bool minimal_scrollbars { false };
""",
)])

# 12) LibWebView Settings.cpp: key, persist, load
patch("Libraries/LibWebView/Settings.cpp", [
    ('constexpr auto CLASSIC_SCROLLBARS_KEY = "scrollbarStyle"sv;\n',
     'constexpr auto CLASSIC_SCROLLBARS_KEY = "scrollbarStyle"sv;\n'
     'constexpr auto MINIMAL_SCROLLBARS_KEY = "scrollbarStyleMinimal"sv;\n'),
    ("    appearance.set(CLASSIC_SCROLLBARS_KEY, m_appearance.classic_scrollbars);\n",
     "    appearance.set(CLASSIC_SCROLLBARS_KEY, m_appearance.classic_scrollbars);\n"
     "    appearance.set(MINIMAL_SCROLLBARS_KEY, m_appearance.minimal_scrollbars);\n"),
    ("""    if (auto classic_scrollbars = settings.as_object().get_bool(CLASSIC_SCROLLBARS_KEY); classic_scrollbars.has_value())
        appearance.classic_scrollbars = *classic_scrollbars;
""",
     """    if (auto classic_scrollbars = settings.as_object().get_bool(CLASSIC_SCROLLBARS_KEY); classic_scrollbars.has_value())
        appearance.classic_scrollbars = *classic_scrollbars;
    if (auto minimal_scrollbars = settings.as_object().get_bool(MINIMAL_SCROLLBARS_KEY); minimal_scrollbars.has_value())
        appearance.minimal_scrollbars = *minimal_scrollbars;
    if (appearance.minimal_scrollbars)
        appearance.classic_scrollbars = true;
"""),
])

# 13) Application.h: platform_minimal_scrollbars
patch("Libraries/LibWebView/Application.h", [(
    "    virtual bool platform_classic_scrollbars() const { return false; }\n",
    "    virtual bool platform_classic_scrollbars() const { return false; }\n"
    "    // Limes 1b: «Минимал» — the classic style with the groove and highlight inside the thumb.\n"
    "    virtual bool platform_minimal_scrollbars() const { return false; }\n",
)])

# 14) Application.cpp: send minimal along with classic
patch("Libraries/LibWebView/Application.cpp", [(
    """void Application::platform_classic_scrollbars_changed()
{
    if (m_compositor_presentation_client)
        m_compositor_presentation_client->async_set_classic_scrollbars(m_settings->appearance().classic_scrollbars || platform_classic_scrollbars());
}
""",
    """void Application::platform_classic_scrollbars_changed()
{
    if (m_compositor_presentation_client) {
        m_compositor_presentation_client->async_set_classic_scrollbars(m_settings->appearance().classic_scrollbars || platform_classic_scrollbars());
        m_compositor_presentation_client->async_set_minimal_scrollbars(m_settings->appearance().minimal_scrollbars || platform_minimal_scrollbars());
    }
}
""",
)])

# 15) Kotlin ScrollbarBridge
patch("UI/Android/src/main/java/tech/tenlux/ladybird/ScrollbarBridge.kt", [(
    """    /** Limes 1b: System (false) / Classic (true) scrollbar style, applied to the live engine. */
    fun applyClassic(classic: Boolean): Boolean = nativeApplyClassic(classic)

    private external fun nativeApply(alwaysShow: Boolean): Boolean
    private external fun nativeApplyClassic(classic: Boolean): Boolean
""",
    """    /** Limes 1b: System (false) / Classic (true) scrollbar style, applied to the live engine. */
    fun applyClassic(classic: Boolean): Boolean = nativeApplyClassic(classic)

    /** Limes 1b: «Минимал» — classic style with the groove/highlight inside the thumb. */
    fun applyMinimal(minimal: Boolean): Boolean = nativeApplyMinimal(minimal)

    private external fun nativeApply(alwaysShow: Boolean): Boolean
    private external fun nativeApplyClassic(classic: Boolean): Boolean
    private external fun nativeApplyMinimal(minimal: Boolean): Boolean
""",
)])

# 16) JNI nativeApplyMinimal
patch("UI/Android/src/main/cpp/ScrollbarBridge.cpp", [(
    """extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_ScrollbarBridge_nativeApplyClassic(JNIEnv*, jclass, jboolean classic)
{
    if (!WebView::Application::is_initialized())
        return JNI_FALSE;

    auto& settings = WebView::Application::settings();
    auto appearance = settings.appearance();
    appearance.classic_scrollbars = classic == JNI_TRUE;
    settings.set_appearance(appearance);
    return JNI_TRUE;
}
""",
    """extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_ScrollbarBridge_nativeApplyClassic(JNIEnv*, jclass, jboolean classic)
{
    if (!WebView::Application::is_initialized())
        return JNI_FALSE;

    auto& settings = WebView::Application::settings();
    auto appearance = settings.appearance();
    appearance.classic_scrollbars = classic == JNI_TRUE;
    settings.set_appearance(appearance);
    return JNI_TRUE;
}

// Limes 1b: «Минимал» — sub-style of classic (pill-thumb, groove + highlight inside the thumb).
extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_ScrollbarBridge_nativeApplyMinimal(JNIEnv*, jclass, jboolean minimal);

extern "C" JNIEXPORT jboolean JNICALL
Java_tech_tenlux_ladybird_ScrollbarBridge_nativeApplyMinimal(JNIEnv*, jclass, jboolean minimal)
{
    if (!WebView::Application::is_initialized())
        return JNI_FALSE;

    auto& settings = WebView::Application::settings();
    auto appearance = settings.appearance();
    appearance.minimal_scrollbars = minimal == JNI_TRUE;
    if (appearance.minimal_scrollbars)
        appearance.classic_scrollbars = true;
    settings.set_appearance(appearance);
    return JNI_TRUE;
}
""",
)])

# 17) EngineSettings.kt: minimal key + style accessors + applyScrollbarStyle
patch("UI/Android/src/main/java/tech/tenlux/ladybird/EngineSettings.kt", [
    ('    private const val KEY_CLASSIC_SCROLLBARS = "scrollbarStyle"\n',
     '    private const val KEY_CLASSIC_SCROLLBARS = "scrollbarStyle"\n'
     '    // Limes 1b: «Минимал» — под-стиль classic (канавка и блик внутри pill-thumb).\n'
     '    private const val KEY_MINIMAL_SCROLLBARS = "scrollbarStyleMinimal"\n'),
    ("""    /** Limes 1b: применить стиль скроллбара к работающему движку (ScrollbarBridge → Settings::set_appearance → композитор). */
    fun applyClassicScrollbars(context: Context, classic: Boolean): Boolean {
""",
     """    /** Limes 1b: «Минимал» — classic pill-thumb с канавкой и бликом внутри thumb. */
    fun isMinimalScrollbarsEnabled(context: Context): Boolean =
        read(context).optJSONObject(KEY_APPEARANCE)?.optBoolean(KEY_MINIMAL_SCROLLBARS, false) == true

    /** Limes 1b: стиль скроллбара: 0 = Системный, 1 = Классический, 2 = Минимал. */
    fun scrollbarStyle(context: Context): Int =
        when {
            isMinimalScrollbarsEnabled(context) -> SCROLLBAR_STYLE_MINIMAL
            isClassicScrollbarsEnabled(context) -> SCROLLBAR_STYLE_CLASSIC
            else -> SCROLLBAR_STYLE_SYSTEM
        }

    /** Limes 1b: применить стиль скроллбара (System / Classic / Minimal) к работающему движку и сохранить. */
    fun applyScrollbarStyle(context: Context, style: Int): Boolean {
        val classic = style != SCROLLBAR_STYLE_SYSTEM
        val minimal = style == SCROLLBAR_STYLE_MINIMAL
        val file = settingsFile(context)
        val snapshot = if (file.isFile) runCatching { JSONObject(file.readText()) }.getOrNull() else null
        val live = runCatching { ScrollbarBridge.applyClassic(classic) && ScrollbarBridge.applyMinimal(minimal) }.getOrDefault(false)
        if (live) {
            val persisted = runCatching { JSONObject(file.readText()) }.getOrNull()
            if (snapshot != null && persisted != null && restoreDeferredSettings(snapshot, persisted))
                write(context, persisted)
            return true
        }
        mutate(context) { root ->
            val appearance = root.optJSONObject(KEY_APPEARANCE) ?: JSONObject()
            appearance.put(KEY_CLASSIC_SCROLLBARS, classic)
            appearance.put(KEY_MINIMAL_SCROLLBARS, minimal)
            root.put(KEY_APPEARANCE, appearance)
        }
        return false
    }

    /** Limes 1b: применить стиль скроллбара к работающему движку (ScrollbarBridge → Settings::set_appearance → композитор). */
    fun applyClassicScrollbars(context: Context, classic: Boolean): Boolean {
"""),
])

# 18) SettingsActivity.kt: subtitle + cycle
patch("UI/Android/src/main/java/tech/tenlux/ladybird/SettingsActivity.kt", [
    ("                subtitle = if (EngineSettings.isClassicScrollbarsEnabled(this)) getString(R.string.settings_scrollbar_style_classic) else getString(R.string.settings_scrollbar_style_system),\n",
     "                subtitle = when (EngineSettings.scrollbarStyle(this)) {\n"
     "                    EngineSettings.SCROLLBAR_STYLE_MINIMAL -> getString(R.string.settings_scrollbar_style_minimal)\n"
     "                    EngineSettings.SCROLLBAR_STYLE_CLASSIC -> getString(R.string.settings_scrollbar_style_classic)\n"
     "                    else -> getString(R.string.settings_scrollbar_style_system)\n"
     "                },\n"),
    ("""    /** Limes 1b: «Стиль скроллбара» переключает Системный → Классический → Системный. */
    private fun toggleScrollbarStyle() {
        val classic = !EngineSettings.isClassicScrollbarsEnabled(this)
        val applied = EngineSettings.applyClassicScrollbars(this, classic)
        val message = if (applied) {
            getString(if (classic) R.string.settings_scrollbar_style_applied_classic else R.string.settings_scrollbar_style_applied_system)
        } else {
            getString(R.string.settings_dev_restart_hint)
        }
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show()
        recreate()
    }
""",
     """    /** Limes 1b: «Стиль скроллбара» переключает по кругу: Системный → Классический → Минимал → Системный. */
    private fun toggleScrollbarStyle() {
        val next = (EngineSettings.scrollbarStyle(this) + 1) % 3
        val applied = EngineSettings.applyScrollbarStyle(this, next)
        val message = if (applied) {
            getString(
                when (next) {
                    EngineSettings.SCROLLBAR_STYLE_MINIMAL -> R.string.settings_scrollbar_style_applied_minimal
                    EngineSettings.SCROLLBAR_STYLE_CLASSIC -> R.string.settings_scrollbar_style_applied_classic
                    else -> R.string.settings_scrollbar_style_applied_system
                },
            )
        } else {
            getString(R.string.settings_dev_restart_hint)
        }
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show()
        recreate()
    }
"""),
])

# 18b) EngineSettings style constants (put next to minimal key)
patch("UI/Android/src/main/java/tech/tenlux/ladybird/EngineSettings.kt", [(
    '    private const val KEY_MINIMAL_SCROLLBARS = "scrollbarStyleMinimal"\n',
    '    private const val KEY_MINIMAL_SCROLLBARS = "scrollbarStyleMinimal"\n'
    '    const val SCROLLBAR_STYLE_SYSTEM = 0\n'
    '    const val SCROLLBAR_STYLE_CLASSIC = 1\n'
    '    const val SCROLLBAR_STYLE_MINIMAL = 2\n',
)])

# 19) strings RU/EN
patch("UI/Android/src/main/res/values/strings.xml", [(
    '    <string name="settings_scrollbar_style_applied_classic">Scrollbar: classic (track + arrows)</string>\n',
    '    <string name="settings_scrollbar_style_applied_classic">Scrollbar: classic (track + arrows)</string>\n'
    '    <string name="settings_scrollbar_style_minimal">Minimal (groove and highlight inside the thumb)</string>\n'
    '    <string name="settings_scrollbar_style_applied_minimal">Scrollbar: minimal</string>\n',
)])
patch("UI/Android/src/main/res/values-ru/strings.xml", [(
    '    <string name="settings_scrollbar_style_applied_classic">Скроллбар: классический (трек + стрелки)</string>\n',
    '    <string name="settings_scrollbar_style_applied_classic">Скроллбар: классический (трек + стрелки)</string>\n'
    '    <string name="settings_scrollbar_style_minimal">Минимал (канавка и блик внутри ползунка)</string>\n'
    '    <string name="settings_scrollbar_style_applied_minimal">Скроллбар: минимал</string>\n',
)])

# 20) SkiaPainter.cpp: minimal variant inside the classic branch
patch("Services/Compositor/SkiaPainter.cpp", [
    ("        float const cx = vertical ? gutter_rect.centerX() : gutter_rect.centerY();\n        float const groove_start = vertical ? gutter_rect.fTop + 12.0f : gutter_rect.fLeft + 12.0f;\n",
     "        float const cx = vertical ? gutter_rect.centerX() : gutter_rect.centerY();\n"
     "        bool const minimal = scrollbar.minimal;\n"
     "        float const groove_start = vertical ? gutter_rect.fTop + 12.0f : gutter_rect.fLeft + 12.0f;\n"),
    ("        if (groove_end > groove_start) {\n            SkPaint groove_paint;\n",
     "        if (!minimal && groove_end > groove_start) {\n            SkPaint groove_paint;\n"),
    ("            canvas.drawRRect(SkRRect::MakeRectXY(pill, pill_radius, pill_radius), thumb_paint);\n        }\n        return;\n",
     "            canvas.drawRRect(SkRRect::MakeRectXY(pill, pill_radius, pill_radius), thumb_paint);\n"
     "            if (minimal) {\n"
     "                // «Минимал» (0.5.8+): канавка 2 px + блик 1 px ВНУТРИ pill-thumb по центру (inset 12 px от концов pill);\n"
     "                // длинной линии по gutter нет. Classic (minimal=false) рисует как раньше.\n"
     "                float const inner_start = (vertical ? pill.fTop : pill.fLeft) + 12.0f;\n"
     "                float const inner_end = (vertical ? pill.fBottom : pill.fRight) - 12.0f;\n"
     "                if (inner_end > inner_start) {\n"
     "                    SkPaint groove_paint;\n"
     "                    groove_paint.setAntiAlias(true);\n"
     "                    groove_paint.setStyle(SkPaint::kStroke_Style);\n"
     "                    groove_paint.setStrokeWidth(2.0f);\n"
     "                    groove_paint.setStrokeCap(SkPaint::kRound_Cap);\n"
     "                    groove_paint.setColor(groove_color);\n"
     "                    SkPaint highlight_paint;\n"
     "                    highlight_paint.setAntiAlias(true);\n"
     "                    highlight_paint.setStyle(SkPaint::kStroke_Style);\n"
     "                    highlight_paint.setStrokeWidth(1.0f);\n"
     "                    highlight_paint.setStrokeCap(SkPaint::kRound_Cap);\n"
     "                    highlight_paint.setColor(highlight_color);\n"
     "                    if (vertical) {\n"
     "                        canvas.drawLine(cx, inner_start, cx, inner_end, groove_paint);\n"
     "                        canvas.drawLine(cx + 1.5f, inner_start, cx + 1.5f, inner_end, highlight_paint);\n"
     "                    } else {\n"
     "                        canvas.drawLine(inner_start, cx, inner_end, cx, groove_paint);\n"
     "                        canvas.drawLine(inner_start, cx + 1.5f, inner_end, cx + 1.5f, highlight_paint);\n"
     "                    }\n"
     "                }\n"
     "            }\n"
     "        }\n"
     "        return;\n"),
])

print("ALL PATCHES APPLIED")
