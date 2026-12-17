/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfc.ui

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import io.github.kittyrole.nfc.R
import io.github.kittyrole.nfc.nfc.isHexDigit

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

/** Map a [MsgKey] to its (optionally formatted) string resource id. */
@StringRes
fun MsgKey.stringRes(): Int = when (this) {
    MsgKey.EMULATION_STARTED -> R.string.msg_emulation_started
    MsgKey.EMULATION_STOPPED -> R.string.msg_emulation_stopped
    MsgKey.NFC_DISABLED -> R.string.msg_nfc_disabled
    MsgKey.NO_PERMISSION -> R.string.msg_no_permission
    MsgKey.EMULATION_FAILED -> R.string.msg_emulation_failed
    MsgKey.GRANT_SUCCESS -> R.string.msg_grant_success
    MsgKey.SHIZUKU_NOT_RUNNING -> R.string.msg_shizuku_not_running
    MsgKey.SHIZUKU_NO_PERMISSION -> R.string.msg_shizuku_no_permission
    MsgKey.GRANT_FAILED -> R.string.msg_grant_failed
    MsgKey.CARD_SAVED -> R.string.msg_card_saved
}

/** Whether this message carries a `%1$s` detail argument. */
fun MsgKey.takesDetail(): Boolean =
    this == MsgKey.EMULATION_FAILED || this == MsgKey.GRANT_FAILED

/** Format a UID hex string with colon separators, e.g. "04A23F1C" -> "04:A2:3F:1C". */
fun formatUid(hex: String): String {
    return hex.cleanHex().chunked(2).joinToString(":")
}

/** Generate a random 4-byte UID formatted with colons. */
fun randomUid(): String {
    val bytes = ByteArray(4).also { java.security.SecureRandom().nextBytes(it) }
    return bytes.joinToString(":") { "%02X".format(it) }
}

/** "04A23F1C" -> "••:••:••:1C": tells unnamed cards apart without revealing the UID. */
fun maskUid(hex: String): String {
    val bytes = hex.cleanHex().chunked(2)
    return bytes.mapIndexed { i, b -> if (i == bytes.lastIndex) b else "••" }.joinToString(":")
}

private fun String.cleanHex(): String = filter { it.isHexDigit() }.uppercase()
