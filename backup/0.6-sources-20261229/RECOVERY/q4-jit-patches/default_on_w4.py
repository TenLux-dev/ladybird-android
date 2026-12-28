from pathlib import Path
ROOT = Path("/root/lb-b2")
p = ROOT / "Services/Compositor/Rust/src/presenting/damage.rs"
s = p.read_text(encoding="utf-8")
old = """        if super::scrollbar_waits_for_content_enabled()
            && !repaints_everything
"""
assert s.count(old) == 1, s.count(old)
s = s.replace(old, "        if !repaints_everything\n", 1)
p.write_text(s, encoding="utf-8")
print("damage.rs: W4 condition unconditional (default ON)")

m = ROOT / "Services/Compositor/Rust/src/presenting/mod.rs"
t = m.read_text(encoding="utf-8")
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
assert t.count(helper) == 1, t.count(helper)
t = t.replace(helper, "", 1)
m.write_text(t, encoding="utf-8")
print("presenting/mod.rs: flag helper removed (always on)")
