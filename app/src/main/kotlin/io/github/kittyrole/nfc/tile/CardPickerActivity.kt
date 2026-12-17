/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfc.tile

import android.content.Intent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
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
import io.github.kittyrole.nfc.ui.theme.KittyNFCUIDTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Dialog-style card chooser launched from the Quick Settings tile. */
class CardPickerActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = CardStore(this)
        setContent {
            KittyNFCUIDTheme {
                val cards by store.cards.collectAsStateWithLifecycle(emptyList())
                val activeId by EmulationController.activeCardId(this).collectAsStateWithLifecycle(null)
                val initialRandom = remember { AppSettings.showRandomOption(this) }
                val showRandom by AppSettings.showRandomOptionFlow(this).collectAsStateWithLifecycle(initialRandom)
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

                PickerScreen(
                    cards = cards,
                    activeId = activeId,
                    showRandom = showRandom,
                    busy = busy,
                    onToggle = ::toggle,
                    onRandom = {
                        busy = true
                        scope.launch {
                            EmulationController.stop(applicationContext)
                            Toast.makeText(applicationContext, R.string.msg_emulation_stopped, Toast.LENGTH_SHORT).show()
                            finish()
                        }
                    },
                    onOpenApp = {
                        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        finish()
                    },
                    onDismiss = ::finish,
                )
            }
        }
    }
}

/**
 * Bottom sheet over the shade: wraps to the number of cards, opens at half
 * height when the list is long, and drags up to full screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickerScreen(
    cards: List<NfcCard>,
    activeId: String?,
    showRandom: Boolean,
    busy: Boolean,
    onToggle: (NfcCard) -> Unit,
    onRandom: () -> Unit,
    onOpenApp: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text(
                stringResource(R.string.picker_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            if (cards.isEmpty()) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp)) {
                        Text(stringResource(R.string.picker_empty))
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = onOpenApp) { Text(stringResource(R.string.picker_open_app)) }
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (showRandom) item(key = "random_uid", contentType = "random") {
                        PickerCard(
                            title = stringResource(R.string.random_uid),
                            subtitle = stringResource(R.string.random_uid_desc),
                            accent = colors.outline,
                            icon = Icons.Filled.Shuffle,
                            active = activeId == null,
                            enabled = !busy && activeId != null,
                            onClick = onRandom,
                        )
                    }
                    items(cards, key = { it.id }, contentType = { "card" }) { card ->
                        PickerCard(
                            title = card.name.ifBlank { stringResource(R.string.card_unnamed) },
                            subtitle = card.note.takeIf { it.isNotBlank() },
                            accent = accentFor(card.colorIndex),
                            icon = Icons.Outlined.CreditCard,
                            active = card.id == activeId,
                            enabled = !busy,
                            onClick = { onToggle(card) },
                        )
                    }
                }
            }
        }
        if (busy) {
            Box(Modifier.fillMaxWidth().padding(bottom = 16.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
    }
}

@Composable
private fun PickerCard(
    title: String,
    subtitle: String?,
    accent: Color,
    icon: ImageVector,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Card(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        colors = if (active) {
            CardDefaults.cardColors(containerColor = colors.primaryContainer, contentColor = colors.onPrimaryContainer)
        } else {
            CardDefaults.cardColors(containerColor = colors.surfaceContainerHigh)
        },
    ) {
        Row(Modifier.padding(20.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Surface(color = accent, shape = CircleShape, modifier = Modifier.size(48.dp)) {
                Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = null, tint = Color.White) }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                subtitle?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Text(
                stringResource(if (active) R.string.state_on else R.string.state_off),
                fontWeight = FontWeight.Bold,
                color = if (active) colors.primary else colors.onSurfaceVariant,
            )
        }
    }
}
