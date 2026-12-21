/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

// 188 «Песочница на виду»: общая для всех процессов приложения статистика нарушений seccomp.
//
// Один небольшой файл sandbox-stats.bin во внутреннем filesDir приложения открывается и
// отображается MAP_SHARED в каждом sandbox-процессе ДО установки фильтра. Дальше каждый отказ
// пишется только атомарными операциями и обычными записями в уже смапленную память — это
// async-signal-safe (обработчик SIGSYS — фатальный отказ — не делает ни одного системного вызова
// кроме clock_gettime из vDSO) и переживает _exit(159): ядро само сбросит грязные страницы.
//
// Раскладка памяти фиксирована и продублирована в SandboxActivity.kt (SandboxStatsReader):
//   Header (32 байта) + slot_count * Slot (2128 байт).
// Менять поля/размеры можно только вместе с константами в Kotlin и с поднятием version.

#pragma once

#include <AK/StringView.h>
#include <stddef.h>
#include <stdint.h>

namespace Sandbox::Stats {

inline constexpr uint64_t magic = 0x4C42535354415431ull; // "LBSSTAT1"
inline constexpr uint32_t version = 1;
inline constexpr uint32_t slot_count = 24;
inline constexpr uint32_t ring_size = 32;
inline constexpr uint32_t label_size = 24;
inline constexpr uint32_t syscall_name_size = 24;

enum class Profile : uint32_t {
    None = 0,
    WebContentAllowlist = 1, // SeccompPolicy allowlist WebContent (RendererSandboxAndroid)
    WxFilter = 2,            // install_wx_filter: Compositor и helper-сервисы
};

enum class State : uint32_t {
    Empty = 0,
    Installing = 1,
    Active = 2,
    DisabledByFlag = 3,
    Failed = 4,
};

enum class Kind : uint32_t {
    Fatal = 0,              // default-deny TRAP -> SIGSYS -> handle_sandbox_violation -> _exit(159)
    WritableExecutable = 1, // W^X: EACCES на mmap/mprotect/pkey_mprotect
    PolicyDenied = 2,       // остальные ERRNO-отказы (EPERM, EAFNOSUPPORT, ENOSYS, ...)
};

struct Entry {
    uint64_t seq; // seqlock: нечётное — идёт запись, чётное — запись завершена
    uint64_t timestamp_ns; // CLOCK_REALTIME, нс
    uint32_t syscall_nr;
    uint32_t error; // errno для отказа; 0 для фатального
    uint32_t pid;   // реальный OS pid
    uint32_t kind;  // Kind
    char syscall_name[syscall_name_size];
    uint64_t reserved;
};

struct Slot {
    uint32_t owner_pid; // 0 — слот свободен
    uint32_t state;     // State
    uint32_t profile;   // Profile
    uint32_t ring_head; // монотонный счётчик записей в ring (atomic fetch_add)
    uint64_t start_time_ns; // CLOCK_REALTIME, когда слот захвачен
    uint64_t total_refusals;
    uint64_t fatal_violations;
    uint64_t wx_refusals;
    uint64_t deny_refusals;
    char label[label_size]; // "WebContent1", "Compositor", ...
    Entry ring[ring_size];
};

struct Header {
    uint64_t magic;
    uint32_t version;
    uint32_t slot_count;
    uint32_t ring_size;
    uint32_t reserved0;
    uint64_t reserved1;
};

static_assert(sizeof(Entry) == 64);
static_assert(sizeof(Slot) == 2128);
static_assert(sizeof(Header) == 32);
inline constexpr size_t file_size = sizeof(Header) + slot_count * sizeof(Slot);

// Запоминает каталог, где лежит sandbox-stats.bin (внутренний filesDir из Kotlin).
// Вызывать до первого begin_install()/record_disabled(); без вызова статистика выключена.
void set_directory(StringView directory);

// Открывает/мапит файл (один раз на процесс), захватывает слот и ставит состояние Installing.
// Вызывать ДО установки seccomp-фильтра. false — статистика недоступна (не настроена/ошибка).
bool begin_install(Profile);

// Меняет состояние слота этого процесса (Active / Failed / DisabledByFlag).
void set_state(State);

// begin_install(profile) + set_state(DisabledByFlag): фильтр выключен off-флагом.
void record_disabled(Profile);

// Включён ли подсчёт errno-отказов (LADYBIRD_SANDBOX_COUNT=1, ставится из files/sandbox-count.flag).
bool counting_enabled();

// Приаттачен ли этот процесс к файлу статистики (для самотеста/диагностики).
bool is_attached();

// Очистка слотов умерших процессов в файле (вызывает UI-процесс при старте приложения, до запуска сервисов):
// каждая сессия браузера начинает счётчики с нуля, но внутри сессии слот завершившегося процесса остаётся
// видимым (важно для фатальных отказов с _exit(159)). Живые слоты не трогает.
void clear_stale_slots();

// --- Только из обработчика SIGSYS: атомики + записи в смапленную память, без syscalls/аллокаций. ---
void record_fatal(uint32_t syscall_nr, char const* syscall_name);
void record_refusal(uint32_t syscall_nr, char const* syscall_name, uint32_t error);

}
