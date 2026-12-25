/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

//! GC::PrimitiveStorage through LibGC's C interface: byte buffers inside the one cage of the process, which the
//! interpreter addresses as offsets from the cage base. Like the heap, it belongs to the thread that runs the VM, so
//! its storage never leaves that thread.

use core::marker::PhantomData;
use core::num::NonZeroU64;
use std::sync::OnceLock;

use libgc_api::capi::{
    self, GC_PRIMITIVE_STORAGE_INVALID_OFFSET, GC_PRIMITIVE_STORAGE_NULL_HANDLE, GCPrimitiveStorageHandle,
    GCPrimitiveStorageLayout,
};

/// GC::PrimitiveStorage::invalid_offset, the offset of storage that does not exist.
pub const INVALID_OFFSET: usize = GC_PRIMITIVE_STORAGE_INVALID_OFFSET;

/// What PrimitiveStorage reports when the cage or the system cannot provide the memory.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct OutOfMemory;

/// GC::PrimitiveStorage::ZeroFillNewBytes.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum ZeroFillNewBytes {
    No,
    Yes,
}

impl ZeroFillNewBytes {
    fn as_bool(self) -> bool {
        self == Self::Yes
    }
}

/// gc_primitive_storage_cage_base(), the address the interpreter adds the cached offsets of typed arrays to. LibGC
/// reserves the cage on the first call, which the VM makes when it is created.
pub fn cage_base() -> usize {
    static CAGE_BASE: OnceLock<usize> = OnceLock::new();
    // NB: The function reserves the cage once and then returns its address.
    *CAGE_BASE.get_or_init(|| capi::gc_primitive_storage_cage_base())
}

fn address_in_cage(offset: usize) -> *mut u8 {
    core::ptr::with_exposed_provenance_mut(cage_base() + offset)
}

/// Storage that the runtime allocated and frees when this is dropped. LibGC only ever changes the offset, the size
/// and the capacity of storage when its owner asks it to, and then reports them, so they are kept here with the
/// address of the first byte, where data blocks read them without calling into LibGC. Like the heap, the storage
/// belongs to the thread that runs the VM.
pub struct OwnedPrimitiveStorage {
    handle: NonZeroU64,
    layout: GCPrimitiveStorageLayout,
    data: *mut u8,
}

const LAYOUT_OF_NO_STORAGE: GCPrimitiveStorageLayout = GCPrimitiveStorageLayout {
    offset: INVALID_OFFSET,
    size: 0,
    capacity: 0,
};

impl OwnedPrimitiveStorage {
    fn from_creation(
        created: bool,
        handle: GCPrimitiveStorageHandle,
        layout: GCPrimitiveStorageLayout,
    ) -> Result<Self, OutOfMemory> {
        if !created {
            assert!(handle == GC_PRIMITIVE_STORAGE_NULL_HANDLE);
            return Err(OutOfMemory);
        }
        let mut storage = Self {
            handle: NonZeroU64::new(handle).expect("created storage has a handle"),
            layout: LAYOUT_OF_NO_STORAGE,
            data: core::ptr::null_mut(),
        };
        storage.set_layout(layout);
        Ok(storage)
    }

    fn set_layout(&mut self, layout: GCPrimitiveStorageLayout) {
        assert!(
            layout.offset != INVALID_OFFSET,
            "LibGC reports the layout of storage it created"
        );
        self.layout = layout;
        self.data = address_in_cage(layout.offset);
    }

    /// PrimitiveStorage::try_allocate(): `size` bytes, which small sizes share pages with other storage for.
    pub fn allocate(size: usize, zero_fill_new_bytes: ZeroFillNewBytes) -> Result<Self, OutOfMemory> {
        let mut handle = GC_PRIMITIVE_STORAGE_NULL_HANDLE;
        let mut layout = LAYOUT_OF_NO_STORAGE;
        // SAFETY: The handle and the layout are valid places for the results.
        let created = unsafe {
            capi::gc_primitive_storage_allocate(size, zero_fill_new_bytes.as_bool(), &raw mut handle, &raw mut layout)
        };
        Self::from_creation(created, handle, layout)
    }

