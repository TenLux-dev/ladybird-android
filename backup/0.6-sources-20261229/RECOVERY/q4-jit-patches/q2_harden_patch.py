#!/usr/bin/env python3
"""task-264: Q2 S1 hardening after Gemini review — frame_end + debug_assert in Drop, frame_id=0, no file I/O (property flag)."""
from pathlib import Path

P = Path("/root/lb-sb/Libraries/LibJS/Rust/src/runtime/abstract_operations.rs")
s = P.read_text()


def rep(old, new, count=1):
    global s
    c = s.count(old)
    assert c == count, (c, old[:90])
    s = s.replace(old, new, count)


# --- flag: file -> Android system property (read once per process; no file I/O). ---
old_flag = '''/// Q2 S1 prototype flag `q2-frameless.flag` (default OFF): reuse one frame for all comparator calls of a sort.
/// Read once per process.
fn q2_frameless_enabled() -> bool {
    static ENABLED: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *ENABLED.get_or_init(|| {
        let paths = [
            "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/q2-frameless.flag",
            "/sdcard/Download/q2-frameless.flag",
        ];
        paths.iter().any(|path| std::fs::exists(path).unwrap_or(false))
    })
}
'''
new_flag = '''/// Q2 S1 flag (default OFF): reuse one frame for all comparator calls of a sort.
///
/// Read once per process from the Android debug property `debug.q2.frameless` (`1` = on), e.g.
/// `adb shell setprop debug.q2.frameless 1` before the app starts — a property read, no file I/O.
fn q2_frameless_enabled() -> bool {
    static ENABLED: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *ENABLED.get_or_init(|| {
        // SAFETY: `__system_property_get` writes at most PROP_VALUE_MAX (92) bytes into the buffer.
        let mut buffer = [0u8; 96];
        let name = b"debug.q2.frameless\\0";
        let length = unsafe { libc::__system_property_get(name.as_ptr().cast(), buffer.as_mut_ptr().cast()) };
        length > 0 && buffer[0] == b'1'
    })
}
'''
rep(old_flag, new_flag)

# --- remove file-logging helper (no file I/O in the release path). ---
old_log = '''/// Writes a marker file the first time a frameless comparator frame is made (so an A/B run can confirm the flag
/// was read and the path taken).
fn q2_frameless_log_once() {
    use std::sync::atomic::{AtomicBool, Ordering};
    static LOGGED: AtomicBool = AtomicBool::new(false);
    if !LOGGED.swap(true, Ordering::Relaxed) {
        let _ = std::fs::OpenOptions::new()
            .append(true)
            .create(true)
            .open("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/q2-frameless-active.log")
            .and_then(|mut file| {
                use std::io::Write;
                writeln!(file, "frameless-comparator frame created")
            });
    }
}

'''
rep(old_log, "")
rep("        q2_frameless_log_once();\n", "")

# --- frame_end: record the top after allocate; debug-assert LIFO in Drop. ---
old_struct = '''struct FramelessComparator {
    stack_mark: *mut u8,
    context: NonNull<ExecutionContext>,
    executable: Gc<Executable>,
    lexical_environment: Option<Gc<Environment>>,
}
'''
new_struct = '''struct FramelessComparator {
    stack_mark: *mut u8,
    /// `interpreter_stack().top` right after `allocate`; the frame must still be on top when the sort drops.
    frame_end: *mut u8,
    context: NonNull<ExecutionContext>,
    executable: Gc<Executable>,
    lexical_environment: Option<Gc<Environment>>,
}
'''
rep(old_struct, new_struct)

old_new = '''        let stack_mark = stack.top.get();
        let context = stack.allocate(info.registers_and_locals_count, info.constant_count, info.argument_count)?;
'''
new_new = '''        let stack_mark = stack.top.get();
        let context = stack.allocate(info.registers_and_locals_count, info.constant_count, info.argument_count)?;
        let frame_end = stack.top.get();
'''
rep(old_new, new_new)

old_some = "        Some(Self { stack_mark, context, executable: *executable, lexical_environment })\n"
new_some = "        Some(Self { stack_mark, frame_end, context, executable: *executable, lexical_environment })\n"
rep(old_some, new_some)

# --- frame_id reset in run(): a reused frame should look like a fresh one to stack traces/debugger (fresh frame_id = 0). ---
old_run = '''        // Restore what a fresh frame has (see ExecutionContext::initialize_at) that a previous call may have changed.
        // The JIT code's lazy frame initialization re-initializes the registers/locals because frame_initialized is
        // false here, as it is on a fresh frame.
        context_ref.frame_initialized.set(false);
'''
new_run = '''        // Restore what a fresh frame has (see ExecutionContext::initialize_at) that a previous call may have changed.
        // The JIT code's lazy frame initialization re-initializes the registers/locals because frame_initialized is
        // false here, as it is on a fresh frame. `frame_id` is assigned lazily (`frame_id_of`), so a fresh frame
        // carries 0 until then — reset it so stack traces/debugger see the reused frame as fresh.
        context_ref.frame_id.set(0);
        context_ref.frame_initialized.set(false);
'''
rep(old_run, new_run)

# --- Drop: LIFO guard. ---
old_drop = '''        if let Some(frameless) = &self.frameless {
            // SAFETY: the comparator is used inside the sort that created it, while the VM is alive.
            let vm = unsafe { &*self.vm };
            vm.interpreter_stack().deallocate(frameless.stack_mark);
        }
'''
new_drop = '''        if let Some(frameless) = &self.frameless {
            // SAFETY: the comparator is used inside the sort that created it, while the VM is alive.
            let vm = unsafe { &*self.vm };
            // LIFO guard: the frameless frame must be the top of the interpreter stack when the sort drops it
            // (a nested sort's comparator is dropped before the outer one). Debug-only; costs nothing in release.
            debug_assert_eq!(
                vm.interpreter_stack().top.get(),
                frameless.frame_end,
                "frameless comparator frame must be the top of the interpreter stack (LIFO)"
            );
            vm.interpreter_stack().deallocate(frameless.stack_mark);
        }
'''
rep(old_drop, new_drop)

# --- comments mentioning the old flag name. ---
s = s.replace("/// Q2 S1 prototype (flag `q2-frameless.flag`, default OFF): a frame allocated and set up once for the sort,",
              "/// Q2 S1 (flag `debug.q2.frameless`, default OFF): a frame allocated and set up once for the sort,")
s = s.replace("/// Q2 S1 prototype: the frame of the direct comparator, allocated once per sort and reused for every call.",
              "/// Q2 S1: the frame of the direct comparator, allocated once per sort and reused for every call.")

P.write_text(s)
print("q2 hardening patch applied")
