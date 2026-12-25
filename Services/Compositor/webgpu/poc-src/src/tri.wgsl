struct VsOut {
    @builtin(position) position: vec4<f32>,
    @location(0) color: vec4<f32>,
}

@vertex
fn vs_main(@builtin(vertex_index) idx: u32) -> VsOut {
    let pos = array<vec2<f32>, 3>(
        vec2<f32>(-0.80, -0.62),
        vec2<f32>( 0.80, -0.62),
        vec2<f32>( 0.00,  0.82),
    );
    let col = array<vec4<f32>, 3>(
        vec4<f32>(1.0, 0.2, 0.2, 1.0),
        vec4<f32>(0.2, 1.0, 0.3, 1.0),
        vec4<f32>(0.2, 0.4, 1.0, 1.0),
    );
    var out: VsOut;
    out.position = vec4<f32>(pos[idx], 0.0, 1.0);
    out.color = col[idx];
    return out;
}

@fragment
fn fs_main(in: VsOut) -> @location(0) vec4<f32> {
    return in.color;
}
