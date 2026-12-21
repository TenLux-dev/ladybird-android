#include <AudioServer/PlatformAudio.h>

#include <AK/String.h>
#include <AK/StringView.h>
#include <AK/Vector.h>
#include <jni.h>
#include <string.h>

extern JavaVM* global_vm;

namespace Audio {

static AudioDeviceListCallback s_device_list_callback;
static jobject s_audio_devices_bridge = nullptr;
static jclass s_audio_devices_bridge_class = nullptr;

void report_devices_from_java();

static ByteString to_byte_string(StringView view)
{
    return MUST(String::from_utf8(view)).to_byte_string();
}

void report_devices_from_java()
{
    if (!s_device_list_callback)
        return;

    auto* cls = s_audio_devices_bridge_class;
    if (!cls || !s_audio_devices_bridge) {
        s_device_list_callback(AudioDeviceEnumeration {});
        return;
    }

    JavaVM* vm = global_vm;
    JNIEnv* env = nullptr;
    if (!vm || vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        if (vm && vm->AttachCurrentThread(&env, nullptr) != JNI_OK)
            return;
    }

    auto* method = env->GetMethodID(cls, "listDevices", "()Ljava/lang/String;");
    if (!method) {
        env->ExceptionClear();
        s_device_list_callback(AudioDeviceEnumeration {});
        return;
    }
    auto* result = static_cast<jstring>(env->CallObjectMethod(s_audio_devices_bridge, method));
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        s_device_list_callback(AudioDeviceEnumeration {});
        return;
    }
    if (!result) {
        s_device_list_callback(AudioDeviceEnumeration {});
        return;
    }

    auto const* chars = env->GetStringUTFChars(result, nullptr);
    AudioDeviceEnumeration enumeration;
    if (chars) {
        StringView text { chars, strlen(chars) };
        for (auto line : text.split_view('\n')) {
            if (line.is_empty())
                continue;
            Vector<StringView, 8> parts;
            size_t start = 0;
            while (start <= line.length()) {
                auto end = line.find('\t', start);
                if (!end.has_value()) {
                    parts.append(line.substring_view(start));
                    break;
                }
                parts.append(line.substring_view(start, end.value() - start));
                start = end.value() + 1;
            }
            if (parts.size() < 7)
                continue;
            AudioDeviceInfo info;
            auto direction = parts[0];
            info.dom_device_id = ByteString::formatted("{}{}", direction == "I" ? "input:"sv : "output:"sv, parts[1]);
            info.label = to_byte_string(parts[2]);
            info.group_id = to_byte_string(parts[3]);
            info.sample_rate_hz = parts[4].to_number<u32>().value_or(48000);
            info.channel_count = parts[5].to_number<u32>().value_or(1);
            info.is_default = parts[6] == "1"sv;
            if (direction == "I")
                enumeration.inputs.append(move(info));
            else
                enumeration.outputs.append(move(info));
        }
        env->ReleaseStringUTFChars(result, chars);
    }
    env->DeleteLocalRef(result);

    s_device_list_callback(move(enumeration));
}

void watch_platform_audio_devices(AudioDeviceListCallback on_device_list)
{
    s_device_list_callback = move(on_device_list);
    report_devices_from_java();
}

}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_AudioDevicesBridge_nativeRegister(JNIEnv*, jobject);
extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_AudioDevicesBridge_nativeDeviceListChanged(JNIEnv*, jobject);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_AudioDevicesBridge_nativeRegister(JNIEnv* env, jobject thiz)
{
    if (Audio::s_audio_devices_bridge)
        return;
    Audio::s_audio_devices_bridge = env->NewGlobalRef(thiz);
    auto* cls = env->GetObjectClass(thiz);
    Audio::s_audio_devices_bridge_class = reinterpret_cast<jclass>(env->NewGlobalRef(cls));
    env->DeleteLocalRef(cls);
}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_AudioDevicesBridge_nativeDeviceListChanged(JNIEnv*, jobject)
{
    Audio::report_devices_from_java();
}
