/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfc.data

import android.content.Context
import androidx.glance.appwidget.updateAll
import io.github.kittyrole.nfc.nfc.NfcUidEmulator
import io.github.kittyrole.nfc.tile.CardTileService
import io.github.kittyrole.nfc.widget.KittyWidget
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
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
/** Legacy plaintext list (migrated to [CARDS_ENC_KEY] on first write). */
private val CARDS_KEY = stringPreferencesKey("cards_json")
/** Card list encrypted with [LocalCrypto] (Android Keystore AES-GCM). */
private val CARDS_ENC_KEY = stringPreferencesKey("cards_enc")
private val json = Json { ignoreUnknownKeys = true }
private val exportFormat = Json { prettyPrint = true; encodeDefaults = true }

/**
 * Read the card list. With [strict], an undecryptable list throws instead of
 * reading as empty, so a write never silently replaces cards it could not read.
 */
private fun decode(prefs: Preferences, strict: Boolean = false): List<NfcCard> {
    prefs[CARDS_ENC_KEY]?.let { enc ->
        return runCatching { json.decodeFromString<List<NfcCard>>(LocalCrypto.decrypt(enc)) }
            .getOrElse { if (strict) throw it else emptyList() }
    }
    return prefs[CARDS_KEY]?.let { runCatching { json.decodeFromString<List<NfcCard>>(it) }.getOrNull() }
        ?: emptyList()
}

/**
 * Persists the user's saved cards in Preferences DataStore, encrypted at rest
 * with a Keystore-backed key. A legacy plaintext list is migrated on first use.
 */
class CardStore(private val context: Context) {

    val cards: Flow<List<NfcCard>> = context.dataStore.data
        .map { decode(it) }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)

    /** Encrypt a legacy plaintext list in place, if there is one. */
    suspend fun migrate() {
        context.dataStore.edit { prefs ->
            if (prefs[CARDS_KEY] != null) {
                val list = decode(prefs)
                prefs[CARDS_ENC_KEY] = LocalCrypto.encrypt(json.encodeToString(list))
                prefs.remove(CARDS_KEY)
            }
        }
    }

    /** Insert or replace a card by id. */
    suspend fun upsert(card: NfcCard) = mutate { list ->
        val idx = list.indexOfFirst { it.id == card.id }
        if (idx >= 0) list.toMutableList().also { it[idx] = card }
        else list + card
    }

    suspend fun delete(ids: Set<String>) = mutate { list -> list.filterNot { it.id in ids } }

    /** Re-insert [cards] (e.g. undo of a delete), replacing any with the same id. */
    suspend fun upsertAll(cards: List<NfcCard>) = mutate { list ->
        val byId = list.associateBy { it.id }.toMutableMap()
        cards.forEach { byId[it.id] = it }
        byId.values.toList()
    }

    /** Serialize [cards] as a pretty JSON array for export. */
    fun exportJson(cards: List<NfcCard>): String = exportFormat.encodeToString(cards)

    /**
     * Merge cards from an exported JSON array: entries with a known id replace
     * the existing card, new ones are appended. Returns how many were imported.
     * Throws if the text is not a valid card list.
     */
    suspend fun importJson(text: String): Int {
        val incoming = json.decodeFromString<List<NfcCard>>(text)
            .filter { NfcUidEmulator.parseUid(it.uidHex) != null }
        mutate { list ->
            val byId = list.associateBy { it.id }.toMutableMap()
            incoming.forEach { byId[it.id] = it }
            byId.values.toList()
        }
        return incoming.size
    }

    private suspend fun mutate(transform: (List<NfcCard>) -> List<NfcCard>) {
        context.dataStore.edit { prefs ->
            prefs[CARDS_ENC_KEY] = LocalCrypto.encrypt(json.encodeToString(transform(decode(prefs, strict = true))))
            prefs.remove(CARDS_KEY)
        }
        runCatching { KittyWidget().updateAll(context.applicationContext) }
        CardTileService.requestRefresh(context.applicationContext)
    }
}
