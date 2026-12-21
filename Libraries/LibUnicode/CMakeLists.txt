set(SOURCES
    Bidi.cpp
    Calendar.cpp
    Calendars/AdjustedEraCalendar.cpp
    Calendars/ChineseDangiCalendar.cpp
    CaseMapping.cpp
    CharacterTypes.cpp
    Collator.cpp
    CurrencyCode.cpp
    DateTimeFormat.cpp
    DateTimeFormatExports.cpp
    DisplayNames.cpp
    DurationFormat.cpp
    FullwidthMapping.cpp
    ICU.cpp
    IDNA.cpp
    IntlExports.cpp
    ListFormat.cpp
    Locale.cpp
    Normalize.cpp
    NumberFormat.cpp
    NumberFormatExports.cpp
    PluralRules.cpp
    RelativeTimeFormat.cpp
    RelativeTimeFormatExports.cpp
    Segmenter.cpp
    String.cpp
    TimeZone.cpp
    UnicodeKeywords.cpp
    Utf16String.cpp
)

set(GENERATED_SOURCES ${CURRENT_LIB_GENERATED})

ladybird_lib(LibUnicode unicode)

target_link_libraries(LibUnicode PRIVATE ICU::i18n ICU::uc ICU::data)

if (ANDROID AND BUILD_SHARED_LIBS)
    # Android: the stock ICU data archive is ~26 MiB of locale data. Trim it at build time
    # (see trim_icu_data.py) and compile the trimmed package into LibUnicode; the archive
    # from ICU::data is still on the link line but its only member (icudt78_dat) is already
    # defined by our object, so it is not pulled in.
    find_package(Python3 REQUIRED COMPONENTS Interpreter)
    get_target_property(_icu_data_archive ICU::data IMPORTED_LOCATION_RELEASE)
    if (NOT _icu_data_archive)
        get_target_property(_icu_data_archive ICU::data IMPORTED_LOCATION)
    endif()
    if (NOT _icu_data_archive)
        set(_icu_data_archive "${ICU_DATA_LIBRARY_RELEASE}")
    endif()
    if (NOT _icu_data_archive)
        message(FATAL_ERROR "Unable to locate the ICU data archive for trimming")
    endif()
    set(_icu_trim_dir "${CMAKE_CURRENT_BINARY_DIR}/icu-data-trim")
    set(_icu_trim_dat "${_icu_trim_dir}/icudt78l.dat")
    set(_icu_trim_c "${_icu_trim_dir}/icudt78l_dat_trimmed.c")
    add_custom_command(
        OUTPUT "${_icu_trim_c}"
        COMMAND "${CMAKE_COMMAND}" -E make_directory "${_icu_trim_dir}"
        COMMAND "${Python3_EXECUTABLE}" "${CMAKE_CURRENT_SOURCE_DIR}/trim_icu_data.py" "${_icu_data_archive}" "${_icu_trim_dat}" "${_icu_trim_c}"
        DEPENDS "${CMAKE_CURRENT_SOURCE_DIR}/trim_icu_data.py"
        COMMENT "Trimming ICU data for Android (keeping root/en/ru locales)"
        VERBATIM
    )
    add_library(icudata_trimmed OBJECT "${_icu_trim_c}")
    set_target_properties(icudata_trimmed PROPERTIES POSITION_INDEPENDENT_CODE ON)
    target_sources(LibUnicode PRIVATE $<TARGET_OBJECTS:icudata_trimmed>)
    add_dependencies(LibUnicode icudata_trimmed)
endif()

import_rust_crate(MANIFEST_PATH Rust/Cargo.toml CRATE_NAME libunicode_rust FEATURES allocator idna FFI_HEADER RustFFI.h)
target_link_libraries(LibUnicode PRIVATE libunicode_rust)

# FIXME: Add support for building LibGfx in sanitize
#   lld-link: error: /failifmismatch: mismatch detected for 'annotate_string':
#   >>> lagom-unicode.lib(TimeZone.cpp.obj) has value 1
#   >>> lagom-gfx.lib(PaintingSurface.cpp.obj) has value 0
if (WIN32 AND ENABLE_ADDRESS_SANITIZER)
    target_compile_options(LibUnicode PRIVATE -fno-sanitize=address)
endif()
