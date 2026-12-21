/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

// Android: WebAuthn/пасс-ключи на Android не реализованы (keyring и dbus недоступны),
// платформа сообщает «никакого backend». Ничего не удалено — файл-заглушка. // Android:

#include <LibWebView/PlatformAuthenticatorBackend.h>

namespace WebView {

OwnPtr<PlatformAuthenticatorBackend> PlatformAuthenticatorBackend::create()
{
    return {};
}

}
