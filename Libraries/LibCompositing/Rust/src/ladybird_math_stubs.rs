//! Test-only definitions of the `ladybird_math_*` C-linkage math helpers that the CMake build supplies from C
//! sources (`AK/MathFunctions.cpp`), and that a cargo build of the Rust crates lacks in this offline test run.
//! Only compiled with the `math-stubs` feature (never enabled by the device build). The real values are computed
//! with Rust's own float ops, so geometry tests that exercise these helpers keep their numbers.

#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_acos(x: f64) -> f64 {
    x.acos()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_acosf(x: f32) -> f32 {
    x.acos()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_asin(x: f64) -> f64 {
    x.asin()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_asinf(x: f32) -> f32 {
    x.asin()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_atan(x: f64) -> f64 {
    x.atan()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_atanf(x: f32) -> f32 {
    x.atan()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_cbrt(x: f64) -> f64 {
    x.cbrt()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_cbrtf(x: f32) -> f32 {
    x.cbrt()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_cos(x: f64) -> f64 {
    x.cos()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_cosf(x: f32) -> f32 {
    x.cos()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_cosh(x: f64) -> f64 {
    x.cosh()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_coshf(x: f32) -> f32 {
    x.cosh()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_exp(x: f64) -> f64 {
    x.exp()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_expf(x: f32) -> f32 {
    x.exp()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_exp2(x: f64) -> f64 {
    x.exp2()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_exp2f(x: f32) -> f32 {
    x.exp2()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_expm1(x: f64) -> f64 {
    x.exp_m1()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_expm1f(x: f32) -> f32 {
    x.exp_m1()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_log(x: f64) -> f64 {
    x.ln()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_logf(x: f32) -> f32 {
    x.ln()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_log10(x: f64) -> f64 {
    x.log10()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_log10f(x: f32) -> f32 {
    x.log10()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_log1p(x: f64) -> f64 {
    x.ln_1p()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_log1pf(x: f32) -> f32 {
    x.ln_1p()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_log2(x: f64) -> f64 {
    x.log2()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_log2f(x: f32) -> f32 {
    x.log2()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_sincos(x: f64, sin_out: &mut f64, cos_out: &mut f64) {
    *sin_out = x.sin();
    *cos_out = x.cos();
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_sincosf(x: f32, sin_out: &mut f32, cos_out: &mut f32) {
    *sin_out = x.sin();
    *cos_out = x.cos();
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_sin(x: f64) -> f64 {
    x.sin()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_sinf(x: f32) -> f32 {
    x.sin()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_sinh(x: f64) -> f64 {
    x.sinh()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_sinhf(x: f32) -> f32 {
    x.sinh()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_tan(x: f64) -> f64 {
    x.tan()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_tanf(x: f32) -> f32 {
    x.tan()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_tanh(x: f64) -> f64 {
    x.tanh()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_tanhf(x: f32) -> f32 {
    x.tanh()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_atan2(y: f64, x: f64) -> f64 {
    y.atan2(x)
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_atan2f(y: f32, x: f32) -> f32 {
    y.atan2(x)
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_hypot(x: f64, y: f64) -> f64 {
    x.hypot(y)
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_hypotf(x: f32, y: f32) -> f32 {
    x.hypot(y)
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_pow(x: f64, y: f64) -> f64 {
    x.powf(y)
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn ladybird_math_powf(x: f32, y: f32) -> f32 {
    x.powf(y)
}
