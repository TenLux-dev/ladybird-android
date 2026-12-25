/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#pragma once

#include <LibGC/Ptr.h>
#include <LibWeb/Bindings/RustInterface.h>
#include <LibWeb/Bindings/GPUCanvasContext.h>
#include <LibWeb/Forward.h>

namespace Web::WebGPU {

// https://gpuweb.github.io/gpuweb/#canvas-context
// GPUCanvasContext is implemented in Bindings/Rust/src/web_gpu/gpu_canvas_context.rs (the Rust bindings
// of Libraries/LibWeb/WebGPU/GPUCanvasContext.idl). C++ holds the object in HTMLCanvasElement's context.
class GPUCanvasContext final : public Bindings::RustInterfaceCell {
    WEB_RUST_INTERFACE(GPUCanvasContext, gpu_canvas_context)
};

}
