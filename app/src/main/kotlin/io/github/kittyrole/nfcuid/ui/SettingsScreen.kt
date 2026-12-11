/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfcuid.ui

import androidx.compose.foundation.clickable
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
import io.github.kittyrole.nfcuid.BuildConfig
import io.github.kittyrole.nfcuid.R
import io.github.kittyrole.nfcuid.update.UpdateChecker
import io.github.kittyrole.nfcuid.update.UpdateInfo
import io.github.kittyrole.nfcuid.update.UpdateResult
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import io.github.kittyrole.nfcuid.widget.KittyWidgetReceiver
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onUpdateFound: (UpdateInfo) -> Unit) {
    var showLanguageDialog by remember { mutableStateOf(false) }
    var current by remember { mutableStateOf(AppLocale.current()) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var autoUpdate by remember { mutableStateOf(UpdateChecker.isAutoEnabled(context)) }
    var checking by remember { mutableStateOf(false) }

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
        Column(Modifier.padding(padding)) {
            ListItem(
                leadingContent = { Icon(Icons.Filled.Translate, contentDescription = null) },
                headlineContent = { Text(stringResource(R.string.settings_language)) },
                supportingContent = { Text(stringResource(current.labelRes())) },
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
            },
            onDismiss = { showLanguageDialog = false },
        )
    }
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
                            Text(stringResource(option.labelRes()), style = MaterialTheme.typography.bodyLarge)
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

private fun AppLocale.Option.labelRes(): Int = when (this) {
    AppLocale.Option.SYSTEM -> R.string.language_system
    AppLocale.Option.ENGLISH -> R.string.language_english
    AppLocale.Option.CHINESE_TW -> R.string.language_chinese_tw
}
