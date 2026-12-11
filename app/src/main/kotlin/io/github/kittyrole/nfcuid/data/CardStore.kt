/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfcuid.data

import android.content.Context
import androidx.glance.appwidget.updateAll
import io.github.kittyrole.nfcuid.widget.KittyWidget
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

/** A saved NFC card the user can emulate. */
@Serializable
data class NfcCard(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val uidHex: String,
    val note: String = "",
    /** Index into the UI accent palette; wraps if out of range. */
    val colorIndex: Int = 0,
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "cards")
private val CARDS_KEY = stringPreferencesKey("cards_json")
private val json = Json { ignoreUnknownKeys = true }

/** Persists the user's saved cards as a JSON list in Preferences DataStore. */
class CardStore(private val context: Context) {

    val cards: Flow<List<NfcCard>> = context.dataStore.data.map { prefs ->
        prefs[CARDS_KEY]?.let { runCatching { json.decodeFromString<List<NfcCard>>(it) }.getOrNull() }
            ?: emptyList()
    }

    /** Insert or replace a card by id. */
    suspend fun upsert(card: NfcCard) = mutate { list ->
        val idx = list.indexOfFirst { it.id == card.id }
        if (idx >= 0) list.toMutableList().also { it[idx] = card }
        else list + card
    }

    suspend fun delete(id: String) = mutate { list -> list.filterNot { it.id == id } }

    /** Re-insert a previously deleted card (used by undo). */
    suspend fun restore(card: NfcCard) = upsert(card)

    private suspend fun mutate(transform: (List<NfcCard>) -> List<NfcCard>) {
        context.dataStore.edit { prefs ->
            val current = prefs[CARDS_KEY]
                ?.let { runCatching { json.decodeFromString<List<NfcCard>>(it) }.getOrNull() }
                ?: emptyList()
            prefs[CARDS_KEY] = json.encodeToString(transform(current))
        }
        runCatching { KittyWidget().updateAll(context.applicationContext) }
    }
}
