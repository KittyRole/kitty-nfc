/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfc.widget

import androidx.glance.appwidget.action.actionStartActivity
import io.github.kittyrole.nfc.permission.SecureSettingsPermission
import android.content.Context
import android.os.Build
import androidx.glance.appwidget.GlanceAppWidgetManager
import io.github.kittyrole.nfc.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.components.Scaffold
import androidx.glance.appwidget.components.TitleBar
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Alignment
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.height
import androidx.compose.ui.unit.sp
import androidx.glance.text.FontWeight
import androidx.glance.text.TextStyle
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.text.Text
import io.github.kittyrole.nfc.MainActivity
import io.github.kittyrole.nfc.R
import io.github.kittyrole.nfc.data.AppSettings
import io.github.kittyrole.nfc.data.CardStore
import io.github.kittyrole.nfc.data.NfcCard
import io.github.kittyrole.nfc.nfc.EmulationController
import kotlinx.coroutines.flow.first

/** Key identifying which card a widget row toggles. */
val CardIdKey = ActionParameters.Key<String>("card_id")

/** Home-screen widget listing saved cards; tapping one toggles emulation. */
class KittyWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val cardsFlow = CardStore(context).cards
        val activeFlow = EmulationController.activeCardId(context)
        val randomFlow = AppSettings.showRandomOptionFlow(context)
        val permissionFlow = SecureSettingsPermission.grantedFlow(context)
        val initialCards = cardsFlow.first()
        val initialActive = activeFlow.first()
        val initialRandom = randomFlow.first()
        provideContent {
            // Collect inside the session so toggles (from widget or app) recompose live;
            // provideGlance is not re-run while a session is already open.
            val cards by cardsFlow.collectAsState(initialCards)
            val activeId by activeFlow.collectAsState(initialActive)
            val showRandom by randomFlow.collectAsState(initialRandom)
            val hasPermission by permissionFlow.collectAsState()
            GlanceTheme { WidgetContent(cards, activeId, showRandom, hasPermission) }
        }
    }

    /** Generated picker preview (Android 15+), rendered from the real widget UI. */
    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val sample = listOf(
            NfcCard(id = "p1", name = context.getString(R.string.widget_preview_card1), uidHex = "04A23F1C"),
            NfcCard(id = "p2", name = context.getString(R.string.widget_preview_card2), uidHex = "085DE190"),
        )
        provideContent { GlanceTheme { WidgetContent(sample, activeId = "p1", showRandom = false, hasPermission = true) } }
    }

    companion object {
        /** Registers the generated picker preview once per app version (rate-limited by the OS). */
        fun publishPreviews(context: Context, scope: CoroutineScope) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
            val app = context.applicationContext
            val prefs = app.getSharedPreferences("widget_preview", Context.MODE_PRIVATE)
            val version = BuildConfig.VERSION_CODE
            if (prefs.getInt("published", -1) == version) return
            scope.launch {
                val result = runCatching {
                    GlanceAppWidgetManager(app).setWidgetPreviews(KittyWidgetReceiver::class)
                }.getOrNull()
                if (result == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS) {
                    prefs.edit().putInt("published", version).apply()
                }
            }
        }
    }
}

@Composable
private fun WidgetContent(cards: List<NfcCard>, activeId: String?, showRandom: Boolean, hasPermission: Boolean) {
    val ctx = LocalContext.current
    Scaffold(
        titleBar = {
            TitleBar(
                startIcon = ImageProvider(R.drawable.ic_tile_nfc),
                title = ctx.getString(R.string.app_name),
                modifier = GlanceModifier.clickable(actionStartActivity<MainActivity>()),
            )
        },
    ) {
        if (cards.isEmpty()) {
            Box(
                GlanceModifier.fillMaxSize().clickable(actionStartActivity<MainActivity>()),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    ctx.getString(R.string.widget_empty),
                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant),
                )
            }
        } else {
            // Scaffold supplies the M3 widgetBackground, corner radius and padding.
            LazyColumn(GlanceModifier.fillMaxSize()) {
                if (showRandom) {
                    item(itemId = RANDOM_ITEM_ID) {
                        CardSwitch(ctx.getString(R.string.random_uid), activeId == null, actionRunCallback<UseRandomUidAction>())
                    }
                }
                // The UID is never shown outside the app; unnamed cards get a generic label.
                items(cards, itemId = { it.id.hashCode().toLong() }) { card ->
                    CardSwitch(
                        card.name.ifBlank { ctx.getString(R.string.card_unnamed) },
                        card.id == activeId,
                        // Launch directly from the tap: callbacks run in the background,
                        // where Android may block starting an activity.
                        if (hasPermission) actionRunCallback<ToggleEmulationAction>(actionParametersOf(CardIdKey to card.id))
                        else actionStartActivity(MainActivity.permissionIntent(ctx)),
                    )
                }
            }
        }
    }
}

/**
 * Material 3 widget list item: a rounded container (primaryContainer when active,
 * surfaceVariant otherwise); tapping the row toggles it.
 */
@Composable
private fun CardSwitch(label: String, checked: Boolean, onToggle: Action) {
    val colors = GlanceTheme.colors
    val container = if (checked) colors.primaryContainer else colors.surfaceVariant
    val content = if (checked) colors.onPrimaryContainer else colors.onSurfaceVariant
    Column {
        Row(
            GlanceModifier
                .fillMaxWidth()
                .cornerRadius(16.dp)
                .background(container)
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .clickable(onToggle),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label,
                maxLines = 1,
                style = TextStyle(color = content, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                modifier = GlanceModifier.defaultWeight(),
            )
            Text(
                LocalContext.current.getString(if (checked) R.string.state_on else R.string.state_off),
                style = TextStyle(color = content, fontSize = 12.sp, fontWeight = FontWeight.Bold),
            )
        }
        Spacer(GlanceModifier.height(8.dp))
    }
}

private const val RANDOM_ITEM_ID = Long.MIN_VALUE


/** Toggles emulation for the tapped card, then refreshes the widget. */
class ToggleEmulationAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        if (!SecureSettingsPermission.isGranted(context)) {
            // Stale row (permission revoked since it was drawn): redraw it, and try to open the app.
            SecureSettingsPermission.refresh(context)
            KittyWidget().update(context, glanceId)
            runCatching { context.startActivity(MainActivity.permissionIntent(context)) }
            return
        }
        val cardId = parameters[CardIdKey] ?: return
        val card = CardStore(context).cards.first().find { it.id == cardId } ?: return
        EmulationController.toggle(context, card)
    }
}

/** Stops emulation (back to the phone's random UID). */
class UseRandomUidAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        if (EmulationController.activeCardId(context).first() != null) EmulationController.stop(context)
    }
}

/** Receiver that binds the widget to the launcher. */
class KittyWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = KittyWidget()
}
