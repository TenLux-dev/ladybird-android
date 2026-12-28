from pathlib import Path

p = Path("/root/lb-sb/Libraries/LibJS/Rust/src/runtime/abstract_operations.rs")
s = p.read_text()

anchor = "/// Q2 S1: the frame of the direct comparator, allocated once per sort and reused for every call.\n"
assert s.count(anchor) == 1
helper = '''/// Q2 S1 stress hook (task-264): discard the comparator's JIT code between calls of one sort, so the next call
/// enters the interpreter on the SAME reused frame and the executable can be compiled again later. Off by default;
/// enabled with the Android debug property `debug.q2.discard=1` (host: `Q2_DISCARD=1`).
fn q2_discard_stress_enabled() -> bool {
    static ENABLED: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *ENABLED.get_or_init(|| {
        #[cfg(target_os = "android")]
        {
            // SAFETY: `__system_property_get` writes at most PROP_VALUE_MAX (92) bytes into the buffer.
            let mut buffer = [0u8; 96];
            let name = b"debug.q2.discard\\0";
            let length = unsafe { libc::__system_property_get(name.as_ptr().cast(), buffer.as_mut_ptr().cast()) };
            length > 0 && buffer[0] == b'1'
        }
        #[cfg(not(target_os = "android"))]
        {
            std::env::var("Q2_DISCARD").map(|value| value == "1").unwrap_or(false)
        }
    })
}

'''
s = s.replace(anchor, helper + anchor, 1)

old = '''        context_ref.passed_argument_count.set(2);
        vm.push_execution_context_in_realm(self.context, context_ref.realm());
'''
new = '''        context_ref.passed_argument_count.set(2);
        // Stress hook (task-264): on every 11th call (starting with the 4th) discard the comparator's installed JIT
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
        vm.push_execution_context_in_realm(self.context, context_ref.realm());
'''
assert s.count(old) == 1
s = s.replace(old, new, 1)
p.write_text(s)
print("discard stress hook added")
