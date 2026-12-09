/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 *
 * The emulation profiles and the device allow-list are adapted from the
 * open-source PixelCardEmulator project (also MIT). See README "Credits".
 */
package io.github.kittyrole.nfcuid.nfc

import android.os.Build

/**
 * NFC-A low-level profile parameters handed to the OEM emulation API, mirroring
 * the NCI listen-mode-A configuration fields.
 *
 * @param bitFrameSdd  LA_BIT_FRAME_SDD (NCI 0x30)
 * @param platformConfig LA_PLATFORM_CONFIG (NCI 0x31)
 * @param selInfo      LA_SEL_INFO (NCI 0x32), encodes the supported protocols
 * @param rats         ISO-DEP RATS / response byte
 */
data class RawProfile(
    val bitFrameSdd: Int,
    val platformConfig: Int,
    val selInfo: Int,
    val rats: Int,
)

/** How confidently a given device is expected to support UID emulation. */
enum class SupportLevel {
    /** Known-good: OEM extension or an allow-listed vendor-NCI device. */
    SUPPORTED,

    /** Vendor-NCI path may work but is unverified on this model. */
    EXPERIMENTAL,

    /** No known emulation path on this device. */
    UNSUPPORTED,
}

/**
 * Device knowledge base: picks the listen-mode profile and estimates how likely
 * emulation is to work, based on manufacturer/model and OS version.
 */
object DeviceCatalog {

    /** Profile used on Google Pixel devices. */
    val PIXEL = RawProfile(bitFrameSdd = 0x04, platformConfig = 0x00, selInfo = 0x00, rats = 0x00)

    /** Generic CTS Type-4A profile used as a safe default elsewhere. */
    val CTS_TYPE4A = RawProfile(bitFrameSdd = 0x06, platformConfig = 0x0C, selInfo = 0x20, rats = 0x40)

    private val manufacturer: String get() = Build.MANUFACTURER.lowercase()
    private val model: String get() = Build.MODEL.uppercase()

    /** Pick the emulation profile best matching the current device. */
    fun profileForThisDevice(): RawProfile =
        if (manufacturer == "google") PIXEL else CTS_TYPE4A

    /**
     * Estimate the support level for the current device. This is only a hint for
     * the UI; the real answer is whatever [NfcUidEmulator.start] actually returns.
     */
    fun supportForThisDevice(): SupportLevel {
        val sdk = Build.VERSION.SDK_INT
        // The OEM extension path is available on Android 15 (API 35)+ and is the
        // most reliable route, chiefly on Pixel.
        if (sdk >= 35 && manufacturer == "google") return SupportLevel.SUPPORTED
        // Allow-listed vendor-NCI devices on recent Android.
        if (sdk >= 35 && manufacturer in setOf("samsung", "oneplus")) return SupportLevel.SUPPORTED
        if (sdk >= 35 && manufacturer == "sony" && model == "XQ-EC72") return SupportLevel.SUPPORTED
        // Anything else on a modern OS is worth an experimental attempt.
        if (sdk >= 35) return SupportLevel.EXPERIMENTAL
        return SupportLevel.UNSUPPORTED
    }
}
