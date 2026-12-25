/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#pragma once

#include <AK/ByteString.h>
#include <AK/Format.h>
#include <AK/StringView.h>
#include <LibFileSystem/FileSystem.h>
#include <LibSandbox/SandboxStats.h>
#include <LibSandbox/Seccomp.h>
#include <stdlib.h>

// Android: полноценная seccomp/Landlock-песочница для helper'ов внутри APK пока недоступна (она строится вокруг
// отдельного исполняемого файла и Landlock/file broker). Вместо неё каждый helper получает тот же простой фильтр,
// что и Compositor (Sandbox::install_wx_filter): запрет W+X-маппингов, System V shared memory, READ_IMPLIES_EXEC и
// списка опасных системных вызовов. Остальные вызовы, в том числе сеть, файлы и GPU/JNI, разрешены — это сужение
// поверхности атаки, а не полная изоляция.
//
// Ставится в самом начале service_main(), до старта рабочих потоков: seccomp с TSYNC действует на все потоки
// процесса и наследуется новыми. Аварийный выключатель для отладки на устройстве — files/<off_flag_name>
// (например, files/sandbox-requestserver-wx-off.flag); отладка отказов — files/sandbox-debug.flag
// (LADYBIRD_SANDBOX_DEBUG: отказы пишутся в logcat как «Sandbox refusal in ...»); подсчёт errno-отказов
// в общей статистике «Песочницы на виду» — files/sandbox-count.flag (LADYBIRD_SANDBOX_COUNT, 188).
inline void install_android_helper_wx_filter(StringView service_name, StringView off_flag_name)
{
    auto const flag_path = ByteString::formatted("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/{}", off_flag_name);
    if (FileSystem::exists(flag_path.view())) {
        warnln("SANDBOX-WX: {}: disabled by {}", service_name, off_flag_name);
        // 188: фактическое состояние слота — фильтр выключен флагом (а не «неизвестно»).
        Sandbox::Stats::record_disabled(Sandbox::Stats::Profile::WxFilter);
        return;
    }
    if (FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/sandbox-debug.flag"sv))
        setenv("LADYBIRD_SANDBOX_DEBUG", "1", 1);
    if (FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/sandbox-count.flag"sv))
        setenv("LADYBIRD_SANDBOX_COUNT", "1", 1);

    if (auto result = Sandbox::install_wx_filter(); result.is_error())
        warnln("SANDBOX-WX: apply_sandbox failed in {}: {}", service_name, result.error());
    else
        warnln("SANDBOX-WX: writable+executable memory refused ({})", service_name);
}
