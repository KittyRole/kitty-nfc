/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfcuid

import android.os.Bundle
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
import io.github.kittyrole.nfcuid.data.NfcCard
import io.github.kittyrole.nfcuid.nfc.NfcReaderController
import io.github.kittyrole.nfcuid.permission.SecureSettingsPermission
import io.github.kittyrole.nfcuid.ui.AboutScreen
import io.github.kittyrole.nfcuid.ui.AppEvent
import io.github.kittyrole.nfcuid.ui.AppViewModel
import io.github.kittyrole.nfcuid.ui.CardEditorScreen
import io.github.kittyrole.nfcuid.ui.CardListScreen
import io.github.kittyrole.nfcuid.ui.PermissionSheet
import io.github.kittyrole.nfcuid.ui.SettingsScreen
import io.github.kittyrole.nfcuid.ui.stringRes
import io.github.kittyrole.nfcuid.ui.takesDetail
import io.github.kittyrole.nfcuid.ui.theme.KittyNFCUIDTheme
import io.github.kittyrole.nfcuid.update.UpdateChecker
import io.github.kittyrole.nfcuid.update.UpdateDialog
import io.github.kittyrole.nfcuid.update.UpdateInfo
import io.github.kittyrole.nfcuid.update.UpdateResult

class MainActivity : AppCompatActivity() {

    private var viewModelRef: AppViewModel? = null
    private lateinit var nfcReader: NfcReaderController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        nfcReader = NfcReaderController(this)
        enableEdgeToEdge()
        setContent {
            KittyNFCUIDTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    KittyApp(nfcReader = nfcReader, onViewModel = { viewModelRef = it })
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // The permission may have been granted (e.g. via ADB) while backgrounded.
        viewModelRef?.refreshPermission()
    }
}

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
                is AppEvent.CardDeleted -> {
                    val result = snackbarHostState.showSnackbar(
                        message = context.getString(R.string.card_deleted),
                        actionLabel = context.getString(R.string.action_undo),
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        vm.restoreCard(event.card)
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
            onAddCard = { screen = Screen.Editor(null) },
            onEditCard = { screen = Screen.Editor(it) },
            onDeleteCard = vm::deleteCard,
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
