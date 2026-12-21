/*
 * Copyright (c) 2023, Andrew Kaster <akaster@serenityos.org>
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

// Android-сервис RequestServer: тега 2026.50.1 переписала сервис на Rust
// (Services/RequestServer/Rust, FFI: request_server_run(*const FfiOptions)).
// C++-классов ConnectionFromClient/ControlConnectionFromClient больше нет — этот файл
// перенаправляет управляющий сокет в Rust через env INHERITED_HANDLES=ipc:socket:<fd>.

#include "LadybirdServiceBase.h"
#include "AndroidHelperSandbox.h"
#include <AK/ByteString.h>
#include <AK/StringView.h>
#include <LibCore/MimeData.h>
#include <LibCore/Process.h>
#include <LibWebView/Utilities.h>
#include <cstdlib>

// Что сервис получает на входе — та же структура, что объявляет Rust-крейт (lib.rs FfiOptions):
// desktop main.cpp держит идентичную копию (Services/RequestServer/main.cpp).
struct RequestServerBytes {
    u8 const* data { nullptr };
    size_t length { 0 };
};

struct RequestServerAllocatorStats {
    bool has_mimalloc_stats { false };
    size_t mimalloc_current_rss_bytes { 0 };
    size_t mimalloc_peak_rss_bytes { 0 };
    size_t mimalloc_current_commit_bytes { 0 };
    size_t mimalloc_peak_commit_bytes { 0 };
    bool has_malloc_stats { false };
    size_t malloc_arena_bytes { 0 };
    size_t malloc_allocated_bytes { 0 };
    size_t malloc_free_bytes { 0 };
    size_t malloc_mmap_bytes { 0 };
};

struct RequestServerOptions {
    RequestServerBytes certificate_path;
    RequestServerBytes mach_server_name;
    RequestServerBytes http_disk_cache_mode;
    RequestServerBytes resource_map_path;
    RequestServerBytes cache_path;
    RequestServerBytes stats_log_directory;
    bool is_test_mode { false };
    bool curl_wakes_all_pending_transfers { false };

    // Угадывает MIME-тип файла по имени; возвращаемые байты живут столько же, сколько процесс.
    RequestServerBytes (*guess_mime_type)(RequestServerBytes path) { nullptr };

    // Что аллокаторы процесса говорят о себе (для stats-log). На Android не заполняем.
    void (*sample_allocators)(RequestServerAllocatorStats*) { nullptr };

    // Запирает процесс в файлах сервиса (Landlock/Android-песочница). На Android не применяем.
    bool (*apply_sandbox)(void* context, RequestServerBytes const* substituted_files, size_t substituted_file_count, RequestServerBytes const* disk_cache_directory) { nullptr };
    void* sandbox_context { nullptr };
};

extern "C" int request_server_run(RequestServerOptions const*);

static RequestServerBytes to_ffi(StringView string)
{
    return { reinterpret_cast<u8 const*>(string.characters_without_null_termination()), string.length() };
}

static RequestServerBytes guess_mime_type(RequestServerBytes path)
{
    return to_ffi(Core::guess_mime_type_based_on_filename({ reinterpret_cast<char const*>(path.data), path.length }));
}

ErrorOr<int> service_main(int ipc_socket)
{
    // Android: W^X + запрет опасных системных вызовов для процесса RequestServer (полной песочницы в APK нет).
    install_android_helper_wx_filter("RequestServer"sv, "sandbox-requestserver-wx-off.flag"sv);

    // Rust берёт транспорт из env INHERITED_HANDLES=ipc:socket:<fd> (lib.rs take_over_transport,
    // cfg(all(unix, not(target_vendor = "apple"))) — Android подходит). fd принадлежит этому
    // процессу: Rust забирает его себе (UnixStream::from_raw_fd) и ставит CLOEXEC.
    auto const inherited_handles = ByteString::formatted("ipc:socket:{}", ipc_socket);
    if (::setenv("INHERITED_HANDLES", inherited_handles.characters(), 1) != 0)
        warnln("Не удалось выставить INHERITED_HANDLES — Rust не получит управляющий сокет");

    // Сертификат: Kotlin (LadybirdActivity) копирует res/certs/cacert.pem в <resource_root>/cacert.pem —
    // то же место, что старый C++ сервис задавал через set_default_certificate_path.
    auto const resource_root = WebView::s_ladybird_resource_root;
    auto const certificate_path = ByteString::formatted("{}/cacert.pem", resource_root);
    // HTTP-дисковый кеш: на телефоне повторные загрузки не должны снова тянуть десятки мегабайт;
    // кеш уважает Cache-Control ответа (приватные и no-store ответы не кешируются).
    auto const cache_path = ByteString::formatted("{}/http-cache", resource_root);

    RequestServerOptions options {
        .certificate_path = to_ffi(certificate_path),
        .mach_server_name = to_ffi(""sv),
        .http_disk_cache_mode = to_ffi("enabled"sv),
        .resource_map_path = to_ffi(""sv),
        .cache_path = to_ffi(cache_path),
        .stats_log_directory = to_ffi(""sv),
        .is_test_mode = false,
        .curl_wakes_all_pending_transfers = false,
        .guess_mime_type = guess_mime_type,
        .sample_allocators = nullptr,
        .apply_sandbox = nullptr,
        .sandbox_context = nullptr,
    };
    auto const result = request_server_run(&options);
    // Rust-сервер возвращает управление, когда закрылся управляющий сокет и ушли все клиенты. На десктопе
    // это конец main(), а здесь service_main исполняется на потоке пула Java: простой return завершает
    // только поток, а процесс сервиса (:RequestServer) остаётся жить. Выходим из процесса явно, как это
    // делают остальные хелперы (WebContent/ImageDecoder/CameraServer — terminate_immediately, Audio/Media — exit).
    Core::Process::terminate_immediately(result);
}
