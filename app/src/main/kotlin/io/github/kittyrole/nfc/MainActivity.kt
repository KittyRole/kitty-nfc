/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfc

import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import io.github.kittyrole.nfc.widget.KittyWidget
import android.os.SystemClock
import io.github.kittyrole.nfc.data.AppSettings
import io.github.kittyrole.nfc.ui.AppLock
import io.github.kittyrole.nfc.ui.LockScreen
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.kittyrole.nfc.data.NfcCard
import io.github.kittyrole.nfc.nfc.NfcReaderController
import io.github.kittyrole.nfc.permission.SecureSettingsPermission
import io.github.kittyrole.nfc.ui.AboutScreen
import io.github.kittyrole.nfc.ui.AppEvent
import io.github.kittyrole.nfc.ui.AppViewModel
import io.github.kittyrole.nfc.ui.CardEditorScreen
import io.github.kittyrole.nfc.ui.CardListScreen
import io.github.kittyrole.nfc.ui.PermissionSheet
import io.github.kittyrole.nfc.ui.SettingsScreen
import io.github.kittyrole.nfc.ui.stringRes
import io.github.kittyrole.nfc.ui.takesDetail
import io.github.kittyrole.nfc.ui.theme.KittyNFCUIDTheme
import io.github.kittyrole.nfc.update.UpdateChecker
import io.github.kittyrole.nfc.update.UpdateDialog
import io.github.kittyrole.nfc.update.UpdateInfo
import io.github.kittyrole.nfc.update.UpdateResult

class MainActivity : AppCompatActivity() {

    private var viewModelRef: AppViewModel? = null
    private lateinit var nfcReader: NfcReaderController

    /** False while the fingerprint app lock is engaged. */
    private var unlocked by mutableStateOf(true)
    private var authInProgress = false
    private var backgroundedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        KittyWidget.publishPreviews(this, lifecycleScope)
        nfcReader = NfcReaderController(this)
        unlocked = savedInstanceState?.getBoolean(KEY_UNLOCKED) ?: !AppSettings.appLock(this)
        enableEdgeToEdge()
        setContent {
            KittyNFCUIDTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    if (unlocked) {
                        KittyApp(nfcReader = nfcReader, onViewModel = { viewModelRef = it })
                    } else {
                        LockScreen(onUnlock = ::promptUnlock)
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_UNLOCKED, unlocked)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) backgroundedAt = SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        // Re-lock after a real trip to the background; short hops (file picker,
        // Shizuku dialog, the biometric prompt itself) stay unlocked.
        if (AppSettings.appLock(this) && backgroundedAt != 0L &&
            SystemClock.elapsedRealtime() - backgroundedAt > RELOCK_AFTER_MS
        ) {
            unlocked = false
        }
        backgroundedAt = 0L
        if (!unlocked) promptUnlock()
    }

    private fun promptUnlock() {
        if (authInProgress) return
        if (!AppLock.isAvailable(this)) { unlocked = true; return } // lock removed from device: don't strand the user
        authInProgress = true
        AppLock.authenticate(this) { ok ->
            authInProgress = false
            if (ok) unlocked = true
        }
    }

    override fun onResume() {
        super.onResume()
        // The permission may have been granted (e.g. via ADB) while backgrounded.
        viewModelRef?.refreshPermission()
    }
}

private const val KEY_UNLOCKED = "unlocked"
private const val RELOCK_AFTER_MS = 30_000L

/** App destinations (simple state-based navigation, no nav library needed). */
private sealed interface Screen {
    data object List : Screen
    data class Editor(val card: NfcCard?) : Screen
    data object Settings : Screen
    data object About : Screen
}

@Composable
private fun KittyApp(
    nfcReader: NfcReaderController,
    onViewModel: (AppViewModel) -> Unit,
    vm: AppViewModel = viewModel(),
) {
    val context = LocalContext.current
    val state by vm.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var screen by remember { mutableStateOf<Screen>(Screen.List) }
    var showPermissionSheet by remember { mutableStateOf(false) }

    var update by remember { mutableStateOf<UpdateInfo?>(null) }

    onViewModel(vm)

    // Daily background update check (silent unless a newer release exists).
    LaunchedEffect(Unit) {
        (UpdateChecker.autoCheck(context) as? UpdateResult.Available)?.let { update = it.info }
    }

    // Consume one-shot events: snackbars and undo for deletions.
    LaunchedEffect(Unit) {
        vm.events.collect { event ->
            when (event) {
                is AppEvent.Message -> {
                    val text = if (event.messageKey.takesDetail()) {
                        context.getString(event.messageKey.stringRes(), event.detail ?: "")
                    } else {
                        context.getString(event.messageKey.stringRes())
                    }
                    snackbarHostState.showSnackbar(text)
                }
                is AppEvent.CardsDeleted -> {
                    val result = snackbarHostState.showSnackbar(
                        message = if (event.cards.size == 1) {
                            context.getString(R.string.card_deleted)
                        } else {
                            context.resources.getQuantityString(R.plurals.cards_deleted, event.cards.size, event.cards.size)
                        },
                        actionLabel = context.getString(R.string.action_undo),
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        vm.restoreCards(event.cards)
                    }
                }
            }
        }
    }

    when (val s = screen) {
        is Screen.List -> CardListScreen(
            state = state,
            snackbarHostState = snackbarHostState,
            onToggleEmulate = vm::toggleEmulation,
            onUseRandom = vm::useRandomUid,
            onAddCard = { screen = Screen.Editor(null) },
            onEditCard = { screen = Screen.Editor(it) },
            onDeleteCard = vm::deleteCard,
            onDeleteCards = vm::deleteCards,
            onOpenPermission = { showPermissionSheet = true },
            onOpenSettings = { screen = Screen.Settings },
            onOpenAbout = { screen = Screen.About },
        )
        is Screen.Editor -> CardEditorScreen(
            existing = s.card,
            nfcReader = nfcReader,
            onSave = { card -> vm.saveCard(card); screen = Screen.List },
            onBack = { screen = Screen.List },
        )
        is Screen.Settings -> SettingsScreen(
            onBack = { screen = Screen.List },
            onUpdateFound = { update = it },
        )
        is Screen.About -> AboutScreen(onBack = { screen = Screen.List })
    }

    update?.let { UpdateDialog(it, onDismiss = { update = null }) }

    if (showPermissionSheet) {
        PermissionSheet(
            granted = state.hasPermission,
            supportLevel = state.supportLevel,
            adbCommand = SecureSettingsPermission.adbCommand(context),
            onGrantShizuku = { vm.grantViaShizuku(); showPermissionSheet = false },
            onDismiss = { showPermissionSheet = false },
        )
    }
}
