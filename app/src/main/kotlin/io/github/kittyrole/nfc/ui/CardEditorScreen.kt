/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfc.ui

import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.kittyrole.nfc.R
import io.github.kittyrole.nfc.data.NfcCard
import io.github.kittyrole.nfc.nfc.NfcReaderController
import io.github.kittyrole.nfc.nfc.NfcUidEmulator

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CardEditorScreen(
    existing: NfcCard?,
    nfcReader: NfcReaderController,
    onSave: (NfcCard) -> Unit,
    onBack: () -> Unit,
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var uid by remember { mutableStateOf(existing?.uidHex ?: "") }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var colorIndex by remember { mutableIntStateOf(existing?.colorIndex ?: 0) }

    var scanning by remember { mutableStateOf(false) }
    var nfcOffDialog by remember { mutableStateOf(false) }

    val uidValid = NfcUidEmulator.parseUid(uid) != null

    // Always release reader mode when the editor leaves the composition.
    DisposableEffect(Unit) {
        onDispose { nfcReader.stop() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (existing == null) R.string.editor_title_new else R.string.editor_title_edit,
                        ),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_cancel))
                    }
                },
                actions = {
                    IconButton(
                        enabled = uidValid,
                        onClick = {
                            onSave(
                                (existing ?: NfcCard(name = name, uidHex = uid)).copy(
                                    name = name.trim(),
                                    uidHex = uid.trim(),
                                    note = note.trim(),
                                    colorIndex = colorIndex,
                                ),
                            )
                        },
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.action_save))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.editor_name_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = uid,
                onValueChange = { uid = it.uppercase() },
                label = { Text(stringResource(R.string.editor_uid_label)) },
                isError = uid.isNotBlank() && !uidValid,
                supportingText = {
                    Text(
                        stringResource(
                            if (uid.isNotBlank() && !uidValid) R.string.editor_uid_error
                            else R.string.editor_uid_helper,
                        ),
                    )
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.fillMaxWidth(),
            )

            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (nfcReader.isAvailable) {
                    OutlinedButton(
                        onClick = {
                            if (nfcReader.isEnabled) {
                                scanning = nfcReader.scan { scanned ->
                                    uid = scanned
                                    scanning = false
                                }
                            } else {
                                nfcOffDialog = true
                            }
                        },
                    ) {
                        Icon(Icons.Filled.Nfc, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.editor_read_nfc))
                    }
                }
                OutlinedButton(onClick = { uid = randomUid() }) {
                    Icon(Icons.Filled.Casino, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.editor_random_uid))
                }
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text(stringResource(R.string.editor_note_label)) },
                modifier = Modifier.fillMaxWidth(),
            )

            Text(
                stringResource(R.string.editor_color_label),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() },
            )
            Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                CardAccents.forEachIndexed { index, color ->
                    ColorSwatch(
                        color = color,
                        label = "${stringResource(R.string.editor_color_label)} ${index + 1}",
                        selected = index == colorIndex,
                        onClick = { colorIndex = index },
                    )
                }
            }
        }
    }

    if (scanning) {
        AlertDialog(
            onDismissRequest = { scanning = false; nfcReader.stop() },
            icon = { Icon(Icons.Filled.Nfc, contentDescription = null) },
            title = { Text(stringResource(R.string.nfc_scan_title)) },
            text = { Text(stringResource(R.string.nfc_scan_body)) },
            confirmButton = {
                TextButton(onClick = { scanning = false; nfcReader.stop() }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (nfcOffDialog) {
        AlertDialog(
            onDismissRequest = { nfcOffDialog = false },
            title = { Text(stringResource(R.string.nfc_off_title)) },
            text = { Text(stringResource(R.string.nfc_off_body)) },
            confirmButton = {
                TextButton(onClick = { nfcOffDialog = false }) { Text(stringResource(R.string.close)) }
            },
        )
    }
}

/** A 40dp swatch inside a 48dp touch target. */
@Composable
private fun ColorSwatch(color: Color, label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label }
            .padding(4.dp)
            .background(color, CircleShape)
            .border(if (selected) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape),
    ) {
        if (selected) Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White)
    }
}
