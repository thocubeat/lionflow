package no.lionflow.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import no.lionflow.app.R
import no.lionflow.app.data.AppSettings
import no.lionflow.app.model.ChargeLog
import no.lionflow.app.model.ChargeSession
import no.lionflow.app.model.FuelFill
import no.lionflow.app.model.FuelLog
import no.lionflow.app.model.FuelPrices
import no.lionflow.app.model.FuelStats
import no.lionflow.app.model.Trip
import no.lionflow.app.ui.UiState
import no.lionflow.app.ui.components.LfCard
import no.lionflow.app.ui.components.PrimaryButton
import no.lionflow.app.ui.components.SecondaryButton
import no.lionflow.app.ui.l10n.L10n
import no.lionflow.app.ui.l10n.Text
import no.lionflow.app.ui.l10n.TimeFmt
import no.lionflow.app.ui.theme.LocalLf
import no.lionflow.app.ui.theme.Type
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Fill-ups and charges asked about: the card on the home screen, the fill-up lines in the trips and their editor.

private fun two(v: Double) = String.format(Locale.US, "%.2f", v)
private fun num(t: String) = t.replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 && it < 100_000 }
private fun digits(t: String, n: Int) = t.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }.take(n)

/** The tank size in litres: the one set, or the one worked out from the fuel gauge. */
internal fun tankFor(s: AppSettings, trips: List<Trip>): Double? = s.tankLiters.takeIf { it > 0 } ?: FuelStats.tankEstimate(trips)

/** "18 % → 96 % · ≈ 37 l" */
internal fun fillLine(f: FuelFill, tank: Double?): String =
    listOfNotNull("${f.fromPct.toInt()} % → ${f.toPct.toInt()} %", f.liters(tank)?.let { "≈ ${Math.round(it)} l" }).joinToString(" · ")

/** The note under a fill-up line: where its price comes from when it isn't one given by hand. */
internal fun fillNote(f: FuelFill): String? = when {
    f.legacy && f.price != null -> "Price from your old setting, tap to edit"
    f.legacy -> "No price recorded: your newest price is used"
    else -> null
}

@Composable
private fun fieldColors() = LocalLf.current.let { c ->
    OutlinedTextFieldDefaults.colors(
        focusedTextColor = c.text, unfocusedTextColor = c.text, focusedBorderColor = c.accentInk, unfocusedBorderColor = c.line2,
        focusedLabelColor = c.accentInk, unfocusedLabelColor = c.muted, cursorColor = c.accentInk,
    )
}

private val decimal = KeyboardOptions(keyboardType = KeyboardType.Decimal)

/** On the home screen: a fill-up or a charge just seen, and what it cost. The fill-up comes first when there are both. */
@Composable
fun PriceAskCard(ui: UiState, s: AppSettings) {
    if (!FuelPrices.asks(ui.status?.energyType)) return
    val fills by FuelLog.fills.collectAsState()
    val sessions by ChargeLog.sessions.collectAsState()
    val now = ui.now.takeIf { it > 0 } ?: System.currentTimeMillis()
    val fill = FuelPrices.toAsk(fills, now)
    if (fill != null) { FillAsk(fill, ui, s); return }
    ChargeLog.toAsk(sessions, now)?.let { ChargeAsk(it) }
}

private fun day(t: Long) = SimpleDateFormat(TimeFmt.pattern("EEE d MMM · HH:mm"), L10n.locale).format(Date(t))

@Composable
private fun FillAsk(f: FuelFill, ui: UiState, s: AppSettings) {
    val c = LocalLf.current
    val cfg by ChargeLog.places.collectAsState()
    var price by remember(f.id) { mutableStateOf("") }
    LfCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(c.raised), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_car_fuel), null, tint = c.accentInk, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f)) {
                Text("Fill-up spotted", style = Type.label, color = c.text)
                androidx.compose.material3.Text(day(f.at) + " · " + fillLine(f, tankFor(s, ui.trips)), style = Type.small, color = c.muted)
            }
        }
        OutlinedTextField(price, { price = digits(it, 7) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text("Price per litre (${cfg.currency}/l)") }, colors = fieldColors(), keyboardOptions = decimal)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton("Not now", Modifier.weight(1f)) { FuelLog.dismiss(f.id) }
            PrimaryButton("Save", Modifier.weight(1f), enabled = num(price)?.let { it > 0 } == true) { FuelLog.setPrice(f.id, num(price)) }
        }
    }
}

