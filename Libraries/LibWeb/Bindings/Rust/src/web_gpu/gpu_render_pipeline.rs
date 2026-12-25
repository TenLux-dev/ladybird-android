//! GPURenderPipeline, https://gpuweb.github.io/gpuweb/#gpurenderpipeline-interface (I3 subset:
//! vertex buffers, depth24plus, pipeline layout / bind groups).

use ak::Utf16String;
use libjs_rust::api::Trace;

use crate::bindings::interface::{Ref, Wrappable};
use crate::web_gpu::gpu_pipeline_layout::GPUPipelineLayout;
use crate::web_gpu::gpu_shader_module::GPUShaderModule;
use crate::web_gpu::gpu_texture::GPUTextureFormat;

#[derive(Trace)]
pub(crate) struct GPURenderPipeline {
    id: u32,
}

impl Wrappable for GPURenderPipeline {}

impl GPURenderPipeline {
    pub(crate) fn create(id: u32) -> Self {
        Self { id }
    }

    pub(crate) fn id(&self) -> u32 {
        self.id
    }
}

/// https://gpuweb.github.io/gpuweb/#enumdef-gpuvertexformat (I3 subset) -> command codes 0..4.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[allow(dead_code)]
pub(crate) enum GPUVertexFormat {
    Float32x2,
    Float32x3,
    Float32x4,
    Uint32,
    Uint16,
}

impl GPUVertexFormat {
    pub(crate) fn code(self) -> u32 {
        match self {
            Self::Float32x2 => 0,
            Self::Float32x3 => 1,
            Self::Float32x4 => 2,
            Self::Uint32 => 3,
            Self::Uint16 => 4,
        }
    }
}

/// https://gpuweb.github.io/gpuweb/#enumdef-gpuvertexstepmode
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[allow(dead_code)]
pub(crate) enum GPUVertexStepMode {
    Vertex,
    Instance,
}

impl GPUVertexStepMode {
    pub(crate) fn code(self) -> u32 {
        match self {
            Self::Vertex => 0,
            Self::Instance => 1,
        }
    }
}

/// The dictionary GPUVertexAttribute of WebGPU/GPURenderPipeline.idl.
#[allow(dead_code)]
pub(crate) struct GPUVertexAttribute {
    pub(crate) format: GPUVertexFormat,
    pub(crate) offset: u32,
    pub(crate) shader_location: u32,
}

/// The dictionary GPUVertexBufferLayout of WebGPU/GPURenderPipeline.idl.
#[allow(dead_code)]
pub(crate) struct GPUVertexBufferLayout {
    pub(crate) array_stride: u32,
    pub(crate) attributes: Vec<GPUVertexAttribute>,
    pub(crate) step_mode: GPUVertexStepMode,
}

/// The dictionary GPUVertexState of WebGPU/GPURenderPipeline.idl.
#[allow(dead_code)]
pub(crate) struct GPUVertexState {
    pub(crate) buffers: Vec<GPUVertexBufferLayout>,
    pub(crate) entry_point: Utf16String,
    pub(crate) module: Ref<GPUShaderModule>,
}

/// The dictionary GPUColorTargetState of WebGPU/GPURenderPipeline.idl.
#[allow(dead_code)]
pub(crate) struct GPUColorTargetState {
    pub(crate) format: GPUTextureFormat,
    #[allow(dead_code)]
    pub(crate) blend: Option<GPUBlendState>,
}

/// The dictionary GPUFragmentState of WebGPU/GPURenderPipeline.idl.
#[allow(dead_code)]
pub(crate) struct GPUFragmentState {
    pub(crate) entry_point: Utf16String,
    pub(crate) module: Ref<GPUShaderModule>,
    pub(crate) targets: Vec<GPUColorTargetState>,
}

/// https://gpuweb.github.io/gpuweb/#enumdef-gpuprimitivetopology -> VM codes 0..2.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[allow(dead_code)]
pub(crate) enum GPUPrimitiveTopology {
    TriangleList,
    TriangleStrip,
    PointList,
}

impl GPUPrimitiveTopology {
    pub(crate) fn code(self) -> u32 {
        match self {
            Self::TriangleList => 0,
            Self::TriangleStrip => 1,
            Self::PointList => 2,
        }
    }
}

/// https://gpuweb.github.io/gpuweb/#enumdef-gpucullmode -> VM codes 0..2.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[allow(dead_code)]
pub(crate) enum GPUCullMode {
    None,
    Front,
    Back,
}

impl GPUCullMode {
    pub(crate) fn code(self) -> u32 {
        match self {
            Self::None => 0,
            Self::Front => 1,
            Self::Back => 2,
        }
    }
}

