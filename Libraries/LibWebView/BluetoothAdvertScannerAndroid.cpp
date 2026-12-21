/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

// Android: BLE-сканирование для WebAuthn hybrid на Android не реализовано (BlueZ/dbus нет).
// Ничего не удалено — файл-заглушка. // Android:

#include <LibWebView/BluetoothAdvertScanner.h>

namespace WebView {

bool BluetoothAdvertScanner::is_supported()
{
    return false;
}

OwnPtr<BluetoothAdvertScanner> BluetoothAdvertScanner::create()
{
    return {};
}

}
