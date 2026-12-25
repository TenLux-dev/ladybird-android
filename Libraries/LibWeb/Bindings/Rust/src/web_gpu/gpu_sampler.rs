//! GPUSampler, https://gpuweb.github.io/gpuweb/#gpusampler-interface (I4: 2D filtering sampler,
//! clamp-to-edge / repeat / mirror-repeat, nearest / linear).

use ak::Utf16String;
use libjs_rust::api::Trace;

use crate::bindings::interface::Wrappable;

#[derive(Trace)]
pub(crate) struct GPUSampler {
    id: u32,
}

impl Wrappable for GPUSampler {}

impl GPUSampler {
    pub(crate) fn create(id: u32) -> Self {
        Self { id }
    }

    pub(crate) fn id(&self) -> u32 {
        self.id
    }
}

/// https://gpuweb.github.io/gpuweb/#enumdef-gpusamplerfiltermode -> command codes 0..1.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[allow(dead_code)]
pub(crate) enum GPUSamplerFilterMode {
    Nearest,
    Linear,
}

impl GPUSamplerFilterMode {
    pub(crate) fn code(self) -> u32 {
        match self {
            Self::Nearest => 0,
            Self::Linear => 1,
        }
    }
}

/// https://gpuweb.github.io/gpuweb/#enumdef-gpuaddressmode -> command codes 0..2.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[allow(dead_code)]
pub(crate) enum GPUAddressMode {
    ClampToEdge,
    Repeat,
    MirrorRepeat,
}

impl GPUAddressMode {
    pub(crate) fn code(self) -> u32 {
        match self {
            Self::ClampToEdge => 0,
            Self::Repeat => 1,
            Self::MirrorRepeat => 2,
        }
    }
}

/// The dictionary GPUSamplerDescriptor of WebGPU/GPUSampler.idl.
#[derive(Clone)]
#[allow(dead_code)]
pub(crate) struct GPUSamplerDescriptor {
    pub(crate) address_mode_u: GPUAddressMode,
    pub(crate) address_mode_v: GPUAddressMode,
    pub(crate) label: Option<Utf16String>,
    pub(crate) mag_filter: GPUSamplerFilterMode,
    pub(crate) min_filter: GPUSamplerFilterMode,
}
