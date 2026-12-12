/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfc.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

/** Small app-wide preferences (synchronous reads, observable as flows). */
object AppSettings {
    private const val PREFS = "app_settings"
    private const val SHOW_RANDOM = "show_random_option"
    private const val APP_LOCK = "biometric_lock"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Whether the "Random UID" (stop emulating) entry is shown in the list, widget and tile picker. */
    fun showRandomOption(context: Context): Boolean = prefs(context).getBoolean(SHOW_RANDOM, false)
    fun setShowRandomOption(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean(SHOW_RANDOM, value).apply()

    fun showRandomOptionFlow(context: Context): Flow<Boolean> = booleanFlow(context, SHOW_RANDOM, false)

    /** Require fingerprint / device credential to open the app. */
    fun appLock(context: Context): Boolean = prefs(context).getBoolean(APP_LOCK, false)
    fun setAppLock(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean(APP_LOCK, value).apply()

    private fun booleanFlow(context: Context, key: String, default: Boolean): Flow<Boolean> = callbackFlow {
        val p = prefs(context)
        trySend(p.getBoolean(key, default))
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { sp, k ->
            if (k == key) trySend(sp.getBoolean(key, default))
        }
        p.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { p.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate()
}
