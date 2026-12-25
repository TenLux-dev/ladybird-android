#include "CrashLog.h"

#include <AK/String.h>
#include <AK/StringView.h>
#include <fcntl.h>
#include <signal.h>
#include <stdio.h>
#include <string.h>
#include <unistd.h>
#include <jni.h>
#include <unwind.h>

namespace Ladybird {

static char s_crash_log_path[512] = { 0 };

static void copy_path(StringView view, char* buffer, size_t size)
{
    size_t length = view.length();
    if (length >= size)
        length = size - 1;
    if (length > 0)
        memcpy(buffer, view.characters_without_null_termination(), length);
    buffer[length] = '\0';
}

static void write_all(int fd, char const* data, size_t length)
{
    while (length > 0) {
        auto written = ::write(fd, data, length);
        if (written <= 0)
            return;
        data += written;
        length -= static_cast<size_t>(written);
    }
}

void append_crash_log(StringView crash_log_path, StringView text)
{
    if (crash_log_path.is_empty())
        return;
    char path[512];
    copy_path(crash_log_path, path, sizeof(path));
    int fd = ::open(path, O_CREAT | O_WRONLY | O_APPEND, 0600);
    if (fd < 0)
        return;
    write_all(fd, text.characters_without_null_termination(), text.length());
    ::close(fd);
}

// Android NDK не всегда даёт backtrace() из execinfo.h, поэтому собираем кадры
// через _Unwind_Backtrace — этого достаточно, чтобы увидеть адреса в libLadybird.so.
struct UnwindState {
    uintptr_t frames[64];
    int count { 0 };
};

static _Unwind_Reason_Code unwind_callback(struct _Unwind_Context* context, void* argument)
{
    auto* state = static_cast<UnwindState*>(argument);
    if (state->count >= 64)
        return _URC_END_OF_STACK;
    auto pc = _Unwind_GetIP(context);
    if (pc)
        state->frames[state->count++] = pc;
    return _URC_NO_REASON;
}

static void signal_handler(int signal_number, siginfo_t*, void*)
{
    if (s_crash_log_path[0] != '\0') {
        int fd = ::open(s_crash_log_path, O_CREAT | O_WRONLY | O_APPEND, 0600);
        if (fd >= 0) {
            char header[192];
            int length = snprintf(header, sizeof(header), "\n=== нативное падение: сигнал %d (%s) ===\n", signal_number, strsignal(signal_number));
            if (length > 0)
                write_all(fd, header, static_cast<size_t>(length));

            UnwindState state;
            _Unwind_Backtrace(unwind_callback, &state);
            for (int index = 0; index < state.count; index++) {
                char line[64];
                int written = snprintf(line, sizeof(line), "#%02d %p\n", index, reinterpret_cast<void*>(state.frames[index]));
                if (written > 0)
                    write_all(fd, line, static_cast<size_t>(written));
            }
            ::close(fd);
        }
    }

    // Отдаём сигнал системе, чтобы она сделала tombstone и убила процесс.
    ::signal(signal_number, SIG_DFL);
    ::raise(signal_number);
}

void install_native_crash_handler(StringView crash_log_path)
{
    copy_path(crash_log_path, s_crash_log_path, sizeof(s_crash_log_path));

    struct sigaction action;
    memset(&action, 0, sizeof(action));
    action.sa_sigaction = signal_handler;
    action.sa_flags = SA_SIGINFO;
    sigemptyset(&action.sa_mask);

    for (int signal_number : { SIGSEGV, SIGABRT, SIGBUS, SIGILL, SIGFPE })
        ::sigaction(signal_number, &action, nullptr);
}

}

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_CrashLog_installNativeCrashHandler(JNIEnv*, jobject, jstring path);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_CrashLog_installNativeCrashHandler(JNIEnv* env, jobject, jstring path)
{
    if (!path)
        return;
    auto* chars = env->GetStringUTFChars(path, nullptr);
    if (!chars)
        return;
    Ladybird::install_native_crash_handler(StringView { chars, __builtin_strlen(chars) });
    env->ReleaseStringUTFChars(path, chars);
}