    /// PrimitiveStorage::try_reserve(): `size` bytes in a reservation of `capacity` bytes of its own, which the
    /// storage can grow into without moving.
    pub fn reserve(size: usize, capacity: usize, zero_fill_new_bytes: ZeroFillNewBytes) -> Result<Self, OutOfMemory> {
        let mut handle = GC_PRIMITIVE_STORAGE_NULL_HANDLE;
        let mut layout = LAYOUT_OF_NO_STORAGE;
        // SAFETY: The handle and the layout are valid places for the results.
        let created = unsafe {
            capi::gc_primitive_storage_reserve(
                size,
                capacity,
                zero_fill_new_bytes.as_bool(),
                0,
                &raw mut handle,
                &raw mut layout,
            )
        };
        Self::from_creation(created, handle, layout)
    }

    pub fn handle(&self) -> GCPrimitiveStorageHandle {
        self.handle.get()
    }

    #[inline]
    pub fn offset(&self) -> usize {
        self.layout.offset
    }

    #[inline]
    pub fn size(&self) -> usize {
        self.layout.size
    }

    #[inline]
    pub fn capacity(&self) -> usize {
        self.layout.capacity
    }

    #[inline]
    pub fn data(&self) -> *mut u8 {
        self.data
    }

    /// PrimitiveStorage::try_resize(): changes the size, which moves the bytes to new storage only when it exceeds
    /// the capacity. Fails without changing anything.
    pub fn resize(&mut self, new_size: usize, zero_fill_new_bytes: ZeroFillNewBytes) -> Result<(), OutOfMemory> {
        let arena = arena_chunk_of(self.handle.get());
        if !arena.is_null() {
            let old_size = self.layout.size;
            if new_size <= self.layout.capacity {
                if zero_fill_new_bytes.as_bool() && new_size > old_size {
                    // SAFETY: новые байты в пределах capacity слота арены.
                    unsafe { core::ptr::write_bytes(self.data.add(old_size), 0, new_size - old_size) };
                }
                self.layout.size = new_size;
                return Ok(());
            }
            // Рост за пределы слота: переезжаем в обычное PrimitiveStorage-хранилище (старый слот вернётся в чанк).
            let fresh = Self::allocate(new_size, ZeroFillNewBytes::No)?;
            // SAFETY: old_size <= new_size <= capacity fresh.
            unsafe { core::ptr::copy_nonoverlapping(self.data, fresh.data, old_size) };
            if zero_fill_new_bytes.as_bool() && new_size > old_size {
                unsafe { core::ptr::write_bytes(fresh.data.add(old_size), 0, new_size - old_size) };
            }
            *self = fresh;
            return Ok(());
        }
        let mut layout = self.layout;
        // SAFETY: The handle names storage that self owns, and the layout is a valid place for the result.
        let resized = unsafe {
            capi::gc_primitive_storage_resize(
                self.handle.get(),
                new_size,
                zero_fill_new_bytes.as_bool(),
                &raw mut layout,
            )
        };
        if !resized {
            return Err(OutOfMemory);
        }
        self.set_layout(layout);
        Ok(())
    }

