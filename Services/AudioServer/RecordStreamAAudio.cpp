#include <AK/ByteString.h>
#include <AK/Error.h>
#include <AK/Format.h>
#include <AK/NonnullRefPtr.h>
#include <AK/Optional.h>
#include <AK/StringView.h>
#include <AK/Time.h>
#include <AudioServer/PlatformAudio.h>
#include <LibAudio/ChannelMap.h>
#include <LibAudio/RecordStream.h>
#include <LibAudio/SampleSpecification.h>

#include <aaudio/AAudio.h>
#include <string.h>

namespace Audio {

// 48 кГц — частота, на которой микширует аудиофреймворк Android, поэтому просим её же.
static constexpr u32 RECORD_SAMPLE_RATE = 48'000;

static StringView aaudio_result_to_string(aaudio_result_t result)
{
    auto const* text = AAudio_convertResultToText(result);
    return { text, strlen(text) };
}

class RecordStreamAAudio final : public RecordStream {
public:
    RecordStreamAAudio(SampleSpecification specification, RecordStream::RecordCallback callback)
        : m_specification(specification)
        , m_callback(move(callback))
    {
    }

    virtual ~RecordStreamAAudio() override
    {
        if (m_stream) {
            AAudioStream_requestStop(m_stream);
            AAudioStream_close(m_stream);
            m_stream = nullptr;
        }
    }

    void adopt_stream(AAudioStream* stream) { m_stream = stream; }
    void set_specification(SampleSpecification specification) { m_specification = specification; }

    virtual SampleSpecification const& sample_specification() const override { return m_specification; }

    ErrorOr<void> start()
    {
        if (!m_stream)
            return Error::from_string_literal("AAudio: нет входного потока");
        auto result = AAudioStream_requestStart(m_stream);
        if (result != AAUDIO_OK)
            return Error::from_string_literal("AAudio: не удалось запустить запись");
        return {};
    }

    static aaudio_data_callback_result_t on_audio_data(AAudioStream*, void* user_data, void* audio_data, int32_t num_frames)
    {
        auto* self = static_cast<RecordStreamAAudio*>(user_data);
        if (!self || !self->m_callback)
            return AAUDIO_CALLBACK_RESULT_CONTINUE;
        auto bytes_per_frame = self->m_specification.channel_count() * sizeof(float);
        auto byte_count = static_cast<size_t>(num_frames) * bytes_per_frame;
        if (byte_count > 0)
            self->m_callback(ReadonlyBytes { audio_data, byte_count }, self->m_specification, AK::MonotonicTime::now());
        return AAUDIO_CALLBACK_RESULT_CONTINUE;
    }

    static void on_error(AAudioStream*, void* user_data, aaudio_result_t error)
    {
        auto* self = static_cast<RecordStreamAAudio*>(user_data);
        warnln("AAudio: ошибка записи: {}", aaudio_result_to_string(error));
        if (self && self->on_capture_lost)
            self->on_capture_lost();
    }

private:
    AAudioStream* m_stream { nullptr };
    SampleSpecification m_specification;
    RecordCallback m_callback;
};

static Optional<int32_t> device_id_from_dom_id(StringView device_id)
{
    // Наши dom_device_id имеют вид "input:<android id>".
    if (!device_id.starts_with("input:"sv))
        return {};
    auto number = device_id.substring_view(6).to_number<i32>();
    if (!number.has_value() || number.value() < 0)
        return {};
    return static_cast<int32_t>(number.value());
}

NonnullRefPtr<RecordStream::CreatePromise> create_platform_record_stream(SampleSpecification const& specification, u32, StringView device_id, RecordStream::RecordCallback callback)
{
    auto promise = RecordStream::CreatePromise::construct();

    auto channel_count = static_cast<int32_t>(specification.channel_count());
    if (channel_count <= 0)
        channel_count = 1;
    auto channel_map = channel_count == 1 ? ChannelMap::mono() : ChannelMap::stereo();
    auto initial_specification = SampleSpecification { RECORD_SAMPLE_RATE, channel_map };

    auto record_stream = adopt_ref(*new RecordStreamAAudio(initial_specification, move(callback)));

    AAudioStreamBuilder* builder = nullptr;
    auto result = AAudio_createStreamBuilder(&builder);
    if (result != AAUDIO_OK) {
        promise->reject(Error::from_string_literal("AAudio: не создать builder для записи"));
        return promise;
    }

    AAudioStreamBuilder_setDirection(builder, AAUDIO_DIRECTION_INPUT);
    AAudioStreamBuilder_setPerformanceMode(builder, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
    AAudioStreamBuilder_setFormat(builder, AAUDIO_FORMAT_PCM_FLOAT);
    AAudioStreamBuilder_setChannelCount(builder, channel_count);
    AAudioStreamBuilder_setSampleRate(builder, RECORD_SAMPLE_RATE);
    // Колбэки получают наш объект через userData: у AAudio они задаются только на builder.
    AAudioStreamBuilder_setDataCallback(builder, RecordStreamAAudio::on_audio_data, record_stream.ptr());
    AAudioStreamBuilder_setErrorCallback(builder, RecordStreamAAudio::on_error, record_stream.ptr());

    if (auto android_id = device_id_from_dom_id(device_id); android_id.has_value())
        AAudioStreamBuilder_setDeviceId(builder, android_id.value());

    AAudioStream* stream = nullptr;
    result = AAudioStreamBuilder_openStream(builder, &stream);
    AAudioStreamBuilder_delete(builder);
    if (result != AAUDIO_OK || !stream) {
        warnln("AAudio: не удалось открыть вход: {}", aaudio_result_to_string(result));
        promise->reject(Error::from_errno(EPERM));
        return promise;
    }

    auto actual_rate = static_cast<u32>(AAudioStream_getSampleRate(stream));
    auto actual_channels = static_cast<u32>(AAudioStream_getChannelCount(stream));
    if (actual_channels == 0)
        actual_channels = static_cast<u32>(channel_count);
    auto actual_map = actual_channels == 1 ? ChannelMap::mono() : ChannelMap::stereo();
    record_stream->adopt_stream(stream);
    record_stream->set_specification(SampleSpecification { actual_rate, actual_map });

    if (auto started = record_stream->start(); started.is_error()) {
        warnln("AAudio: {}", started.error());
        promise->reject(Error::from_errno(EPERM));
        return promise;
    }

    warnln("AAudio: запись открыта, {} Гц, {} кан.", actual_rate, actual_channels);
    promise->resolve(move(record_stream));
    return promise;
}

}
