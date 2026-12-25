//! GPUError + error scope stack, https://gpuweb.github.io/gpuweb/#gpuerror-interface (I4 subset:
//! pushErrorScope/popErrorScope maintain a per-device stack and pop resolves with null — the
//! compositor VM does not report validation errors back to script yet).

use ak::Utf16String;
use libjs_rust::api::Trace;

use crate::bindings::WebIdlResult;
use crate::bindings::interface::Wrappable;
use crate::bindings::world::BrandedCallContext;

#[derive(Trace)]
pub(crate) struct GPUError {
    message: Utf16String,
}

impl Wrappable for GPUError {}

impl GPUError {
    #[allow(dead_code)]
    pub(crate) fn create(message: Utf16String) -> Self {
        Self { message }
    }

    pub(crate) fn message(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<Utf16String> {
        Ok(self.message.clone())
    }
}

/// https://gpuweb.github.io/gpuweb/#enumdef-gpuerrorfilter -> command codes 0..2.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[allow(dead_code)]
pub(crate) enum GPUErrorFilter {
    Validation,
    OutOfMemory,
    Internal,
}

impl GPUErrorFilter {
    pub(crate) fn code(self) -> u32 {
        match self {
            Self::Validation => 0,
            Self::OutOfMemory => 1,
            Self::Internal => 2,
        }
    }
}
