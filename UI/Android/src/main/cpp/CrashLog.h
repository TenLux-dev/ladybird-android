#pragma once

#include <AK/StringView.h>

namespace Ladybird {

// Ставит обработчики фатальных сигналов, чтобы падение нативной части
// оставляло след в файле: logcat быстро прокручивается, а файл остаётся.
void install_native_crash_handler(StringView crash_log_path);
// Дописать строку в файл отчётов о сбоях (используется и из Java-обработчика).
void append_crash_log(StringView crash_log_path, StringView text);

}
