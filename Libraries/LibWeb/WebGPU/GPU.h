/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#pragma once

#include <LibGC/Ptr.h>
#include <LibWeb/Bindings/RustInterface.h>
#include <LibWeb/Bindings/GPU.h>
#include <LibWeb/Forward.h>

namespace Web::WebGPU {

// https://gpuweb.github.io/gpuweb/#gpu-interface
// GPU is implemented in Bindings/Rust/src/web_gpu/gpu.rs (the Rust bindings of Libraries/LibWeb/WebGPU/GPU.idl).
class GPU final : public Bindings::RustInterfaceCell {
    WEB_RUST_INTERFACE(GPU, gpu)

public:
    [[nodiscard]] static GC::Ref<GPU> create(HTML::Window&);
};

}
