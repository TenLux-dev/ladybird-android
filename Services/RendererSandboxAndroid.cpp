/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

// Android: 0.3 sandbox, первый шаг — seccomp-фильтр для WebContent-процесса (без Landlock/file broker:
// Android-процессы пока читают ресурсы по путям). Устанавливается по умолчанию; выключается файлом
// files/sandbox-webcontent-off.flag (см. WebContentService.cpp).
// Политика — консервативное подмножество десктопной RendererSandboxLinux: сеть не нужна
// (RequestServer-транспорт приходит по IPC). GPU-драйверы (Vulkan/GLES/gralloc) работают через
// ioctl: allow_gpu_device_operations() открывает тип-поле запроса (DRM/DMA-BUF/sync + Android 0xaa).
// 188: до установки фильтра процесс занимает слот в общей статистике (LibSandbox/SandboxStats) и
// записывает фактическое состояние (Installing -> Active/Failed); отказы считает обработчик SIGSYS.

#include <AK/Error.h>
#include <AK/Format.h>
#include <LibFileSystem/FileSystem.h>
#include <LibSandbox/Sandbox.h>
#include <LibSandbox/SandboxStats.h>
#include <LibSandbox/Seccomp.h>
#include <Services/RendererSandbox.h>
#include <errno.h>
#include <sys/mman.h>
#include <sys/socket.h>
#include <sys/syscall.h>
#include <unistd.h>

namespace RendererSandbox {

namespace {

// 188: dev-самотест счётчиков нарушений. Флаги одноразовые: файл удаляется до установки фильтра, так что
// инъекцию выполнит только ближайший новый WebContent-процесс. Только dev-каталог приложения, из веба недоступно.
constexpr char const* sandbox_selftest_flag = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/sandbox-selftest.flag";
constexpr char const* sandbox_selftest_fatal_flag = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/sandbox-selftest-fatal.flag";

bool take_one_shot_flag(char const* path)
{
    if (!FileSystem::exists(StringView { path, __builtin_strlen(path) }))
        return false;
    (void)unlink(path);
    return true;
}

// Нефатальные отказы: W^X-запрос mprotect(RWX) (EACCES) и socket(AF_INET) (EAFNOSUPPORT в allowlist WebContent).
// При включённом подсчёте их ловит counted_refusal_trap, считает и возвращает errno — процесс продолжает работу.
void run_selftest_refusals()
{
    void* page = mmap(nullptr, 4096, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    if (page != MAP_FAILED) {
        errno = 0;
        long result = syscall(__NR_mprotect, page, static_cast<size_t>(4096), PROT_READ | PROT_WRITE | PROT_EXEC);
        warnln("SANDBOX-SELFTEST: mprotect(RWX) -> {} (errno {})", result, result < 0 ? errno : 0);
        (void)munmap(page, 4096);
    }
#ifdef __NR_socket
    errno = 0;
    long fd = syscall(__NR_socket, AF_INET, SOCK_STREAM, 0);
    warnln("SANDBOX-SELFTEST: socket(AF_INET) -> {} (errno {})", fd, fd < 0 ? errno : 0);
    if (fd >= 0)
        (void)close(static_cast<int>(fd));
#endif
}

// Фатальный отказ: ptrace не входит в allowlist WebContent -> SECCOMP_RET_TRAP -> SIGSYS -> счётчик fatal,
// запись в ring, warnln и _exit(159). Если фильтр вдруг не сработал — пишем предупреждение и живём дальше.
void run_selftest_fatal()
{
#ifdef __NR_ptrace
    warnln("SANDBOX-SELFTEST: вызываю запрещённый ptrace — ожидается SANDBOX VIOLATION и выход 159");
    (void)syscall(__NR_ptrace, 0 /* PTRACE_TRACEME */, 0, 0, 0);
    warnln("SANDBOX-SELFTEST: ВНИМАНИЕ: ptrace не заблокирован фильтром");
#endif
}

}

ErrorOr<void> apply_sandbox(StringView)
{
    // 188: одноразовые dev-флаги самотеста читаем до установки seccomp; подсчёт отказов имеет смысл только с ним.
    bool const selftest_refusals = Sandbox::Stats::counting_enabled() && take_one_shot_flag(sandbox_selftest_flag);
    bool const selftest_fatal = take_one_shot_flag(sandbox_selftest_fatal_flag);

    // 188: слот общей статистики нарушений — до установки seccomp (open/mmap/чтение cmdline/kill — системные вызовы).
    Sandbox::Stats::begin_install(Sandbox::Stats::Profile::WebContentAllowlist);

    auto result = [&]() -> ErrorOr<void> {
        TRY(Sandbox::install_no_new_privileges());

        Sandbox::SeccompPolicy policy;
        policy.allow_readonly_file_opens();
        policy.allow_filesystem_metadata_queries();
        policy.allow_filesystem_writes();
        policy.allow_file_descriptor_operations();
        policy.allow_ipc();
        policy.allow_socket_pairs();
        policy.allow_epoll();
        policy.allow_common_runtime();
        policy.allow_threads();
        policy.allow_signals();
        policy.allow_clocks();
        policy.allow_prctl();
        policy.allow_process_metadata();
        // Android does not build LibJS's JIT (ENABLE_JS_JIT is OFF), and its protection-key path is Linux/glibc x86-64
        // only. pkey_mprotect() could make pages writable and executable under a key, so do not allow it here; the
        // WebAssembly JIT uses the W^X mmap()/mprotect() path below.
        policy.allow_executable_memory_mappings();
        // Refuse writable+executable mappings with EACCES instead of ending the process, if a GPU driver asks for them.
        policy.refuse_writable_executable_memory_mappings();
        // Android WebContent renders with Vulkan/GLES/gralloc: the GPU driver speaks ioctl. The GPU group
        // allows the DRM/DMA-BUF/sync/udmabuf/NVIDIA type field and Android type 0xaa (0xc020aa00 seen in
        // logcat) plus the 0xc0-0xc3 families; command numbers stay the driver's responsibility.
        policy.allow_gpu_device_operations();
        TRY(policy.install());
        return {};
    }();

    if (result.is_error()) {
        Sandbox::Stats::set_state(Sandbox::Stats::State::Failed);
        return result;
    }
    Sandbox::Stats::set_state(Sandbox::Stats::State::Active);

    if (selftest_refusals)
        run_selftest_refusals();
    if (selftest_fatal)
        run_selftest_fatal();

    return {};
}

}