/// https://gpuweb.github.io/gpuweb/#enumdef-gpufrontface -> VM codes 0 ccw, 1 cw.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[allow(dead_code)]
pub(crate) enum GPUFrontFace {
    Ccw,
    Cw,
}

impl GPUFrontFace {
    pub(crate) fn code(self) -> u32 {
        match self {
            Self::Ccw => 0,
            Self::Cw => 1,
        }
    }
}

/// The dictionary GPUPrimitiveState of WebGPU/GPURenderPipeline.idl.
#[allow(dead_code)]
pub(crate) struct GPUPrimitiveState {
    pub(crate) topology: GPUPrimitiveTopology,
    pub(crate) cull_mode: GPUCullMode,
    pub(crate) front_face: GPUFrontFace,
}

/// https://gpuweb.github.io/gpuweb/#enumdef-gpubblendoperation -> VM codes.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[allow(dead_code)]
pub(crate) enum GPUBlendOperation {
    Add,
    Subtract,
    ReverseSubtract,
    Min,
    Max,
}

impl GPUBlendOperation {
    pub(crate) fn code(self) -> u32 {
        match self {
            Self::Add => 0,
            Self::Subtract => 1,
            Self::ReverseSubtract => 2,
            Self::Min => 3,
            Self::Max => 4,
        }
    }
}

/// https://gpuweb.github.io/gpuweb/#enumdef-gpubblendfactor -> VM codes.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[allow(dead_code)]
pub(crate) enum GPUBlendFactor {
    Zero,
    One,
    Src,
    OneMinusSrc,
    SrcAlpha,
    OneMinusSrcAlpha,
    Dst,
    OneMinusDst,
    DstAlpha,
    OneMinusDstAlpha,
    SrcAlphaSaturated,
}

impl GPUBlendFactor {
    pub(crate) fn code(self) -> u32 {
        match self {
            Self::Zero => 0,
            Self::One => 1,
            Self::Src => 2,
            Self::OneMinusSrc => 3,
            Self::SrcAlpha => 4,
            Self::OneMinusSrcAlpha => 5,
            Self::Dst => 6,
            Self::OneMinusDst => 7,
            Self::DstAlpha => 8,
            Self::OneMinusDstAlpha => 9,
            Self::SrcAlphaSaturated => 10,
        }
    }
}

/// The dictionary GPUBlendComponent of WebGPU/GPURenderPipeline.idl.
#[allow(dead_code)]
pub(crate) struct GPUBlendComponent {
    pub(crate) operation: GPUBlendOperation,
    pub(crate) src_factor: GPUBlendFactor,
    pub(crate) dst_factor: GPUBlendFactor,
}

/// The dictionary GPUBlendState of WebGPU/GPURenderPipeline.idl.
#[allow(dead_code)]
pub(crate) struct GPUBlendState {
    pub(crate) color: GPUBlendComponent,
    pub(crate) alpha: GPUBlendComponent,
}

/// https://gpuweb.github.io/gpuweb/#enumdef-gpucomparefunction -> command codes 0..6.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[allow(dead_code)]
pub(crate) enum GPUCompareFunction {
    Never,
    Less,
    Equal,
    LessEqual,
    Greater,
    GreaterEqual,
    Always,
}

impl GPUCompareFunction {
    pub(crate) fn code(self) -> u32 {
        match self {
            Self::Never => 0,
            Self::Less => 1,
            Self::Equal => 2,
            Self::LessEqual => 3,
            Self::Greater => 4,
            Self::GreaterEqual => 5,
            Self::Always => 6,
        }
    }
}

/// The dictionary GPUDepthStencilState of WebGPU/GPURenderPipeline.idl (I3 subset).
#[allow(dead_code)]
pub(crate) struct GPUDepthStencilState {
    pub(crate) depth_compare: GPUCompareFunction,
    pub(crate) depth_write_enabled: bool,
    pub(crate) format: GPUTextureFormat,
}

/// The dictionary GPUMultisampleState of WebGPU/GPURenderPipeline.idl (A4: count 1 or 4).
#[allow(dead_code)]
pub(crate) struct GPUMultisampleState {
    pub(crate) alpha_to_coverage_enabled: bool,
    pub(crate) count: u32,
}

/// The dictionary GPURenderPipelineDescriptor of WebGPU/GPURenderPipeline.idl (I3 subset; A4: multisample).
#[allow(dead_code)]
pub(crate) struct GPURenderPipelineDescriptor {
    pub(crate) depth_stencil: Option<GPUDepthStencilState>,
    pub(crate) fragment: Option<GPUFragmentState>,
    pub(crate) layout: Option<Ref<GPUPipelineLayout>>,
    pub(crate) multisample: GPUMultisampleState,
    pub(crate) primitive: GPUPrimitiveState,
    pub(crate) vertex: GPUVertexState,
}
