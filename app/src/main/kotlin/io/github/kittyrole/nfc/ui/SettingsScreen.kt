/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfc.ui

import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.semantics.Role
import io.github.kittyrole.nfc.widget.KittyWidget
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import io.github.kittyrole.nfc.R
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Switch
import io.github.kittyrole.nfc.widget.KittyWidgetReceiver
import kotlinx.coroutines.launch
import androidx.glance.appwidget.updateAll
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import io.github.kittyrole.nfc.data.BackupCrypto
import io.github.kittyrole.nfc.data.AppSettings
import io.github.kittyrole.nfc.data.CardStore
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.LocalResources
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import android.content.Context
import android.os.Build
import android.app.StatusBarManager
import android.content.ComponentName
import io.github.kittyrole.nfc.tile.CardTileService
import android.graphics.drawable.Icon as SystemIcon

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    var showLanguageDialog by remember { mutableStateOf(false) }
    var current by remember { mutableStateOf(AppLocale.current()) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val res = LocalResources.current
    val store = remember { CardStore(context) }
    var showRandom by remember { mutableStateOf(AppSettings.showRandomOption(context)) }
    var appLock by remember { mutableStateOf(AppSettings.appLock(context)) }
    val lockAvailable = remember { AppLock.isAvailable(context) }
    fun setAppLock(enable: Boolean) {
        // Confirm with a successful unlock either way, so nobody else can flip it.
        val activity = context as? FragmentActivity ?: return
        AppLock.authenticate(activity) { ok ->
            if (ok) { appLock = enable; AppSettings.setAppLock(context, enable) }
        }
    }
    val snackbar = remember { SnackbarHostState() }
    fun toast(text: String) { scope.launch { snackbar.showSnackbar(text) } }

    // Export: ask for an optional password first, then pick the destination file.
    var showExportPassword by remember { mutableStateOf(false) }
    var exportPassword by remember { mutableStateOf<CharArray?>(null) }
    // Import: a file that turned out to be encrypted waits here for its password.
    var pendingEncrypted by remember { mutableStateOf<String?>(null) }
    var wrongPassword by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val password = exportPassword
        exportPassword = null
        if (uri == null) { password?.fill('\u0000'); return@rememberLauncherForActivityResult }
        scope.launch {
            val count = runCatching {
                withContext(Dispatchers.Default) {
                    val cards = store.cards.first()
                    val plain = store.exportJson(cards)
                    val out = if (password != null) BackupCrypto.encrypt(plain, password) else plain
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(out.toByteArray()) }
                    }
                    cards.size
                }
            }.getOrNull()
            password?.fill('\u0000')
            toast(if (count != null) res.getString(R.string.export_done, count) else res.getString(R.string.export_failed))
        }
    }

    suspend fun doImport(text: String) {
        val count = runCatching { store.importJson(text) }.getOrNull()
        toast(if (count != null) res.getString(R.string.import_done, count) else res.getString(R.string.import_failed))
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
                }
            }.getOrNull()
            when {
                text == null -> toast(res.getString(R.string.import_failed))
                BackupCrypto.isEncrypted(text) -> { wrongPassword = false; pendingEncrypted = text }
                else -> doImport(text)
            }
        }
    }

    if (showExportPassword) {
        PasswordDialog(
            title = stringResource(R.string.export_password_title),
            message = stringResource(R.string.export_password_desc),
            allowEmpty = true,
            error = false,
            onConfirm = { pw ->
                showExportPassword = false
                exportPassword = pw.takeIf { it.isNotEmpty() }
                exportLauncher.launch(if (pw.isNotEmpty()) "kitty-nfc-cards.enc.json" else "kitty-nfc-cards.json")
            },
            onDismiss = { showExportPassword = false },
        )
    }
    pendingEncrypted?.let { text ->
        PasswordDialog(
            title = stringResource(R.string.import_password_title),
            message = stringResource(R.string.import_password_desc),
            allowEmpty = false,
            error = wrongPassword,
            onConfirm = { pw ->
                scope.launch {
                    val plain = withContext(Dispatchers.Default) {
                        runCatching { BackupCrypto.decrypt(text, pw) }.also { pw.fill('\u0000') }
                    }
                    plain.onSuccess { pendingEncrypted = null; doImport(it) }
                        .onFailure {
                            if (it is BackupCrypto.WrongPasswordException) wrongPassword = true
                            else { pendingEncrypted = null; toast(res.getString(R.string.import_failed)) }
                        }
                }
            },
            onDismiss = { pendingEncrypted = null },
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.menu_settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.close))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
            ListItem(
                leadingContent = { Icon(Icons.Filled.Translate, contentDescription = null) },
                headlineContent = { Text(stringResource(R.string.settings_language)) },
                supportingContent = { Text(current.label()) },
                modifier = Modifier.clickable { showLanguageDialog = true },
            )
            ListItem(
                leadingContent = { Icon(Icons.Filled.Widgets, contentDescription = null) },
                headlineContent = { Text(stringResource(R.string.settings_add_widget)) },
                supportingContent = { Text(stringResource(R.string.settings_add_widget_desc)) },
                modifier = Modifier.clickable {
                    scope.launch {
                        val mgr = GlanceAppWidgetManager(context)
                        val ok = mgr.requestPinGlanceAppWidget(KittyWidgetReceiver::class.java)
                        if (!ok) toast(res.getString(R.string.widget_pin_unsupported))
                    }
                },
            )
            ListItem(
                leadingContent = { Icon(Icons.Filled.Nfc, contentDescription = null) },
                headlineContent = { Text(stringResource(R.string.settings_add_tile)) },
                supportingContent = { Text(stringResource(R.string.settings_add_tile_desc)) },
                modifier = Modifier.clickable { requestAddTile(context) { toast(res.getString(it)) } },
            )
            ListItem(
                leadingContent = { Icon(Icons.Filled.Shuffle, contentDescription = null) },
                headlineContent = { Text(stringResource(R.string.settings_show_random)) },
                supportingContent = { Text(stringResource(R.string.settings_show_random_desc)) },
                trailingContent = { Switch(checked = showRandom, onCheckedChange = null) },
                modifier = Modifier.toggleable(value = showRandom, role = Role.Switch) {
                    showRandom = it
                    AppSettings.setShowRandomOption(context, it)
                },
            )
            ListItem(
                leadingContent = { Icon(Icons.Filled.Fingerprint, contentDescription = null) },
                headlineContent = { Text(stringResource(R.string.settings_app_lock)) },
                supportingContent = {
                    Text(stringResource(if (lockAvailable) R.string.settings_app_lock_desc else R.string.settings_app_lock_unavailable))
                },
                trailingContent = { Switch(checked = appLock, enabled = lockAvailable, onCheckedChange = null) },
                modifier = Modifier.toggleable(value = appLock, enabled = lockAvailable, role = Role.Switch) { setAppLock(it) },
            )
            ListItem(
                leadingContent = { Icon(Icons.Filled.FileUpload, contentDescription = null) },
                headlineContent = { Text(stringResource(R.string.settings_export)) },
                supportingContent = { Text(stringResource(R.string.settings_export_desc)) },
                modifier = Modifier.clickable { showExportPassword = true },
            )
            ListItem(
                leadingContent = { Icon(Icons.Filled.FileDownload, contentDescription = null) },
                headlineContent = { Text(stringResource(R.string.settings_import)) },
                supportingContent = { Text(stringResource(R.string.settings_import_desc)) },
                modifier = Modifier.clickable {
                    importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                },
            )
        }
    }

    if (showLanguageDialog) {
        LanguageDialog(
            current = current,
            onSelect = { option ->
                current = option
                showLanguageDialog = false
                AppLocale.apply(option)
                // Re-render the widget in the new language.
                scope.launch { runCatching { KittyWidget().updateAll(context.applicationContext) } }
            },
            onDismiss = { showLanguageDialog = false },
        )
    }
}

