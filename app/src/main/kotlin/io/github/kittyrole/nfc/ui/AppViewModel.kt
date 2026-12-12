/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfc.ui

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
import androidx.glance.appwidget.updateAll
import io.github.kittyrole.nfc.widget.KittyWidget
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
    val shizukuAvailable: Boolean = false,
    val supportLevel: SupportLevel = SupportLevel.UNSUPPORTED,
    val activeCardId: String? = null,
    val busy: Boolean = false,
    val showRandomOption: Boolean = false,
)

/** One-shot events the UI consumes (snackbars, undo). */
sealed interface AppEvent {
    data class Message(val messageKey: MsgKey, val detail: String? = null) : AppEvent
    data class CardDeleted(val card: NfcCard) : AppEvent
}

/** Stable keys the UI maps to localized strings. */
enum class MsgKey {
    EMULATION_STARTED, EMULATION_STOPPED, NFC_DISABLED, NO_PERMISSION,
    EMULATION_FAILED, GRANT_SUCCESS, SHIZUKU_NOT_RUNNING, SHIZUKU_NO_PERMISSION,
    GRANT_FAILED, CARD_SAVED,
}

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val store = CardStore(app)

    init {
        viewModelScope.launch { runCatching { store.migrate() } }
    }

    private val permissionState = MutableStateFlow(SecureSettingsPermission.isGranted(app))
    private val busy = MutableStateFlow(false)

    private val _events = MutableSharedFlow<AppEvent>(extraBufferCapacity = 8)
    val events = _events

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
                shizukuAvailable = SecureSettingsPermission.isShizukuAvailable(),
                supportLevel = DeviceCatalog.supportForThisDevice(),
                activeCardId = active,
                busy = isBusy,
                showRandomOption = showRandom,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppUiState())

    /** Re-check the permission (e.g. after returning from ADB/Shizuku). */
    fun refreshPermission() {
        permissionState.value = SecureSettingsPermission.isGranted(getApplication())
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
                    else -> emit(MsgKey.EMULATION_STOPPED)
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
                    is GrantResult.Granted -> emit(MsgKey.GRANT_SUCCESS)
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
            refreshWidget()
        }
    }

    fun deleteCard(card: NfcCard) {
        viewModelScope.launch {
            if (uiState.value.activeCardId == card.id) {
                EmulationController.stop(getApplication())
            }
            store.delete(card.id)
            _events.emit(AppEvent.CardDeleted(card))
            refreshWidget()
        }
    }

    fun restoreCard(card: NfcCard) {
        viewModelScope.launch {
            store.restore(card)
            refreshWidget()
        }
    }

    private suspend fun refreshWidget() {
        runCatching { KittyWidget().updateAll(getApplication()) }
    }

    private suspend fun emit(key: MsgKey, detail: String? = null) =
        _events.emit(AppEvent.Message(key, detail))
}
