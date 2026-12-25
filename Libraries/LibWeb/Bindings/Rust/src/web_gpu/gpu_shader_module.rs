//! GPUShaderModule, https://gpuweb.github.io/gpuweb/#gpushadermodule-interface (I5:
//! getCompilationInfo resolves with the real WGSL diagnostics produced by naga in the compositor VM).

use ak::Utf16String;
use libjs_rust::api::{Array, Must, Object, PrimitiveString, PropertyKey, Trace, Value};

use crate::bindings::WebIdlResult;
use crate::bindings::interface::Wrappable;
use crate::bindings::world::{BrandedCallContext, StoredPromise};
use crate::web_gpu::WGSLMessage;

#[derive(Trace)]
pub(crate) struct GPUShaderModule {
    id: u32,
    #[gc(untraced)]
    messages: core::cell::RefCell<Vec<WGSLMessage>>,
}

impl Wrappable for GPUShaderModule {}

impl GPUShaderModule {
    pub(crate) fn create(id: u32, messages: Vec<WGSLMessage>) -> Self {
        Self {
            id,
            messages: core::cell::RefCell::new(messages),
        }
    }

    pub(crate) fn id(&self) -> u32 {
        self.id
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpushadermodule-getcompilationinfo
    // I5: {messages: [{message, type, lineNum, linePos, offset, length}, ...]} from the VM's naga pass.
    pub(crate) fn get_compilation_info(
        &self,
        cx: &BrandedCallContext<'_>,
        promise: StoredPromise,
    ) -> WebIdlResult<()> {
        // I5: ask the compositor VM for the WGSL diagnostics (naga) of this shader.
        if let Ok(fetched) = crate::web_gpu::shader_check(self.id) {
            *self.messages.borrow_mut() = fetched;
        }
        let vm = cx.vm();
        let realm = cx.realm();
        let messages = Array::create(vm, realm, 0, None).must();
        let diags = self.messages.borrow();
        let mut index = 0u64;
        for diagnostic in diags.iter() {
            let entry = Object::create(vm, realm, Some(realm.intrinsics().object_prototype(vm)));
            let kind = match diagnostic.kind {
                0 => "error",
                1 => "warning",
                _ => "info",
            };
            let fields: [(&str, Value); 6] = [
                (
                    "message",
                    Value::from_string(PrimitiveString::create(vm, Utf16String::from_utf8(&diagnostic.message))),
                ),
                ("type", Value::from_string(PrimitiveString::create(vm, Utf16String::from_utf8(kind)))),
                ("lineNum", Value::from_f64(diagnostic.line as f64)),
                ("linePos", Value::from_f64(diagnostic.col as f64)),
                ("offset", Value::from_f64(diagnostic.offset as f64)),
                ("length", Value::from_f64(diagnostic.length as f64)),
            ];
            for (name, value) in fields {
                entry
                    .create_data_property(vm, &PropertyKey::from_utf8(name), value, None, None)
                    .must();
            }
            messages
                .create_data_property(vm, &PropertyKey::from_number(index), Value::from_object(entry), None, None)
                .must();
            index += 1;
        }
        drop(diags);
        let info = Object::create(vm, realm, Some(realm.intrinsics().object_prototype(vm)));
        info.create_data_property(
            vm,
            &PropertyKey::from_utf8("messages"),
            Value::from_object(messages.upcast::<Object>()),
            None,
            None,
        )
        .must();
        promise.resolve(vm, Value::from_object(info));
        Ok(())
    }
}

/// The dictionary GPUShaderModuleDescriptor of WebGPU/GPUShaderModule.idl.
#[derive(Clone)]
#[allow(dead_code)]
pub(crate) struct GPUShaderModuleDescriptor {
    pub(crate) code: Utf16String,
}