    /// PrimitiveStorage::try_reserve(handle, capacity): grows the capacity to at least `new_capacity`, in a
    /// reservation of its own. Fails without changing anything.
    pub fn reserve_capacity(&mut self, new_capacity: usize) -> Result<(), OutOfMemory> {
        let arena = arena_chunk_of(self.handle.get());
        if !arena.is_null() {
            let old_size = self.layout.size;
            let fresh = Self::reserve(old_size, new_capacity, ZeroFillNewBytes::No)?;
            // SAFETY: old_size байт лежат и в старом слоте, и в новом хранилище.
            unsafe { core::ptr::copy_nonoverlapping(self.data, fresh.data, old_size) };
            *self = fresh;
            return Ok(());
        }
        let mut layout = self.layout;
        // SAFETY: The handle names storage that self owns, and the layout is a valid place for the result.
        let reserved =
            unsafe { capi::gc_primitive_storage_reserve_capacity(self.handle.get(), new_capacity, &raw mut layout) };
        if !reserved {
            return Err(OutOfMemory);
        }
        self.set_layout(layout);
        Ok(())
    }
}

/// js-nursery.flag / js-nursery-off.flag: bump-арена для данных мелких фиксированных ArrayBuffer'ов (файлы в files/
/// приложения; читаются один раз на процесс). OFF default — прежний PrimitiveStorage-путь.
pub fn js_nursery_enabled() -> bool {
    static ENABLED: OnceLock<bool> = OnceLock::new();
    *ENABLED.get_or_init(|| {
        const DIRECTORY: &str = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files";
        !std::path::Path::new(&format!("{DIRECTORY}/js-nursery-off.flag")).exists()
            && (std::path::Path::new(&format!("{DIRECTORY}/js-nursery.flag")).exists()
                || crate::runtime::array_buffer::JS_PROD_DEFAULTS)
    })
}

/// Максимальный размер буфера, который кладётся в арену (байты). Большие/ресайзабельные/разделяемые — как раньше.
pub const NURSERY_MAX_ALLOC_BYTES: usize = 1024;
const NURSERY_CHUNK_BYTES: usize = 1 << 20;
const NURSERY_MAX_CHUNKS: usize = 16;
/// Арена-хранилище помечается старшим битом handle; младшие биты — адрес NurseryChunk (выровнен, < 2^48).
/// Настоящие handle'ы PrimitiveStorage — generation<<32 | index (generation растёт с 1), бит 63 не выставлен.
const NURSERY_HANDLE_TAG: u64 = 0x8000_0000_0000_0000;

struct NurseryChunk {
    base_offset: usize,
    capacity: usize,
    bump: usize,
    live: usize,
    _handle: u64,
}

#[inline]
fn arena_chunk_of(handle: u64) -> *mut NurseryChunk {
    if handle & NURSERY_HANDLE_TAG != 0 {
        (handle & !NURSERY_HANDLE_TAG) as *mut NurseryChunk
    } else {
        core::ptr::null_mut()
    }
}

thread_local! {
    static NURSERY_CHUNKS: core::cell::RefCell<Vec<*mut NurseryChunk>> = const { core::cell::RefCell::new(Vec::new()) };
}

