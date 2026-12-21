/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

// DVFS-175: экспериментальные рычаги планировщика для Android-сервисов (Compositor/WebContent).
// Всё выключено, пока в files/ нет соответствующих флаг-файлов; в обычной сборке ничего не делает.
//
//   files/dvfs-affinity.flag — строки "<роль> <маска hex>", напр. "comp-main c0" (CPU6+CPU7, big-кластер)
//                              роли: wc-main, comp-main, comp-vsync
//   files/dvfs-nice.flag     — строки "<роль> <nice>", напр. "comp-main -4"
//   files/dvfs-hint.flag     — строки "<роль> <цель_нс> [interval|work]" — PerformanceHintManager-сессия
//                              (ADPF) для потока роли; interval — отчёт = интервал между кадрами,
//                              work — длительность работы над кадром
//   files/frame-rate.flag    — число Гц, переопределяет частоту, запрашиваемую ANativeWindow_setFrameRate

#pragma once

#include <AK/Format.h>
#include <dlfcn.h>
#include <errno.h>
#include <sched.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/resource.h>
#include <sys/syscall.h>
#include <time.h>
#include <unistd.h>

namespace DvfsTuning {

inline char const* flag_dir()
{
    return "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/";
}

inline bool read_flag_file(char const* name, char* out, size_t capacity)
{
    char path[512];
    snprintf(path, sizeof(path), "%s%s", flag_dir(), name);
    FILE* file = fopen(path, "re");
    if (!file)
        return false;
    size_t size = fread(out, 1, capacity - 1, file);
    fclose(file);
    out[size] = '\0';
    return true;
}

// Перебирает строки флага в поисках строки, начинающейся с "<role> ". Возвращает указатель на остаток строки.
inline char const* find_role_line(char const* buffer, char const* role)
{
    size_t role_length = strlen(role);
    char const* line = buffer;
    while (line && *line) {
        char const* end = strchr(line, '\n');
        size_t length = end ? static_cast<size_t>(end - line) : strlen(line);
        while (length > 0 && (line[length - 1] == '\r' || line[length - 1] == ' ' || line[length - 1] == '\t'))
            --length;
        if (length > role_length && strncmp(line, role, role_length) == 0 && (line[role_length] == ' ' || line[role_length] == '\t')) {
            char const* value = line + role_length;
            while (*value == ' ' || *value == '\t')
                ++value;
            return value;
        }
        line = end ? end + 1 : nullptr;
    }
    return nullptr;
}

// ---------------------------------------------------------------------------------------------------------
// PerformanceHintManager (ADPF). NDK-заголовок объявляет APerformanceHint_* только с API 33, но libandroid.so
// этой Android 12 (API 31) их экспортирует, поэтому берём функции через dlsym и не привязываемся к miniSdk.
// ---------------------------------------------------------------------------------------------------------

inline int64_t now_nanoseconds()
{
    timespec ts {};
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return static_cast<int64_t>(ts.tv_sec) * 1'000'000'000LL + ts.tv_nsec;
}

struct HintSlot {
    char const* role { nullptr };
    void* session { nullptr };
    int64_t target_nanoseconds { 0 };
    int64_t last_report_nanoseconds { 0 };
    int64_t work_start_nanoseconds { 0 };
    bool interval_mode { true };
    uint64_t reports { 0 };
    uint64_t over_budget { 0 };
    int64_t worst_nanoseconds { 0 };
    int64_t sum_nanoseconds { 0 };
};

inline HintSlot s_hint_slots[4];

inline HintSlot* find_hint_slot(char const* role)
{
    for (auto& slot : s_hint_slots) {
        if (slot.role && strcmp(slot.role, role) == 0)
            return &slot;
    }
    return nullptr;
}

inline void hint_start(char const* role)
{
    char buffer[1024];
    if (!read_flag_file("dvfs-hint.flag", buffer, sizeof(buffer)))
        return;
    char const* value = find_role_line(buffer, role);
    if (!value)
        return;

    long long target = 8'333'333;
    char mode[16] = "interval";
    sscanf(value, "%lld %15s", &target, mode);

    void* lib = dlopen("libandroid.so", RTLD_NOW | RTLD_LOCAL);
    while (lib) {
        using GetManagerFn = void* (*)();
        using CreateSessionFn = void* (*)(void*, int32_t const*, size_t, int64_t);
        auto get_manager = reinterpret_cast<GetManagerFn>(dlsym(lib, "APerformanceHint_getManager"));
        auto create_session = reinterpret_cast<CreateSessionFn>(dlsym(lib, "APerformanceHint_createSession"));
        if (!get_manager || !create_session) {
            warnln("DVFS-HINT: role={} символов APerformanceHint нет в libandroid.so", role);
            break;
        }
        void* manager = get_manager();
        if (!manager) {
            warnln("DVFS-HINT: role={} getManager вернул null (сервис не готов)", role);
            break;
        }
        int32_t tid = static_cast<int32_t>(syscall(SYS_gettid));
        void* session = create_session(manager, &tid, 1, static_cast<int64_t>(target));
        warnln("DVFS-HINT: role={} tid={} target_ns={} mode={} manager={} session={}", role, tid, target, mode, manager, session);
        if (!session)
            break;
        for (auto& slot : s_hint_slots) {
            if (!slot.role) {
                slot.role = role;
                slot.session = session;
                slot.target_nanoseconds = target;
                slot.interval_mode = strcmp(mode, "work") != 0;
                break;
            }
        }
        break;
    }
}

inline void hint_begin(char const* role)
{
    if (auto* slot = find_hint_slot(role))
        slot->work_start_nanoseconds = now_nanoseconds();
}

inline void hint_report(char const* role)
{
    auto* slot = find_hint_slot(role);
    if (!slot || !slot->session)
        return;
    auto now = now_nanoseconds();
    int64_t actual;
    if (slot->interval_mode)
        actual = slot->last_report_nanoseconds ? now - slot->last_report_nanoseconds : now - slot->work_start_nanoseconds;
    else
        actual = now - slot->work_start_nanoseconds;
    slot->last_report_nanoseconds = now;
    slot->reports += 1;
    slot->sum_nanoseconds += actual;
    if (actual > slot->target_nanoseconds)
        slot->over_budget += 1;
    if (actual > slot->worst_nanoseconds)
        slot->worst_nanoseconds = actual;

    using ReportFn = int (*)(void*, int64_t);
    static ReportFn report_function = nullptr;
    if (!report_function) {
        void* lib = dlopen("libandroid.so", RTLD_NOW | RTLD_LOCAL);
        if (lib)
            report_function = reinterpret_cast<ReportFn>(dlsym(lib, "APerformanceHint_reportActualWorkDuration"));
    }
    int result = report_function ? report_function(slot->session, actual) : -999;
    if (slot->reports % 120 == 0 || result != 0) {
        if (slot->reports % 120 == 0)
            warnln("DVFS-HINT: role={} n={} avg_us={} worst_us={} over_budget={} target_us={} last_report_result={}", role, slot->reports, slot->sum_nanoseconds / slot->reports / 1000, slot->worst_nanoseconds / 1000, slot->over_budget, slot->target_nanoseconds / 1000, result);
        slot->worst_nanoseconds = 0;
        slot->sum_nanoseconds = 0;
    }
}

inline bool set_role_affinity(char const* role, unsigned long mask, char const* source)
{
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int cpu = 0; cpu < 8; ++cpu) {
        if (mask & (1ul << cpu))
            CPU_SET(cpu, &set);
    }
    errno = 0;
    int result = sched_setaffinity(0, sizeof(set), &set);
    int saved_errno = errno;
    char mask_text[24];
    snprintf(mask_text, sizeof(mask_text), "%lx", mask);
    warnln("DVFS-AFFINITY: role={} tid={} mask=0x{} result={} errno={} source={}", role, static_cast<long>(syscall(SYS_gettid)), mask_text, result, saved_errno, source);
    return result == 0;
}

