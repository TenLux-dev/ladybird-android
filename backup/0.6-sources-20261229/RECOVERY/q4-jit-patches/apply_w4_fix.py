from pathlib import Path

ROOT = Path("/root/lb-b2")

# 1) flag helper in presenting/mod.rs
p = ROOT / "Services/Compositor/Rust/src/presenting/mod.rs"
s = p.read_text(encoding="utf-8")
anchor = "static DIRTY_QUAD_COUNT: AtomicU8 = AtomicU8::new(0);\n"
assert s.count(anchor) == 1
helper = '''/// W4 scrollbar/content sync (task-250), opt-in flag `scrollbar-wait-content.flag` (default OFF).
/// A frame whose only damage is the narrow scrollbar gutter strip is presented before the content at the new
/// scroll offset, so the scrollbar runs ahead of the content. By default the frame is presented as before.
pub(crate) fn scrollbar_waits_for_content_enabled() -> bool {
    static ENABLED: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *ENABLED.get_or_init(|| {
        std::fs::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/scrollbar-wait-content.flag").unwrap_or(false)
    })
}

'''
s = s.replace(anchor, helper + anchor, 1)
p.write_text(s, encoding="utf-8")
print("presenting/mod.rs: flag helper added")

# 2) expand scrollbar-only damage to the raster in damage.rs
q = ROOT / "Services/Compositor/Rust/src/presenting/damage.rs"
t = q.read_text(encoding="utf-8")
old = "        let frame_damage_rect = if repaints_everything {\n"
assert t.count(old) == 1, t.count(old)
t = t.replace(old, "        let mut frame_damage_rect = if repaints_everything {\n", 1)
anchor2 = "        // E3-style: what damage this frame carries (and its ingredients), to compare dirty vs full.\n"
assert t.count(anchor2) == 1
fix = '''        // W4 scrollbar/content sync (task-250, flag `scrollbar-wait-content.flag`, default OFF): a frame whose damage
        // is only the narrow scrollbar gutter strip at the right edge carries the new scroll offset on the scrollbar
        // while the content is still at the previous offset (the scrollbar runs ahead; content catches up next frame).
        // Grow such a frame's damage to the whole raster so the content and the scrollbar show the same offset.
        if scrollbar_waits_for_content_enabled()
            && !repaints_everything
            && !frame_damage_rect.is_empty()
            && frame_damage_rect.width <= 96
            && frame_damage_rect.x >= viewport_rect.x + viewport_rect.width - 96
            && frame_damage_rect.height >= viewport_rect.height - 8
        {
            frame_damage_rect = raster_rect;
        }
'''
t = t.replace(anchor2, fix + anchor2, 1)
q.write_text(t, encoding="utf-8")
print("presenting/damage.rs: scrollbar-only damage expanded under flag")
