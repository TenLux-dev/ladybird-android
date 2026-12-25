/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include <LibWeb/HTML/Window.h>
#include <LibWeb/WebGPU/GPU.h>

namespace Web::WebGPU {

// Defined in Bindings/Rust/src/web_gpu/gpu.rs.
extern "C" void* web_rust_gpu_create(HTML::Window*);

GC::Ref<GPU> GPU::create(HTML::Window& window)
{
    return *static_cast<GPU*>(web_rust_gpu_create(&window));
}

}
