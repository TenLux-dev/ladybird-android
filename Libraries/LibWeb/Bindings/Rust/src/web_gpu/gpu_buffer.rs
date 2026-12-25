//! GPUBuffer, https://gpuweb.github.io/gpuweb/#gpubuffer-interface (I3: createBuffer/writeBuffer;
//! I4: mapAsync/getMappedRange/unmap — the bytes are read back from the compositor's wgpu device
//! through a shared-memory mailbox, synchronously inside mapAsync, then exposed as an ArrayBuffer).

use core::cell::{Cell, RefCell};

use ak::Utf16String;
use libjs_rust::api::{ArrayBuffer, ArrayBufferShared, Gc, Trace};

use crate::bindings::interface::Wrappable;
use crate::bindings::world::{BrandedCallContext, StoredPromise};
use crate::bindings::{Exception, WebIdlResult};
use crate::web_gpu::{buffer_readback, hex_encode, push_command};

#[derive(Trace)]
pub(crate) struct GPUBuffer {
    id: u32,
    size: u64,
    usage: u64,
    #[gc(untraced)]
    mapped: RefCell<Option<Vec<u8>>>,
    #[gc(untraced)]
    mapped_offset: Cell<u64>,
    // I6: mappedAtCreation — the buffer is mapped (zeroed) right after createBuffer; the ArrayBuffer
    // returned by getMappedRange() is kept so unmap() can upload the script's writes to the VM.
    #[gc(untraced)]
    mapped_at_creation: Cell<bool>,
    // A2: mapAsync(GPUMapMode.WRITE) — the ArrayBuffer from getMappedRange() is writable and its
    // bytes are uploaded to the VM with the existing writebuffer command on unmap().
    #[gc(untraced)]
    mapped_write: Cell<bool>,
    #[gc(untraced)]
    mapped_array: RefCell<Option<Gc<ArrayBuffer>>>,
}

impl Wrappable for GPUBuffer {}

impl GPUBuffer {
    pub(crate) fn create(id: u32, size: u64, usage: u64, mapped_at_creation: bool) -> Self {
        Self {
            id,
            size,
            usage,
            mapped: RefCell::new(if mapped_at_creation { Some(vec![0u8; size as usize]) } else { None }),
            mapped_offset: Cell::new(0),
            mapped_at_creation: Cell::new(mapped_at_creation),
            mapped_write: Cell::new(false),
            mapped_array: RefCell::new(None),
        }
    }

    pub(crate) fn id(&self) -> u32 {
        self.id
    }

    // A3 prod: raw GPUBufferUsage bits (kind→usage validation in createBindGroup).
    pub(crate) fn usage_bits(&self) -> u64 {
        self.usage
    }

