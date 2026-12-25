/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

// 188 «Песочница на виду»: реализация общей статистики нарушений (см. SandboxStats.h).
// Никаких AK-аллокаций в горячем пути: запись отказа идёт из обработчика SIGSYS.

#include <LibSandbox/SandboxStats.h>
#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/prctl.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

namespace Sandbox::Stats {

namespace {

char s_file_path[600];
Header* s_header { nullptr };
Slot* s_slot { nullptr };
uint32_t s_pid { 0 };

uint64_t now_realtime_ns()
{
    struct timespec now {};
    if (clock_gettime(CLOCK_REALTIME, &now) != 0)
        return 0;
    return static_cast<uint64_t>(now.tv_sec) * 1000000000ull + static_cast<uint64_t>(now.tv_nsec);
}

void copy_truncated(char* destination, size_t size, char const* source)
{
    if (size == 0)
        return;
    size_t length = 0;
    if (source) {
        while (length + 1 < size && source[length] != 0)
            ++length;
        for (size_t i = 0; i < length; ++i)
            destination[i] = source[i];
    }
    destination[length] = 0;
}

bool is_process_alive(uint32_t pid)
{
    if (pid == 0)
        return false;
    if (kill(static_cast<pid_t>(pid), 0) == 0)
        return true;
    return errno != ESRCH;
}

// Имя слота: суффикс после ':' в /proc/self/cmdline ("tech.tenlux.ladybird:WebContent1" -> "WebContent1").
// Читаем до установки seccomp; fallback — comm процесса.
void read_process_label(char* destination, size_t size)
{
    destination[0] = 0;
    int fd = open("/proc/self/cmdline", O_RDONLY | O_CLOEXEC);
    if (fd >= 0) {
        char buffer[256];
        ssize_t count = read(fd, buffer, sizeof(buffer) - 1);
        close(fd);
        if (count > 0) {
            buffer[count] = 0;
            char const* name = buffer;
            if (char const* colon = strrchr(buffer, ':'); colon && colon[1] != 0)
                name = colon + 1;
            if (char const* slash = strrchr(name, '/'); slash && slash[1] != 0)
                name = slash + 1;
            copy_truncated(destination, size, name);
        }
    }
    if (destination[0] == 0) {
        char comm[16] = {};
        if (prctl(PR_GET_NAME, comm, 0ul, 0ul, 0ul) == 0)
            copy_truncated(destination, size, comm);
    }
    if (destination[0] == 0)
        copy_truncated(destination, size, "unknown");
}

bool ensure_mapped()
{
    if (s_header)
        return true;
    if (s_file_path[0] == 0)
        return false;

    int fd = open(s_file_path, O_RDWR | O_CREAT | O_CLOEXEC, 0600);
    if (fd < 0)
        return false;

    struct stat status {};
    if (fstat(fd, &status) != 0) {
        close(fd);
        return false;
    }
    if (status.st_size < static_cast<off_t>(file_size)) {
        if (ftruncate(fd, static_cast<off_t>(file_size)) != 0) {
            close(fd);
            return false;
        }
    }

    void* mapping = mmap(nullptr, file_size, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
    close(fd);
    if (mapping == MAP_FAILED)
        return false;

    auto* header = static_cast<Header*>(mapping);
    if (__atomic_load_n(&header->magic, __ATOMIC_ACQUIRE) != magic) {
        header->version = version;
        header->slot_count = slot_count;
        header->ring_size = ring_size;
        header->reserved0 = 0;
        header->reserved1 = 0;
        __atomic_store_n(&header->magic, magic, __ATOMIC_RELEASE);
    }
    if (__atomic_load_n(&header->version, __ATOMIC_RELAXED) != version
        || __atomic_load_n(&header->slot_count, __ATOMIC_RELAXED) != slot_count
        || __atomic_load_n(&header->ring_size, __ATOMIC_RELAXED) != ring_size) {
        // Несовместимый формат (другая версия уже пишет в этот файл) — не трогаем.
        munmap(mapping, file_size);
        return false;
    }

    s_pid = static_cast<uint32_t>(getpid());
    s_header = header;
    return true;
}

// Слоты лежат сразу за заголовком (Header не содержит их в себе, чтобы sizeof(Header) остался 32).
Slot* slots_begin(Header* header)
{
    return reinterpret_cast<Slot*>(reinterpret_cast<char*>(header) + sizeof(Header));
}

void reset_slot(Slot& slot, Profile profile, State state)
{
    // owner_pid не трогаем: он уже наш (CAS). Остальное обнуляем, включая счётчики и ring.
    memset(reinterpret_cast<char*>(&slot) + offsetof(Slot, state), 0, sizeof(Slot) - offsetof(Slot, state));
    slot.start_time_ns = now_realtime_ns();
    slot.profile = static_cast<uint32_t>(profile);
    read_process_label(slot.label, sizeof(slot.label));
    // state публикуем последним (release): кто увидел Installing, увидит и остальные поля.
    __atomic_store_n(&slot.state, static_cast<uint32_t>(state), __ATOMIC_RELEASE);
}

// Захват слота (вызывается до установки seccomp, поэтому kill(2) здесь ещё можно).
// Сначала занимаем свободный слот (owner_pid == 0). Слоты умерших процессов НЕ трогаем, пока есть свободные:
// так счётчики и ring завершившегося процесса (например, фатальный отказ WebContent с _exit(159)) остаются
// видны на экране «Песочница на виду». Когда свободных слотов нет, переиспользуем самый старый слот мёртвого
// процесса: сперва без нарушений, затем уже с нарушениями (история из последних slot_count процессов).
Slot* claim_slot(Header* header)
{
    Slot* slots = slots_begin(header);
    for (int attempt = 0; attempt < 8; ++attempt) {
        for (uint32_t index = 0; index < slot_count; ++index) {
            Slot& slot = slots[index];
            uint32_t owner = __atomic_load_n(&slot.owner_pid, __ATOMIC_ACQUIRE);
            if (owner == s_pid)
                return &slot;
            if (owner != 0)
                continue;
            uint32_t expected = 0;
            if (__atomic_compare_exchange_n(&slot.owner_pid, &expected, s_pid, false, __ATOMIC_ACQ_REL, __ATOMIC_ACQUIRE))
                return &slot;
        }

        Slot* oldest_clean_dead = nullptr;
        Slot* oldest_dirty_dead = nullptr;
        for (uint32_t index = 0; index < slot_count; ++index) {
            Slot& slot = slots[index];
            uint32_t owner = __atomic_load_n(&slot.owner_pid, __ATOMIC_ACQUIRE);
            if (owner == 0 || owner == s_pid || is_process_alive(owner))
                continue;
            uint64_t started = __atomic_load_n(&slot.start_time_ns, __ATOMIC_RELAXED);
            if (__atomic_load_n(&slot.total_refusals, __ATOMIC_RELAXED) == 0) {
                if (!oldest_clean_dead || started < oldest_clean_dead->start_time_ns)
                    oldest_clean_dead = &slot;
            } else if (!oldest_dirty_dead || started < oldest_dirty_dead->start_time_ns) {
                oldest_dirty_dead = &slot;
            }
        }
        Slot* candidate = oldest_clean_dead ? oldest_clean_dead : oldest_dirty_dead;
        if (!candidate)
            return nullptr;
        uint32_t expected = __atomic_load_n(&candidate->owner_pid, __ATOMIC_RELAXED);
        if (expected == 0 || expected == s_pid || is_process_alive(expected))
            continue;
        if (__atomic_compare_exchange_n(&candidate->owner_pid, &expected, s_pid, false, __ATOMIC_ACQ_REL, __ATOMIC_ACQUIRE))
            return candidate;
    }
    return nullptr;
}

void append_ring(Slot& slot, Kind kind, uint32_t syscall_nr, uint32_t error, char const* syscall_name)
{
    uint32_t ticket = __atomic_fetch_add(&slot.ring_head, 1, __ATOMIC_RELAXED);
    Entry& entry = slot.ring[ticket % ring_size];
    uint64_t sequence = __atomic_load_n(&entry.seq, __ATOMIC_RELAXED);
    // seqlock: нечётный seq — идёт запись. store с release упорядочивает поля до записи seq.
    __atomic_store_n(&entry.seq, sequence + 1, __ATOMIC_RELEASE);
    entry.timestamp_ns = now_realtime_ns();
    entry.syscall_nr = syscall_nr;
    entry.error = error;
    entry.pid = s_pid;
    entry.kind = static_cast<uint32_t>(kind);
    copy_truncated(entry.syscall_name, sizeof(entry.syscall_name), syscall_name);
    entry.reserved = 0;
    __atomic_store_n(&entry.seq, sequence + 2, __ATOMIC_RELEASE);
}

}

void set_directory(StringView directory)
{
    s_file_path[0] = 0;
    if (directory.is_empty())
        return;
    char buffer[560];
    size_t length = directory.length();
    if (length == 0 || length >= sizeof(buffer))
        return;
    memcpy(buffer, directory.characters_without_null_termination(), length);
    buffer[length] = 0;
    while (length > 1 && buffer[length - 1] == '/')
        buffer[--length] = 0;
    int written = snprintf(s_file_path, sizeof(s_file_path), "%s/sandbox-stats.bin", buffer);
    if (written < 0 || static_cast<size_t>(written) >= sizeof(s_file_path))
        s_file_path[0] = 0;
}

bool begin_install(Profile profile)
{
    if (s_slot) {
        set_state(State::Installing);
        return true;
    }
    if (!ensure_mapped())
        return false;
    Slot* slot = claim_slot(s_header);
    if (!slot) {
        munmap(s_header, file_size);
        s_header = nullptr;
        return false;
    }
    reset_slot(*slot, profile, State::Installing);
    __atomic_store_n(&s_slot, slot, __ATOMIC_RELEASE);
    return true;
}

void set_state(State state)
{
    Slot* slot = __atomic_load_n(&s_slot, __ATOMIC_ACQUIRE);
    if (!slot)
        return;
    __atomic_store_n(&slot->state, static_cast<uint32_t>(state), __ATOMIC_RELEASE);
}

void record_disabled(Profile profile)
{
    begin_install(profile);
    set_state(State::DisabledByFlag);
}

bool counting_enabled()
{
    auto const* value = getenv("LADYBIRD_SANDBOX_COUNT");
    return value && *value && strcmp(value, "0") != 0;
}

bool is_attached()
{
    return __atomic_load_n(&s_slot, __ATOMIC_ACQUIRE) != nullptr;
}

void clear_stale_slots()
{
    if (s_file_path[0] == 0)
        return;
    int fd = open(s_file_path, O_RDWR | O_CLOEXEC);
    if (fd < 0)
        return;
    struct stat status {};
    if (fstat(fd, &status) != 0 || status.st_size < static_cast<off_t>(file_size)) {
        close(fd);
        return;
    }
    void* mapping = mmap(nullptr, file_size, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
    close(fd);
    if (mapping == MAP_FAILED)
        return;
    auto* header = static_cast<Header*>(mapping);
    if (__atomic_load_n(&header->magic, __ATOMIC_ACQUIRE) == magic
        && __atomic_load_n(&header->version, __ATOMIC_RELAXED) == version
        && __atomic_load_n(&header->slot_count, __ATOMIC_RELAXED) == slot_count) {
        Slot* slots = slots_begin(header);
        uint32_t self = static_cast<uint32_t>(getpid());
        for (uint32_t index = 0; index < slot_count; ++index) {
            Slot& slot = slots[index];
            uint32_t owner = __atomic_load_n(&slot.owner_pid, __ATOMIC_ACQUIRE);
            if (owner == 0 || owner == self || is_process_alive(owner))
                continue;
            // Слот умершего процесса прошлой сессии: помечаем свободным (state читается первым, см. Kotlin).
            __atomic_store_n(&slot.state, static_cast<uint32_t>(State::Empty), __ATOMIC_RELAXED);
            __atomic_store_n(&slot.owner_pid, 0u, __ATOMIC_RELEASE);
        }
    }
    munmap(mapping, file_size);
}

void record_fatal(uint32_t syscall_nr, char const* syscall_name)
{
    Slot* slot = __atomic_load_n(&s_slot, __ATOMIC_ACQUIRE);
    if (!slot)
        return;
    __atomic_fetch_add(&slot->total_refusals, 1, __ATOMIC_RELAXED);
    __atomic_fetch_add(&slot->fatal_violations, 1, __ATOMIC_RELAXED);
    append_ring(*slot, Kind::Fatal, syscall_nr, 0, syscall_name);
}

void record_refusal(uint32_t syscall_nr, char const* syscall_name, uint32_t error)
{
    Slot* slot = __atomic_load_n(&s_slot, __ATOMIC_ACQUIRE);
    if (!slot)
        return;
    __atomic_fetch_add(&slot->total_refusals, 1, __ATOMIC_RELAXED);
    // EACCES в фильтрах песочницы отдаёт только W^X-правило (mmap/mprotect/pkey_mprotect);
    // остальные отказы allowlist/deny-list — EPERM/EAFNOSUPPORT/ENOSYS/ENOENT/ESOCKTNOSUPPORT.
    bool const is_wx = error == EACCES;
    if (is_wx)
        __atomic_fetch_add(&slot->wx_refusals, 1, __ATOMIC_RELAXED);
    else
        __atomic_fetch_add(&slot->deny_refusals, 1, __ATOMIC_RELAXED);
    append_ring(*slot, is_wx ? Kind::WritableExecutable : Kind::PolicyDenied, syscall_nr, error, syscall_name);
}

}
