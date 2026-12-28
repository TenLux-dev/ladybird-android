#!/bin/bash
cd /root/lb-hybrid-h1/Services/Compositor/Rust || exit 1
export PATH=/root/.cargo/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
export CARGO_HOME=/root/.cargo
export RUSTUP_HOME=/root/.rustup
export CARGO_TARGET_DIR=/root/lb-scrollshift/Build/rust-check
cargo --version
timeout 900 cargo check -p compositor_core --offline 2>&1 | tail -8
