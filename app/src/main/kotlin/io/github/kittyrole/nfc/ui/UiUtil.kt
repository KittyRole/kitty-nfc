/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfc.ui

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import io.github.kittyrole.nfc.R
import io.github.kittyrole.nfc.nfc.EmulateResult
import io.github.kittyrole.nfc.nfc.NfcUidEmulator
import io.github.kittyrole.nfc.nfc.toUidString
import java.security.SecureRandom

/** Accent colors a card can be tagged with. */
val CardAccents: List<Color> = listOf(
    Color(0xFF6750A4), // violet
    Color(0xFF386A20), // green
    Color(0xFF8C4A00), // amber
    Color(0xFFB3261E), // red
    Color(0xFF00677E), // teal
    Color(0xFF6C5677), // mauve
)

fun accentFor(index: Int): Color = CardAccents[((index % CardAccents.size) + CardAccents.size) % CardAccents.size]

/** Message for this result: [success], or the reason it did not work ([failure] if unspecific). */
@StringRes
fun EmulateResult.messageRes(@StringRes success: Int, @StringRes failure: Int): Int = when (this) {
    is EmulateResult.Success -> success
    is EmulateResult.NfcDisabled -> R.string.msg_nfc_disabled
    is EmulateResult.Failure -> if (reason == "no_permission") R.string.msg_no_permission else failure
}

/** Format a UID hex string with colon separators, e.g. "04A23F1C" -> "04:A2:3F:1C". */
fun formatUid(hex: String): String = NfcUidEmulator.parseUid(hex)?.toUidString() ?: hex

/** Generate a random 4-byte UID formatted with colons. */
fun randomUid(): String = ByteArray(4).also { SecureRandom().nextBytes(it) }.toUidString()
