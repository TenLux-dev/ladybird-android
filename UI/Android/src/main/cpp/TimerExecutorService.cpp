/*
 * Copyright (c) 2023, Andrew Kaster <akaster@serenityos.org>
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include "ALooperEventLoopImplementation.h"
#include <AK/Mutex.h>
#include <LibCore/EventLoop.h>
#include <LibCore/EventReceiver.h>
#include <LibCore/ThreadEventQueue.h>
#include <jni.h>

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_TimerExecutorService_00024Timer_nativeRun(JNIEnv*, jobject /* thiz */, jlong, jlong);

extern "C" JNIEXPORT void JNICALL
Java_tech_tenlux_ladybird_TimerExecutorService_00024Timer_nativeRun(JNIEnv*, jobject /* thiz */, jlong native_data, jlong id)
{
    static Core::EventLoop s_event_loop; // Here to exist for this thread

    auto& event_loop_impl = *reinterpret_cast<Ladybird::ALooperEventLoopImplementation*>(native_data);
    auto& thread_data = event_loop_impl.thread_data();

    // Копируем получателя под замком: таймер может выстрелить одновременно с регистрацией/снятием.
    RefPtr<Core::EventReceiver> receiver;
    u64 generation = 0;
    {
        MutexLocker locker { Ladybird::EventLoopThreadData::timers_mutex() };
        if (auto timer_data = thread_data.timers.get(id); timer_data.has_value()) {
            receiver = timer_data->receiver.strong_ref();
            if (receiver)
                generation = receiver->timer_generation();
        }
    }

    if (!receiver)
        return;

    // Кладём событие таймера в очередь того потока, которому принадлежит получатель: сама
    // TimerExecutorService живёт в потоке Java-таймера. Generation обязателен: EventReceiver
    // отбрасывает таймерные события с чужой/устаревшей generation (иначе они все игнорируются).
    if (auto* thread_queue = thread_data.thread_queue)
        thread_queue->post_timer_event(receiver.ptr(), generation);
    // Flush the event loop on this thread to keep any garbage from building up
    if (auto num_events = s_event_loop.pump(Core::EventLoop::WaitMode::PollForEvents); num_events != 0) {
        dbgln("BUG: Processed {} events on Timer thread!", num_events);
    }
}
