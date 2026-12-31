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
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.kittyrole.nfc.R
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
import kotlinx.coroutines.flow.first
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
    /** [detail] fills the `%1$s` of messages that have one. */
    data class Message(@param:StringRes val text: Int, val detail: String = "") : AppEvent
    data class CardsDeleted(val cards: List<NfcCard>) : AppEvent

    /** The permission was just granted via Shizuku; restart the app. */
    data object RestartApp : AppEvent
}

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val store = CardStore(app)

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
    fun toggleEmulation(card: NfcCard) = launchBusy {
        val wasActive = uiState.value.activeCardId == card.id
        report(
            EmulationController.toggle(getApplication(), card),
            if (wasActive) R.string.msg_emulation_stopped else R.string.msg_emulation_started,
        )
    }

    /** Stop emulating so the phone presents its own random UID again. */
    fun useRandomUid() {
        if (uiState.value.activeCardId == null) return
        launchBusy { report(EmulationController.stop(getApplication()), R.string.msg_emulation_stopped) }
    }

    fun grantViaShizuku() = launchBusy {
        val result = withContext(Dispatchers.IO) {
            SecureSettingsPermission.grantViaShizuku(getApplication())
        }
        refreshPermission()
        when (result) {
            is GrantResult.Granted -> _events.emit(AppEvent.RestartApp)
            is GrantResult.ShizukuNotRunning -> emit(R.string.msg_shizuku_not_running)
            is GrantResult.ShizukuNoPermission -> {
                SecureSettingsPermission.requestShizukuPermission()
                emit(R.string.msg_shizuku_no_permission)
            }
            is GrantResult.Failed -> emit(R.string.msg_grant_failed, result.message)
        }
    }

    /** Runs [block] with the busy flag set; ignored while something else is running. */
    private fun launchBusy(block: suspend () -> Unit) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            try {
                block()
            } finally {
                busy.value = false
            }
        }
    }

    private suspend fun report(result: EmulateResult, @StringRes success: Int) = emit(
        result.messageRes(success, R.string.msg_emulation_failed),
        (result as? EmulateResult.Failure)?.reason.orEmpty(),
    )

    fun saveCard(card: NfcCard) {
        viewModelScope.launch {
            store.upsert(card)
            emit(R.string.msg_card_saved)
        }
    }

    fun deleteCard(card: NfcCard) = deleteCards(setOf(card.id))

    /** Delete every card whose id is in [ids]; the event carries them for undo. */
    fun deleteCards(ids: Set<String>) {
        val removed = uiState.value.cards.filter { it.id in ids }
        if (removed.isEmpty()) return
        viewModelScope.launch {
            val app = getApplication<Application>()
            if (EmulationController.activeCardId(app).first() in ids) {
                val result = EmulationController.stop(app)
                // Still active: keep the cards, or the UID could no longer be stopped from the app.
                if (EmulationController.activeCardId(app).first() in ids) {
                    report(result, R.string.msg_emulation_stopped)
                    return@launch
                }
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

    private suspend fun emit(@StringRes text: Int, detail: String = "") =
        _events.emit(AppEvent.Message(text, detail))
}