@Composable
private fun ChargeAsk(sess: ChargeSession) {
    val c = LocalLf.current
    val cfg by ChargeLog.places.collectAsState()
    val m = ChargeLog.match(sess, cfg)
    val filled = (sess.price ?: m.price)?.let { two(it) } ?: ""
    var price by remember(sess.id) { mutableStateOf(filled) }
    LfCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(c.raised), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_car_charger), null, tint = c.accentInk, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f)) {
                Text("Charge finished", style = Type.label, color = c.text)
                androidx.compose.material3.Text(day(sess.start) + " · " + String.format(Locale.US, "%.1f kWh", sess.kwh) + " · " + m.label, style = Type.small, color = c.muted)
            }
        }
        if (filled.isNotEmpty()) Text("The price is filled in from the place: confirm it or change it.", style = Type.tiny, color = c.muted)
        OutlinedTextField(price, { price = digits(it, 8) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text("Price per kWh (${cfg.currency})") }, colors = fieldColors(), keyboardOptions = decimal)
        num(price)?.let { p -> androidx.compose.material3.Text("≈ " + fuelMoney(p * sess.kwh, cfg.currency), style = Type.small, color = c.text2) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton("Not now", Modifier.weight(1f)) { ChargeLog.dismiss(sess.id) }
            PrimaryButton("Confirm", Modifier.weight(1f), enabled = num(price) != null) {
                // The place's own price stays linked (a later change to it applies); another price is kept with the session.
                ChargeLog.confirm(sess.id, num(price)?.takeIf { price != filled || sess.price != null })
            }
        }
    }
}

/**
 * A fill-up among the trips, as a marker on a line between them (not a row like a trip): a pill with the gauge, the
 * litres and the price, orange when no price was given. Tapping it opens [FillEditDialog].
 */
@Composable
fun FillUpRow(f: FuelFill, tank: Double?, currency: String, onClick: () -> Unit) {
    val c = LocalLf.current
    val ink = if (f.price != null) c.accentInk else c.orangeInk
    val bg = if (f.price != null) c.accent.copy(alpha = 0.14f) else c.orange.copy(alpha = 0.18f)
    val what = if (f.source == FuelFill.START) L10n.tr("Starting price") else fillLine(f, tank)
    val text = what + " · " + (f.price?.let { "${two(it)} $currency/l" } ?: L10n.tr("No price recorded"))
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(1.dp).background(c.line2))
            Row(Modifier.padding(horizontal = 8.dp).clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(painterResource(R.drawable.ic_car_fuel), L10n.tr("Fill-up"), tint = ink, modifier = Modifier.size(14.dp))
                androidx.compose.material3.Text(text, style = Type.tiny.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = ink, maxLines = 1)
                // Tapping it opens the price: the pencil says so.
                no.lionflow.app.ui.components.LfIcon(no.lionflow.app.ui.components.LfIcons.Pencil, c.blueInk, 14.dp)   // the trips' icon colour
            }
            Box(Modifier.weight(1f).height(1.dp).background(c.line2))
        }
        fillNote(f)?.let { Text(it, style = Type.tiny, color = c.muted) }
    }
}

/** Trips left out of the list (by the period or "Show more") between a fill-up and the trips shown. */
internal data class TripGap(val trips: Int, val at: Long)

/** "⋮ 12 trips not shown": a break in the list, above the fill-up the oldest trip shown is priced by. */
@Composable
internal fun TripGapRow(trips: Int) {
    val c = LocalLf.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Text("⋮", style = Type.small, color = c.muted)
        Text(if (trips == 1) "1 trip not shown" else "$trips trips not shown", style = Type.tiny, color = c.muted, modifier = Modifier.padding(start = 8.dp))
    }
}

/** A fill-up's price, set or changed by hand. Fill-ups can't be deleted: one left without a price borrows the nearest price. */
@Composable
fun FillEditDialog(f: FuelFill, currency: String, onClose: () -> Unit) {
    val c = LocalLf.current
    var price by remember(f.id) { mutableStateOf(f.price?.let { two(it) } ?: "") }
    // Empty clears the price; text that isn't a price can't be saved (it would clear it too).
    val ok = price.isBlank() || num(price)?.let { it > 0 } == true
    AlertDialog(
        onDismissRequest = onClose, containerColor = c.card,
        title = { Text(if (f.source == FuelFill.START) "Starting price" else "Price of this fill-up", color = c.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (f.source == FuelFill.START) Text("The price before your first fill-up: it is used for the oldest trips.", style = Type.small, color = c.muted)
                else androidx.compose.material3.Text(day(f.at) + " · " + "${f.fromPct.toInt()} % → ${f.toPct.toInt()} %", style = Type.small, color = c.muted)
                OutlinedTextField(price, { price = digits(it, 7) }, singleLine = true,
                    label = { Text("Price per litre ($currency/l)") }, colors = fieldColors(), keyboardOptions = decimal)
                Text("If you don't know the price, leave it empty: the nearest price is used.", style = Type.small, color = c.muted)
            }
        },
        confirmButton = {
            TextButton(enabled = ok, onClick = { FuelLog.setPrice(f.id, num(price)?.takeIf { it > 0 }); onClose() }) {
                Text("Save", color = if (ok) c.accentInk else c.muted)
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel", color = c.muted) } },
    )
}
