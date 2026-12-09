/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfcuid.nfc

import android.app.Activity
import android.nfc.NfcAdapter

/**
 * Thin wrapper over NFC reader mode used to scan a physical tag and read its
 * UID. Reader mode is scoped to the foreground [activity]; callers must call
 * [stop] when the scan UI goes away.
 */
class NfcReaderController(private val activity: Activity) {

    private val adapter: NfcAdapter? = NfcAdapter.getDefaultAdapter(activity)

    /** True if this device has NFC hardware. */
    val isAvailable: Boolean get() = adapter != null

    /** True if NFC is currently turned on. */
    val isEnabled: Boolean get() = adapter?.isEnabled == true

    /**
     * Start listening for an NFC-A tag. [onUid] is invoked on the main thread
     * with the tag UID formatted as colon-separated hex, then reader mode stops.
     * Returns false if NFC is unavailable.
     */
    fun scan(onUid: (String) -> Unit): Boolean {
        val a = adapter ?: return false
        a.enableReaderMode(
            activity,
            { tag ->
                val hex = tag.id.joinToString(":") { "%02X".format(it) }
                activity.runOnUiThread {
                    onUid(hex)
                    stop()
                }
            },
            NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,
            null,
        )
        return true
    }

    fun stop() {
        runCatching { adapter?.disableReaderMode(activity) }
    }
}