// Топология: big-ядра = cpu_capacity >= 75% от максимума. Если ёмкости недоступны или все одинаковые — 0.
inline unsigned long detect_big_cores_mask(int* big_count_out, int* cpu_count_out, int* highest_big_cpu_out, int* lowest_big_cpu_out)
{
    int capacities[64] = {};
    bool present[64] = {};
    int max_capacity = 0;
    int count = 0;
    for (int cpu = 0; cpu < 64; ++cpu) {
        char path[128];
        snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%d/cpu_capacity", cpu);
        FILE* file = fopen(path, "re");
        if (!file)
            continue;
        int capacity = 0;
        int matched = fscanf(file, "%d", &capacity);
        fclose(file);
        if (matched != 1 || capacity <= 0)
            continue;
        present[cpu] = true;
        capacities[cpu] = capacity;
        ++count;
        if (capacity > max_capacity)
            max_capacity = capacity;
    }
    if (count < 2 || max_capacity <= 0)
        return 0;
    unsigned long mask = 0;
    int big_count = 0;
    int lowest = -1;
    int highest = -1;
    for (int cpu = 0; cpu < 64; ++cpu) {
        if (!present[cpu])
            continue;
        if (capacities[cpu] * 4 >= max_capacity * 3) {
            mask |= 1ul << cpu;
            ++big_count;
            if (lowest < 0)
                lowest = cpu;
            highest = cpu;
        }
    }
    if (big_count < 2 || big_count == count)
        return 0;
    if (big_count_out)
        *big_count_out = big_count;
    if (cpu_count_out)
        *cpu_count_out = count;
    if (highest_big_cpu_out)
        *highest_big_cpu_out = highest;
    if (lowest_big_cpu_out)
        *lowest_big_cpu_out = lowest;
    return mask;
}

