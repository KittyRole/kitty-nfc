/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfcuid.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.kittyrole.nfcuid.R
import io.github.kittyrole.nfcuid.nfc.SupportLevel

/** Dismissible banner shown when WRITE_SECURE_SETTINGS has not been granted. */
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

/** Compact chip summarizing how likely emulation is to work on this device. */
@Composable
fun SupportChip(level: SupportLevel, modifier: Modifier = Modifier) {
    val (label, tint) = when (level) {
        SupportLevel.SUPPORTED -> stringResource(R.string.support_supported) to Color(0xFF2E7D32)
        SupportLevel.EXPERIMENTAL -> stringResource(R.string.support_experimental) to Color(0xFFB26A00)
        SupportLevel.UNSUPPORTED -> stringResource(R.string.support_unsupported) to Color(0xFFB3261E)
    }
    AssistChip(
        onClick = {},
        enabled = false,
        label = { Text("${stringResource(R.string.support_label)}: $label") },
        leadingIcon = { Icon(Icons.Filled.VerifiedUser, contentDescription = null) },
        colors = AssistChipDefaults.assistChipColors(
            disabledLabelColor = tint,
            disabledLeadingIconContentColor = tint,
        ),
        modifier = modifier,
    )
}
