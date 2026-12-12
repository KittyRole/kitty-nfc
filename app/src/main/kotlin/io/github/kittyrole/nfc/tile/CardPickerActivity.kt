/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfc.tile

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.kittyrole.nfc.MainActivity
import io.github.kittyrole.nfc.R
import io.github.kittyrole.nfc.data.AppSettings
import io.github.kittyrole.nfc.data.CardStore
import io.github.kittyrole.nfc.data.NfcCard
import io.github.kittyrole.nfc.nfc.EmulateResult
import io.github.kittyrole.nfc.nfc.EmulationController
import io.github.kittyrole.nfc.ui.accentFor
import io.github.kittyrole.nfc.ui.formatUid
import io.github.kittyrole.nfc.ui.theme.KittyNFCUIDTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Dialog-style card chooser launched from the Quick Settings tile. */
class CardPickerActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = CardStore(this)
        setContent {
            KittyNFCUIDTheme {
                val cards by store.cards.collectAsStateWithLifecycle(emptyList())
                val activeId by EmulationController.activeCardId(this).collectAsStateWithLifecycle(null)
                val showRandom by AppSettings.showRandomOptionFlow(this).collectAsStateWithLifecycle(AppSettings.showRandomOption(this))
                var busy by remember { mutableStateOf(false) }
                val scope = rememberCoroutineScope()

                fun toggle(card: NfcCard) {
                    if (busy) return
                    busy = true
                    scope.launch {
                        val wasActive = card.id == activeId
                        val result = EmulationController.toggle(applicationContext, card)
                        val msg = when (result) {
                            is EmulateResult.Success ->
                                if (wasActive) R.string.msg_emulation_stopped else R.string.msg_emulation_started
                            is EmulateResult.NfcDisabled -> R.string.msg_nfc_disabled
                            is EmulateResult.Failure ->
                                if (result.reason == "no_permission") R.string.msg_no_permission
                                else R.string.picker_failed
                        }
                        Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
                        finish()
                    }
                }

                AlertDialog(
                    onDismissRequest = ::finish,
                    title = { Text(stringResource(R.string.picker_title)) },
                    text = {
                        if (cards.isEmpty()) {
                            Text(stringResource(R.string.picker_empty))
                        } else {
                            Box {
                                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                                    if (showRandom) item(key = "random_uid") {
                                        RandomPickerRow(activeId == null, enabled = !busy && activeId != null) {
                                            busy = true
                                            scope.launch {
                                                EmulationController.stop(applicationContext)
                                                Toast.makeText(applicationContext, R.string.msg_emulation_stopped, Toast.LENGTH_SHORT).show()
                                                finish()
                                            }
                                        }
                                    }
                                    items(cards, key = { it.id }) { card ->
                                        PickerRow(card, card.id == activeId, enabled = !busy) { toggle(card) }
                                    }
                                }
                                if (busy) CircularProgressIndicator(Modifier.align(Alignment.Center))
                            }
                        }
                    },
                    confirmButton = {
                        if (cards.isEmpty()) {
                            TextButton(onClick = {
                                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                finish()
                            }) { Text(stringResource(R.string.picker_open_app)) }
                        } else if (activeId != null && !showRandom) {
                            TextButton(enabled = !busy, onClick = {
                                busy = true
                                scope.launch {
                                    EmulationController.stop(applicationContext)
                                    finish()
                                }
                            }) { Text(stringResource(R.string.picker_stop)) }
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = ::finish) { Text(stringResource(R.string.action_cancel)) }
                    },
                )
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun PickerRow(card: NfcCard, active: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) colors.primaryContainer else colors.surfaceContainerHigh)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(accentFor(card.colorIndex)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(card.name.ifBlank { formatUid(card.uidHex) }, fontWeight = FontWeight.Medium, maxLines = 1)
            Text(formatUid(card.uidHex), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Text(
            stringResource(if (active) R.string.state_on else R.string.state_off),
            fontWeight = FontWeight.Bold,
            color = if (active) colors.primary else colors.onSurfaceVariant,
        )
    }
}

@androidx.compose.runtime.Composable
private fun RandomPickerRow(active: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) colors.secondaryContainer else colors.surfaceContainerHigh)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(colors.outline))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.random_uid), fontWeight = FontWeight.Medium, maxLines = 1)
            Text(stringResource(R.string.random_uid_desc), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Text(
            stringResource(if (active) R.string.state_on else R.string.state_off),
            fontWeight = FontWeight.Bold,
            color = if (active) colors.primary else colors.onSurfaceVariant,
        )
    }
}
