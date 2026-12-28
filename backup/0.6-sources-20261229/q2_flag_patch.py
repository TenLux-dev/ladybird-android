from pathlib import Path

p = Path("/root/lb-sb/Libraries/LibJS/Rust/src/runtime/abstract_operations.rs")
s = p.read_text()
old = """        // SAFETY: `__system_property_get` writes at most PROP_VALUE_MAX (92) bytes into the buffer.
        let mut buffer = [0u8; 96];
        let name = b"debug.q2.frameless\\0";
        let length = unsafe { libc::__system_property_get(name.as_ptr().cast(), buffer.as_mut_ptr().cast()) };
        length > 0 && buffer[0] == b'1'
"""
new = """        #[cfg(target_os = "android")]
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
"""
assert s.count(old) == 1, s.count(old)
p.write_text(s.replace(old, new, 1))
print("cfg-gated flag ok")
