/*
 * Copyright (c) 2024, Andrew Kaster <andrew@ladybird.org>
 *
 * SPDX-License-Identifier: BSD-2-Clause
 */

#pragma once

#include <AK/Function.h>
#include <AK/HashMap.h>
#include <AK/HashTable.h>
#include <AK/Utf16FlyString.h>
#include <LibGfx/Font/FontCatalog.h>
#include <LibGfx/Font/FontDatabase.h>
#include <LibGfx/Font/Typeface.h>

namespace Gfx {

class PathFontProvider final : public SystemFontProvider {
    AK_MAKE_NONCOPYABLE(PathFontProvider);
    AK_MAKE_NONMOVABLE(PathFontProvider);

public:
    AK_ALLOC_WITH_KMALLOC;

    PathFontProvider();
    virtual ~PathFontProvider() override;

    void load_all_fonts_from_uri(StringView);
    static void for_each_typeface_in_uri(StringView, HashTable<String>& loaded_paths, Function<void(String const& path, u32 ttc_index, FontFileFormat, NonnullRefPtr<Typeface>)>);

    virtual RefPtr<Gfx::Font> get_font(Utf16FlyString const& family, float point_size, unsigned weight, unsigned width, unsigned slope, Optional<FontVariationSettings> const& font_variation_settings = {}, Optional<Gfx::ShapeFeatures> const& shape_features = {}) override;
#if defined(AK_OS_ANDROID)
    // На Android нет системного матчера шрифтов (fontconfig/DirectWrite/CoreText), поэтому
    // покрытие кодпоинта ищем среди загруженных шрифтов — иначе эмодзи и символы остаются «тофу».
    virtual RefPtr<Gfx::Font> get_font_for_code_point(u32 code_point, StringView base_family, float point_size, u16 weight, u16 width, u8 slope, bool prefer_color_emoji) override;
#endif
    virtual void for_each_typeface_with_family_name(Utf16FlyString const& family_name, Function<void(Typeface const&)>) override;

private:
    HashMap<Utf16FlyString, Vector<NonnullRefPtr<Typeface>>, AK::ASCIICaseInsensitiveUtf16FlyStringTraits> m_typeface_by_family;

    // Tracks files we've already loaded, to avoid mmap'ing the same .ttf/.otf/.ttc
    // multiple times when overlapping font directories are walked (fontconfig commonly
    // returns nested entries like /usr/share/fonts and /usr/share/fonts/truetype).
    HashTable<String> m_loaded_paths;
#if defined(AK_OS_ANDROID)
    // Путь к файлу начертания: нужен, чтобы отличить NotoColorEmojiFlags.ttf от основного эмодзи-шрифта.
    HashMap<Typeface const*, String> m_path_by_typeface;
    // Кэш найденного начертания по кодпоинту: подбор перебором стоит дорого.
    HashMap<u32, NonnullRefPtr<Typeface>> m_typeface_by_code_point;
#endif
};

}