impl OwnedPrimitiveStorage {
    /// js-nursery.flag: буфер `size` байт из bump-арены внутри primitive storage cage (offset из cage_base — JIT и
    /// интерпретатор работают с ним как обычно). None — размер не подходит или арена исчерпана, тогда обычный путь.
    /// Чанк переиспользуется целиком, когда все его буферы умерли (live == 0 -> bump = 0): ни PrimitiveStorage-записи
    /// на буфер, ни C++ free на мёртвый буфер в GC-sweep.
    pub fn allocate_arena(size: usize, zero_fill_new_bytes: ZeroFillNewBytes) -> Option<Self> {
        if size == 0 || size > NURSERY_MAX_ALLOC_BYTES {
            return None;
        }
        let zero_fill = zero_fill_new_bytes.as_bool();
        let (chunk_ptr, offset) = NURSERY_CHUNKS.with(|chunks| -> Option<(*mut NurseryChunk, usize)> {
            let mut list = chunks.borrow_mut();
            let n = list.len();
            let last_has_room = n > 0 && unsafe { (*list[n - 1]).bump + size <= (*list[n - 1]).capacity };
            if !last_has_room {
                let mut reuse = None;
                for i in 0..n {
                    if unsafe { (*list[i]).live } == 0 {
                        reuse = Some(i);
                        break;
                    }
                }
                if let Some(i) = reuse {
                    if i != n - 1 {
                        list.swap(i, n - 1);
                    }
                } else {
                    if n >= NURSERY_MAX_CHUNKS {
                        return None;
                    }
                    let mut handle = GC_PRIMITIVE_STORAGE_NULL_HANDLE;
                    let mut layout = LAYOUT_OF_NO_STORAGE;
                    // SAFETY: handle и layout — валидные места для результата; чанк — отдельная большая резервация в cage.
                    let created = unsafe {
                        capi::gc_primitive_storage_reserve(
                            NURSERY_CHUNK_BYTES,
                            NURSERY_CHUNK_BYTES,
                            false,
                            0,
                            &raw mut handle,
                            &raw mut layout,
                        )
                    };
                    if !created || layout.offset == INVALID_OFFSET {
                        return None;
                    }
                    let chunk = Box::into_raw(Box::new(NurseryChunk {
                        base_offset: layout.offset,
                        capacity: NURSERY_CHUNK_BYTES,
                        bump: 0,
                        live: 0,
                        _handle: handle,
                    }));
                    list.push(chunk);
                }
            }
            let idx = list.len() - 1;
            // SAFETY: указатели в списке получены из Box::into_raw и живут до конца процесса.
            let chunk = unsafe { &mut *list[idx] };
            if chunk.live == 0 {
                chunk.bump = 0;
            }
            let offset = chunk.base_offset + chunk.bump;
            chunk.bump += size;
            chunk.live += 1;
            Some((chunk as *mut NurseryChunk, offset))
        })?;
        let data = address_in_cage(offset);
        if zero_fill {
            // SAFETY: slot внутри чанка, size байт доступны.
            unsafe { core::ptr::write_bytes(data, 0, size) };
        }
        Some(OwnedPrimitiveStorage {
            handle: NonZeroU64::new(NURSERY_HANDLE_TAG | chunk_ptr as u64).expect("nursery handle is nonzero"),
            layout: GCPrimitiveStorageLayout { offset, size, capacity: size },
            data,
        })
    }
}

/// js-cell-opt.flag / js-cell-opt-off.flag: A/B-переключатель батчинга освобождения PrimitiveStorage (файлы в
/// files/ приложения; читаются один раз на процесс). Без js-cell-opt.flag или при js-cell-opt-off.flag — исходное
/// поведение (один CAPI free на каждое хранилище). Флаг имеет смысл вместе с js-gc-opt.flag: тогда backing store
/// мёртвого ArrayBuffer освобождается в sweep-деструкторе, и индивидуальные free() были основной стоимостью sweep.
fn js_cell_opt_enabled() -> bool {
    static ENABLED: OnceLock<bool> = OnceLock::new();
    *ENABLED.get_or_init(|| {
        const DIRECTORY: &str = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files";
        !std::path::Path::new(&format!("{DIRECTORY}/js-cell-opt-off.flag")).exists()
            && std::path::Path::new(&format!("{DIRECTORY}/js-cell-opt.flag")).exists()
    })
}

/// Сколько handle'ов копить до одного вызова gc_primitive_storage_free_many (под одним mutex): 256 по умолчанию,
/// dev-флаги cell-batch16/32/64/128/512.flag (files/ приложения) переопределяют размер пачки для подбора.
fn pending_storage_free_batch() -> usize {
    static BATCH: OnceLock<usize> = OnceLock::new();
    *BATCH.get_or_init(|| {
        const DIRECTORY: &str = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files";
        for (flag, size) in [
            ("cell-batch16.flag", 16),
            ("cell-batch32.flag", 32),
            ("cell-batch64.flag", 64),
            ("cell-batch128.flag", 128),
            ("cell-batch512.flag", 512),
        ] {
            if std::path::Path::new(&format!("{DIRECTORY}/{flag}")).exists() {
                return size;
            }
        }
        256
    })
}

