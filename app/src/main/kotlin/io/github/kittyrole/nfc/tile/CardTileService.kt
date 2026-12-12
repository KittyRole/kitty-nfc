/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfc.tile

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.kittyrole.nfc.R
import io.github.kittyrole.nfc.data.CardStore
import io.github.kittyrole.nfc.nfc.EmulationController
import io.github.kittyrole.nfc.ui.maskUid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Quick Settings tile. Shows the card being emulated (if any); tapping it opens
 * [CardPickerActivity] over the notification shade to pick a card.
 */
class CardTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var listenJob: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        listenJob?.cancel()
        listenJob = scope.launch {
            combine(CardStore(this@CardTileService).cards, EmulationController.activeCardId(this@CardTileService)) { cards, id ->
                cards.find { it.id == id }
            }.collect { active ->
                val tile = qsTile ?: return@collect
                tile.label = getString(R.string.tile_label)
                tile.state = if (active != null) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                tile.subtitle = active?.let { it.name.ifBlank { maskUid(it.uidHex) } } ?: getString(R.string.tile_off)
                tile.updateTile()
            }
        }
    }

    override fun onStopListening() {
        listenJob?.cancel()
        listenJob = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, CardPickerActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val launch = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startActivityAndCollapse(
                    PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE),
                )
            } else {
                @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
                startActivityAndCollapse(intent)
            }
        }
        if (isLocked) unlockAndRun(launch) else launch()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        /** Ask the system to re-bind the tile so it reflects the new state. */
        fun requestRefresh(context: Context) {
            runCatching {
                requestListeningState(context, ComponentName(context, CardTileService::class.java))
            }
        }
    }
}
