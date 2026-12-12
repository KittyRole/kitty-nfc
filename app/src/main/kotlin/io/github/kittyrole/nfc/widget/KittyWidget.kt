/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfc.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.glance.LocalContext
import io.github.kittyrole.nfc.MainActivity
import io.github.kittyrole.nfc.R
import io.github.kittyrole.nfc.data.AppSettings
import io.github.kittyrole.nfc.data.CardStore
import io.github.kittyrole.nfc.data.NfcCard
import io.github.kittyrole.nfc.nfc.EmulationController
import kotlinx.coroutines.flow.first

private val Background = Color(0xFF141218)
private val Surface = Color(0xFF2A2A2E)
private val ActiveSurface = Color(0xFF3F51B5)
private val OnSurface = Color(0xFFE6E1E5)
private val OnSurfaceVariant = Color(0xFFBDBDC4)

/** Key identifying which card a widget row toggles. */
val CardIdKey = ActionParameters.Key<String>("card_id")

/** Home-screen widget listing saved cards; tapping one toggles emulation. */
class KittyWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val cardsFlow = CardStore(context).cards
        val activeFlow = EmulationController.activeCardId(context)
        val randomFlow = AppSettings.showRandomOptionFlow(context)
        val initialCards = cardsFlow.first()
        val initialActive = activeFlow.first()
        val initialRandom = AppSettings.showRandomOption(context)
        provideContent {
            // Collect inside the session so toggles (from widget or app) recompose live;
            // provideGlance is not re-run while a session is already open.
            val cards by cardsFlow.collectAsState(initialCards)
            val activeId by activeFlow.collectAsState(initialActive)
            val showRandom by randomFlow.collectAsState(initialRandom)
            WidgetContent(cards, activeId, showRandom)
        }
    }
}

@Composable
private fun WidgetContent(cards: List<NfcCard>, activeId: String?, showRandom: Boolean) {
    Column(
        GlanceModifier
            .fillMaxSize()
            .background(Background)
            .cornerRadius(20.dp)
            .padding(12.dp),
    ) {
        Row(
            GlanceModifier.fillMaxWidth().clickable(actionStartActivity<MainActivity>()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                LocalContext.current.getString(R.string.app_name),
                style = TextStyle(
                    color = ColorProvider(OnSurface),
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                ),
            )
        }
        Spacer(GlanceModifier.height(8.dp))

        if (cards.isEmpty()) {
            Box(
                GlanceModifier.fillMaxSize().clickable(actionStartActivity<MainActivity>()),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    LocalContext.current.getString(R.string.widget_empty),
                    style = TextStyle(color = ColorProvider(OnSurfaceVariant)),
                )
            }
        } else {
            LazyColumn {
                if (showRandom) {
                    item(itemId = RANDOM_ITEM_ID) { RandomRow(active = activeId == null) }
                }
                items(cards, itemId = { it.id.hashCode().toLong() }) { card ->
                    CardRow(card, active = card.id == activeId)
                }
            }
        }
    }
}

@Composable
private fun CardRow(card: NfcCard, active: Boolean) {
    Column {
        Row(
            GlanceModifier
                .fillMaxWidth()
                .background(if (active) ActiveSurface else Surface)
                .cornerRadius(14.dp)
                .padding(12.dp)
                .clickable(actionRunCallback<ToggleEmulationAction>(actionParametersOf(CardIdKey to card.id))),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(GlanceModifier.defaultWeight()) {
                Text(
                    card.name.ifBlank { formatUid(card.uidHex) },
                    style = TextStyle(color = ColorProvider(OnSurface), fontWeight = FontWeight.Medium),
                    maxLines = 1,
                )
                Text(
                    formatUid(card.uidHex),
                    style = TextStyle(color = ColorProvider(if (active) OnSurface else OnSurfaceVariant)),
                    maxLines = 1,
                )
            }
            Text(
                LocalContext.current.getString(if (active) R.string.state_on else R.string.state_off),
                style = TextStyle(
                    color = ColorProvider(if (active) Color.White else OnSurfaceVariant),
                    fontWeight = FontWeight.Bold,
                ),
            )
        }
        Spacer(GlanceModifier.height(8.dp))
    }
}

private const val RANDOM_ITEM_ID = Long.MIN_VALUE

/** Row that stops emulation so the phone uses its own random UID. */
@Composable
private fun RandomRow(active: Boolean) {
    val ctx = LocalContext.current
    Column {
        Row(
            GlanceModifier
                .fillMaxWidth()
                .background(if (active) ActiveSurface else Surface)
                .cornerRadius(14.dp)
                .padding(12.dp)
                .clickable(actionRunCallback<UseRandomUidAction>()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                ctx.getString(R.string.random_uid),
                style = TextStyle(color = ColorProvider(OnSurface), fontWeight = FontWeight.Medium),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight(),
            )
            Text(
                ctx.getString(if (active) R.string.state_on else R.string.state_off),
                style = TextStyle(
                    color = ColorProvider(if (active) Color.White else OnSurfaceVariant),
                    fontWeight = FontWeight.Bold,
                ),
            )
        }
        Spacer(GlanceModifier.height(8.dp))
    }
}

/** Format "04A23F1C" -> "04:A2:3F:1C" (widget-local copy, no app deps). */
private fun formatUid(hex: String): String =
    hex.replace(Regex("[^0-9a-fA-F]"), "").uppercase().chunked(2).joinToString(":")


/** Toggles emulation for the tapped card, then refreshes the widget. */
class ToggleEmulationAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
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