struct PendingStorageFrees {
    handles: std::cell::RefCell<Vec<GCPrimitiveStorageHandle>>,
}

impl PendingStorageFrees {
    fn flush(&self) {
        let mut handles = self.handles.borrow_mut();
        if handles.is_empty() {
            return;
        }
        // SAFETY: каждый handle в списке принадлежит OwnedPrimitiveStorage, который сейчас уничтожается, и записан
        //         ровно один раз; владение хранилищем не передаётся.
        unsafe { capi::gc_primitive_storage_free_many(handles.as_ptr(), handles.len()) };
        handles.clear();
    }
}

impl Drop for PendingStorageFrees {
    fn drop(&mut self) {
        self.flush();
    }
}

thread_local! {
    static PENDING_STORAGE_FREES: PendingStorageFrees = const {
        PendingStorageFrees { handles: std::cell::RefCell::new(Vec::new()) }
    };
}

impl Drop for OwnedPrimitiveStorage {
    fn drop(&mut self) {
        let arena = arena_chunk_of(self.handle.get());
        if !arena.is_null() {
            // js-nursery.flag: слот арены не освобождается поштучно; чанк переиспользуется целиком, когда live == 0.
            // SAFETY: chunk живёт в пуле потока до конца процесса (Box::into_raw, пул не освобождается).
            unsafe {
                let chunk = &mut *arena;
                if chunk.live > 0 {
                    chunk.live -= 1;
                }
                if chunk.live == 0 {
                    chunk.bump = 0;
                }
            }
            return;
        }
        if js_cell_opt_enabled() {
            // OPTIMIZATION (js-cell-opt.flag): копим handle'ы и освобождаем пачкой под одним захватом mutex (C++).
            // Хранилище уже недостижимо (ячейка ArrayBuffer мертва/отсоединена); отложенная на ≤256 штук отдача
            // слотов в аллокатор семантически эквивалентна немедленной.
            PENDING_STORAGE_FREES.with(|pending| {
                let mut handles = pending.handles.borrow_mut();
                handles.push(self.handle.get());
                if handles.len() >= pending_storage_free_batch() {
                    // SAFETY: as in PendingStorageFrees::flush.
                    unsafe { capi::gc_primitive_storage_free_many(handles.as_ptr(), handles.len()) };
                    handles.clear();
                }
            });
            return;
        }
        // SAFETY: The handle names storage that self owns and that nothing refers to any more.
        unsafe { capi::gc_primitive_storage_free(self.handle.get()) };
    }
}

/// Storage that an embedder owns and may resize or free at any time, so every query goes to LibGC, which reports a
/// handle that names no storage as having no bytes at the invalid offset.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct ForeignPrimitiveStorage {
    handle: GCPrimitiveStorageHandle,
    _owned_by_the_thread_of_the_vm: PhantomData<*mut u8>,
}

impl ForeignPrimitiveStorage {
    pub fn new(handle: GCPrimitiveStorageHandle) -> Self {
        Self {
            handle,
            _owned_by_the_thread_of_the_vm: PhantomData,
        }
    }

    pub fn handle(self) -> GCPrimitiveStorageHandle {
        self.handle
    }

    pub fn is_valid(self) -> bool {
        capi::gc_primitive_storage_is_valid(self.handle)
    }

    pub fn offset(self) -> usize {
        capi::gc_primitive_storage_offset(self.handle)
    }

    pub fn size(self) -> usize {
        capi::gc_primitive_storage_size(self.handle)
    }

    pub fn capacity(self) -> usize {
        capi::gc_primitive_storage_capacity(self.handle)
    }

    /// The first byte, or null if the handle names no storage.
    pub fn data(self) -> *mut u8 {
        match self.offset() {
            INVALID_OFFSET => core::ptr::null_mut(),
            offset => address_in_cage(offset),
        }
    }
}
