from pathlib import Path
p = Path("/root/lb-b2/Libraries/LibJS/Rust/src/runtime/abstract_operations.rs")
s = p.read_text(encoding="utf-8")

old_fn = '''/// Q2 S1 flag (default OFF): reuse one frame for all comparator calls of a sort.
///
/// Read once per process from the Android debug property `debug.q2.frameless` (`1` = on), e.g.
/// `adb shell setprop debug.q2.frameless 1` before the app starts — a property read, no file I/O.
fn q2_frameless_enabled() -> bool {
    static ENABLED: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *ENABLED.get_or_init(|| {
        #[cfg(target_os = "android")]
        {
            // SAFETY: `__system_property_get` writes at most PROP_VALUE_MAX (92) bytes into the buffer.
            let mut buffer = [0u8; 96];
            let name = b"debug.q2.frameless\\0";
            let length = unsafe { libc::__system_property_get(name.as_ptr().cast(), buffer.as_mut_ptr().cast()) };
            length > 0 && buffer[0] == b'1'
        }
        // Host builds (e.g. the Test262 runner) have no Android properties: use an environment variable there.
        #[cfg(not(target_os = "android"))]
        {
            std::env::var("Q2_FRAMELESS").map(|value| value == "1").unwrap_or(false)
        }
    })
}
'''
new_fn = '''/// Q2 S1 (0.6 default ON): reuse one frame for all comparator calls of a sort.
///
/// Default ON. Kill-switch: Android debug property `debug.q2.frameless-off=1` (host: `Q2_FRAMELESS=0`),
/// read once per process — a property read, no file I/O.
fn q2_frameless_enabled() -> bool {
    static ENABLED: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *ENABLED.get_or_init(|| {
        #[cfg(target_os = "android")]
        {
            // SAFETY: `__system_property_get` writes at most PROP_VALUE_MAX (92) bytes into the buffer.
            let mut buffer = [0u8; 96];
            let name = b"debug.q2.frameless-off\\0";
            let length = unsafe { libc::__system_property_get(name.as_ptr().cast(), buffer.as_mut_ptr().cast()) };
            // Default ON; the kill-switch disables the frameless comparator.
            !(length > 0 && buffer[0] == b'1')
        }
        // Host builds (e.g. the Test262 runner): default ON; `Q2_FRAMELESS=0` disables.
        #[cfg(not(target_os = "android"))]
        {
            std::env::var("Q2_FRAMELESS").map(|value| value != "0").unwrap_or(true)
        }
    })
}
'''
assert s.count(old_fn) == 1, ('fn', s.count(old_fn))
s = s.replace(old_fn, new_fn, 1)

i = s.index('/// Q2 S1 stress hook (task-264): discard the comparator')
j = s.index('/// Q2 S1: the frame of the direct comparator', i)
s = s[:i] + s[j:]

old_if = '''        // Stress hook (task-264): on every 11th call (starting with the 4th) discard the comparator's installed JIT
        // code. No frame runs that code right now (the previous call returned), so the VM detaches it safely; this
        // call then runs in the interpreter on the same reused frame, and a later call may enter fresh JIT code.
        if q2_discard_stress_enabled() {
            use std::sync::atomic::{AtomicU32, Ordering};
            static CALLS: AtomicU32 = AtomicU32::new(0);
            if CALLS.fetch_add(1, Ordering::Relaxed) % 11 == 3
                && self.executable.jit_compile_state() == crate::jit::code::CompileState::Installed
            {
                self.executable.discard_jit_code(vm);
            }
        }
'''
assert s.count(old_if) == 1, ('if', s.count(old_if))
s = s.replace(old_if, '', 1)
assert 'q2_discard_stress_enabled' not in s and 'Q2_DISCARD' not in s and 'debug.q2.discard' not in s
s = s.replace('/// Q2 S1 (flag `debug.q2.frameless`, default OFF): a frame allocated and set up once for the sort,', '/// Q2 S1 (default ON; kill-switch `debug.q2.frameless-off`): a frame allocated and set up once for the sort,', 1)
p.write_text(s, encoding="utf-8")
print('abstract_operations.rs patched: discard removed; frameless default ON (kill-switch debug.q2.frameless-off / Q2_FRAMELESS=0)')

g = Path('/root/lb-b2/UI/Android/build.gradle.kts')
t = g.read_text(encoding='utf-8')
old = '        versionName = "0.5.10"\n'
assert t.count(old) == 1
g.write_text(t.replace(old, '        versionName = "0.6-q2-merge"\n', 1), encoding='utf-8')
print('versionName -> 0.6-q2-merge')
