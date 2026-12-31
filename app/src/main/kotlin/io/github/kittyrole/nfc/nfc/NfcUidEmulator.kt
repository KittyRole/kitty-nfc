/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 *
 * The emulation mechanism (OEM extension + vendor-NCI CORE_SET_CONFIG of
 * LA_NFCID1) is adapted from the open-source PixelCardEmulator project.
 * See README "Credits".
 */
package io.github.kittyrole.nfc.nfc

import android.content.Context
import io.github.kittyrole.nfc.permission.SecureSettingsPermission
import android.nfc.NfcAdapter
import android.os.SystemClock
import android.util.Log
import java.lang.reflect.Method

private const val TAG = "NfcUidEmulator"

/** Result of a start/stop emulation attempt. */
sealed interface EmulateResult {
    data object Success : EmulateResult

    /** NFC is turned off; the user must enable it first. */
    data object NfcDisabled : EmulateResult

    /** The attempt failed; [reason] is a human-readable, localizable-upstream hint key. */
    data class Failure(val reason: String) : EmulateResult
}

/**
 * Emulates a chosen NFC-A UID (NFCID1) on this device, without root, using
 * privileged platform APIs reached by reflection.
 *
 * Two routes are attempted, in order:
 *  1. The Android 15+ OEM extension `NfcAdapter.getNfcOemExtension()
 *     .emulateNfcTechnologyATag(...)`.
 *  2. A vendor-NCI fallback that writes `LA_NFCID1 (0x33)` via
 *     `NfcAdapter.sendVendorNciMessage(...)`, snapshotting the original config
 *     first so it can be restored on stop.
 *
 * Every reflective call is guarded: a missing/blocked API yields a
 * [EmulateResult.Failure] instead of a crash. Needs WRITE_SECURE_SETTINGS,
 * granted out-of-band (ADB or Shizuku).
 */
class NfcUidEmulator(private val appContext: Context) {

    private val adapter: NfcAdapter? get() = NfcAdapter.getDefaultAdapter(appContext)

    /** Start presenting [uidHex] (hex, e.g. "04:A2:3F:1C") to readers. */
    fun start(uidHex: String): EmulateResult {
        val uid = parseUid(uidHex) ?: return EmulateResult.Failure("invalid_uid")
        val nfc = adapter ?: return EmulateResult.Failure("no_nfc")
        if (!nfc.isEnabled) return EmulateResult.NfcDisabled
        if (!SecureSettingsPermission.isGranted(appContext)) return EmulateResult.Failure("no_permission")

        val profile = DeviceCatalog.profileForThisDevice()

        // Route 1: OEM extension (preferred).
        when (val r = oemEmulate(nfc, enabled = true, uid = uid, profile = profile)) {
            is EmulateResult.Success -> return r
            is EmulateResult.NfcDisabled -> return r
            is EmulateResult.Failure -> Log.i(TAG, "OEM path unavailable: ${r.reason}; trying vendor NCI")
        }

        // Route 2: vendor-NCI fallback.
        return rawNci.start(nfc, uid, profile)
    }

    /** Stop emulation and restore the controller to its original state. */
    fun stop(): EmulateResult {
        val nfc = adapter ?: return EmulateResult.Success
        // Tear down both routes, whichever may be active; one success is enough.
        val oem = oemEmulate(nfc, enabled = false, uid = ByteArray(0), profile = DeviceCatalog.CTS_TYPE4A)
        val raw = rawNci.stop(nfc)
        return if (oem is EmulateResult.Success || raw is EmulateResult.Success) EmulateResult.Success
        else EmulateResult.Failure("stop_failed")
    }

    /**
     * Return the controller to its factory configuration: clear the emulated values,
     * then restart NFC so the system stack re-applies its own. NFC must be on, since
     * a restart alone does not clear the UID on every controller.
     */
    fun restoreFactory(): EmulateResult {
        val nfc = adapter ?: return EmulateResult.Success
        if (!nfc.isEnabled) return EmulateResult.NfcDisabled
        val result = stop()
        if (result !is EmulateResult.Success) return result
        if (!setNfcEnabled(nfc, false)) Log.w(TAG, "could not turn NFC off; skipping the restart")
        // Also after a failed turn-off, which may still complete late.
        if (!setNfcEnabled(nfc, true)) return EmulateResult.Failure(NFC_LEFT_OFF)
        return EmulateResult.Success
    }

