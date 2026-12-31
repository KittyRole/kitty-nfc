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
import kotlinx.coroutines.flow.distinctUntilChanged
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
        context.applicationContext.emulationDataStore.data.map { it[ACTIVE_CARD_ID] }.distinctUntilChanged()

    /** Serializes NFC controller access between the app, widget and tile. */
    private val mutex = Mutex()

    /**
     * Toggle emulation for [card]: stop if it is already active, otherwise start
     * it (stopping any other active card first). Returns the emulation result.
     *
     * The new active id is written *before* the slow NFC work so open widgets and
     * the app update instantly; it is rolled back if the controller refuses.
     */
    suspend fun toggle(context: Context, card: NfcCard): EmulateResult = locked(context) { app, emu ->
        val current = activeCardId(app).first()
        if (current == card.id) {
            deactivate(app, emu, current)
        } else {
            activate(app, emu, current, card.id, card.uidHex)
        }
    }

    /** Id recorded as active while a UID set over ADB (not a saved card) is emulated. */
    const val ADB_ID = "adb"

    /** Emulate a raw [uidHex] (from ADB), replacing whatever is active. */
    suspend fun startUid(context: Context, uidHex: String): EmulateResult = locked(context) { app, emu ->
        activate(app, emu, activeCardId(app).first(), ADB_ID, uidHex)
    }

    /** Stop any active emulation, so the phone falls back to its own random UID. */
    suspend fun stop(context: Context): EmulateResult = locked(context) { app, emu ->
        deactivate(app, emu, activeCardId(app).first())
    }

    /** Runs [block] under the controller lock on IO, then refreshes the widget and tile. */
    private suspend fun locked(
        context: Context,
        block: suspend (Context, NfcUidEmulator) -> EmulateResult,
    ): EmulateResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            block(app, emulator(app)).also { refreshSurfaces(app) }
        }
    }

    /**
     * Records [id] as active before the slow NFC work (so surfaces update at once),
     * stops any [current] emulation, starts [uidHex], and rolls back on failure.
     */
    private suspend fun activate(
        app: Context, emu: NfcUidEmulator, current: String?, id: String, uidHex: String,
    ): EmulateResult {
        writeActive(app, id)
        if (current != null) emu.stop()
        val result = emu.start(uidHex)
        if (result !is EmulateResult.Success) writeActive(app, null)
        return result
    }

    /**
     * Clears the active id and resets the controller to factory configuration. If
     * the UID may still be in place, [current] is marked active again for a retry.
     */
    private suspend fun deactivate(app: Context, emu: NfcUidEmulator, current: String?): EmulateResult {
        writeActive(app, null)
        val result = emu.restoreFactory()
        val cleared = result is EmulateResult.Success ||
            (result is EmulateResult.Failure && result.reason == NfcUidEmulator.NFC_LEFT_OFF)
        if (!cleared) writeActive(app, current)
        return result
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
