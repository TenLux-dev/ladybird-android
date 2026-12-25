/*
 * Copyright (c) 2023, Andrew Kaster <akaster@serenityos.org>
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include "WebContentService.h"
#include "LadybirdServiceBase.h"
#include "DvfsTuning.h"
#include <AK/JsonObject.h>
#include <AK/Mutex.h>
#include <AK/Vector.h>
#include <mimalloc.h>
#include <LibCore/File.h>
#include <LibFileSystem/FileSystem.h>
#include <AK/LexicalPath.h>
#include <LibCore/ArgsParser.h>
#include <LibCore/EventLoop.h>
#include <LibCore/Timer.h>
#include <unistd.h>
#include "ALooperEventLoopImplementation.h"
#include <LibCore/LocalServer.h>
#include <LibCore/System.h>
#include <LibIPC/ConnectionFromClient.h>
#include <LibGC/Heap.h>
#include <cstdlib>
#include <LibCore/Promise.h>
#include <LibGfx/ImageFormats/ImageDecoder.h>
#include <LibThreading/ThreadPool.h>
#include <LibImageDecoderClient/Client.h>
#include <LibWeb/Platform/ImageCodecPlugin.h>
#include <LibWeb/Platform/ThreadPoolWork.h>
#include <LibJS/Runtime/VM.h>
#include <LibWeb/Bindings/MainThreadVM.h>
#include <LibFetch/Fetch/Fetching/FetchEngine.h>
#include <LibWeb/HTML/Scripting/Agent.h>
#include <LibWeb/Fetch/Fetching/Fetching.h>
#include <LibWeb/HTML/Window.h>
#include <LibFetch/Loader/GeneratedPagesLoader.h>
#include <LibWeb/Loader/ResourceLoader.h>
#include <LibWeb/Platform/EventLoopPlugin.h>
#include <LibAudio/ClientConnection.h>
#include <LibCamera/ClientConnection.h>
#include <LibWeb/MediaClient/Client.h>
#include <LibWeb/WebAudio/AudioServerConnection.h>
#include <LibWeb/WebRTC/WebRTCAgent.h>
#include <LibWeb/Platform/FontPlugin.h>
#include <LibWeb/Platform/RemoteImageCodecPlugin.h>
#include <LibWebView/HelperProcess.h>
#include <LibWebView/Utilities.h>
#include <LibSandbox/SandboxStats.h>
#include <Services/RendererSandbox.h>
#include <stdlib.h>
#include <sys/syscall.h>
#include <WebContent/ConnectionFromClient.h>
#include <WebContent/PageHost.h>
#include <LibMediaCodecs/FFmpeg/BundledFFmpeg.h>

namespace {

// IMG-DECODED: сколько пикселей картинок этот процесс декодировал с момента старта. Растёт без вычетов, поэтому это
// верхняя граница того, что могли занять картинки: если она близка к памяти процесса, значит дело в них.
static Atomic<size_t> s_decoded_image_bytes { 0 };

// ---------------------------------------------------------------------------------------------------------
// IMGDECODE-177/179: dev-статистика декодирования картинок в потоке WebContent. С 179 сам декод идёт на пуле
// потоков (LocalImageCodecPlugin::decode_image): строки img пишутся из воркера с его tid, а submit/main — из
// главного потока и меряют только оставшуюся на нём работу (копия входа + постановка в пул; resolve/reject
// промиса и on_resolved/on_rejected). Включается файлом files/image-decode-stats.flag; без него не делает
// ничего и не пишет в лог.
// ---------------------------------------------------------------------------------------------------------
static Atomic<long> s_image_decode_main_tid { 0 };

static long current_thread_id()
{
    return static_cast<long>(syscall(SYS_gettid));
}

static Mutex& image_decode_stats_mutex()
{
    static Mutex* mutex = new Mutex;
    return *mutex;
}

struct ImageDecodeStats {
    bool enabled { false };
    long main_tid { 0 };
    u64 calls { 0 };
    u64 failures { 0 };
    u64 total_ns { 0 };
    u64 max_ns { 0 };
    u64 input_bytes { 0 };
    u64 output_bytes { 0 };
    u64 frames { 0 };
    u64 animated { 0 };
    u64 max_width { 0 };
    u64 max_height { 0 };
    u64 slowest_ns { 0 };
    u64 slowest_input_bytes { 0 };
    u64 slowest_width { 0 };
    u64 slowest_height { 0 };
    u64 slowest_frames { 0 };
    u64 sync_first_frame_calls { 0 };
    u64 sync_first_frame_failures { 0 };
    u64 sync_first_frame_total_ns { 0 };
    u64 sync_first_frame_max_ns { 0 };
    u64 sync_first_frame_bytes { 0 };
    // IMGDECODE-179: что осталось на главном потоке WebContent.
    u64 submit_calls { 0 };
    u64 submit_total_ns { 0 };
    u64 submit_max_ns { 0 };
    u64 main_calls { 0 };
    u64 main_failures { 0 };
    u64 main_total_ns { 0 };
    u64 main_max_ns { 0 };
};

inline ImageDecodeStats& image_decode_stats()
{
    static ImageDecodeStats* stats = []() -> ImageDecodeStats* {
        auto* result = new ImageDecodeStats;
        result->main_tid = s_image_decode_main_tid.load();
        result->enabled = FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/image-decode-stats.flag"sv);
        if (result->enabled)
            warnln("IMGDECODE: enabled (files/image-decode-stats.flag), pid={} main_tid={}", getpid(), result->main_tid);
        return result;
    }();
    return *stats;
}

// Один вызов LocalImageCodecPlugin::decode(): время и tid потока-декодера, размер входа, сколько кадров/пикселей.
struct ImageDecodeScope {
    bool active { false };
    bool failed { true };
    long tid { 0 };
    u64 started_ns { 0 };
    u64 input_bytes { 0 };
    u64 output_bytes { 0 };
    u64 frame_count { 0 };
    u64 width { 0 };
    u64 height { 0 };
    bool animated { false };

    explicit ImageDecodeScope(size_t bytes)
        : input_bytes(bytes)
    {
        auto& stats = image_decode_stats();
        if (!stats.enabled)
            return;
        active = true;
        tid = current_thread_id();
        started_ns = static_cast<u64>(DvfsTuning::now_nanoseconds());
    }

    void note_decoded(Web::Platform::DecodedImage const& decoded, u64 decoded_bytes)
    {
        failed = false;
        frame_count = decoded.frames.size();
        output_bytes = decoded_bytes;
        if (!decoded.frames.is_empty() && decoded.frames[0].bitmap) {
            width = static_cast<u64>(decoded.frames[0].bitmap->width());
            height = static_cast<u64>(decoded.frames[0].bitmap->height());
        }
        animated = decoded.is_animated;
    }

    ~ImageDecodeScope()
    {
        if (!active)
            return;
        auto& stats = image_decode_stats();
        u64 elapsed = static_cast<u64>(DvfsTuning::now_nanoseconds()) - started_ns;
        MutexLocker locker { image_decode_stats_mutex() };
        stats.calls += 1;
        if (failed)
            stats.failures += 1;
        stats.total_ns += elapsed;
        stats.max_ns = max(stats.max_ns, elapsed);
        stats.input_bytes += input_bytes;
        stats.output_bytes += output_bytes;
        stats.frames += frame_count;
        if (animated)
            stats.animated += 1;
        stats.max_width = max(stats.max_width, width);
        stats.max_height = max(stats.max_height, height);
        if (elapsed >= stats.slowest_ns) {
            stats.slowest_ns = elapsed;
            stats.slowest_input_bytes = input_bytes;
            stats.slowest_width = width;
            stats.slowest_height = height;
            stats.slowest_frames = frame_count;
        }
        warnln("IMGDECODE: img n={} tid={} main_tid={} us={} in_bytes={} out_bytes={} frames={} size={}x{} anim={} failed={}",
            stats.calls, tid, stats.main_tid, elapsed / 1000, input_bytes, output_bytes, frame_count, width, height, animated ? 1 : 0, failed ? 1 : 0);
        if (stats.calls % 16 == 0)
            warnln("IMGDECODE: summary n={} total_us={} avg_us={} max_us={} in_bytes={} out_bytes={} frames={} animated={} failed={} max_size={}x{} slowest(in_bytes={} size={}x{} frames={}) | main: submit_calls={} submit_total_us={} submit_max_us={} calls={} failures={} total_us={} max_us={}",
                stats.calls, stats.total_ns / 1000, stats.total_ns / 1000 / stats.calls, stats.max_ns / 1000, stats.input_bytes, stats.output_bytes, stats.frames, stats.animated, stats.failures,
                stats.max_width, stats.max_height, stats.slowest_input_bytes, stats.slowest_width, stats.slowest_height, stats.slowest_frames,
                stats.submit_calls, stats.submit_total_ns / 1000, stats.submit_max_ns / 1000, stats.main_calls, stats.main_failures, stats.main_total_ns / 1000, stats.main_max_ns / 1000);
    }
};

// Синхронное декодирование первого кадра (decode_first_frame_synchronously) — по-прежнему на главном потоке.
struct SyncFirstFrameScope {
    bool active { false };
    u64 started_ns { 0 };
    u64 input_bytes { 0 };
    u64 width { 0 };
    u64 height { 0 };

    explicit SyncFirstFrameScope(size_t bytes)
        : input_bytes(bytes)
    {
        auto& stats = image_decode_stats();
        if (!stats.enabled)
            return;
        active = true;
        started_ns = static_cast<u64>(DvfsTuning::now_nanoseconds());
    }

    ~SyncFirstFrameScope()
    {
        if (!active)
            return;
        auto& stats = image_decode_stats();
        u64 elapsed = static_cast<u64>(DvfsTuning::now_nanoseconds()) - started_ns;
        MutexLocker locker { image_decode_stats_mutex() };
        stats.sync_first_frame_calls += 1;
        stats.sync_first_frame_total_ns += elapsed;
        stats.sync_first_frame_max_ns = max(stats.sync_first_frame_max_ns, elapsed);
        stats.sync_first_frame_bytes += input_bytes;
        warnln("IMGDECODE: sync_first_frame n={} tid={} us={} in_bytes={} size={}x{} | totals: calls={} total_us={} max_us={} in_bytes={}",
            stats.sync_first_frame_calls, current_thread_id(), elapsed / 1000, input_bytes, width, height,
            stats.sync_first_frame_calls, stats.sync_first_frame_total_ns / 1000, stats.sync_first_frame_max_ns / 1000, stats.sync_first_frame_bytes);
    }
};

// IMGDECODE-179: время, которое decode_image() проводит на главном потоке до возврата промиса (копия входа + submit).
struct ImageDecodeSubmitScope {
    bool active { false };
    u64 started_ns { 0 };

    ImageDecodeSubmitScope()
    {
        auto& stats = image_decode_stats();
        if (!stats.enabled)
            return;
        active = true;
        started_ns = static_cast<u64>(DvfsTuning::now_nanoseconds());
    }

    ~ImageDecodeSubmitScope()
    {
        if (!active)
            return;
        auto& stats = image_decode_stats();
        u64 elapsed = static_cast<u64>(DvfsTuning::now_nanoseconds()) - started_ns;
        MutexLocker locker { image_decode_stats_mutex() };
        stats.submit_calls += 1;
        stats.submit_total_ns += elapsed;
        stats.submit_max_ns = max(stats.submit_max_ns, elapsed);
        warnln("IMGDECODE: submit n={} tid={} us={}", stats.submit_calls, current_thread_id(), elapsed / 1000);
    }
};

// Время на главном потоке в обработчике готового результата: resolve/reject промиса и on_resolved/on_rejected.
struct ImageDecodeMainScope {
    bool active { false };
    bool failed { true };
    long tid { 0 };
    u64 started_ns { 0 };

    ImageDecodeMainScope()
    {
        auto& stats = image_decode_stats();
        if (!stats.enabled)
            return;
        active = true;
        tid = current_thread_id();
        started_ns = static_cast<u64>(DvfsTuning::now_nanoseconds());
    }

    ~ImageDecodeMainScope()
    {
        if (!active)
            return;
        auto& stats = image_decode_stats();
        u64 elapsed = static_cast<u64>(DvfsTuning::now_nanoseconds()) - started_ns;
        MutexLocker locker { image_decode_stats_mutex() };
        stats.main_calls += 1;
        if (failed)
            stats.main_failures += 1;
        stats.main_total_ns += elapsed;
        stats.main_max_ns = max(stats.main_max_ns, elapsed);
        warnln("IMGDECODE: main n={} tid={} us={} failed={}", stats.main_calls, tid, elapsed / 1000, failed ? 1 : 0);
    }
};



// Подключает RequestServer-клиента, которого UI передаёт этому процессу по IPC.
ErrorOr<void> connect_to_resource_loader(GC::Heap& heap, IPC::TransportHandle const& handle, Optional<int> client_id, Optional<Utf16String> const& top_level_site)
{
    auto transport = TRY(handle.create_transport());
    auto request_client = client_id.has_value()
        ? TRY(try_make_ref_counted<Requests::RequestClient>(move(transport), *client_id))
        : TRY(try_make_ref_counted<Requests::RequestClient>(move(transport)));
    if (!Web::ResourceLoader::is_initialized())
        Web::ResourceLoader::initialize(heap);
    Web::ResourceLoader::the().set_client(top_level_site, move(request_client));
    return {};
}

// Слабая ссылка на цикл событий первого соединения: через неё второе и последующие
// подключения принимаются на том же потоке (LibWeb привязан к потоку агента).
static NeverDestroyed<RefPtr<Core::WeakEventLoopReference>> s_loop_weak;

// Живые соединения с UI-процессом. Соединение обязано жить, пока жив его сокет: если не держать
// ссылку, соединение разрушается сразу после настройки, и сообщения (в том числе initialize страницы)
// никто не читает. Закрытые соединения вычищаем при следующем подключении.
static Vector<RefPtr<WebContent::ConnectionFromClient>>& live_client_connections()
{
    static auto* connections = new Vector<RefPtr<WebContent::ConnectionFromClient>>();
    return *connections;
}


// Декодирование картинок прямо в процессе страницы: сервис ImageDecoder на Android
// ненадёжен (падал на разборе IPC, и картинки пропадали), а LibGfx умеет всё нужное сам.
// FIXME(Android): апстрим держит декодер картинок в отдельном процессе ради изоляции.
// Сервис ImageDecoder на Android падал на разборе IPC («Endpoint magic number mismatch»),
// из-за чего картинки пропадали целиком, поэтому пока декодируем локально. Вернуться к
// сервису, когда его подключение в порте станет надёжным.
class LocalImageCodecPlugin final : public Web::Platform::ImageCodecPlugin {
public:
    LocalImageCodecPlugin()
    {
        // Плагин ставится из setup_client_connection на главном потоке WebContent; запоминаем его tid для IMGDECODE.
        s_image_decode_main_tid.store(current_thread_id());
    }
    virtual ~LocalImageCodecPlugin() override = default;

    virtual NonnullRefPtr<Core::Promise<Web::Platform::DecodedImage>> decode_image(
        ReadonlyBytes bytes,
        Optional<Gfx::IntSize> ideal_size,
        ESCAPING Function<ErrorOr<void>(Web::Platform::DecodedImage&)> on_resolved,
        ESCAPING Function<void(Error&)> on_rejected) override
    {
        ImageDecodeSubmitScope submit_scope;
        auto promise = Core::Promise<Web::Platform::DecodedImage>::construct();
        if (on_resolved)
            promise->on_resolution = move(on_resolved);
        if (on_rejected)
            promise->on_rejection = move(on_rejected);

        (void)ideal_size;

        // bytes может указывать на буфер вызывающего (в том числе временный), а декодируем мы уже после возврата
        // из decode_image — забираем копию к себе. Это memcpy входа (0.4–7 МБ) на главном потоке, а не разбор
        // картинки; копия нужна, потому что ReadonlyBytes живёт только до конца этого вызова.
        Vector<u8> owned_bytes;
        if (auto result = owned_bytes.try_append(bytes.data(), bytes.size()); result.is_error()) {
            promise->reject(result.release_error());
            return promise;
        }

        // IMGDECODE-179: сам декод — на общий пул потоков (4 воркера, уже используется LibWeb для фоновой работы).
        // run_on_thread_pool возвращает результат в цикл событий этого (главного) потока и выбрасывает завершение,
        // если агент/цикл уже умер (shut_down_agent -> discard_thread_pool_completions), так что promise с
        // on_resolved/on_rejected (они держат GC-корни) не трогается из чужого потока и не переживает агента.
        // Core::Promise не потокобезопасен: resolve/reject выполняются только в deferred-колбэке на main.
        Web::Platform::run_on_thread_pool<ErrorOr<Web::Platform::DecodedImage>>(
            [owned_bytes = move(owned_bytes)]() mutable {
                return decode(owned_bytes.span());
            },
            [promise = move(promise)](ErrorOr<Web::Platform::DecodedImage> decoded) mutable {
                ImageDecodeMainScope main_scope;
                if (decoded.is_error()) {
                    promise->reject(decoded.release_error());
                    return;
                }
                main_scope.failed = false;
                promise->resolve(decoded.release_value());
            });
        return promise;
    }

    virtual ErrorOr<Web::Platform::DecodedFirstFrame> decode_first_frame_synchronously(ReadonlyBytes bytes, Optional<Gfx::IntSize> ideal_size) override
    {
        SyncFirstFrameScope scope { bytes.size() };
        (void)ideal_size;
        auto decoder = TRY(Gfx::ImageDecoder::try_create_for_raw_bytes(bytes));
        if (!decoder)
            return Error::from_string_literal("неизвестный формат картинки");
        auto frame = TRY(decoder->frame(0));
        scope.width = static_cast<u64>(frame.image->width());
        scope.height = static_cast<u64>(frame.image->height());
        return Web::Platform::DecodedFirstFrame { move(frame.image), TRY(decoder->color_space()) };
    }

    virtual void stop_animation_decode(i64) override { }
    virtual void connect_frame_client(IPC::TransportHandle) override { }
    // Кадры декодируются в этом же процессе, поэтому «поколение» клиента одно и то же.
    virtual u64 client_generation() const override { return 1; }

private:
    static ErrorOr<Web::Platform::DecodedImage> decode(ReadonlyBytes bytes)
    {
        ImageDecodeScope scope { bytes.size() };
        auto result = decode_impl(bytes, scope);
        if (!result.is_error())
            scope.note_decoded(result.value(), scope.output_bytes);
        return result;
    }

    static ErrorOr<Web::Platform::DecodedImage> decode_impl(ReadonlyBytes bytes, ImageDecodeScope& scope)
    {
        auto decoder = TRY(Gfx::ImageDecoder::try_create_for_raw_bytes(bytes));
        if (!decoder)
            return Error::from_string_literal("неизвестный формат картинки");

        Web::Platform::DecodedImage decoded;
        decoded.is_animated = decoder->is_animated();
        decoded.loop_count = decoder->loop_count();
        decoded.frame_count = decoder->frame_count();
        decoded.color_space = TRY(decoder->color_space());

        // Android: процесса ImageDecoder здесь нет, кадры держим в памяти страницы. Длинная
        // анимация (сотни кадров по несколько мегабайт) иначе выедает память и роняет WebContent,
        // поэтому останавливаемся, когда суммарный размер кадров превышает лимит, и показываем
        // первый кадр как статичную картинку.
        constexpr size_t ANIMATION_MEMORY_LIMIT = 32 * MiB;
        size_t const frames_to_decode = max<size_t>(1, decoder->frame_count());
        size_t decoded_bytes = 0;
        for (size_t index = 0; index < frames_to_decode; ++index) {
            auto frame = TRY(decoder->frame(index));
            auto const frame_bytes = frame.image->size_in_bytes();
            if (index > 0 && decoded_bytes + frame_bytes > ANIMATION_MEMORY_LIMIT) {
                dbgln("WebContent: анимация не влезает в лимит памяти ({} кадров), показываем первый кадр", frames_to_decode);
                decoded.is_animated = false;
                decoded.frame_count = 1;
                decoded.frames.shrink(1, true);
                decoded.all_durations.shrink(1, true);
                scope.output_bytes = decoded_bytes;
                return decoded;
            }
            decoded_bytes += frame_bytes;
            s_decoded_image_bytes.fetch_add(frame_bytes);
            decoded.all_durations.append(static_cast<u32>(frame.duration));
            decoded.frames.empend(move(frame.image), static_cast<size_t>(frame.duration));
        }
        scope.output_bytes = decoded_bytes;
        return decoded;
    }
};

// Подключает очередной клиент (UI-процесс) к этому WebContent-процессу.
static void setup_client_connection(int ipc_socket)
{
    auto webcontent_socket = MUST(Core::LocalSocket::adopt_fd(ipc_socket));
    auto webcontent_transport = MUST(IPC::Transport::from_socket(move(webcontent_socket)));
    auto webcontent_client = IPC::new_client_connection<WebContent::ConnectionFromClient>(move(webcontent_transport), true);

    auto& live = live_client_connections();
    live.remove_all_matching([](auto& client) { return !client->is_open(); });
    live.append(webcontent_client);

    auto& heap = GC::Heap::the();

    // Сервисы (RequestServer, ImageDecoder, Media, Audio, WebRTC) запускает UI-процесс
    // и передаёт этому процессу готовые соединения — сам он их не поднимает.
    webcontent_client->on_request_server_connection = [&heap](auto const& handle, auto client_id, auto const& top_level_site) {
        if (auto result = connect_to_resource_loader(heap, handle, client_id, top_level_site); result.is_error())
            warnln("Не удалось подключить ResourceLoader: {}", result.error());
    };

    // Медиа- и аудио-сервисы для этого процесса UI поднимает по запросу (как RequestServer):
    // транспорт приходит через управляющее соединение этого WebContent-клиента.
    // 2026.51: LibMediaClient/Client.h переехал в LibWeb/MediaClient/Client.h, а транспортные
    // фабрики Media/Audio/WebAudio/WebRTC принимают новые handle/callback-сигнатуры.
    MediaClient::Client::set_transport_factory([webcontent_client] {
        return webcontent_client->request_media_server_transport_handle();
    });
    // Микрофоны и список устройств идут через AudioServer; сам процесс устройство не открывает.
    Audio::ClientConnection::set_transport_factory([webcontent_client](auto callback) {
        callback(webcontent_client->request_audio_server_transport());
    });
    // Вывод WebAudio идёт через собственное соединение с AudioServer.
    Web::WebAudio::set_audio_server_transport_factory([webcontent_client] {
        return webcontent_client->request_audio_server_transport_handle();
    });
    // Камеры открывает CameraServer: транспорт приходит тем же путём, что и у Audio.
    Camera::ClientConnection::set_transport_factory([webcontent_client] {
        return webcontent_client->request_camera_server_transport();
    });
    // WebRTC-хелпер запускает UI-процесс, а не WebContent.
    Web::WebRTC::WebRTCAgent::set_transport_factory([webcontent_client] {
        return webcontent_client->request_webrtc_client_transport();
    });

    static Atomic<bool> s_codec_plugin_installed { false };
    if (!s_codec_plugin_installed.exchange(true))
        Web::Platform::ImageCodecPlugin::install(*new LocalImageCodecPlugin());
}

int run_web_content_process(int ipc_socket)
{
    // Инициализацию агента/плагинов делаем один раз на процесс: повторный bindService приходит вторым
    // соединением и падал бы на VERIFY(!main_thread_vm_ptr()). Но само соединение обслуживаем всегда —
    // иначе повторный сокет «съедает» навигацию нового UI-процесса.
    static Atomic<bool> s_globals_initialized { false };
    auto const first_run_in_process = !s_globals_initialized.exchange(true);

    // JS-OPT профилирование: gc-log.flag включает подробный отчёт LibGC по каждой сборке (LIBGC_LOG_LEVEL=1).
    if (first_run_in_process && FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/gc-log.flag"sv))
        setenv("LIBGC_LOG_LEVEL", "1", 1);
    // JS-GC профилирование: gc-prof.flag включает разбивку finalize_unmarked_cells по классам ячеек (LibGC).
    if (first_run_in_process && FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/gc-prof.flag"sv))
        setenv("LIBGC_FINALIZE_PROFILE", "1", 1);
    // JS-GC dev-тумблер: короче слот инкрементального sweep-таймера (по умолчанию 5 мс -> 2 мс).
    if (first_run_in_process && FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/gc-sweep-slice.flag"sv))
        setenv("LIBGC_SWEEP_SLICE_MS", "2", 1);
    // JS-GC dev-тумблеры порога: gc-thr4/8/16.flag -> минимальный порог GC 4/8/16 МБ (по умолчанию 32 МБ).
    if (first_run_in_process) {
        auto const* files_dir = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files";
        if (FileSystem::exists(ByteString::formatted("{}/gc-thr4.flag", files_dir)))
            setenv("LIBGC_MIN_THRESHOLD_MB", "4", 1);
        else if (FileSystem::exists(ByteString::formatted("{}/gc-thr8.flag", files_dir)))
            setenv("LIBGC_MIN_THRESHOLD_MB", "8", 1);
        else if (FileSystem::exists(ByteString::formatted("{}/gc-thr16.flag", files_dir)))
            setenv("LIBGC_MIN_THRESHOLD_MB", "16", 1);
        else if (FileSystem::exists(ByteString::formatted("{}/gc-thr20.flag", files_dir)))
            setenv("LIBGC_MIN_THRESHOLD_MB", "20", 1);
        else if (FileSystem::exists(ByteString::formatted("{}/gc-thr24.flag", files_dir)))
            setenv("LIBGC_MIN_THRESHOLD_MB", "24", 1);
        else if (FileSystem::exists(ByteString::formatted("{}/gc-thr32.flag", files_dir)))
            setenv("LIBGC_MIN_THRESHOLD_MB", "32", 1);
        else if (FileSystem::exists(ByteString::formatted("{}/gc-thr48.flag", files_dir)))
            setenv("LIBGC_MIN_THRESHOLD_MB", "48", 1);
        // Верхняя граница адаптивного порога GC (dev): gc-max16/24/32/48/64.flag -> LIBGC_MAX_THRESHOLD_MB.
        if (FileSystem::exists(ByteString::formatted("{}/gc-max16.flag", files_dir)))
            setenv("LIBGC_MAX_THRESHOLD_MB", "16", 1);
        else if (FileSystem::exists(ByteString::formatted("{}/gc-max20.flag", files_dir)))
            setenv("LIBGC_MAX_THRESHOLD_MB", "20", 1);
        else if (FileSystem::exists(ByteString::formatted("{}/gc-max24.flag", files_dir)))
            setenv("LIBGC_MAX_THRESHOLD_MB", "24", 1);
        else if (FileSystem::exists(ByteString::formatted("{}/gc-max32.flag", files_dir)))
            setenv("LIBGC_MAX_THRESHOLD_MB", "32", 1);
        else if (FileSystem::exists(ByteString::formatted("{}/gc-max48.flag", files_dir)))
            setenv("LIBGC_MAX_THRESHOLD_MB", "48", 1);
        else if (FileSystem::exists(ByteString::formatted("{}/gc-max64.flag", files_dir)))
            setenv("LIBGC_MAX_THRESHOLD_MB", "64", 1);
    }
    // JS-GCBIG dev (раунд 9): gc-off.flag -> практически отключить GC (порог 2 ГиБ) для замера верхней границы fps без GC.
    if (first_run_in_process && FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/gc-off.flag"sv)) {
        setenv("LIBGC_MIN_THRESHOLD_MB", "2048", 1);
        setenv("LIBGC_MAX_THRESHOLD_MB", "2048", 1);
    }
    // JS-ALLOC dev-тумблер: до 96 тёплых small-slab'ов на size class (alloc-warm.flag -> LIBGC_WARM_SLABS=96).
    // JS-CELL (раунд 8): alloc-warm256/384.flag -> 256/384 тёплых slab'ов (проверка гипотезы о churn при батч-фри).
    if (first_run_in_process && FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/alloc-warm384.flag"sv))
        setenv("LIBGC_WARM_SLABS", "384", 1);
    else if (first_run_in_process && FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/alloc-warm256.flag"sv))
        setenv("LIBGC_WARM_SLABS", "256", 1);
    else if (first_run_in_process && FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/alloc-warm.flag"sv))
        setenv("LIBGC_WARM_SLABS", "96", 1);
    // JS-ALLOC2 dev-тумблер: размер батча учёта внешней памяти (alloc-batch2/4/16/32/64.flag -> LIBJS_EXTBATCH_KB; 8 КиБ по умолчанию).
    if (first_run_in_process) {
        auto const* batch_dir = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files";
        if (FileSystem::exists(ByteString::formatted("{}/alloc-batch2.flag", batch_dir)))
            setenv("LIBJS_EXTBATCH_KB", "2", 1);
        else if (FileSystem::exists(ByteString::formatted("{}/alloc-batch4.flag", batch_dir)))
            setenv("LIBJS_EXTBATCH_KB", "4", 1);
        else if (FileSystem::exists(ByteString::formatted("{}/alloc-batch16.flag", batch_dir)))
            setenv("LIBJS_EXTBATCH_KB", "16", 1);
        else if (FileSystem::exists(ByteString::formatted("{}/alloc-batch32.flag", batch_dir)))
            setenv("LIBJS_EXTBATCH_KB", "32", 1);
        else if (FileSystem::exists(ByteString::formatted("{}/alloc-batch64.flag", batch_dir)))
            setenv("LIBJS_EXTBATCH_KB", "64", 1);
    }
    // JS-ELEM dev-тумблер: дамп байткода/ассемблера обработчиков интерпретатора в stderr (js-interp-dump.flag).
    if (first_run_in_process && FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/js-interp-dump.flag"sv))
        setenv("LADYBIRD_JS_INTERPRETER_DUMP", "1", 1);
    // JS-JIT dev-тумблер (раунд 5): js-jit-off.flag -> LIBJS_JIT=off (A/B на одном APK; в jit-сборке по умолчанию JIT включён).
    if (first_run_in_process && FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/js-jit-off.flag"sv))
        setenv("LIBJS_JIT", "off", 1);
    // ROUND 19 dev-диагностика JIT (только dev-флаги, на прод не влияет):
    //   js-jit-opts.flag — содержимое файла (одна строка, напр. "coverage=/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/jitcov"
    //                      или "hint_stats,dump_ir") уходит в LIBJS_JIT; js-jit-off.flag имеет приоритет;
    //   js-jit-diag.flag — LIBJS_JIT_DIAG=1: LibJS пишет в logcat строки "JIT-DIAG ..." (отказы, причины, размер байткода).
    if (first_run_in_process) {
        auto const* jit_dir = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files";
        if (!FileSystem::exists(ByteString::formatted("{}/js-jit-off.flag", jit_dir))) {
            auto const opts_path = ByteString::formatted("{}/js-jit-opts.flag", jit_dir);
            if (FileSystem::exists(opts_path)) {
                if (auto file = Core::File::open(opts_path, Core::File::OpenMode::Read); !file.is_error()) {
                    if (auto contents = file.value()->read_until_eof(); !contents.is_error()) {
                        auto trimmed = StringView { contents.value() }.trim_whitespace();
                        if (!trimmed.is_empty()) {
                            auto value = ByteString { trimmed };
                            setenv("LIBJS_JIT", value.characters(), 1);
                            warnln("JIT-DIAG: LIBJS_JIT={}", value);
                        }
                    }
                }
            }
        }
        if (FileSystem::exists(ByteString::formatted("{}/js-jit-diag.flag", jit_dir))) {
            setenv("LIBJS_JIT_DIAG", "1", 1);
            // LibJS пишет "JIT-DIAG ..." в этот файл: stderr сервисных процессов на Android в logcat не попадает.
            auto const diag_log_path = ByteString::formatted("{}/jitdiag.log", jit_dir);
            setenv("LIBJS_JIT_DIAG_FILE", diag_log_path.characters(), 1);
        }
    }

#ifdef LADYBIRD_PROD_DEFAULTS
    // PRODUCT JIT defaults (round 13): рекомендованный набор GC/alloc ON по умолчанию (файлы-флаги не нужны).
    // Dev-флаги выше имеют приоритет; kill switches: gc-off.flag, gc-sweep-slice-off.flag, *-off.flag.
    if (first_run_in_process) {
        auto const* prod_dir = "/storage/emulated/0/Android/data/tech.tenlux.ladybird/files";
        auto const has = [&](char const* name) {
            return FileSystem::exists(ByteString::formatted("{}/{}", prod_dir, name));
        };
        if (!has("gc-off.flag")) {
            bool const thr_flag = has("gc-thr4.flag") || has("gc-thr8.flag") || has("gc-thr16.flag") || has("gc-thr20.flag")
                || has("gc-thr24.flag") || has("gc-thr32.flag") || has("gc-thr48.flag");
            if (!thr_flag)
                setenv("LIBGC_MIN_THRESHOLD_MB", "16", 1);
            bool const max_flag = has("gc-max16.flag") || has("gc-max20.flag") || has("gc-max24.flag") || has("gc-max32.flag")
                || has("gc-max48.flag") || has("gc-max64.flag");
            if (!max_flag)
                setenv("LIBGC_MAX_THRESHOLD_MB", "16", 1);
        }
        if (!has("gc-sweep-slice-off.flag"))
            setenv("LIBGC_SWEEP_SLICE_MS", "2", 1);
        if (!has("alloc-warm.flag") && !has("alloc-warm256.flag") && !has("alloc-warm384.flag"))
            setenv("LIBGC_WARM_SLABS", "96", 1);
        bool const batch_flag = has("alloc-batch2.flag") || has("alloc-batch4.flag") || has("alloc-batch16.flag")
            || has("alloc-batch32.flag") || has("alloc-batch64.flag");
        if (!batch_flag)
            setenv("LIBJS_EXTBATCH_KB", "16", 1);
    }
#endif

    if (!first_run_in_process) {
        // Второе подключение (новая вкладка) приходит на другом потоке пула. Создавать там цикл
        // событий нельзя: поток мог уже обслуживать предыдущее подключение и у него остался
        // зарегистрированный цикл — получаем VERIFICATION FAILED и падение процесса WebContent.
        // Передаём сокет на поток первого соединения, где живут LibWeb и агент.
        auto loop_ref = *s_loop_weak;
        if (!loop_ref) {
            // Сокет некому обслуживать — закрываем, иначе течёт fd и вкладка повисает без IPC.
            MUST(Core::System::close(ipc_socket));
            return 0;
        }
        if (auto strong_loop = loop_ref->take())
            strong_loop->deferred_invoke([fd = ipc_socket] { setup_client_connection(fd); });
        return 0;
    }

    // Rust пишет в файл, путь к которому задаём здесь (путь приложения на этом устройстве стабилен).

    auto& event_loop = Core::EventLoop::initialize_for_current_thread();

    // Идемпотентно: при повторном bindService/повторном вызове service_main в том же процессе
    // повторная установка падает на VERIFY(!s_the) в EventLoopPlugin.cpp.
    Web::Platform::EventLoopPlugin::install(*new Web::Platform::EventLoopPlugin);

    Web::HTML::Window::set_enable_test_mode(false);
    Web::Bindings::initialize_agent(Web::HTML::AgentType::SimilarOriginWindow);
    auto& agent = Web::HTML::surrounding_agent();
    agent.fetch_executor = Web::Fetch::Fetching::create_inline_fetch_executor(agent.network_activity_observers);

    // Диагностический таймер (2 с) убран: он шумел в logcat и тратил батарею.
    // Event loop сервиса по-прежнему прокачивается через ALooperEventLoopImplementation.

    // WC-MEM-STATS: раз в 5 секунд пишет, из чего состоит память процесса WebContent. Числа берутся из GC
    // (сколько держат JS-объекты и внешние буферы) и из /proc (сколько занято процессом), чтобы утечку можно было
    // отнести к слою, а не гадать.
    if (FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/perf-stats.flag"sv)) {
        GC::Heap::the().enable_stats();
        static NeverDestroyed<RefPtr<Core::Timer>> s_memory_report_timer;
        *s_memory_report_timer = Core::Timer::create_repeating(AK::Duration::from_seconds(5), [] {
            JsonObject values;
            GC::Heap::the().add_stats(values);
            size_t resident_kb = 0;
            if (auto file = Core::File::open("/proc/self/statm"sv, Core::File::OpenMode::Read); !file.is_error()) {
                if (auto contents = file.value()->read_until_eof(); !contents.is_error()) {
                    size_t index = 0;
                    for (auto const& part : StringView { contents.value() }.split_view(' ')) {
                        if (index++ == 1) {
                            resident_kb = part.to_number<size_t>().value_or(0) * 4;
                            break;
                        }
                    }
                }
            }
            warnln("WC-MEM-STATS: процесс={} КБ, gc_блоки={} КБ, gc_ячейки={} КБ, gc_внешние={} КБ, коллекций={}",
                resident_kb,
                values.get_integer<u64>("gc.heap_block_bytes"sv).value_or(0) / 1024,
                values.get_integer<u64>("gc.live_cell_bytes"sv).value_or(0) / 1024,
                values.get_integer<u64>("gc.live_external_bytes"sv).value_or(0) / 1024,
                values.get_integer<u64>("gc.collections"sv).value_or(0));
            warnln("WC-MEM-STATS-GC: коллекций={} завершено={} всего_мс={} последняя_мкс={} аллоцировано_МБ={} с_последней_МБ={} порог_МБ={} блоков={} живых_ячеек_КБ={} живых_внешних_КБ={}",
                values.get_integer<u64>("gc.collections"sv).value_or(0),
                values.get_integer<u64>("gc.completed_collections"sv).value_or(0),
                values.get_integer<u64>("gc.total_duration_ns"sv).value_or(0) / 1000000,
                values.get_integer<u64>("gc.last_duration_ns"sv).value_or(0) / 1000,
                values.get_integer<u64>("gc.allocated_bytes_total"sv).value_or(0) / (1024 * 1024),
                values.get_integer<u64>("gc.allocated_bytes_since_gc"sv).value_or(0) / (1024 * 1024),
                values.get_integer<u64>("gc.threshold_bytes"sv).value_or(0) / (1024 * 1024),
                values.get_integer<u64>("gc.heap_blocks"sv).value_or(0),
                values.get_integer<u64>("gc.live_cell_bytes"sv).value_or(0) / 1024,
                values.get_integer<u64>("gc.live_external_bytes"sv).value_or(0) / 1024);
            warnln("WC-MEM-STATS-IMG: картинок_декодировано_всего={} МБ", s_decoded_image_bytes.load() / (1024 * 1024));
            // MI-STATS: сколько памяти держит сам аллокатор mimalloc — то, что уже освобождено, но не отдано системе.
            size_t mi_current = 0;
            size_t mi_peak = 0;
            size_t mi_current_rss = 0;
            size_t mi_peak_rss = 0;
            mi_process_info(nullptr, nullptr, nullptr, nullptr, &mi_current, &mi_peak, &mi_current_rss, &mi_peak_rss);
            warnln("MI-STATS: mimalloc_сейчас={} МБ, mimalloc_пик={} МБ, rss_сейчас={} МБ, rss_пик={} МБ",
                mi_current / (1024 * 1024), mi_peak / (1024 * 1024),
                mi_current_rss / (1024 * 1024), mi_peak_rss / (1024 * 1024));

        });
        (*s_memory_report_timer)->start();
    }

*s_loop_weak = Core::EventLoop::current_weak();

    // DVFS-175: должно стоять ДО установки seccomp — политика renderer-а запрещает sched_setaffinity.
    DvfsTuning::apply_thread_role("wc-main");

    // 0.2.9: seccomp-фильтр для WebContent-процесса включён ПО УМОЛЧАНИЮ; выключается
    // файлом files/sandbox-webcontent-off.flag (дев-тумблер). Старый sandbox-webcontent.flag
    // больше не требуется (оставлен для совместимости: если он есть и off-флага нет — тоже включено).
    // 18.12: seccomp для WebContent снова ВКЛЮЧЁН по умолчанию (GPU ioctl allowlist добавлен в seccomp-gpu-117:
    // тип 0xaa + aarch64 0xc0..0xc3, allow_gpu_device_operations в RendererSandboxAndroid). Проверено на Tecno:
    // cssanim 45с + фон 78с без SANDBOX VIOLATION. Выключается дев-флагом sandbox-webcontent-off.flag.
    if (!FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/sandbox-webcontent-off.flag"sv)) {
        // Отладка: sandbox-debug.flag включает логирование отказов (LADYBIRD_SANDBOX_DEBUG) и TRAP+лог вместо kill.
        if (FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/sandbox-debug.flag"sv))
            setenv("LADYBIRD_SANDBOX_DEBUG", "1", 1);
        // 188: sandbox-count.flag включает подсчёт errno-отказов (W^X/deny) в общей статистике: отказ ловится
        // TRAP+counted_refusal_trap, обработчик инкрементит счётчик и возвращает errno. По умолчанию выкл.
        if (FileSystem::exists("/storage/emulated/0/Android/data/tech.tenlux.ladybird/files/sandbox-count.flag"sv))
            setenv("LADYBIRD_SANDBOX_COUNT", "1", 1);
        if (auto result = RendererSandbox::apply_sandbox(""sv); result.is_error())
            warnln("SANDBOX: apply_sandbox failed: {}", result.error());
        else
            warnln("SANDBOX: seccomp installed");
    } else {
        // 188: слот статистики с фактическим состоянием «выключен флагом».
        Sandbox::Stats::record_disabled(Sandbox::Stats::Profile::WebContentAllowlist);
    }
    setup_client_connection(ipc_socket);

    Web::Platform::FontPlugin::install(*new Web::Platform::FontPlugin(false));

    return event_loop.exec();
}

}

ErrorOr<int> service_main(int ipc_socket)
{
    // Android: FFmpeg собран и слинкован статически, но init-вызов из main.cpp сервиса
    // (например Services/MediaServer/main.cpp) сюда не попадает — без него
    // FFmpegFunctions::bundled() падает с VERIFY (SIGTRAP).
    TRY(Media::FFmpeg::load_bundled_ffmpeg());
    return run_web_content_process(ipc_socket);
}
