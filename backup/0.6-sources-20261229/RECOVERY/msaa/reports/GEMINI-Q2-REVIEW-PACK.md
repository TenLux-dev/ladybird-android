# Gemini review pack — Q2 S1: frameless-lite sort comparator (Limes / Ladybird LibJS)

**Что это:** независимое ревью прототипа оптимизации `Array.prototype.sort` в Limes (Android-браузер на Ladybird, LibJS Rust VM). Нужен свежий взгляд: корректность, память/GC, JIT/интерпретатор, исключения, реентерабельность, достаточность гейтов. Замеры можно принимать как есть (они сняты на устройстве); фокус — на коде и рисках до merge.

**Ветка:** `feat/059-q2-frameless` @ `a31cf434b2761d206915fa...` (от release 0.5.9 `88d40078ff45`), файл `Libraries/LibJS/Rust/src/runtime/abstract_operations.rs` (+142/−12), плюс build.gradle/AndroidManifest (debuggable+profileable для тест-сборки).
**Флаг:** `q2-frameless.flag` (default OFF; читается один раз на процесс; OFF → прежний путь байт-в-байт).
**APK для тестов:** `Limes-059-q2-frameless.apk` (vc57 / 0.5.9-q2-frameless).

## Что сделано (S1, «frameless-lite»)
- В `SortComparator::new` при включённом флаге и наличии `direct` выделяется **один кадр на всю сортировку** (`stack.allocate(registers, constants, args)`), один `function`/`env`; хранится в `SortComparator`; `Drop` освобождает.
- `FramelessComparator::run` на каждый вызов компаратора: восстанавливает «свежие» поля кадра (`frame_initialized=false`, `program_counter`, ...), кладёт 2 аргумента, делает push, вызывает **тот же `run_executable`** (JIT-entry / интерпретаторный fallback / throw — без изменений), затем pop.
- НЕ сделано (следующий S1+): убрать сам `run_executable`/`return`, inline compare/merge; это отдельный шаг.

## Замеры (Moto G60s, один APK, OFF/ON по флагу, 3 сета × 5)
- sort1 (r22-classic3): OFF медиана **3344 мс** → ON **3055 мс = −8.6%**; trimmed mean −6.8%; все ON-сеты ниже всех OFF; sort2 −5.3%.
- simpleperf: frame-entry **30.52% → 20.09%**; `prepare_for_ordinary_call` 11.1% исчез; compare 21.51→27.21% (сброс кадра inlined); net CPU −~9%.
- Гейты Moto: r22-sort-test 63/63 OFF и ON; 13 стр 744/0 (crash 0); stress 25/25; x500 106.2→105.1; FATAL/ANR 0.
- **НЕ прогонялось:** полный Test262 JIT (~53k тестов; обязательный гейт до merge) и принудительная гонка JIT-discard. Ревью кода до merge не было.

## Что нужно от ревьюера
Пройди дифф и контекст ниже и ответь по пунктам:
1. **Безопасность переиспользования кадра.** Какие поля `ExecutionContext` реально должны сбрасываться перед каждым вызовом? Что ещё, кроме перечисленного в `FramelessComparator::run`, может «протечь» между вызовами (PC, saved_ip, this_value, callee, env, arguments, register file, stack pointer, frame_initialized, exception state, ...)? Есть ли поля, которые нельзя просто сбрасывать?
2. **GC/Trace.** `SortComparator` (и `FramelessComparator`) живёт на стеке/в Rust-структуре; все ли `Gc`-указатели в кадре видны GC? Нужен ли `Trace`/рут для `SortComparator`/кадра (функция, env, code block)? Может ли GC во время компаратора собрать/переместить что-то, на что кадр ссылается? Как ведёт себя `Drop` при панике/раннем выходе?
3. **Throw/exception path.** Если компаратор бросает (или внутри `run_executable` Err): корректно ли снимается кадр, нет ли double-pop, восстанавливается ли стек, что с pending exception, можно ли после throw продолжить (не должно, но проверь инварианты)?
4. **JIT ↔ интерпретатор.** `run_executable` может уйти в `js_interpreter`, если JIT-код сброшен. Достаточно ли сброса `frame_initialized=false`/PC? Что если JIT-код сброшен *между* вызовами (discard JIT)? Меняется ли `executable`/`code` в кадре? Нужно ли перепроверять/переустанавливать указатели?
5. **Реентерабельность/рекурсия.** Компаратор может вызвать `sort()` снова, мутировать массив, бросить, вызвать GC, вложенно использовать `SortComparator`. Нет ли пересечения `interpreter_stack` (аллокация одного кадра на сортировку vs вложенные вызовы)? Что с `this`/arguments/closure?
6. **Какие функции попадают в `direct`/`FramelessComparator`?** Bound-функции, proxy, native comparefn, функции с rest/default/arguments, `%TypedArray%.prototype.sort` — всё ли корректно? Где отбор `direct` (вне диффа) и не ломает ли переиспользование его предпосылки?
7. **Тесты до merge.** Достаточно ли Test262 full + discard-JIT гонки? Какие ещё тесты/ассерты/санитайзеры (Miri/asan/ub) ты бы добавил? Какие конкретные Test262-подмножества/спеки наиболее рискованны?
8. **Вердикт:** merge-worthy после Test262 или нужны правки до? Дай список blocking/high/medium с указанием функции/строки и конкретным фиксом.

