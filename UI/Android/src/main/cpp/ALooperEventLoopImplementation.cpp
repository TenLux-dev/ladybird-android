/*
 * Copyright (c) 2023, Andrew Kaster <akaster@serenityos.org>
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include "ALooperEventLoopImplementation.h"
#include "JNIHelpers.h"
#include <AK/Time.h>
#include <LibCore/EventLoop.h>
#include <LibCore/Notifier.h>
#include <LibCore/ThreadEventQueue.h>
#include <android/log.h>
#include <android/looper.h>
#include <fcntl.h>
#include <jni.h>

namespace Ladybird {

// В сервисных процессах нет Java-планировщика (TimerExecutorService), который будит ALooper:
// поэтому в режиме сервиса используем короткий таймаут, чтобы ThreadEventQueue регулярно обрабатывал таймеры.
static Atomic<bool> s_service_mode { false };
void set_service_pump_mode(bool enabled) { s_service_mode.store(enabled, MemoryOrder::memory_order_release); }

EventLoopThreadData& EventLoopThreadData::the()
{
    static thread_local EventLoopThreadData s_thread_data { {}, {}, &Core::ThreadEventQueue::current() };
    return s_thread_data;
}

EventLoopThreadData::~EventLoopThreadData()
{
    Core::ThreadEventQueue::destroy_current();
}

Mutex& EventLoopThreadData::timers_mutex()
{
    static Mutex s_timers_mutex;
    return s_timers_mutex;
}

static ALooperEventLoopImplementation& current_impl()
{
    return as<ALooperEventLoopImplementation>(Core::EventLoop::current().impl());
}

static int looper_callback(int fd, int events, void* data);

ALooperEventLoopManager::ALooperEventLoopManager(jobject timer_service)
    : m_timer_service(timer_service)
{
    JavaEnvironment env(global_vm);

    jclass timer_class = env.get()->FindClass("tech/tenlux/ladybird/TimerExecutorService$Timer");
    if (!timer_class) {
        warnln("ALooperEventLoop: не найден класс Timer (Java-исключение?), таймеры отключаем");
        return;
    }
    m_timer_class = reinterpret_cast<jclass>(env.get()->NewGlobalRef(timer_class));
    env.get()->DeleteLocalRef(timer_class);

    m_timer_constructor = env.get()->GetMethodID(m_timer_class, "<init>", "(J)V");
    if (!m_timer_constructor)
        warnln("ALooperEventLoop: нет конструктора Timer, таймеры отключаем");

    jclass timer_service_class = env.get()->GetObjectClass(m_timer_service);

    m_register_timer = env.get()->GetMethodID(timer_service_class, "registerTimer", "(Ltech/tenlux/ladybird/TimerExecutorService$Timer;ZJ)J");
    if (!m_register_timer)
        warnln("ALooperEventLoop: нет registerTimer, таймеры отключаем");

    m_unregister_timer = env.get()->GetMethodID(timer_service_class, "unregisterTimer", "(J)V");
    if (!m_unregister_timer)
        warnln("ALooperEventLoop: нет unregisterTimer");
    env.get()->DeleteLocalRef(timer_service_class);

    auto ret = pipe2(m_pipe, O_CLOEXEC | O_NONBLOCK);
    VERIFY(ret == 0);

    m_main_looper = ALooper_forThread();
    VERIFY(m_main_looper);
    ALooper_acquire(m_main_looper);

    ret = ALooper_addFd(m_main_looper, m_pipe[0], ALOOPER_POLL_CALLBACK, ALOOPER_EVENT_INPUT, &looper_callback, this);
    VERIFY(ret == 1);
}

ALooperEventLoopManager::~ALooperEventLoopManager()
{
    JavaEnvironment env(global_vm);

    env.get()->DeleteGlobalRef(m_timer_service);
    env.get()->DeleteGlobalRef(m_timer_class);

    ALooper_removeFd(m_main_looper, m_pipe[0]);
    ALooper_release(m_main_looper);

    ::close(m_pipe[0]);
    ::close(m_pipe[1]);
}

NonnullOwnPtr<Core::EventLoopImplementation> ALooperEventLoopManager::make_implementation()
{
    return ALooperEventLoopImplementation::create();
}

intptr_t ALooperEventLoopManager::register_timer(Core::EventReceiver& receiver, AK::Duration interval, bool should_reload)
{
    if (!m_register_timer || !m_timer_constructor || !m_timer_class)
        return -1;

    JavaEnvironment env(global_vm);
    auto& thread_data = EventLoopThreadData::the();

    auto timer = env.get()->NewObject(m_timer_class, m_timer_constructor, reinterpret_cast<long>(&current_impl()));

    long millis = interval.to_ceiled_milliseconds();
    // Java ScheduledExecutorService бросает IllegalArgumentException при нулевой задержке,
    // а HTML-цикл событий планирует задачи с интервалом 0 — поднимаем до 1 мс.
    if (millis < 1)
        millis = 1;
    long timer_id = env.get()->CallLongMethod(m_timer_service, m_register_timer, timer, !should_reload, millis);

    {
        MutexLocker locker { EventLoopThreadData::timers_mutex() };
        thread_data.timers.set(timer_id, TimerData { receiver.make_weak_ptr() });
    }

    return timer_id;
}

void ALooperEventLoopManager::unregister_timer(intptr_t timer_id)
{
    auto& thread_data = EventLoopThreadData::the();
    Optional<TimerData> timer;
    {
        MutexLocker locker { EventLoopThreadData::timers_mutex() };
        timer = thread_data.timers.take(timer_id);
    }
    if (timer.has_value() && m_unregister_timer) {
        JavaEnvironment env(global_vm);
        env.get()->CallVoidMethod(m_timer_service, m_unregister_timer, timer_id);
    }
}

void ALooperEventLoopManager::register_notifier(Core::Notifier& notifier)
{
    EventLoopThreadData::the().notifiers.set(&notifier);
    current_impl().register_notifier(notifier);
}

void ALooperEventLoopManager::unregister_notifier(Core::Notifier& notifier)
{
    EventLoopThreadData::the().notifiers.remove(&notifier);
    current_impl().unregister_notifier(notifier);
}

void ALooperEventLoopManager::did_post_event()
{
    int msg = 0xCAFEBABE;
    (void)write(m_pipe[1], &msg, sizeof(msg));
}

int looper_callback(int fd, int events, void* data)
{
    auto& manager = *static_cast<ALooperEventLoopManager*>(data);

    if (events & ALOOPER_EVENT_INPUT) {
        int msg = 0;
        while (read(fd, &msg, sizeof(msg)) == sizeof(msg)) {
            // Do nothing, we don't actually care what the message was, just that it was posted
        }
        manager.on_did_post_event();
    }
    return 1;
}

void ALooperEventLoopImplementation::warn_if_wrong_thread(char const* what) const
{
    if (!m_owner_thread.is_current_thread())
        warnln("ALooperEventLoop: {} вызван из чужого потока (это гонка)", what);
}

ALooperEventLoopImplementation::ALooperEventLoopImplementation()
    : m_event_loop(ALooper_prepare(0))
    , m_thread_data(&EventLoopThreadData::the())
{
    m_owner_thread = AK::ThreadID::current();
    ALooper_acquire(m_event_loop);
}

ALooperEventLoopImplementation::~ALooperEventLoopImplementation()
{
    ALooper_release(m_event_loop);
}

EventLoopThreadData& ALooperEventLoopImplementation::thread_data()
{
    return *m_thread_data;
}

int ALooperEventLoopImplementation::exec()
{
    while (!m_exit_requested.load(MemoryOrder::memory_order_acquire))
        pump(PumpMode::WaitForEvents);
    return m_exit_code;
}

size_t ALooperEventLoopImplementation::pump(Core::EventLoopImplementation::PumpMode mode)
{
    auto num_events = Core::ThreadEventQueue::current().process();

    int timeout_ms = mode == Core::EventLoopImplementation::PumpMode::WaitForEvents ? -1 : 0;
    if (timeout_ms < 0 && s_service_mode.load(MemoryOrder::memory_order_acquire))
        timeout_ms = 10;
    int ret;
    do {
        ret = ALooper_pollOnce(timeout_ms, nullptr, nullptr, nullptr);
    } while (ret == ALOOPER_POLL_CALLBACK);

    // Ожидаем только callback-события, но чужой fd без ALOOPER_POLL_CALLBACK не должен валить процесс.
    if (ret > 0)
        warnln("ALooperEventLoop: неожиданный fd {} в главном looper, пропускаем", ret);

    if (ret == ALOOPER_POLL_ERROR)
        m_exit_requested.store(true, MemoryOrder::memory_order_release);

    num_events += Core::ThreadEventQueue::current().process();
    return num_events;
}

void ALooperEventLoopImplementation::quit(int code)
{
    m_exit_code = code;
    m_exit_requested.store(true, MemoryOrder::memory_order_release);
    wake();
}

void ALooperEventLoopImplementation::wake()
{
    ALooper_wake(m_event_loop);
}

static int notifier_callback(int fd, int events, void* data)
{
    auto* notifier_pointer = static_cast<Core::Notifier*>(data);
    auto& live_notifiers = EventLoopThreadData::the().notifiers;

    // LB218: ALooper может доставить уже поставленный в очередь callback для fd, который успели снять через
    // ALooper_removeFd, а сам Notifier — уничтожить (например, при пачке завершений запросов/таймеров во время
    // логина или навигации). Сырой data тогда указывает на освобождённый объект. Сначала проверяем участие
    // указателя в живом реестре текущего потока (contains не разыменовывает data), только потом берём RefPtr.
    if (!live_notifiers.contains(notifier_pointer)) {
        static Atomic<u64> s_stale_notifier_callbacks { 0 };
        auto count = s_stale_notifier_callbacks.fetch_add(1, MemoryOrder::memory_order_relaxed) + 1;
        if (count == 1 || count % 256 == 0)
            warnln("ALooperEventLoop: пропущен устаревший notifier_callback fd={} data={} (всего {})", fd, data, count);
        return 1;
    }

    auto& notifier = *notifier_pointer;
    // Адрес мог быть переиспользован новым Notifier. Сверка fd не даёт принять чужое событие за валидное;
    // живой Notifier с тем же адресом и fd — уже актуальный владелец этого дескриптора.
    if (notifier.fd() != fd) {
        static Atomic<u64> s_stale_notifier_fd_mismatches { 0 };
        auto count = s_stale_notifier_fd_mismatches.fetch_add(1, MemoryOrder::memory_order_relaxed) + 1;
        if (count == 1 || count % 256 == 0)
            warnln("ALooperEventLoop: пропущен notifier_callback со старым fd={} (сейчас {}, всего {})", fd, notifier.fd(), count);
        return 1;
    }

    // NB: держим notifier живым на время dispatch. on_activation может уронить последний RefPtr
    // (например, Request::on_finish обнуляет read_notifier/read_stream при завершении загрузки);
    // без этого Function on_activation уничтожается внутри собственного вызова и ловит
    // VERIFY(may_defer || !called_from_inside_function) в AK::Function::clear → SIGTRAP.
    NonnullRefPtr<Core::Notifier> keep_alive { notifier };

    Core::NotificationType type = Core::NotificationType::None;
    if (events & ALOOPER_EVENT_INPUT)
        type |= Core::NotificationType::Read;
    if (events & ALOOPER_EVENT_OUTPUT)
        type |= Core::NotificationType::Write;
    if (events & ALOOPER_EVENT_HANGUP)
        type |= Core::NotificationType::HangUp;
    if (events & ALOOPER_EVENT_ERROR)
        type |= Core::NotificationType::Error;

    if (type != Core::NotificationType::None) {
        Core::NotifierActivationEvent event;
        notifier.dispatch_event(event);
    }

    // Wake up from ALooper_pollAll, and service this event on the event queue
    current_impl().wake();

    return 1;
}

void ALooperEventLoopImplementation::register_notifier(Core::Notifier& notifier)
{
    auto event_flags = 0;
    switch (notifier.type()) {
    case Core::Notifier::Type::Read:
        event_flags = ALOOPER_EVENT_INPUT;
        break;
    case Core::Notifier::Type::Write:
        event_flags = ALOOPER_EVENT_OUTPUT;
        break;
    case Core::Notifier::Type::Error:
        event_flags = ALOOPER_EVENT_ERROR;
        break;
    case Core::Notifier::Type::HangUp:
        event_flags = ALOOPER_EVENT_HANGUP;
        break;
    case Core::Notifier::Type::None:
        // Неизвестный тип — не повод падать: слушаем только сигнал ошибки.
        event_flags = ALOOPER_EVENT_ERROR;
        break;
    }

    auto ret = ALooper_addFd(m_event_loop, notifier.fd(), ALOOPER_POLL_CALLBACK, event_flags, &notifier_callback, &notifier);
    if (ret != 1)
        warnln("ALooperEventLoop: не удалось добавить fd {} в looper (ret={})", notifier.fd(), ret);
}

void ALooperEventLoopImplementation::unregister_notifier(Core::Notifier& notifier)
{
    ALooper_removeFd(m_event_loop, notifier.fd());
}

}
