/*
 * Copyright (c) 2026-present, the Ladybird developers.
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#include <RequestServer/CertificateBundle.h>

// Android: системного хранилища сертификатов в стиле Linux (/etc/ssl) нет.
namespace RequestServer {

Optional<ByteString> find_system_certificate_bundle()
{
    return {};
}

}