/** Password prompt; [allowEmpty] lets the user skip (export without encryption). */
@Composable
private fun PasswordDialog(
    title: String,
    message: String,
    allowEmpty: Boolean,
    error: Boolean,
    onConfirm: (CharArray) -> Unit,
    onDismiss: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    // Exporting with a password needs it typed twice to avoid locking yourself out.
    val needsConfirm = allowEmpty && password.isNotEmpty()
    val mismatch = needsConfirm && confirm != password
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(message, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.password)) },
                    singleLine = true,
                    isError = error,
                    supportingText = if (error) { { Text(stringResource(R.string.password_wrong)) } } else null,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                if (needsConfirm) {
                    OutlinedTextField(
                        value = confirm,
                        onValueChange = { confirm = it },
                        label = { Text(stringResource(R.string.password_confirm)) },
                        singleLine = true,
                        isError = confirm.isNotEmpty() && mismatch,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = (allowEmpty || password.isNotEmpty()) && !mismatch,
                onClick = { onConfirm(password.toCharArray()) },
            ) {
                Text(stringResource(if (allowEmpty && password.isEmpty()) R.string.export_no_password else R.string.action_ok))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun LanguageDialog(
    current: AppLocale.Option,
    onSelect: (AppLocale.Option) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_language)) },
        text = {
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                AppLocale.Option.entries.forEach { option ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = option == current, role = Role.RadioButton) { onSelect(option) }
                            .heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = option == current, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text(option.label(), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun AppLocale.Option.label(): String =
    if (this == AppLocale.Option.SYSTEM) stringResource(R.string.language_system) else nativeName

/** Ask the system to add the Quick Settings tile (Android 13+); otherwise explain how. */
private fun requestAddTile(context: Context, toast: (Int) -> Unit) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        toast(R.string.tile_add_manual)
        return
    }
    val sbm = context.getSystemService(StatusBarManager::class.java)
    sbm.requestAddTileService(
        ComponentName(context, CardTileService::class.java),
        context.getString(R.string.tile_label),
        SystemIcon.createWithResource(context, R.drawable.ic_tile_nfc),
        context.mainExecutor,
    ) { result ->
        when (result) {
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> toast(R.string.tile_already_added)
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED,
            StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> Unit
            else -> toast(R.string.tile_add_manual)
        }
    }
}
