/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfcuid.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/**
 * Per-app language, backed by AppCompat's application-locales API so the choice
 * is persisted and surfaced in the system "App languages" settings.
 */
object AppLocale {

    /** Supported language options. An empty [tag] means "follow the system". */
    enum class Option(val tag: String) {
        SYSTEM(""),
        ENGLISH("en"),
        CHINESE_TW("zh-TW"),
    }

    /** The language currently applied to the app. */
    fun current(): Option {
        val locales = AppCompatDelegate.getApplicationLocales()
        if (locales.isEmpty) return Option.SYSTEM
        val tag = locales.toLanguageTags()
        return when {
            tag.startsWith("zh") -> Option.CHINESE_TW
            tag.startsWith("en") -> Option.ENGLISH
            else -> Option.SYSTEM
        }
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
