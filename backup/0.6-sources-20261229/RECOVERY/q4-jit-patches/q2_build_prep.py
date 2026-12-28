#!/usr/bin/env python3
"""Q2 prototype: add the flag-active marker + manifest debuggable/profileable + test versionName."""
from pathlib import Path

ROOT = Path("/root/lb-sb")
A = ROOT / "Libraries/LibJS/Rust/src/runtime/abstract_operations.rs"
s = A.read_text()

old = """impl FramelessComparator {
    fn new(
        vm: &Vm,
        callee: &Gc<EcmascriptFunctionObject>,
        executable: &Gc<Executable>,
        info: StackFrameInfo,
    ) -> Option<Self> {
        let stack = vm.interpreter_stack();
"""
new = """/// Writes a marker file the first time a frameless comparator frame is made (so an A/B run can confirm the flag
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

impl FramelessComparator {
    fn new(
        vm: &Vm,
        callee: &Gc<EcmascriptFunctionObject>,
        executable: &Gc<Executable>,
        info: StackFrameInfo,
    ) -> Option<Self> {
        q2_frameless_log_once();
        let stack = vm.interpreter_stack();
"""
assert s.count(old) == 1, s.count(old)
A.write_text(s.replace(old, new, 1))

# manifest: debuggable+profileable for the test build only (simpleperf verification possible); lint ignore
M = ROOT / "UI/Android/src/main/AndroidManifest.xml"
m = M.read_text()
if "android:debuggable" not in m:
    old2 = '    <application\n        android:allowBackup="true"\n'
    new2 = '    <application\n        android:debuggable="true"\n        android:allowBackup="true"\n'
    assert m.count(old2) == 1, m.count(old2)
    m = m.replace(old2, new2, 1)
if "profileable" not in m:
    old3 = '        tools:targetApi="33">\n        <activity\n'
    new3 = '        tools:targetApi="33"\n        tools:ignore="HardcodedDebugMode">\n        <!-- Q2 S1 test build: allows run-as simpleperf to profile the WebContent process. -->\n        <profileable android:shell="true" />\n        <activity\n'
    assert m.count(old3) == 1, m.count(old3)
    m = m.replace(old3, new3, 1)
elif 'tools:ignore="HardcodedDebugMode"' not in m:
    old4 = '        tools:targetApi="33">\n'
    new4 = '        tools:targetApi="33"\n        tools:ignore="HardcodedDebugMode">\n'
    assert m.count(old4) == 1, m.count(old4)
    m = m.replace(old4, new4, 1)
M.write_text(m)

# versionName for the test build: 0.5.9-q2-frameless (versionCode stays 57)
G = ROOT / "UI/Android/build.gradle.kts"
g = G.read_text()
assert '        versionName = "0.5.9"\n' in g, "versionName 0.5.9 not found"
g = g.replace('        versionName = "0.5.9"\n', '        versionName = "0.5.9-q2-frameless"\n', 1)
G.write_text(g)
print("marker + manifest + versionName done")