Пожалуйста, будь прямым и конкретным: если видишь дыру — назови поле/строку/сценарий; если всё ок — так и скажи, но перечисли, чего не хватает для уверенности. Можно отвечать по-русски или по-английски.

---
## Полный дифф (abstract_operations.rs)
```diff
diff --git a/Libraries/LibJS/Rust/src/runtime/abstract_operations.rs b/Libraries/LibJS/Rust/src/runtime/abstract_operations.rs
index 4c2ced657c4c..a28b54a0e290 100644
--- a/Libraries/LibJS/Rust/src/runtime/abstract_operations.rs
+++ b/Libraries/LibJS/Rust/src/runtime/abstract_operations.rs
@@ -26,7 +26,7 @@ use crate::interpreter::run::should_dump_bytecode;
 use crate::interpreter::runtime_functions::unimplemented_runtime_function;
 use crate::interpreter::vm::{CompilationType, EvalMode, Vm};
 use crate::layout::cell::Gc;
-use crate::layout::execution_context::ScriptOrModule;
+use crate::layout::execution_context::{ExecutionContext, ScriptOrModule};
 use crate::layout::function_object::{EcmascriptFunctionObject, FunctionObject, RawNativeFunction};
 use crate::layout::value::Value;
 use crate::runtime::accessor::Accessor;
@@ -246,6 +246,9 @@ pub(crate) struct SortComparator {
     vm: *const Vm,
     comparefn: Gc<FunctionObject>,
     direct: Option<DirectComparator>,
+    /// Q2 S1 prototype (flag `q2-frameless.flag`, default OFF): a frame allocated and set up once for the sort,
+    /// reset and reused per comparator call (see `FramelessComparator`). None -> the per-call allocate path above.
+    frameless: Option<FramelessComparator>,
 }
 
 struct DirectComparator {
@@ -267,7 +270,12 @@ impl SortComparator {
                 let info = callee.frame_info_for_executable(&executable, 2);
                 DirectComparator { function, callee, executable, info }
             });
-        Self { vm: core::ptr::from_ref(vm), comparefn, direct }
+        let frameless = if q2_frameless_enabled() {
+            direct.as_ref().and_then(|direct| FramelessComparator::new(vm, &direct.callee, &direct.executable, direct.info))
+        } else {
+            None
+        };
+        Self { vm: core::ptr::from_ref(vm), comparefn, direct, frameless }
     }
 
     /// `CompareArrayElements` with a comparator: `Call(comparefn, undefined, « x, y »)` and its number, NaN as +0.
@@ -288,13 +296,17 @@ impl SortComparator {
         }
         let value = match &self.direct {
             Some(direct) => {
-                let arguments = [x, y];
-                with_callee_context(vm, &direct.function, &arguments, direct.info, |context| {
-                    direct.callee.prepare_for_ordinary_call(vm, context, None);
-                    let result = vm.run_executable(NonNull::from(context), direct.executable, 0);
-                    vm.pop_execution_context();
-                    result.map_err(Throw::new)
-                })?
+                if let Some(frameless) = &self.frameless {
+                    frameless.run(vm, x, y)?
+                } else {
+                    let arguments = [x, y];
+                    with_callee_context(vm, &direct.function, &arguments, direct.info, |context| {
+                        direct.callee.prepare_for_ordinary_call(vm, context, None);
+                        let result = vm.run_executable(NonNull::from(context), direct.executable, 0);
+                        vm.pop_execution_context();
+                        result.map_err(Throw::new)
+                    })?
+                }
             }
             None => call_function_object(vm, self.comparefn, Value::UNDEFINED, &[x, y])?,
         };
@@ -306,7 +318,117 @@ impl SortComparator {
     }
 }
 
-// 7.3.15 Construct ( F [ , argumentsList [ , newTarget ] ] ), https://tc39.es/ecma262/#sec-construct
+/// Q2 S1 prototype flag `q2-frameless.flag` (default OFF): reuse one frame for all comparator calls of a sort.
+/// Read once per process.
+fn q2_frameless_enabled() -> bool {
+    static ENABLED: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
+    *ENABLED.get_or_init(|| {
+        let paths = [
+            "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/q2-frameless.flag",
+            "/sdcard/Download/q2-frameless.flag",
+        ];
+        paths.iter().any(|path| std::fs::exists(path).unwrap_or(false))
+    })
+}
+
+/// Q2 S1 prototype: the frame of the direct comparator, allocated once per sort and reused for every call.
+///
+/// A fresh frame is otherwise allocated (and initialized) per call by `with_callee_context`, set up by
+/// `prepare_for_ordinary_call`, entered via `run_executable` and freed when the call returns. Here the parts that are
+/// the same for every call of one sort (the slot layout, the function, its closure environment) are done once, and a
+/// call only restores the fields a fresh frame has, fills the two arguments, pushes the execution context and runs
+/// the executable — the same `run_executable` as before, so JIT entry, interpreter fallback, exceptions and discarded
+/// code all keep their existing contract. The frame is freed by `SortComparator`'s `Drop`.
+struct FramelessComparator {
+    stack_mark: *mut u8,
+    context: NonNull<ExecutionContext>,
+    executable: Gc<Executable>,
+    lexical_environment: Option<Gc<Environment>>,
+}
+
+/// Writes a marker file the first time a frameless comparator frame is made (so an A/B run can confirm the flag
+/// was read and the path taken).
+fn q2_frameless_log_once() {
+    use std::sync::atomic::{AtomicBool, Ordering};
+    static LOGGED: AtomicBool = AtomicBool::new(false);
+    if !LOGGED.swap(true, Ordering::Relaxed) {
+        let _ = std::fs::OpenOptions::new()
+            .append(true)
+            .create(true)
+            .open("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/q2-frameless-active.log")
+            .and_then(|mut file| {
+                use std::io::Write;
+                writeln!(file, "frameless-comparator frame created")
+            });
+    }
+}
+
+impl FramelessComparator {
+    fn new(
+        vm: &Vm,
+        callee: &Gc<EcmascriptFunctionObject>,
+        executable: &Gc<Executable>,
+        info: StackFrameInfo,
+    ) -> Option<Self> {
+        q2_frameless_log_once();
+        let stack = vm.interpreter_stack();
+        let stack_mark = stack.top.get();
+        let context = stack.allocate(info.registers_and_locals_count, info.constant_count, info.argument_count)?;
+        // SAFETY: the frame was just allocated and is not freed until this value is dropped.
+        let context_ref = unsafe { context.as_ref() };
+        context_ref.function.set(Some(callee.as_function_object_gc()));
+        let lexical_environment = callee.environment();
+        context_ref.lexical_environment.set(lexical_environment);
+        Some(Self { stack_mark, context, executable: *executable, lexical_environment })
+    }
+
+    #[inline]
+    fn run(&self, vm: &Vm, x: Value, y: Value) -> ThrowCompletionOr<Value> {
+        // SAFETY: the frame lives in the interpreter stack until the sort's comparator is dropped.
+        let context_ref = unsafe { self.context.as_ref() };
+        // Restore what a fresh frame has (see ExecutionContext::initialize_at) that a previous call may have changed.
+        // The JIT code's lazy frame initialization re-initializes the registers/locals because frame_initialized is
+        // false here, as it is on a fresh frame.
+        context_ref.frame_initialized.set(false);
+        context_ref.program_counter.set(0);
+        context_ref.new_target.set(Value::UNDEFINED);
+        context_ref.this_value.set(Value::EMPTY);
+        context_ref.lexical_environment.set(self.lexical_environment);
+        context_ref.variable_environment_in_frame.set(None);
+        context_ref.private_environment_in_frame.set(None);
+        context_ref.returns_to_native_caller.set(false);
+        context_ref.runs_jit_code.set(false);
+        context_ref.yield_continuation.set(ExecutionContext::NO_YIELD_CONTINUATION);
+        context_ref.yield_is_await.set(false);
+        context_ref.yield_value_is_iterator_result.set(false);
+        for slot in context_ref.slots().iter().take(libjs_abi::register::RESERVED_REGISTER_COUNT as usize) {
+            slot.set(Value::EMPTY);
+        }
+        let arguments = context_ref.arguments();
+        arguments[0].set(x);
+        arguments[1].set(y);
+        for slot in &arguments[2..] {
+            slot.set(Value::UNDEFINED);
+        }
+        context_ref.passed_argument_count.set(2);
+        vm.push_execution_context_in_realm(self.context, context_ref.realm());
+        let result = vm.run_executable(self.context, self.executable, 0);
+        vm.pop_execution_context();
+        result.map_err(Throw::new)
+    }
+}
+
+impl Drop for SortComparator {
+    fn drop(&mut self) {
+        if let Some(frameless) = &self.frameless {
+            // SAFETY: the comparator is used inside the sort that created it, while the VM is alive.
+            let vm = unsafe { &*self.vm };
+            vm.interpreter_stack().deallocate(frameless.stack_mark);
+        }
+    }
+}
+
+// 7.3.15 Construct ( F [ , newTarget ] ), https://tc39.es/ecma262/#sec-construct
 pub fn construct(
     vm: &Vm,
     function: Gc<FunctionObject>,

```

