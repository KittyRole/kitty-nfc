/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfc.ui

import rikka.shizuku.Shizuku
import android.content.pm.PackageManager
import io.github.kittyrole.nfc.widget.KittyWidget
import androidx.glance.appwidget.updateAll
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.kittyrole.nfc.data.AppSettings
import io.github.kittyrole.nfc.data.CardStore
import io.github.kittyrole.nfc.data.NfcCard
import io.github.kittyrole.nfc.nfc.DeviceCatalog
import io.github.kittyrole.nfc.nfc.EmulateResult
import io.github.kittyrole.nfc.nfc.EmulationController
import io.github.kittyrole.nfc.nfc.SupportLevel
import io.github.kittyrole.nfc.permission.GrantResult
import io.github.kittyrole.nfc.permission.SecureSettingsPermission
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Immutable UI state for the whole app. */
data class AppUiState(
    val cards: List<NfcCard> = emptyList(),
    val hasPermission: Boolean = false,
    val supportLevel: SupportLevel = SupportLevel.UNSUPPORTED,
    val activeCardId: String? = null,
    val busy: Boolean = false,
    val showRandomOption: Boolean = false,
)

/** One-shot events the UI consumes (snackbars, undo). */
sealed interface AppEvent {
    data class Message(val messageKey: MsgKey, val detail: String? = null) : AppEvent
    data class CardsDeleted(val cards: List<NfcCard>) : AppEvent

    /** The permission was just granted via Shizuku; restart the app. */
    data object RestartApp : AppEvent
}

/** Stable keys the UI maps to localized strings. */
enum class MsgKey {
    EMULATION_STARTED, EMULATION_STOPPED, NFC_DISABLED, NO_PERMISSION,
    EMULATION_FAILED, SHIZUKU_NOT_RUNNING, SHIZUKU_NO_PERMISSION,
    GRANT_FAILED, CARD_SAVED,
}

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val store = CardStore(app)

    init {
        viewModelScope.launch { runCatching { store.migrate() } }
    }

    private val permissionState = SecureSettingsPermission.grantedFlow(app)

    init {
        // Widget rows act differently without the permission; redraw on start and on change.
        viewModelScope.launch {
            permissionState.collect { runCatching { KittyWidget().updateAll(app) } }
        }
    }
    private val busy = MutableStateFlow(false)

    private val _events = MutableSharedFlow<AppEvent>(extraBufferCapacity = 8)
    val events = _events

    /** Once the user approves the Shizuku request, carry on with the grant by itself. */
    private val shizukuListener = Shizuku.OnRequestPermissionResultListener { requestCode, result ->
        if (requestCode == SecureSettingsPermission.SHIZUKU_REQUEST_CODE && result == PackageManager.PERMISSION_GRANTED) {
            grantViaShizuku()
        }
    }

    init {
        Shizuku.addRequestPermissionResultListener(shizukuListener)
    }

    override fun onCleared() {
        Shizuku.removeRequestPermissionResultListener(shizukuListener)
    }

    val uiState: StateFlow<AppUiState> =
        combine(
            store.cards,
            permissionState,
            EmulationController.activeCardId(app),
            busy,
            AppSettings.showRandomOptionFlow(app),
        ) { cards, perm, active, isBusy, showRandom ->
            AppUiState(
                cards = cards,
                hasPermission = perm,
                supportLevel = DeviceCatalog.supportForThisDevice(),
                activeCardId = active,
                busy = isBusy,
                showRandomOption = showRandom,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppUiState())

    /** Re-check the permission (e.g. after returning from ADB/Shizuku). */
    fun refreshPermission() {
        SecureSettingsPermission.refresh(getApplication())
    }

    /** Toggle emulation for [card]: start it, or stop if it is already active. */
    fun toggleEmulation(card: NfcCard) {
        if (busy.value) return
        viewModelScope.launch {
            busy.value = true
            try {
                val wasActive = uiState.value.activeCardId == card.id
                val result = EmulationController.toggle(getApplication(), card)
                when (result) {
                    is EmulateResult.Success -> emit(if (wasActive) MsgKey.EMULATION_STOPPED else MsgKey.EMULATION_STARTED)
                    is EmulateResult.NfcDisabled -> emit(MsgKey.NFC_DISABLED)
                    is EmulateResult.Failure -> emit(
                        if (result.reason == "no_permission") MsgKey.NO_PERMISSION
                        else MsgKey.EMULATION_FAILED, result.reason,
                    )
                }
            } finally {
                busy.value = false
            }
        }
    }

    /** Stop emulating so the phone presents its own random UID again. */
    fun useRandomUid() {
        if (busy.value || uiState.value.activeCardId == null) return
        viewModelScope.launch {
            busy.value = true
            try {
                when (val r = EmulationController.stop(getApplication())) {
                    is EmulateResult.Failure -> emit(MsgKey.EMULATION_FAILED, r.reason)
                    is EmulateResult.NfcDisabled -> emit(MsgKey.NFC_DISABLED)
                    is EmulateResult.Success -> emit(MsgKey.EMULATION_STOPPED)
                }
            } finally {
                busy.value = false
            }
        }
    }

    fun grantViaShizuku() {
        if (busy.value) return
        viewModelScope.launch {
            busy.value = true
            try {
                val result = withContext(Dispatchers.IO) {
                    SecureSettingsPermission.grantViaShizuku(getApplication())
                }
                refreshPermission()
                when (result) {
                    is GrantResult.Granted -> _events.emit(AppEvent.RestartApp)
                    is GrantResult.ShizukuNotRunning -> emit(MsgKey.SHIZUKU_NOT_RUNNING)
                    is GrantResult.ShizukuNoPermission -> {
                        SecureSettingsPermission.requestShizukuPermission()
                        emit(MsgKey.SHIZUKU_NO_PERMISSION)
                    }
                    is GrantResult.Failed -> emit(MsgKey.GRANT_FAILED, result.message)
                }
            } finally {
                busy.value = false
            }
        }
    }

    fun saveCard(card: NfcCard) {
        viewModelScope.launch {
            store.upsert(card)
            emit(MsgKey.CARD_SAVED)
        }
    }

    fun deleteCard(card: NfcCard) = deleteCards(setOf(card.id))

    /** Delete every card whose id is in [ids]; the event carries them for undo. */
    fun deleteCards(ids: Set<String>) {
        val removed = uiState.value.cards.filter { it.id in ids }
        if (removed.isEmpty()) return
        viewModelScope.launch {
            if (uiState.value.activeCardId in ids) {
                EmulationController.stop(getApplication())
            }
            store.delete(ids)
            _events.emit(AppEvent.CardsDeleted(removed))
        }
    }

    fun restoreCards(cards: List<NfcCard>) {
        viewModelScope.launch {
            store.upsertAll(cards)
        }
    }

    private suspend fun emit(key: MsgKey, detail: String? = null) =
        _events.emit(AppEvent.Message(key, detail))
}
