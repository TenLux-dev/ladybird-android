/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#pragma once

#include <AK/Function.h>
#include <LibWebView/Export.h>

namespace WebView {

// Whether the operating system lets the browser itself use the camera, whatever the user allows each site.
enum class CameraAuthorization : u8 {
    // The system asks the user the first time the browser asks it.
    NotDetermined,
    Authorized,
    Denied,
};

// The system's consent for the camera, which the UI process gets before any site may capture.
class WEBVIEW_API CameraAuthorizer {
    AK_ALLOC_WITH_KMALLOC;

public:
    virtual ~CameraAuthorizer() = default;

    virtual CameraAuthorization authorization() const = 0;

    // on_complete runs on the main thread, possibly before this returns.
    virtual void request_authorization(Function<void(CameraAuthorization)> on_complete) = 0;

    // Shows the user the setting that gives the browser the camera back.
    virtual void open_system_settings() = 0;
};

}
