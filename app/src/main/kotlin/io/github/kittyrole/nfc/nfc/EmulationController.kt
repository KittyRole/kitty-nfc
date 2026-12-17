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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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

    /** Serializes NFC controller access between the app, widget and tile. */
    private val mutex = Mutex()

    /**
     * Toggle emulation for [card]: stop if it is already active, otherwise start
     * it (stopping any other active card first). Returns the emulation result.
     *
     * The new active id is written *before* the slow NFC work so open widgets and
     * the app update instantly; it is rolled back if the controller refuses.
     */
    suspend fun toggle(context: Context, card: NfcCard): EmulateResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            val current = activeCardId(app).first()
            val emu = emulator(app)
            if (current == card.id) {
                writeActive(app, null)
                emu.stop()
                refreshSurfaces(app)
                EmulateResult.Success
            } else {
                writeActive(app, card.id)
                if (current != null) emu.stop()
                val result = emu.start(card.uidHex)
                if (result !is EmulateResult.Success) writeActive(app, null)
                refreshSurfaces(app)
                result
            }
        }
    }

    /** Id recorded as active while a UID set over ADB (not a saved card) is emulated. */
    const val ADB_ID = "adb"

    /** Emulate a raw [uidHex] (from ADB), replacing whatever is active. */
    suspend fun startUid(context: Context, uidHex: String): EmulateResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            val emu = emulator(app)
            if (activeCardId(app).first() != null) emu.stop()
            writeActive(app, ADB_ID)
            val result = emu.start(uidHex)
            if (result !is EmulateResult.Success) writeActive(app, null)
            refreshSurfaces(app)
            result
        }
    }

    /** Stop any active emulation, so the phone falls back to its own random UID. */
    suspend fun stop(context: Context): EmulateResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            writeActive(app, null)
            val result = emulator(app).stop()
            refreshSurfaces(app)
            result
        }
    }

    private suspend fun writeActive(context: Context, id: String?) {
        context.emulationDataStore.edit { prefs ->
            if (id == null) prefs.remove(ACTIVE_CARD_ID) else prefs[ACTIVE_CARD_ID] = id
        }
    }

    private suspend fun refreshSurfaces(context: Context) {
        // Open widget sessions already collect the flow; this covers closed ones.
        runCatching { KittyWidget().updateAll(context) }
        CardTileService.requestRefresh(context)
    }
}