---
## Контекст: `SortComparator` / `FramelessComparator` (строки ~235–470 в ветке `feat/059-q2-frameless`)
```rust
        let Some(internal_call) = function.internal_call_method() else {
            unimplemented_runtime_function(&format!("[[Call]] of a {}", function.class().name), 0);
        };
        internal_call(&function, vm, context, this_value)
    })
}

/// A comparator that `Array.prototype.sort` and `%TypedArray%.prototype.sort` call many times: an ordinary function
/// that needs neither a new environment nor a `this` binding runs in a frame whose size the sort found once, with no
/// per-call downcast, size computation or closure through the general call path.
pub(crate) struct SortComparator {
    vm: *const Vm,
    comparefn: Gc<FunctionObject>,
    direct: Option<DirectComparator>,
    /// Q2 S1 prototype (flag `q2-frameless.flag`, default OFF): a frame allocated and set up once for the sort,
    /// reset and reused per comparator call (see `FramelessComparator`). None -> the per-call allocate path above.
    frameless: Option<FramelessComparator>,
}

struct DirectComparator {
    function: Gc<Object>,
    callee: Gc<EcmascriptFunctionObject>,
    executable: Gc<Executable>,
    info: StackFrameInfo,
}

impl SortComparator {
    /// `vm` must outlive the comparator; sort holds both for the duration of the sort.
    pub(crate) fn new(vm: &Vm, comparefn: Gc<FunctionObject>) -> Self {
        let function = function_object_as_object(comparefn);
        let direct = function
            .downcast::<EcmascriptFunctionObject>()
            .filter(|callee| callee.can_inline_call() && !callee.function_environment_needed() && !callee.uses_this())
            .map(|callee| {
                let executable = callee.inline_call_executable();
                let info = callee.frame_info_for_executable(&executable, 2);
                DirectComparator { function, callee, executable, info }
            });
        let frameless = if q2_frameless_enabled() {
            direct.as_ref().and_then(|direct| FramelessComparator::new(vm, &direct.callee, &direct.executable, direct.info))
        } else {
            None
        };
        Self { vm: core::ptr::from_ref(vm), comparefn, direct, frameless }
    }

    /// `CompareArrayElements` with a comparator: `Call(comparefn, undefined, « x, y »)` and its number, NaN as +0.
    #[inline]
    pub(crate) fn compare(&self, x: Value, y: Value) -> ThrowCompletionOr<f64> {
        // SAFETY: the comparator is used inside the sort that created it, while the VM is alive.
        let vm = unsafe { &*self.vm };
        // 1. If x and y are both undefined, return +0.
        if x.is_undefined() && y.is_undefined() {
            return Ok(0.0);
        }
        // 2. If x is undefined, return 1. 3. If y is undefined, return -1.
        if x.is_undefined() {
            return Ok(1.0);
        }
        if y.is_undefined() {
            return Ok(-1.0);
        }
        let value = match &self.direct {
            Some(direct) => {
                if let Some(frameless) = &self.frameless {
                    frameless.run(vm, x, y)?
                } else {
                    let arguments = [x, y];
                    with_callee_context(vm, &direct.function, &arguments, direct.info, |context| {
                        direct.callee.prepare_for_ordinary_call(vm, context, None);
                        let result = vm.run_executable(NonNull::from(context), direct.executable, 0);
                        vm.pop_execution_context();
                        result.map_err(Throw::new)
                    })?
                }
            }
            None => call_function_object(vm, self.comparefn, Value::UNDEFINED, &[x, y])?,
        };
        let value_number = value.to_number(vm)?;
        if value_number.is_nan() {
            return Ok(0.0);
        }
        Ok(value_number.as_f64())
    }
}

/// Q2 S1 prototype flag `q2-frameless.flag` (default OFF): reuse one frame for all comparator calls of a sort.
/// Read once per process.
fn q2_frameless_enabled() -> bool {
    static ENABLED: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *ENABLED.get_or_init(|| {
        let paths = [
            "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/q2-frameless.flag",
            "/sdcard/Download/q2-frameless.flag",
        ];
        paths.iter().any(|path| std::fs::exists(path).unwrap_or(false))
    })
}

/// Q2 S1 prototype: the frame of the direct comparator, allocated once per sort and reused for every call.
///
/// A fresh frame is otherwise allocated (and initialized) per call by `with_callee_context`, set up by
/// `prepare_for_ordinary_call`, entered via `run_executable` and freed when the call returns. Here the parts that are
/// the same for every call of one sort (the slot layout, the function, its closure environment) are done once, and a
/// call only restores the fields a fresh frame has, fills the two arguments, pushes the execution context and runs
/// the executable — the same `run_executable` as before, so JIT entry, interpreter fallback, exceptions and discarded
/// code all keep their existing contract. The frame is freed by `SortComparator`'s `Drop`.
struct FramelessComparator {
    stack_mark: *mut u8,
    context: NonNull<ExecutionContext>,
    executable: Gc<Executable>,
    lexical_environment: Option<Gc<Environment>>,
}

/// Writes a marker file the first time a frameless comparator frame is made (so an A/B run can confirm the flag
/// was read and the path taken).
fn q2_frameless_log_once() {
    use std::sync::atomic::{AtomicBool, Ordering};
    static LOGGED: AtomicBool = AtomicBool::new(false);
    if !LOGGED.swap(true, Ordering::Relaxed) {
        let _ = std::fs::OpenOptions::new()
            .append(true)
            .create(true)
            .open("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/q2-frameless-active.log")
            .and_then(|mut file| {
                use std::io::Write;
                writeln!(file, "frameless-comparator frame created")
            });
    }
}

impl FramelessComparator {
    fn new(
        vm: &Vm,
        callee: &Gc<EcmascriptFunctionObject>,
        executable: &Gc<Executable>,
        info: StackFrameInfo,
    ) -> Option<Self> {
        q2_frameless_log_once();
        let stack = vm.interpreter_stack();
        let stack_mark = stack.top.get();
        let context = stack.allocate(info.registers_and_locals_count, info.constant_count, info.argument_count)?;
        // SAFETY: the frame was just allocated and is not freed until this value is dropped.
        let context_ref = unsafe { context.as_ref() };
        context_ref.function.set(Some(callee.as_function_object_gc()));
        let lexical_environment = callee.environment();
        context_ref.lexical_environment.set(lexical_environment);
        Some(Self { stack_mark, context, executable: *executable, lexical_environment })
    }

    #[inline]
    fn run(&self, vm: &Vm, x: Value, y: Value) -> ThrowCompletionOr<Value> {
        // SAFETY: the frame lives in the interpreter stack until the sort's comparator is dropped.
        let context_ref = unsafe { self.context.as_ref() };
        // Restore what a fresh frame has (see ExecutionContext::initialize_at) that a previous call may have changed.
        // The JIT code's lazy frame initialization re-initializes the registers/locals because frame_initialized is
        // false here, as it is on a fresh frame.
        context_ref.frame_initialized.set(false);
        context_ref.program_counter.set(0);
        context_ref.new_target.set(Value::UNDEFINED);
        context_ref.this_value.set(Value::EMPTY);
        context_ref.lexical_environment.set(self.lexical_environment);
        context_ref.variable_environment_in_frame.set(None);
        context_ref.private_environment_in_frame.set(None);
        context_ref.returns_to_native_caller.set(false);
        context_ref.runs_jit_code.set(false);
        context_ref.yield_continuation.set(ExecutionContext::NO_YIELD_CONTINUATION);
        context_ref.yield_is_await.set(false);
        context_ref.yield_value_is_iterator_result.set(false);
        for slot in context_ref.slots().iter().take(libjs_abi::register::RESERVED_REGISTER_COUNT as usize) {
            slot.set(Value::EMPTY);
        }
        let arguments = context_ref.arguments();
        arguments[0].set(x);
        arguments[1].set(y);
        for slot in &arguments[2..] {
            slot.set(Value::UNDEFINED);
        }
        context_ref.passed_argument_count.set(2);
        vm.push_execution_context_in_realm(self.context, context_ref.realm());
        let result = vm.run_executable(self.context, self.executable, 0);
        vm.pop_execution_context();
        result.map_err(Throw::new)
    }
}

impl Drop for SortComparator {
    fn drop(&mut self) {
        if let Some(frameless) = &self.frameless {
            // SAFETY: the comparator is used inside the sort that created it, while the VM is alive.
            let vm = unsafe { &*self.vm };
            vm.interpreter_stack().deallocate(frameless.stack_mark);
        }
    }
}

// 7.3.15 Construct ( F [ , newTarget ] ), https://tc39.es/ecma262/#sec-construct
pub fn construct(
    vm: &Vm,
    function: Gc<FunctionObject>,
    arguments_list: &[Value],
    new_target: Option<Gc<FunctionObject>>,
) -> ThrowCompletionOr<Gc<Object>> {
    // 1. If newTarget is not present, set newTarget to F.
    let new_target = new_target.unwrap_or(function);

    // 2. If argumentsList is not present, set argumentsList to a new empty List.

    // 3. Return ? F.[[Construct]](argumentsList, newTarget).
    let function = function_object_as_object(function);
    let Some(internal_construct) = function.internal_construct_method() else {
        unimplemented_runtime_function(&format!("[[Construct]] of a {}", function.class().name), 0);
    };
    let info = frame_info_for_call(vm, &function, arguments_list)?;
    with_callee_context(vm, &function, arguments_list, info, |callee_context| {
        internal_construct(&function, vm, callee_context, new_target)
    })
}

// 7.3.19 LengthOfArrayLike ( obj ), https://tc39.es/ecma262/#sec-lengthofarraylike
pub fn length_of_array_like(vm: &Vm, object: &Object) -> ThrowCompletionOr<u64> {
    // OPTIMIZATION: For Array objects with a magical "length" property, it should always reflect the size of indexed property storage.
    if object.has_magical_length_property() {
        return Ok(u64::from(object.indexed_array_like_size()));
    }

    // 1. Return ℝ(? ToLength(? Get(obj, "length"))).
    object
        .get_with_cache(
            vm,
            &vm.names.length,
            vm.static_property_lookup_cache(StaticPropertyLookupCacheSite::LengthOfArrayLike),
        )?
        .to_length(vm)
}


```
