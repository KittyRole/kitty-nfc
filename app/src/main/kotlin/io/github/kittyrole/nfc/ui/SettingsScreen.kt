/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfc.ui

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
import io.github.kittyrole.nfc.BuildConfig
import io.github.kittyrole.nfc.R
import io.github.kittyrole.nfc.update.UpdateChecker
import io.github.kittyrole.nfc.update.UpdateInfo
import io.github.kittyrole.nfc.update.UpdateResult
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.CircularProgressIndicator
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onUpdateFound: (UpdateInfo) -> Unit) {
    var showLanguageDialog by remember { mutableStateOf(false) }
    var current by remember { mutableStateOf(AppLocale.current()) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var autoUpdate by remember { mutableStateOf(UpdateChecker.isAutoEnabled(context)) }
    var checking by remember { mutableStateOf(false) }
    val res = androidx.compose.ui.platform.LocalResources.current
    val store = remember { CardStore(context) }
    var showRandom by remember { mutableStateOf(AppSettings.showRandomOption(context)) }
    var appLock by remember { mutableStateOf(AppSettings.appLock(context)) }
    val lockAvailable = remember { AppLock.isAvailable(context) }
    fun setAppLock(enable: Boolean) {
        // Confirm with a successful unlock either way, so nobody else can flip it.
        val activity = context as? androidx.fragment.app.FragmentActivity ?: return
        AppLock.authenticate(activity) { ok ->
            if (ok) { appLock = enable; AppSettings.setAppLock(context, enable) }
        }
    }
    fun toast(text: String) = android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_SHORT).show()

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
                        if (!ok) {
                            android.widget.Toast.makeText(
                                context,
                                context.getString(R.string.widget_pin_unsupported),
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                },
            )
            ListItem(
                leadingContent = { Icon(Icons.Filled.Nfc, contentDescription = null) },
                headlineContent = { Text(stringResource(R.string.settings_add_tile)) },
                supportingContent = { Text(stringResource(R.string.settings_add_tile_desc)) },
                modifier = Modifier.clickable { requestAddTile(context) },
            )
            ListItem(
                leadingContent = { Icon(Icons.Filled.Shuffle, contentDescription = null) },
                headlineContent = { Text(stringResource(R.string.settings_show_random)) },
                supportingContent = { Text(stringResource(R.string.settings_show_random_desc)) },
                trailingContent = {
                    Switch(checked = showRandom, onCheckedChange = {
                        showRandom = it
                        AppSettings.setShowRandomOption(context, it)
                    })
                },
                modifier = Modifier.clickable {
                    showRandom = !showRandom
                    AppSettings.setShowRandomOption(context, showRandom)
                },
            )
            ListItem(
                leadingContent = { Icon(Icons.Filled.Fingerprint, contentDescription = null) },
                headlineContent = { Text(stringResource(R.string.settings_app_lock)) },
                supportingContent = {
                    Text(stringResource(if (lockAvailable) R.string.settings_app_lock_desc else R.string.settings_app_lock_unavailable))
                },
                trailingContent = {
                    Switch(checked = appLock, enabled = lockAvailable, onCheckedChange = { setAppLock(it) })
                },
                modifier = Modifier.clickable(enabled = lockAvailable) { setAppLock(!appLock) },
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
            ListItem(
                leadingContent = { Icon(Icons.Filled.Update, contentDescription = null) },
                headlineContent = { Text(stringResource(R.string.settings_auto_update)) },
                supportingContent = { Text(stringResource(R.string.settings_auto_update_desc)) },
                trailingContent = {
                    Switch(checked = autoUpdate, onCheckedChange = {
                        autoUpdate = it
                        UpdateChecker.setAutoEnabled(context, it)
                    })
                },
                modifier = Modifier.clickable {
                    autoUpdate = !autoUpdate
                    UpdateChecker.setAutoEnabled(context, autoUpdate)
                },
            )
            ListItem(
                leadingContent = { Icon(Icons.Filled.Refresh, contentDescription = null) },
                headlineContent = { Text(stringResource(R.string.settings_check_update)) },
                supportingContent = { Text("v" + BuildConfig.VERSION_NAME) },
                trailingContent = {
                    if (checking) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                },
                modifier = Modifier.clickable(enabled = !checking) {
                    scope.launch {
                        checking = true
                        val result = UpdateChecker.check()
                        checking = false
                        when (result) {
                            is UpdateResult.Available -> onUpdateFound(result.info)
                            UpdateResult.UpToDate -> android.widget.Toast.makeText(
                                context, R.string.update_latest, android.widget.Toast.LENGTH_SHORT,
                            ).show()
                            UpdateResult.Failed -> android.widget.Toast.makeText(
                                context, R.string.update_failed, android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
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
                scope.launch { runCatching { io.github.kittyrole.nfc.widget.KittyWidget().updateAll(context.applicationContext) } }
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
            Column {
                AppLocale.Option.entries.forEach { option ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = option == current,
                                onClick = { onSelect(option) },
                            )
                            .padding(vertical = 4.dp),
                    ) {
                        androidx.compose.foundation.layout.Row(
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = option == current, onClick = { onSelect(option) })
                            Spacer(Modifier.width(8.dp))
                            Text(option.label(), style = MaterialTheme.typography.bodyLarge)
                        }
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
private fun requestAddTile(context: android.content.Context) {
    fun toast(res: Int) = android.widget.Toast.makeText(context, res, android.widget.Toast.LENGTH_LONG).show()
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
        toast(R.string.tile_add_manual)
        return
    }
    val sbm = context.getSystemService(android.app.StatusBarManager::class.java)
    sbm.requestAddTileService(
        android.content.ComponentName(context, io.github.kittyrole.nfc.tile.CardTileService::class.java),
        context.getString(R.string.tile_label),
        android.graphics.drawable.Icon.createWithResource(context, R.drawable.ic_tile_nfc),
        context.mainExecutor,
    ) { result ->
        when (result) {
            android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> toast(R.string.tile_already_added)
            android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED,
            android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> Unit
            else -> toast(R.string.tile_add_manual)
        }
    }
}
