/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfc.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.kittyrole.nfc.R
import io.github.kittyrole.nfc.data.NfcCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardListScreen(
    state: AppUiState,
    snackbarHostState: SnackbarHostState,
    onToggleEmulate: (NfcCard) -> Unit,
    onUseRandom: () -> Unit,
    onAddCard: () -> Unit,
    onEditCard: (NfcCard) -> Unit,
    onDeleteCard: (NfcCard) -> Unit,
    onDeleteCards: (Set<String>) -> Unit,
    onOpenPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    // Ids of cards picked in selection mode; non-empty means selection mode is on.
    var selected by remember { mutableStateOf(emptySet<String>()) }
    // Drop ids of cards that no longer exist (deleted elsewhere).
    val liveIds = state.cards.mapTo(HashSet()) { it.id }
    if (!liveIds.containsAll(selected)) selected = selected intersect liveIds
    val selecting = selected.isNotEmpty()
    BackHandler(enabled = selecting) { selected = emptySet() }
    Scaffold(
        topBar = {
            if (selecting) {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { selected = emptySet() }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_cancel))
                        }
                    },
                    title = { Text(pluralStringResource(R.plurals.selected_count, selected.size, selected.size)) },
                    actions = {
                        IconButton(onClick = { selected = liveIds }) {
                            Icon(Icons.Filled.SelectAll, contentDescription = stringResource(R.string.select_all))
                        }
                        IconButton(
                            onClick = { onDeleteCards(selected); selected = emptySet() },
                            enabled = !state.busy,
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.action_delete))
                        }
                    },
                )
            } else TopAppBar(
                title = { Text(stringResource(R.string.card_list_title)) },
                actions = {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.menu_more))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_permission)) },
                            onClick = { menuOpen = false; onOpenPermission() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_settings)) },
                            onClick = { menuOpen = false; onOpenSettings() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_about)) },
                            onClick = { menuOpen = false; onOpenAbout() },
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            if (!selecting) ExtendedFloatingActionButton(
                onClick = onAddCard,
                // M3 hides the text from screen readers and expects the label on the icon.
                icon = { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.fab_add_card)) },
                text = { Text(stringResource(R.string.fab_add_card)) },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (!state.hasPermission) {
                PermissionBanner(
                    onClick = onOpenPermission,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            if (state.cards.isEmpty()) {
                EmptyState(onAddCard = onAddCard)
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (state.showRandomOption && !selecting) {
                        item(key = "random_uid", contentType = "random") {
                            RandomUidRow(
                                isActive = state.activeCardId == null,
                                enabled = !state.busy,
                                onClick = onUseRandom,
                            )
                        }
                    }
                    items(state.cards, key = { it.id }, contentType = { "card" }) { card ->
                        CardRow(
                            card = card,
                            isActive = card.id == state.activeCardId,
                            enabled = !state.busy,
                            selecting = selecting,
                            isSelected = card.id in selected,
                            onToggle = {
                                if (selecting) selected = selected.toggled(card.id) else onToggleEmulate(card)
                            },
                            onLongPress = { selected = selected.toggled(card.id) },
                            onEdit = { onEditCard(card) },
                            onDelete = { onDeleteCard(card) },
                        )
                    }
                }
            }
        }
    }
}

private fun Set<String>.toggled(id: String) = if (id in this) this - id else this + id

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CardRow(
    card: NfcCard,
    isActive: Boolean,
    enabled: Boolean,
    selecting: Boolean,
    isSelected: Boolean,
    onToggle: () -> Unit,
    onLongPress: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val accent = accentFor(card.colorIndex)
    val title = card.name.ifBlank { formatUid(card.uidHex) }
    Card(
        modifier = Modifier
            .clip(CardDefaults.shape)
            .combinedClickable(
                enabled = enabled,
                role = if (selecting) Role.Checkbox else Role.Button,
                onLongClickLabel = stringResource(R.string.action_select),
                onLongClick = onLongPress,
                onClick = onToggle,
            )
            .semantics { if (selecting) this.selected = isSelected },
        colors = when {
            isSelected -> CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            isActive -> CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            else -> CardDefaults.cardColors()
        },
    ) {
        ListItem(
            colors = cardListItemColors(),
            leadingContent = {
                if (isSelected) Avatar(MaterialTheme.colorScheme.primary, Icons.Filled.CheckCircle)
                else Avatar(accent, Icons.Outlined.CreditCard)
            },
            headlineContent = {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
            supportingContent = {
                Column {
                    Text(formatUid(card.uidHex), fontFamily = FontFamily.Monospace)
                    StatusChip(isActive)
                }
            },
            trailingContent = {
                if (!selecting) Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "${stringResource(R.string.card_options)}: $title")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_edit)) },
                            onClick = { menuOpen = false; onEdit() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_delete)) },
                            onClick = { menuOpen = false; onDelete() },
                        )
                    }
                }
            },
        )
    }
}

/** Chip-styled status label. Not interactive, so taps fall through to the card. */
@Composable
private fun StatusChip(isActive: Boolean) {
    val color = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer else LocalContentColor.current
    Surface(
        shape = MaterialTheme.shapes.small,
        color = Color.Transparent,
        contentColor = color,
        border = BorderStroke(1.dp, color.copy(alpha = 0.4f)),
        modifier = Modifier.padding(top = 8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            Icon(
                if (isActive) Icons.Filled.Nfc else Icons.Filled.TouchApp,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(if (isActive) R.string.card_emulating else R.string.card_tap_to_emulate),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
private fun EmptyState(onAddCard: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp),
        ) {
            Icon(
                Icons.Outlined.CreditCard,
                contentDescription = null,
                modifier = Modifier.size(72.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(R.string.empty_title),
                style = MaterialTheme.typography.headlineSmall,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.empty_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onAddCard) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.empty_cta))
            }
        }
    }
}

/** Pseudo-card: no emulation, so the phone presents its own random UID. */
@Composable
private fun RandomUidRow(isActive: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.semantics { this.selected = isActive },
        colors = if (isActive) {
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        } else {
            CardDefaults.outlinedCardColors()
        },
    ) {
        ListItem(
            colors = cardListItemColors(),
            leadingContent = { Avatar(MaterialTheme.colorScheme.outline, Icons.Filled.Shuffle) },
            headlineContent = { Text(stringResource(R.string.random_uid)) },
            supportingContent = { Text(stringResource(R.string.random_uid_desc)) },
            trailingContent = { if (isActive) Icon(Icons.Filled.Check, contentDescription = null) },
        )
    }
}

/** ListItem colors that inherit the enclosing Card's content color. */
@Composable
internal fun cardListItemColors(): ListItemColors {
    val c = LocalContentColor.current
    return ListItemDefaults.colors(
        containerColor = Color.Transparent,
        headlineColor = c,
        supportingColor = c.copy(alpha = 0.8f),
        leadingIconColor = c,
        trailingIconColor = c,
    )
}

/** Accent circle with a white icon, used as a ListItem leading avatar. */
@Composable
internal fun Avatar(color: Color, icon: ImageVector) {
    Surface(color = color, shape = CircleShape, modifier = Modifier.size(44.dp)) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = null, tint = Color.White) }
    }
}
