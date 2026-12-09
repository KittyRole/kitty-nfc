/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 *
 * The emulation mechanism (OEM extension + vendor-NCI CORE_SET_CONFIG of
 * LA_NFCID1) is adapted from the open-source PixelCardEmulator project.
 * See README "Credits".
 */
package io.github.kittyrole.nfcuid.nfc

import android.content.Context
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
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

    @Volatile
    var activeUidHex: String? = null
        private set

    val isEmulating: Boolean get() = activeUidHex != null

    private val adapter: NfcAdapter? get() = NfcAdapter.getDefaultAdapter(appContext)

    fun hasSecurePermission(): Boolean =
        appContext.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    /** Start presenting [uidHex] (hex, e.g. "04:A2:3F:1C") to readers. */
    fun start(uidHex: String): EmulateResult {
        val uid = parseUid(uidHex) ?: return EmulateResult.Failure("invalid_uid")
        val nfc = adapter ?: return EmulateResult.Failure("no_nfc")
        if (!nfc.isEnabled) return EmulateResult.NfcDisabled
        if (!hasSecurePermission()) return EmulateResult.Failure("no_permission")

        val profile = DeviceCatalog.profileForThisDevice()

        // Route 1: OEM extension (preferred).
        when (val r = oemEmulate(nfc, enabled = true, uid = uid, profile = profile)) {
            is EmulateResult.Success -> { activeUidHex = uidHex; return r }
            is EmulateResult.NfcDisabled -> return r
            is EmulateResult.Failure -> Log.i(TAG, "OEM path unavailable: ${r.reason}; trying vendor NCI")
        }

        // Route 2: vendor-NCI fallback.
        return when (val r = rawNci.start(nfc, uid, profile)) {
            is EmulateResult.Success -> { activeUidHex = uidHex; r }
            else -> r
        }
    }

    /** Stop emulation and restore the controller to its original state. */
    fun stop(): EmulateResult {
        val nfc = adapter ?: run { activeUidHex = null; return EmulateResult.Success }
        var ok = true
        // Tear down whichever route may be active; ignore individual failures.
        if (oemEmulate(nfc, enabled = false, uid = ByteArray(0), profile = DeviceCatalog.CTS_TYPE4A)
                !is EmulateResult.Success) {
            ok = rawNci.stop(nfc) is EmulateResult.Success
        } else {
            rawNci.stop(nfc)
        }
        activeUidHex = null
        return if (ok) EmulateResult.Success else EmulateResult.Failure("stop_failed")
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
        /**
         * Parse a UID string into 4, 7, or 10 bytes. Accepts optional ':', '-',
         * or space separators and is case-insensitive. Returns null if invalid.
         */
        fun parseUid(input: String): ByteArray? {
            val clean = input.trim().replace(Regex("[\\s:\\-]"), "")
            if (clean.isEmpty() || clean.length % 2 != 0) return null
            if (!clean.matches(Regex("[0-9a-fA-F]+"))) return null
            val bytes = ByteArray(clean.length / 2) {
                clean.substring(it * 2, it * 2 + 2).toInt(16).toByte()
            }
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
