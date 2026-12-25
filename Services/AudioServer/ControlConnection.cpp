/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include <AK/HashMap.h>
#include <AK/NeverDestroyed.h>
#include <AK/NonnullRefPtr.h>
#include <AK/NumericLimits.h>
#include <AK/RefPtr.h>
#include <AK/Time.h>
#include <AudioServer/ControlConnection.h>
#include <AudioServer/Tabs.h>
#include <LibCore/Process.h>
#include <LibCore/Timer.h>

namespace AudioServer {

static NeverDestroyed<HashMap<int, NonnullRefPtr<ControlConnection>>> s_connections;
static int s_next_client_id { 1 };

static int allocate_client_id()
{
    VERIFY(s_next_client_id != NumericLimits<int>::max());
    return s_next_client_id++;
}

// Android keeps one AudioServer process across WebContent swaps. The old WebContent's controller can go away
// before the new one has connected (av->habr), so keep the process alive for a grace period and exit only if no
// replacement controller arrives.
static constexpr i64 s_controller_grace_period_ms = 15'000;
static RefPtr<Core::Timer> s_controller_exit_timer;

static bool cancel_controller_exit_timer()
{
    if (!s_controller_exit_timer)
        return false;
    s_controller_exit_timer->stop();
    s_controller_exit_timer = nullptr;
    return true;
}

static void schedule_controller_exit()
{
    // A timer already counting down is left alone: a duplicate die() must not keep extending the grace period.
    if (s_controller_exit_timer)
        return;
    s_controller_exit_timer = Core::Timer::create_single_shot(AK::Duration::from_milliseconds(s_controller_grace_period_ms), [] {
        warnln("AudioServer: grace expired; exiting");
        Core::Process::terminate_immediately(0);
    });
    s_controller_exit_timer->start();
    warnln("AudioServer: no controller left; will exit in {} ms if none connects", s_controller_grace_period_ms);
}

ControlConnection::ControlConnection(NonnullOwnPtr<IPC::Transport> transport)
    : IPC::ConnectionFromClient<AudioServerControlClientEndpoint, AudioServerControlEndpoint>(*this, move(transport), allocate_client_id())
{
    // Keep the connection alive after its creator returns. On Android the old and the new renderer's control
    // connections can be open at the same time around a cross-origin swap.
    s_connections->set(client_id(), *this);
    // A controller that connects during the grace period owns the process again: stop the pending exit and let go
    // of the timer so it can neither fire later nor keep the process around.
    if (cancel_controller_exit_timer())
        warnln("AudioServer: new controller; exit timer cancelled");
}

ControlConnection::~ControlConnection() = default;

void ControlConnection::die()
{
    auto connection = s_connections->take(client_id());
    // Exit only with the last control connection: the old WebContent going away must not take down the
    // AudioServer process that already serves the new WebContent's controller. During an av->habr swap the old
    // WebContent dies before the new one connects, so arm a grace timer instead of exiting at once.
    if (!s_connections->is_empty()) {
        cancel_controller_exit_timer();
        return;
    }
    schedule_controller_exit();
}

Messages::AudioServerControl::ConnectNewClientResponse ControlConnection::connect_new_client(u64 tab_id)
{
    auto handle = Tabs::the().connect_client(tab_id);
    if (handle.is_error()) {
        dbgln("Failed to connect an audio client: {}", handle.error());
        return OptionalNone {};
    }
    return handle.release_value();
}

void ControlConnection::set_capture_permission(u64 tab_id, bool granted)
{
    Tabs::the().set_capture_permission(tab_id, granted);
}

void ControlConnection::capture_decided(u64 request_id, bool allowed)
{
    Tabs::the().capture_decided(request_id, allowed);
}

void ControlConnection::authorize_playback_group(u64 tab_id, Audio::PlaybackGroupId group)
{
    Tabs::the().set_playback_group_authorization(tab_id, group, Audio::PlaybackGroupAuthorization::Authorized);
}

void ControlConnection::revoke_playback_group(u64 tab_id, Audio::PlaybackGroupId group)
{
    Tabs::the().set_playback_group_authorization(tab_id, group, Audio::PlaybackGroupAuthorization::Unauthorized);
}

void ControlConnection::mute_playback_group(u64 tab_id, Audio::PlaybackGroupId group)
{
    Tabs::the().set_playback_group_mute_state(tab_id, group, Audio::PlaybackGroupMuteState::Muted);
}

void ControlConnection::unmute_playback_group(u64 tab_id, Audio::PlaybackGroupId group)
{
    Tabs::the().set_playback_group_mute_state(tab_id, group, Audio::PlaybackGroupMuteState::Unmuted);
}

}
