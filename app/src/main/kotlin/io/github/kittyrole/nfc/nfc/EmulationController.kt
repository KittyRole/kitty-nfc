/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfc.nfc

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.glance.appwidget.updateAll
import io.github.kittyrole.nfc.data.NfcCard
import io.github.kittyrole.nfc.tile.CardTileService
import io.github.kittyrole.nfc.widget.KittyWidget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.emulationDataStore: DataStore<Preferences> by preferencesDataStore("emulation")
private val ACTIVE_CARD_ID = stringPreferencesKey("active_card_id")

/**
 * Single source of truth for which card is currently being emulated, shared by
 * the in-app UI and the home-screen widget. The active id is persisted so both
 * surfaces (which may run at different times) stay in sync.
 */
object EmulationController {

    @Volatile
    private var emulator: NfcUidEmulator? = null

    private fun emulator(context: Context): NfcUidEmulator =
        emulator ?: synchronized(this) {
            emulator ?: NfcUidEmulator(context.applicationContext).also { emulator = it }
        }

    /** The id of the card currently being emulated, or null. */
    fun activeCardId(context: Context): Flow<String?> =
        context.applicationContext.emulationDataStore.data.map { it[ACTIVE_CARD_ID] }

    /**
     * Toggle emulation for [card]: stop if it is already active, otherwise start
     * it (stopping any other active card first). Returns the emulation result.
     */
    suspend fun toggle(context: Context, card: NfcCard): EmulateResult {
        val app = context.applicationContext
        val current = activeCardId(app).first()
        val emu = emulator(app)
        return if (current == card.id) {
            emu.stop()
            setActive(app, null)
            EmulateResult.Success
        } else {
            if (current != null) emu.stop()
            val result = emu.start(card.uidHex)
            if (result is EmulateResult.Success) setActive(app, card.id) else setActive(app, null)
            result
        }
    }

    /** Stop any active emulation (e.g. when its card is deleted). */
    suspend fun stop(context: Context) {
        val app = context.applicationContext
        emulator(app).stop()
        setActive(app, null)
    }

    private suspend fun setActive(context: Context, id: String?) {
        context.emulationDataStore.edit { prefs ->
            if (id == null) prefs.remove(ACTIVE_CARD_ID) else prefs[ACTIVE_CARD_ID] = id
        }
        // Refresh widgets with no open session (open ones collect the flow directly).
        runCatching { KittyWidget().updateAll(context.applicationContext) }
        CardTileService.requestRefresh(context)
    }
}
