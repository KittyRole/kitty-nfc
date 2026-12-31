/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfc.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.kittyrole.nfc.R
import io.github.kittyrole.nfc.nfc.SupportLevel

/** Banner shown when WRITE_SECURE_SETTINGS has not been granted. */
@Composable
fun PermissionBanner(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Lock, contentDescription = null)
            Spacer(Modifier.width(16.dp))
            Column {
                Text(
                    stringResource(R.string.permission_banner_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    stringResource(R.string.permission_banner_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

/** Label summarizing how likely emulation is to work on this device. */
@Composable
fun SupportLabel(level: SupportLevel) {
    val (label, color) = when (level) {
        SupportLevel.SUPPORTED -> R.string.support_supported to MaterialTheme.colorScheme.primary
        SupportLevel.EXPERIMENTAL -> R.string.support_experimental to MaterialTheme.colorScheme.tertiary
        SupportLevel.UNSUPPORTED -> R.string.support_unsupported to MaterialTheme.colorScheme.error
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.VerifiedUser, contentDescription = null, tint = color)
        Spacer(Modifier.width(8.dp))
        Text("${stringResource(R.string.support_label)}: ${stringResource(label)}", color = color)
    }
}