    /** Turn NFC on/off (hidden API on older releases) and wait for it to take effect. */
    private fun setNfcEnabled(nfc: NfcAdapter, on: Boolean): Boolean {
        if (nfc.isEnabled == on) return true
        return try {
            val method = findMethod(NfcAdapter::class.java, if (on) "enable" else "disable") ?: return false
            method.invoke(nfc)
            val deadline = SystemClock.elapsedRealtime() + NFC_TOGGLE_TIMEOUT_MS
            while (nfc.isEnabled != on && SystemClock.elapsedRealtime() < deadline) Thread.sleep(100)
            nfc.isEnabled == on
        } catch (t: Throwable) {
            Log.w(TAG, "setNfcEnabled($on) failed", t)
            false
        }
    }

    // ---- Route 1: OEM extension via reflection ----------------------------

    private fun oemEmulate(
        nfc: NfcAdapter,
        enabled: Boolean,
        uid: ByteArray,
        profile: RawProfile,
    ): EmulateResult {
        return try {
            val getExt: Method = findMethod(NfcAdapter::class.java, "getNfcOemExtension")
                ?: return EmulateResult.Failure("no_oem_extension")
            val ext = getExt.invoke(nfc) ?: return EmulateResult.Failure("no_oem_extension")

            // emulateNfcTechnologyATag(boolean, byte, byte, byte, byte[], byte, byte[])
            val emulate: Method = findMethod(
                ext.javaClass, "emulateNfcTechnologyATag",
                Boolean::class.javaPrimitiveType!!,
                Byte::class.javaPrimitiveType!!,
                Byte::class.javaPrimitiveType!!,
                Byte::class.javaPrimitiveType!!,
                ByteArray::class.java,
                Byte::class.javaPrimitiveType!!,
                ByteArray::class.java,
            ) ?: return EmulateResult.Failure("no_oem_method")

            val status = emulate.invoke(
                ext,
                enabled,
                profile.bitFrameSdd.toByte(),
                profile.platformConfig.toByte(),
                profile.selInfo.toByte(),
                if (enabled) uid.copyOf() else ByteArray(0),
                profile.rats.toByte(),
                null,
            )
            // 0 = OK, 1 = NFC off, 2 = controller rejected profile, null = no status.
            when ((status as? Int) ?: 0) {
                0 -> EmulateResult.Success
                1 -> EmulateResult.NfcDisabled
                2 -> EmulateResult.Failure("controller_rejected")
                else -> EmulateResult.Failure("oem_error")
            }
        } catch (t: Throwable) {
            Log.w(TAG, "OEM emulate failed", t)
            EmulateResult.Failure("oem_exception")
        }
    }

    private val rawNci = RawNciEmulator(appContext)

    companion object {
        /** Failure reason: the controller was reset, but NFC did not come back on. */
        const val NFC_LEFT_OFF = "nfc_left_off"
        private const val NFC_TOGGLE_TIMEOUT_MS = 4_000L

        /**
         * Parse a UID string into 4, 7, or 10 bytes. Accepts optional ':', '-',
         * or space separators and is case-insensitive. Returns null if invalid.
         */
        fun parseUid(input: String): ByteArray? {
            val clean = input.filterNot { it.isWhitespace() || it == ':' || it == '-' }
            if (clean.isEmpty() || clean.length % 2 != 0) return null
            if (!clean.all { it.isHexDigit() }) return null
            val bytes = clean.hexToBytes()
            return if (bytes.size in intArrayOf(4, 7, 10)) bytes else null
        }

        /** Reflectively look up a method, falling back to declared + accessible. */
        internal fun findMethod(owner: Class<*>, name: String, vararg params: Class<*>): Method? =
            try {
                owner.getMethod(name, *params)
            } catch (_: NoSuchMethodException) {
                try {
                    owner.getDeclaredMethod(name, *params).apply { isAccessible = true }
                } catch (_: NoSuchMethodException) {
                    null
                }
            } catch (_: Throwable) {
                null
            }
    }
}

private fun Char.isHexDigit(): Boolean = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

/** Hex string (no separators) to bytes. */
internal fun String.hexToBytes(): ByteArray =
    ByteArray(length / 2) { substring(it * 2, it * 2 + 2).toInt(16).toByte() }

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

/** Display form of a UID, e.g. "04:A2:3F:1C". */
internal fun ByteArray.toUidString(): String = joinToString(":") { "%02X".format(it) }