    pub(crate) fn size(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<u64> {
        Ok(self.size)
    }

    pub(crate) fn usage(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<u64> {
        Ok(self.usage)
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpubuffer-mapasync
    // I4: GPUMapMode.READ (1) — the bytes are read back from the compositor VM synchronously
    //     (mapbuffer command + shared-memory mailbox), then the promise resolves.
    // A2: GPUMapMode.WRITE (2) — the buffer is mapped for writing; getMappedRange() returns a
    //     writable ArrayBuffer and unmap() uploads the script's bytes to the VM buffer with the
    //     existing writebuffer command. The VM-side wgpu buffer is then updated before any later
    //     copyBufferToBuffer / draw (the uploaded bytes are visible to READ mapAsync and GPU copies).
    pub(crate) fn map_async(
        &self,
        cx: &BrandedCallContext<'_>,
        promise: StoredPromise,
        mode: u32,
        offset: u64,
        size: Option<u64>,
    ) -> WebIdlResult<()> {
        // GPUMapMode flags: READ = 1, WRITE = 2. Exactly one of them must be set.
        if mode == 0 || (mode & !3) != 0 || mode == 3 {
            promise.reject_with_exception(
                cx.vm(),
                Exception::Dom(
                    "NotSupportedError",
                    Utf16String::from_ascii(b"mapAsync: mode must be GPUMapMode.READ or GPUMapMode.WRITE"),
                ),
            );
            return Ok(());
        }
        if offset > self.size {
            promise.reject_with_exception(
                cx.vm(),
                Exception::Dom(
                    "OperationError",
                    Utf16String::from_ascii(b"mapAsync: offset is out of range"),
                ),
            );
            return Ok(());
        }
        let size = size.unwrap_or(self.size - offset).min(self.size - offset);
        if mode == 2 {
            if self.mapped.borrow().is_some() {
                promise.reject_with_exception(
                    cx.vm(),
                    Exception::Dom(
                        "OperationError",
                        Utf16String::from_ascii(b"mapAsync: the buffer is already mapped"),
                    ),
                );
                return Ok(());
            }
            *self.mapped.borrow_mut() = Some(vec![0u8; size as usize]);
            self.mapped_offset.set(offset);
            self.mapped_write.set(true);
            self.mapped_at_creation.set(false);
            *self.mapped_array.borrow_mut() = None;
            promise.resolve(cx.vm(), crate::bindings::world::Value::UNDEFINED);
            return Ok(());
        }
        match buffer_readback(self.id, offset, size) {
            Ok(bytes) => {
                *self.mapped.borrow_mut() = Some(bytes);
                self.mapped_offset.set(offset);
                promise.resolve(cx.vm(), crate::bindings::world::Value::UNDEFINED);
            }
            Err(reason) => {
                let message = format!("mapAsync: readback failed: {}", reason);
                promise.reject_with_exception(
                    cx.vm(),
                    Exception::Dom("OperationError", Utf16String::from_ascii(message.as_bytes())),
                );
            }
        }
        Ok(())
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpubuffer-getmappedrange
    // I4: offset/size are relative to the mapped range; returns a copy as an ArrayBuffer.
    pub(crate) fn get_mapped_range(
        &self,
        cx: &BrandedCallContext<'_>,
        offset: u64,
        size: Option<u64>,
    ) -> WebIdlResult<Gc<ArrayBuffer>> {
        let mapped = self.mapped.borrow();
        let Some(data) = mapped.as_ref() else {
            return Err(Exception::Dom(
                "InvalidStateError",
                Utf16String::from_ascii(b"getMappedRange: the buffer is not mapped"),
            ));
        };
        let start = offset as usize;
        let end = match size {
            Some(size) => start.saturating_add(size as usize),
            None => data.len(),
        };
        if start > data.len() || end > data.len() || start > end {
            return Err(Exception::Dom(
                "OperationError",
                Utf16String::from_ascii(b"getMappedRange: range is outside the mapped range"),
            ));
        }
        // I6 (mappedAtCreation) / A2 (mapAsync WRITE): the first full-range getMappedRange returns one
        // ArrayBuffer kept on the buffer; repeated full-range calls return the same object so script
        // sees its own writes and unmap() can upload them.
        if let Some(existing) = self.mapped_array.borrow().as_ref() {
            if start == 0 && end == existing.byte_length() {
                return Ok(existing.clone());
            }
        }
        let array = ArrayBuffer::create_from_bytes(cx.vm(), cx.realm(), &data[start..end], ArrayBufferShared::No);
        if start == 0 && end == data.len() {
            *self.mapped_array.borrow_mut() = Some(array.clone());
        }
        Ok(array)
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpubuffer-unmap
    // I6: for a mappedAtCreation buffer the script's writes (the kept ArrayBuffer) are uploaded to the
    // compositor VM's wgpu buffer; for a READ-mapped buffer the readback copy is just released.
    pub(crate) fn unmap(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<()> {
        let array = self.mapped_array.borrow_mut().take();
        // A2: a WRITE-mapped buffer may only carry MAP_WRITE|COPY_SRC (no COPY_DST), so queue.write_buffer
        // would be rejected by wgpu; upload through the VM's mapwrite command (real wgpu write mapping).
        // mappedAtCreation buffers (I6) keep using writebuffer as before.
        let is_mapwrite = self.mapped_write.get();
        let is_upload = self.mapped_at_creation.get() || is_mapwrite;
        if is_upload {
            if let Some(array) = array {
                let bytes = array.copy_all_to_byte_buffer();
                if !bytes.is_empty() {
                    let command = if is_mapwrite { "mapwrite" } else { "writebuffer" };
                    push_command(&format!(
                        "{} {} {} {}\n",
                        command,
                        self.id,
                        self.mapped_offset.get(),
                        hex_encode(&bytes)
                    ));
                }
            }
        }
        self.mapped.borrow_mut().take();
        self.mapped_write.set(false);
        Ok(())
    }

    // https://gpuweb.github.io/gpuweb/#dom-gpubuffer-destroy (I5: releases the wgpu buffer in the VM)
    pub(crate) fn destroy(&self, _: &BrandedCallContext<'_>) -> WebIdlResult<()> {
        self.mapped.borrow_mut().take();
        self.mapped_array.borrow_mut().take();
        crate::web_gpu::push_command(&format!("destroybuffer {}\n", self.id));
        Ok(())
    }
}

/// The dictionary GPUBufferDescriptor of WebGPU/GPUBuffer.idl.
#[derive(Clone)]
#[allow(dead_code)]
pub(crate) struct GPUBufferDescriptor {
    pub(crate) label: Option<Utf16String>,
    pub(crate) size: u64,
    pub(crate) usage: u64,
    pub(crate) mapped_at_creation: bool,
}
