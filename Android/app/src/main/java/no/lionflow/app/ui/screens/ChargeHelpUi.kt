package no.lionflow.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import no.lionflow.app.data.AppSettings
import no.lionflow.app.model.Battery12
import no.lionflow.app.model.ChargeHelp
import no.lionflow.app.model.ChargePower
import no.lionflow.app.model.VehicleStatus
import no.lionflow.app.plan.Geo
import no.lionflow.app.ui.AppViewModel
import no.lionflow.app.ui.LocalConfirm
import no.lionflow.app.ui.UiState
import no.lionflow.app.ui.components.LfIcon
import no.lionflow.app.ui.components.LfIcons
import no.lionflow.app.ui.components.PrimaryButton
import no.lionflow.app.ui.components.SecondaryButton
import no.lionflow.app.ui.fmtDistance
import no.lionflow.app.ui.l10n.L10n
import no.lionflow.app.ui.l10n.Text
import no.lionflow.app.ui.l10n.TimeFmt
import no.lionflow.app.ui.theme.LocalLf
import no.lionflow.app.ui.theme.Type

// "Car not charging?": what holds it back as far as the car tells, and what to try, in the order that finds the fault.

private fun headline(why: ChargeHelp.Why): String = when (why) {
    ChargeHelp.Why.FAULT -> "The car reports a charging fault"
    ChargeHelp.Why.NO_POWER -> "The car says it is charging, but the battery isn't filling"
    else -> "Plugged in, but not charging"
}

/** Something the user (or LionFlow for them) set holds it back: nothing is wrong. */
fun onPurpose(why: ChargeHelp.Why) = why == ChargeHelp.Why.SCHEDULE || why == ChargeHelp.Why.LIMIT || why == ChargeHelp.Why.TIMES

private fun reason(why: ChargeHelp.Why, st: VehicleStatus, s: AppSettings): String? = when (why) {
    ChargeHelp.Why.SCHEDULE -> ChargePower.scheduledStart(st)?.let { "It waits for its scheduled start at ${TimeFmt.hm(it.first, it.second)}." }
    ChargeHelp.Why.LIMIT -> "LionFlow stopped it at your limit of ${s.chargeLimitPct} %."
    ChargeHelp.Why.TIMES -> "It is outside your charging times."
    ChargeHelp.Why.LOW_12V -> "The 12 V battery is weak (${Battery12.reading(st.raw)?.let { Battery12.label(it) } ?: "?"}). A weak one can keep the car from charging."
    ChargeHelp.Why.UNKNOWN -> "No schedule, limit or charging time is holding it back."
    else -> null
}

/** On the Battery page when the car is plugged in and doesn't charge: why, and what to do about it. */
@Composable
fun NotChargingCard(vm: AppViewModel, ui: UiState, s: AppSettings, st: VehicleStatus, why: ChargeHelp.Why, onHelp: () -> Unit) {
    val c = LocalLf.current
    // Held back on purpose: said quietly. Anything else is a fault to find.
    val planned = onPurpose(why)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.card).border(1.dp, if (planned) c.line else c.orange, RoundedCornerShape(24.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LfIcon(LfIcons.Plug, if (planned) c.accentInk else c.orangeInk, 22.dp)
            Column(Modifier.weight(1f)) {
                Text(headline(why), style = Type.label, color = c.text)
                reason(why, st, s)?.let { Text(it, style = Type.small, color = c.muted) }
            }
        }
        if (!planned) SecondaryButton("What can I do?", Modifier.fillMaxWidth(), onClick = onHelp)
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ChargeHelpSheet(vm: AppViewModel, ui: UiState, s: AppSettings, why: ChargeHelp.Why?, onClose: () -> Unit) {
    val c = LocalLf.current
    val confirm = LocalConfirm.current
    val ctx = LocalContext.current
    val st = ui.status
    val sessions by no.lionflow.app.model.ChargeLog.sessions.collectAsState()
    LaunchedEffect(Unit) { vm.loadFastChargers() }
    // The nearest fast charger, by road roughly a third further than in a straight line.
    val near = if (st?.lat == null || st.lon == null) null
        else ui.chargers.filter { it.maxKw >= 50 }.map { it to Geo.km(st.lat, st.lon, it.lat, it.lon) * 1.3 }.minByOrNull { it.second }
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onClose, containerColor = c.card, contentColor = c.text,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(if (why == null) "Car not charging?" else headline(why), style = Type.stat, color = c.text)
                if (why != null && st != null) reason(why, st, s)?.let { Text(it, style = Type.small, color = c.muted) }
            }
            Step(1, "Check the plug", "Take the cable out at both ends and push it all the way in again. Then start charging once more.")
            Step(2, "Try another cable or charger", "If it only fails in one place, the fault is most likely in that charger or cable, not in the car.")
            Step(3, "Try a fast charger", "If fast charging works but the slow kind doesn't, the car's on-board charger is probably faulty, a known fault on these cars.",
                near?.let { (ch, km) -> "Nearest: ${ch.name}, about ${fmtDistance(km.coerceAtLeast(1.0), s)} away. The car has ${fmtDistance(st?.rangeKm, s)} left." })
            Step(4, "Look at the door locks", "Some owners found a faulty door or boot lock behind it. Tell the workshop if they lock or open on their own.")
            Step(5, "Ask the workshop", "Have the fault codes read. The report below shows them what the car has told LionFlow.",
                if (st?.energyType == "Electric") "Stellantis has extended the cover for the on-board charger on many cars built from 2019 to 2023 (8 years or 160,000 km). Ask if yours is included, even if the warranty has run out." else null)
            val f = java.text.SimpleDateFormat("d MMM", L10n.locale)
            val ac = sessions.filter { it.mode == "Slow" }.maxByOrNull { it.end }
            val dc = sessions.filter { it.mode == "Quick" }.maxByOrNull { it.end }
            if (ac != null || dc != null) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.raised).padding(14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                for ((label, x) in listOf("Last AC charge" to ac, "Last fast charge" to dc)) Column(Modifier.weight(1f)) {
                    Text(label, style = Type.tiny, color = c.muted)
                    androidx.compose.material3.Text(x?.let { f.format(java.util.Date(it.end)) + " · ${it.startPct.toInt()} → ${it.endPct.toInt()} %" } ?: "—", style = Type.label, color = c.text)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (vm.remoteReady && st?.plugged == true && !st.isCharging && ui.commandInProgress == null) PrimaryButton("Charge now", Modifier.fillMaxWidth(), icon = LfIcons.Bolt) { onClose(); confirm("Start charging now") { vm.charging(true) } }
                SecondaryButton("Fast chargers on the map", Modifier.fillMaxWidth()) { onClose(); vm.showFastChargers() }
                SecondaryButton("Share a report for the workshop", Modifier.fillMaxWidth()) {
                    try {
                        ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(android.content.Intent.EXTRA_SUBJECT, "Charging report").putExtra(android.content.Intent.EXTRA_TEXT, vm.chargeReport()), null))
                    } catch (_: Exception) { }
                }
            }
        }
    }
}

@Composable
private fun Step(n: Int, title: String, text: String, more: String? = null) {
    val c = LocalLf.current
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(c.raised), contentAlignment = Alignment.Center) {
            androidx.compose.material3.Text("$n", style = Type.label.copy(fontSize = 14.sp), color = c.accentInk)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = Type.label, color = c.text)
            Text(text, style = Type.small, color = c.muted)
            if (more != null) Text(more, style = Type.small, color = c.text2)
        }
    }
}
