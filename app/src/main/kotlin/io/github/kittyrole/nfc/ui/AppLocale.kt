/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfc.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/**
 * Per-app language, backed by AppCompat's application-locales API so the choice
 * is persisted and surfaced in the system "App languages" settings.
 */
object AppLocale {

    /**
     * Supported language options. An empty [tag] means "follow the system".
     * [nativeName] is the language's own name (autonym), shown untranslated so
     * users can always find their language.
     */
    enum class Option(val tag: String, val nativeName: String) {
        SYSTEM("", ""),
        ENGLISH("en", "English"),
        CHINESE_TW("zh-TW", "繁體中文"),
        CHINESE_CN("zh-CN", "简体中文"),
        JAPANESE("ja", "日本語"),
        KOREAN("ko", "한국어"),
        SPANISH("es", "Español"),
        PORTUGUESE_BR("pt-BR", "Português (Brasil)"),
        GERMAN("de", "Deutsch"),
        FRENCH("fr", "Français"),
        RUSSIAN("ru", "Русский"),
        VIETNAMESE("vi", "Tiếng Việt"),
        THAI("th", "ไทย"),
    }

    /** The language currently applied to the app. */
    fun current(): Option {
        val locales = AppCompatDelegate.getApplicationLocales()
        if (locales.isEmpty) return Option.SYSTEM
        val locale = locales[0] ?: return Option.SYSTEM
        val lang = locale.language
        if (lang == "zh") {
            val simplified = locale.script == "Hans" || locale.country in setOf("CN", "SG")
            return if (simplified) Option.CHINESE_CN else Option.CHINESE_TW
        }
        return Option.entries.firstOrNull { it != Option.SYSTEM && it.tag.substringBefore('-') == lang }
            ?: Option.SYSTEM
    }

    /** Apply and persist [option], recreating activities as needed. */
    fun apply(option: Option) {
        val list = if (option == Option.SYSTEM) {
            LocaleListCompat.getEmptyLocaleList()
        } else {
            LocaleListCompat.forLanguageTags(option.tag)
        }
        AppCompatDelegate.setApplicationLocales(list)
    }
}