// Вызывается в начале жизни потока своей роли. Читает флаги и применяет affinity/nice/hint к вызывающему потоку.
// Affinity по умолчанию (без файлов-флагов): frame-критичные потоки раскидываются по big-ядрам — wc-main на самое
// производительное, comp-main и comp-vsync на другое big-ядро (на G96 это cpu7 и cpu6). Отключается файлом
// files/dvfs-affinity-off.flag; явный files/dvfs-affinity.flag со строками "<роль> <маска hex>" имеет приоритет.
inline void apply_thread_role(char const* role)
{
    char buffer[1024];

    bool affinity_from_flag = false;
    if (read_flag_file("dvfs-affinity.flag", buffer, sizeof(buffer))) {
        if (char const* value = find_role_line(buffer, role)) {
            unsigned long mask = strtoul(value, nullptr, 16);
            set_role_affinity(role, mask, "flag");
            affinity_from_flag = true;
        }
    }
    if (!affinity_from_flag) {
        char ignore[8];
        if (!read_flag_file("dvfs-affinity-off.flag", ignore, sizeof(ignore))) {
            int big_count = 0;
            int cpu_count = 0;
            int highest_big = -1;
            int lowest_big = -1;
            unsigned long big_mask = detect_big_cores_mask(&big_count, &cpu_count, &highest_big, &lowest_big);
            if (big_mask) {
                int cpu = -1;
                if (strcmp(role, "wc-main") == 0)
                    cpu = highest_big;
                else if (strcmp(role, "comp-main") == 0 || strcmp(role, "comp-vsync") == 0)
                    cpu = lowest_big;
                if (cpu >= 0)
                    set_role_affinity(role, 1ul << cpu, "default-topology");
            }
        }
    }

    if (read_flag_file("dvfs-nice.flag", buffer, sizeof(buffer))) {
        if (char const* value = find_role_line(buffer, role)) {
            int nice_value = static_cast<int>(strtol(value, nullptr, 10));
            errno = 0;
            int result = setpriority(PRIO_PROCESS, 0, nice_value);
            int saved_errno = errno;
            int actual = getpriority(PRIO_PROCESS, 0);
            warnln("DVFS-NICE: role={} tid={} requested={} result={} errno={} actual_nice={}", role, static_cast<long>(syscall(SYS_gettid)), nice_value, result, saved_errno, actual);
        }
    }

    hint_start(role);
}

// Переопределение частоты окна из files/frame-rate.flag. Возвращает значение > 0, если флаг задан.
inline float frame_rate_override()
{
    char buffer[64];
    if (!read_flag_file("frame-rate.flag", buffer, sizeof(buffer)))
        return 0.0f;
    float rate = static_cast<float>(atof(buffer));
    if (!(rate >= 30.0f && rate <= 240.0f))
        return 0.0f;
    return rate;
}


// ---------------------------------------------------------------------------------------------------------
// Диагностика стоимости кадра (включается files/perf-stats.flag): перцентили времени тика композитора
// (вызов Rust-ядра из vsync-callback) и стадий PaintingSurface::flush.
// ---------------------------------------------------------------------------------------------------------

inline bool diag_enabled()
{
    static int enabled = -1;
    if (enabled < 0)
        enabled = access("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/perf-stats.flag", F_OK) == 0 ? 1 : 0;
    return enabled == 1;
}

inline long long diag_percentile(long long* values, int count, double fraction)
{
    long long copy[240];
    if (count > 240)
        count = 240;
    for (int i = 0; i < count; ++i)
        copy[i] = values[i];
    for (int i = 1; i < count; ++i) {
        long long value = copy[i];
        int j = i - 1;
        while (j >= 0 && copy[j] > value) {
            copy[j + 1] = copy[j];
            --j;
        }
        copy[j + 1] = value;
    }
    int index = static_cast<int>(fraction * (count - 1) + 0.5);
    if (index < 0)
        index = 0;
    if (index >= count)
        index = count - 1;
    return copy[index];
}

inline void diag_tick(long long microseconds)
{
    if (!diag_enabled())
        return;
    static long long values[240];
    static int count = 0;
    values[count++] = microseconds;
    if (count < 120)
        return;
    warnln("DVFS-DIAG tick(comp-main, весь Rust compositor_core_vsync): n={} p50={}мкс p95={}мкс max={}мкс", count,
        diag_percentile(values, count, 0.50), diag_percentile(values, count, 0.95), diag_percentile(values, count, 1.0));
    count = 0;
}

inline void diag_flush(long long total, long long acquire, long long snapshot, long long draw, long long present)
{
    if (!diag_enabled())
        return;
    static long long totals[240];
    static long long acquires[240];
    static long long snapshots[240];
    static long long draws[240];
    static long long presents[240];
    static int count = 0;
    totals[count] = total;
    acquires[count] = acquire;
    snapshots[count] = snapshot;
    draws[count] = draw;
    presents[count] = present;
    ++count;
    if (count < 120)
        return;
    warnln("DVFS-DIAG flush(comp-main): n={} total p50={} p95={}мкс; acquire p50={}; snapshot p50={}; drawImage p50={}; present+flush p50={}",
        count, diag_percentile(totals, count, 0.50), diag_percentile(totals, count, 0.95),
        diag_percentile(acquires, count, 0.50), diag_percentile(snapshots, count, 0.50), diag_percentile(draws, count, 0.50), diag_percentile(presents, count, 0.50));
    count = 0;
}

}
