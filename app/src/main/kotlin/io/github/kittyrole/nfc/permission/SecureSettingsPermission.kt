/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfc.permission

import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import rikka.shizuku.Shizuku

private const val TAG = "SecurePermission"
private const val PERMISSION = android.Manifest.permission.WRITE_SECURE_SETTINGS

/** Outcome of an attempt to acquire WRITE_SECURE_SETTINGS. */
sealed interface GrantResult {
    data object Granted : GrantResult
    data object ShizukuNotRunning : GrantResult
    data object ShizukuNoPermission : GrantResult
    data class Failed(val message: String) : GrantResult
}

/**
 * Helpers around the signature-level WRITE_SECURE_SETTINGS permission, which an
 * ordinary app cannot be granted at install time. Two grant paths are offered:
 * Shizuku (one tap, if installed + authorized) and manual ADB (always works).
 */
object SecureSettingsPermission {

    const val SHIZUKU_REQUEST_CODE = 4001

    fun isGranted(context: Context): Boolean =
        context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    private val granted = MutableStateFlow(false)

    /** Live grant state shared by the app and the widget; updated by [refresh]. */
    fun grantedFlow(context: Context): StateFlow<Boolean> {
        refresh(context)
        return granted
    }

    /** Re-read the grant, which can change behind our back (e.g. via ADB). */
    fun refresh(context: Context) {
        granted.value = isGranted(context)
    }

    /** The exact command the user can paste into an ADB shell. */
    fun adbCommand(context: Context): String =
        "adb shell pm grant ${context.packageName} $PERMISSION"

    // ---- Shizuku ----------------------------------------------------------

    /** True if the Shizuku service is running and its binder is alive. */
    fun isShizukuAvailable(): Boolean = try {
        Shizuku.pingBinder()
    } catch (t: Throwable) {
        Log.i(TAG, "Shizuku not available: ${t.message}")
        false
    }

    fun isShizukuPermissionGranted(): Boolean = try {
        !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (t: Throwable) {
        false
    }

    /** Ask Shizuku for runtime permission to use its service. */
    fun requestShizukuPermission() {
        runCatching { Shizuku.requestPermission(SHIZUKU_REQUEST_CODE) }
    }

    /**
     * Run `pm grant` through the Shizuku privileged shell. Must be called off the
     * main thread. Returns the resulting [GrantResult].
     */
    fun grantViaShizuku(context: Context): GrantResult {
        if (isGranted(context)) return GrantResult.Granted
        if (!isShizukuAvailable()) return GrantResult.ShizukuNotRunning
        if (!isShizukuPermissionGranted()) return GrantResult.ShizukuNoPermission
        return try {
            val cmd = "pm grant ${context.packageName} $PERMISSION"
            // Shizuku.newProcess is @hide; reach it reflectively.
            val method = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java,
            ).apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val process = method.invoke(
                null,
                arrayOf("sh", "-c", cmd),
                null,
                null,
            ) as Process
            val exit = process.waitFor()
            val err = process.errorStream.bufferedReader().use { it.readText() }.trim()
            when {
                isGranted(context) -> GrantResult.Granted
                exit == 0 -> GrantResult.Granted
                else -> GrantResult.Failed(err.ifEmpty { "exit=$exit" })
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Shizuku grant failed", t)
            GrantResult.Failed(t.message ?: t.javaClass.simpleName)
        }
    }
}
