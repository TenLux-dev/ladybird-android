//! GPUUncapturedErrorEvent, https://gpuweb.github.io/gpuweb/#gpuuncapturederrorevent (A1).
//!
//! The event that GPUDevice fires when an error (validation / out-of-memory / internal) is not
//! captured by any error scope. Its `error` is the GPUError that popErrorScope() would have
//! resolved with.

use core::ffi::c_void;
use core::ptr::NonNull;

use ak::Utf16String;
use libjs_rust::api::{Gc, Realm, Trace, Vm};

use crate::bindings::WebIdlResult;
use crate::bindings::event_target::CppEvent;
use crate::bindings::interface::{Ref, Wrappable, allocate};
use crate::bindings::world::BrandedCallContext;
use crate::web_gpu::gpu_error::GPUError;

#[derive(Trace)]
pub(crate) struct GPUUncapturedErrorEvent {
    event: CppEvent,
    error: Ref<GPUError>,
}

impl Wrappable for GPUUncapturedErrorEvent {
    fn cpp_parent(&self) -> Option<NonNull<c_void>> {
        self.event.as_cpp_parent()
    }
}

impl GPUUncapturedErrorEvent {
    pub(crate) fn create(vm: &Vm, realm: Gc<Realm>, error: Ref<GPUError>) -> Ref<GPUUncapturedErrorEvent> {
        // GPUUncapturedErrorEvent: bubbles false, cancelable false, composed false.
        let event = CppEvent::create_for_owner(realm, &Utf16String::from_utf8("uncapturederror"), false, false, false);
        let object = allocate(vm, |_| GPUUncapturedErrorEvent { event, error });
        object.event.set_owner(object);
        object
    }

    pub(crate) fn event(&self) -> &CppEvent {
        &self.event
    }

    pub(crate) fn error(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<Ref<GPUError>> {
        Ok(self.error)
    }
}
