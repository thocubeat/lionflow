package no.lionflow.app.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import no.lionflow.app.data.AppSettings
import no.lionflow.app.ui.Reel
import no.lionflow.app.plan.Place
import no.lionflow.app.plan.Plan
import no.lionflow.app.plan.PlanCharger
import no.lionflow.app.plan.Planner
import no.lionflow.app.plan.SavedRoutes
import no.lionflow.app.plan.Stop
import no.lionflow.app.ui.Busy
import no.lionflow.app.ui.LocalPlatform
import no.lionflow.app.ui.UiState
import no.lionflow.app.ui.components.LfIcon
import no.lionflow.app.ui.components.LfIcons
import no.lionflow.app.ui.components.PrimaryButton
import no.lionflow.app.ui.components.SecondaryButton
import no.lionflow.app.ui.components.Toggle
import no.lionflow.app.ui.fmtDistance
import no.lionflow.app.ui.l10n.L10n
import no.lionflow.app.ui.l10n.Text
import no.lionflow.app.ui.l10n.TimeFmt
import no.lionflow.app.ui.theme.LocalLf
import no.lionflow.app.ui.theme.Type
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

// The trip planner on the Map tab, in the order it is used: the search (favourites, saved trips, the latest places),
// the trip's addresses with a row of choices under them, and the plan: what it comes to, the battery along the way
// and the stops on a line. Everything that explains or fine-tunes is one tap away, not on the page.

// ---------------- small helpers ----------------

private const val STAR = "M12 3.5l2.6 5.4 5.9.8-4.3 4.1 1 5.9-5.2-2.8-5.2 2.8 1-5.9-4.3-4.1 5.9-.8z"
private fun star(filled: Boolean): ImageVector =
    ImageVector.Builder("star", 24.dp, 24.dp, 24f, 24f).apply {
        addPath(
            pathData = addPathNodes(STAR),
            fill = if (filled) SolidColor(Color.Black) else null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }.build()
private val IconStar = star(false)
private val IconStarOn = star(true)

/** Names and other data are shown as they are, never run through the translations. */
@Composable
private fun Plain(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, maxLines: Int = 1, align: TextAlign? = null) =
    androidx.compose.material3.Text(text, modifier = modifier, color = color, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis, textAlign = align)

/** Keeps touches on a panel from reaching the map under it. */
fun Modifier.blockTouches(): Modifier = this.pointerInput(Unit) { detectTapGestures { } }

fun placeName(p: Place): String = if (p.detail.isEmpty() && (p.name == "Car's position" || p.name == "My position" || p.name == "Where the car was")) L10n.tr(p.name) else p.name

/** The time so many minutes after leaving, with the day when that is another day than the one of leaving. */
private fun clockAt(p: Planner, minutes: Double): String {
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = p.departMillis() }
    val day = cal.get(java.util.Calendar.DAY_OF_YEAR)
    cal.add(java.util.Calendar.MINUTE, minutes.roundToInt())
    return (if (cal.get(java.util.Calendar.DAY_OF_YEAR) == day) "" else java.text.SimpleDateFormat("EEE ", L10n.locale).format(cal.time)) + TimeFmt.hm(cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE))
}

/** "1 h 5 min · arrive 12:05" for a stop on the way. */
private fun arriveLine(p: Planner, minutes: Double?): String? = minutes?.let {
    dur(it) + " · " + L10n.tr("arrive {0}").replace("{0}", clockAt(p, it))
}

private fun dur(minutes: Double): String {
    val m = minutes.roundToInt().coerceAtLeast(0)
    return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
}

private fun money(v: Double, cur: String): String =
    if (cur == "€" || cur == "£" || cur == "CHF") String.format(Locale.US, "%.2f %s", v, cur) else "${v.roundToInt()} $cur"

private fun perKwh(c: PlanCharger): String? = c.price?.let { String.format(Locale.US, "%.2f %s/kWh", it, c.currency) }

private fun chargerLine(c: PlanCharger, s: AppSettings, price: Boolean = true): String = listOfNotNull(
    c.operator.takeIf { it.isNotBlank() && !c.name.contains(it, ignoreCase = true) },
    if (c.kw > 0) "${c.kw.roundToInt()} kW" else null,
    c.free?.let { f -> if (c.points >= f && c.points > 0) L10n.tr("$f of ${c.points} free") else L10n.tr("$f free") },
    fmtDistance(c.km, s),
    if (price) perKwh(c) else null,
).joinToString(" · ")

/** A round button that is only a symbol; [label] is what it is called for those who can't see it. */
@Composable
private fun IconSpot(icon: ImageVector, label: String, tint: Color, size: Dp = 20.dp, box: Dp = 44.dp, onClick: () -> Unit) {
    Box(
        Modifier.size(box).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = L10n.tr(label) },
        contentAlignment = Alignment.Center,
    ) { LfIcon(icon, tint, size) }
}

/** The symbol in front of a place in a list, on a round ground. */
@Composable
private fun Spot(icon: ImageVector, tint: Color, bg: Color) {
    Box(Modifier.size(36.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) { LfIcon(icon, tint, 17.dp) }
}

@Composable
private fun Heading(text: String) {
    val c = LocalLf.current
    Text(text, style = Type.small.copy(fontWeight = FontWeight.SemiBold), color = c.muted, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp))
}

// ---------------- the search ----------------

/**
 * Finds an address for the trip: a box to type in, and under it the favourites, the saved trips and the latest places
 * until something is typed. A place that is tapped goes straight into the trip.
 */
@Composable
fun PlanSearch(p: Planner, ui: UiState, s: AppSettings, modifier: Modifier = Modifier) {
    val c = LocalLf.current
    val focus = LocalFocusManager.current
    val which = p.field
    var query by remember(which) { mutableStateOf("") }
    val requester = remember { FocusRequester() }
    LaunchedEffect(which) { if (which >= 0) try { requester.requestFocus() } catch (_: Exception) { } }

    val q = query.trim()
    val carHere = ui.status?.lat != null
    val carName = L10n.tr(if (carHere) "Car's position" else "My position")
    val hint = when (which) {
        0 -> p.from?.let { placeName(it) } ?: carName
        1 -> p.to?.let { placeName(it) } ?: L10n.tr("Where to?")
        else -> p.vias.getOrNull(which - 2)?.let { placeName(it) } ?: L10n.tr("Add a stop on the way")
    }
    val found = if (q.length < 2) emptyList()
        else (p.saved.filter { it.name.contains(q, true) || it.detail.contains(q, true) } + p.results).distinctBy { it.name + "|" + it.detail }.take(10)
    fun pick(place: Place?) { focus.clearFocus(); p.choose(place) }

    Column(modifier) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp).fillMaxWidth().heightIn(min = 54.dp).shadow(6.dp, CircleShape).clip(CircleShape).background(c.card)
                .border(1.dp, c.line2, CircleShape).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconSpot(LfIcons.Back, "Back", c.text) { focus.clearFocus(); p.leaveSearch() }
            BasicTextField(
                value = query, onValueChange = { query = it.take(80); p.search(query) }, singleLine = true,
                textStyle = Type.body.copy(color = c.text, fontSize = 16.sp), cursorBrush = SolidColor(c.accentInk),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { val first = found.firstOrNull(); if (first != null) pick(first) else focus.clearFocus() }),
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp).focusRequester(requester).semantics { contentDescription = hint },
                decorationBox = { inner -> Box { if (query.isEmpty()) Plain(hint, Type.body.copy(fontSize = 16.sp), c.muted); inner() } },
            )
            if (query.isNotEmpty()) IconSpot(LfIcons.Close, "Remove", c.muted, 18.dp) { query = ""; p.clearSearch() }
        }

        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
            if (q.length >= 2) {
                for (place in found) {
                    val saved = p.isSaved(place)
                    PlaceRow(if (saved) IconStarOn else LfIcons.Pin, if (saved) c.orangeInk else c.accentInk, place.name, place.detail, saved, { p.toggleSaved(place) }) { pick(place) }
                }
                if (found.isEmpty()) Text(if (p.searching) "Searching…" else "No places found", style = Type.body, color = c.muted, modifier = Modifier.padding(20.dp))
            } else {
                if (which == 0) PlaceRow(LfIcons.Car, c.orangeInk, carName, "", null, { }) { pick(null) }
                Kept(p, s, which == 1, { focus.clearFocus(); p.openTrip(it) }) { pick(it) }
            }
        }
    }
}

/** What the search shows before anything is typed: the favourites, the saved trips (when they can be opened) and the latest places. */
@Composable
private fun Kept(p: Planner, s: AppSettings, withTrips: Boolean, onTrip: (SavedRoutes.Saved) -> Unit, onPick: (Place) -> Unit) {
    val c = LocalLf.current
    if (p.saved.isNotEmpty()) {
        Heading("Favourites")
        Reel(p.saved, { it.name + "|" + it.detail + "|" + it.lat + "|" + it.lon }, Modifier.padding(horizontal = 14.dp)) { place, middle ->
            ReelRow(IconStarOn, c.orangeInk, place.name, place.detail, middle, IconStarOn, "Remove from saved places", c.orangeInk, { p.toggleSaved(place) }) { onPick(place) }
        }
    }
    val trips = p.savedTrips.filter { it.setup != null }
    if (withTrips && trips.isNotEmpty()) {
        Heading("Saved trips")
        Reel(trips, { it.id }, Modifier.padding(horizontal = 14.dp)) { t, middle ->
            ReelRow(LfIcons.Route, c.accentInk, t.name, tripLine(t, s), middle, LfIcons.Close, "Delete", c.muted, { p.deleteTrip(t.id) }) { onTrip(t) }
        }
    }
    val latest = p.latest
    if (latest.isNotEmpty()) {
        Heading("Recent")
        for (place in latest) PlaceRow(LfIcons.Clock, c.text2, place.name, place.detail, false, { p.toggleSaved(place) }, { p.removeRecent(place) }) { onPick(place) }
    }
    if (latest.isEmpty() && p.saved.isEmpty()) Text("Type an address or a place. Tap the star to save one.", style = Type.small, color = c.muted, modifier = Modifier.padding(20.dp))
}

/** A place in a list: tap it to go there, the star keeps it, the cross takes it off the list. */
@Composable
private fun PlaceRow(icon: ImageVector, tint: Color, name: String, detail: String, saved: Boolean?, onStar: () -> Unit, onRemove: (() -> Unit)? = null, onClick: () -> Unit) {
    val c = LocalLf.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick).padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spot(icon, tint, c.raised)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 8.dp)) {
            Plain(name, Type.body.copy(fontWeight = FontWeight.Medium), c.text)
            if (detail.isNotBlank()) Plain(detail, Type.tiny, c.muted)
        }
        if (onRemove != null) IconSpot(LfIcons.Close, "Remove from recent places", c.icon, 15.dp, 40.dp, onRemove)
        if (saved != null) IconSpot(if (saved) IconStarOn else IconStar, if (saved) "Remove from saved places" else "Save this place", if (saved) c.orangeInk else c.icon, 19.dp, 40.dp, onStar)
    }
}

/** A favourite or a saved trip on its drum. What takes it away shows only on the one in the middle, so it isn't touched while rolling. */
@Composable
internal fun ReelRow(icon: ImageVector, tint: Color, name: String, detail: String, middle: Boolean, end: ImageVector, endLabel: String, endTint: Color, onEnd: () -> Unit, onClick: () -> Unit) {
    val c = LocalLf.current
    Row(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onClick).padding(start = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(tint.copy(alpha = if (middle) 0.16f else 0.08f)), contentAlignment = Alignment.Center) { LfIcon(icon, tint, 16.dp) }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Plain(name, Type.body.copy(fontWeight = if (middle) FontWeight.SemiBold else FontWeight.Medium), if (middle) c.text else c.text2)
            if (detail.isNotBlank()) Plain(detail, Type.tiny, c.muted)
        }
        if (middle) IconSpot(end, endLabel, endTint, 16.dp, 40.dp, onEnd)
    }
}

/** "412 km · 2 charging stops" */
private fun tripLine(t: SavedRoutes.Saved, s: AppSettings): String =
    fmtDistance(t.totalKm, s) + " · " + L10n.tr(when (t.stops.size) { 0 -> "no charging stops"; 1 -> "1 charging stop"; else -> "${t.stops.size} charging stops" })

// ---------------- the trip's addresses and the choices under them ----------------

private val STOP_ROW = 46.dp

/**
 * From, the stops on the way and the destination, on a line from top to bottom. Tap one to change it; with stops on
 * the way, hold one (or take its handle) and drag it to change the order.
 */
@Composable
fun TripStops(p: Planner, ui: UiState, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null) {
    val c = LocalLf.current
    val carHere = ui.status?.lat != null
    val count = p.vias.size + 1
    // Three stops and a plan under them would leave little of the map: they fold into one line until tapped.
    var unfolded by remember { mutableStateOf(false) }
    val folded = p.vias.size > 1 && p.plan != null && !unfolded
    var dragging by remember { mutableStateOf(-1) }
    var dragY by remember { mutableStateOf(0f) }
    val rowH = with(LocalDensity.current) { STOP_ROW.toPx() }
    val canDrag = p.to != null && p.vias.isNotEmpty() && !folded
    fun target(): Int = if (dragging < 0) -1 else (dragging + Math.round(dragY / rowH)).coerceIn(0, count - 1)
    fun drop() { val to = target(); val from = dragging; dragging = -1; dragY = 0f; if (to >= 0 && to != from) p.moveStop(from, to) }

    Row(
        modifier.fillMaxWidth().shadow(8.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp)).background(c.card).border(1.dp, c.line, RoundedCornerShape(24.dp))
            .blockTouches().padding(vertical = 4.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (onBack != null) IconSpot(LfIcons.Back, "Close the trip", c.text, onClick = onBack) else Box(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            StopLine(c.orangeInk, false, true, p.from?.let { placeName(it) } ?: L10n.tr(if (carHere) "Car's position" else "My position"), { p.edit(0) }) {
                if (p.from != null) IconSpot(LfIcons.Car, if (carHere) "Start from the car's position now" else "Start from my position now", c.orangeInk, 18.dp, 40.dp) { p.startAtCar() }
            }
            if (folded) {
                StopLine(c.muted, true, true, L10n.tr("${p.vias.size} stops"), { unfolded = true }) { LfIcon(LfIcons.Chevron, c.muted, 16.dp, null, Modifier.padding(end = 0.dp).graphicsLayer { rotationZ = 90f }) }
                StopLine(c.accentInk, true, false, p.to?.let { placeName(it) } ?: L10n.tr("Where to?"), { p.edit(1) }) { }
            } else for (pos in 0 until count) {
                val t = target()
                // While dragging, the other rows make room for the one being moved.
                val shift = when {
                    dragging < 0 || pos == dragging -> 0f
                    pos in (dragging + 1)..t -> -rowH
                    pos in t until dragging -> rowH
                    else -> 0f
                }
                val last = pos == count - 1
                val name = if (last) p.to?.let { placeName(it) } ?: L10n.tr("Where to?") else p.vias[pos]?.let { placeName(it) } ?: L10n.tr("Via")
                Box(
                    Modifier.zIndex(if (pos == dragging) 1f else 0f)
                        .graphicsLayer { translationY = if (pos == dragging) dragY else shift }
                        .then(if (pos == dragging) Modifier.shadow(10.dp, RoundedCornerShape(14.dp)).background(c.raised) else Modifier)
                        .then(if (!canDrag) Modifier else Modifier.pointerInput(count, p.to) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { dragging = pos; dragY = 0f }, onDrag = { ch, d -> ch.consume(); dragY += d.y },
                                onDragEnd = { drop() }, onDragCancel = { dragging = -1; dragY = 0f },
                            )
                        }),
                ) {
                    StopLine(if (last) c.accentInk else c.muted, true, !last, name, { p.edit(if (last) 1 else pos + 2) }) {
                        if (!last) IconSpot(LfIcons.Close, "Remove this stop", c.icon, 15.dp, 40.dp) { p.dropVia(pos) }
                        // The handle drags at once, no need to hold first.
                        if (canDrag) Box(
                            Modifier.size(36.dp, 40.dp).semantics { contentDescription = L10n.tr("Drag to change the order") }.pointerInput(count, p.to) {
                                detectDragGestures(
                                    onDragStart = { dragging = pos; dragY = 0f }, onDrag = { ch, d -> ch.consume(); dragY += d.y },
                                    onDragEnd = { drop() }, onDragCancel = { dragging = -1; dragY = 0f },
                                )
                            },
                            contentAlignment = Alignment.Center,
                        ) { LfIcon(LfIcons.Menu, c.icon, 18.dp) }
                    }
                }
            }
        }
        IconSpot(LfIcons.Swap, "Swap start and destination", c.text2) { p.turnAround() }
    }
}

/** One address on the line: its dot, with the line going up and down from it. */
@Composable
private fun StopLine(dot: Color, up: Boolean, down: Boolean, name: String, onClick: () -> Unit, end: @Composable () -> Unit) {
    val c = LocalLf.current
    Row(
        Modifier.fillMaxWidth().height(STOP_ROW).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).drawBehind {
            val x = 14.dp.toPx(); val y = size.height / 2; val gap = 9.dp.toPx()
            val dash = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 4.dp.toPx()))
            if (up) drawLine(c.bar, Offset(x, 0f), Offset(x, y - gap), 2.dp.toPx(), StrokeCap.Round, dash)
            if (down) drawLine(c.bar, Offset(x, y + gap), Offset(x, size.height), 2.dp.toPx(), StrokeCap.Round, dash)
            drawCircle(dot, 5.dp.toPx(), Offset(x, y), style = Stroke(3.dp.toPx()))
        }.padding(start = 32.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Plain(name, Type.body.copy(fontWeight = FontWeight.Medium), c.text, Modifier.weight(1f))
        end()
    }
}

/** What can be chosen for the trip, as one row of buttons: when to leave, there and back, a stop more, the options, and planning it again. */
@Composable
fun TripChoices(p: Planner, onOptions: () -> Unit, pad: PaddingValues = PaddingValues(0.dp)) {
    var pickTime by remember { mutableStateOf(false) }
    var pickNetworks by remember { mutableStateOf(false) }
    val dep = p.departAt?.takeIf { it > System.currentTimeMillis() }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(pad), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Choice(LfIcons.Clock, leaveText(dep), "Leave at", dep != null) { pickTime = true }
        if (p.to != null && p.vias.size < 3) Choice(LfIcons.Plus, L10n.tr("Add stop"), null, false) { p.newVia() }
        Choice(LfIcons.Plug, networkText(p.networks), "Charging networks", p.networks.isNotEmpty()) { pickNetworks = true }
        Choice(LfIcons.Sliders, L10n.tr("Trip options"), null, false, onOptions)
        Choice(LfIcons.Loop, L10n.tr("Round trip"), null, p.roundTrip) { p.setRound(!p.roundTrip) }
        if (p.plan != null) Choice(LfIcons.Refresh, L10n.tr("Plan again"), null, false) { p.go() }
    }
    if (pickTime) DepartPicker(dep, { p.setDepart(it); pickTime = false }, { pickTime = false })
    if (pickNetworks) NetworkSheet(p) { pickNetworks = false }
}

/** "Ionity, Recharge", or "Ionity +2" when there are more; none picked: what the button is for. */
private fun networkText(names: Set<String>): String {
    val list = names.sorted()
    return when (list.size) { 0 -> L10n.tr("Charging networks"); 1, 2 -> list.joinToString(", "); else -> "${list[0]} +${list.size - 1}" }
}

/** Which charging networks to use: a tick for each one along the route, with how many chargers it has there and its price. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun NetworkSheet(p: Planner, onClose: () -> Unit) {
    val c = LocalLf.current
    var picked by remember { mutableStateOf(p.networks) }
    var all by remember { mutableStateOf(false) }
    val rows = p.networkRows()
    // What was picked before stays in sight, however few chargers it has here.
    val shown = if (all) rows else rows.filterIndexed { i, r -> i < 12 || r.name in p.networks }
    fun done() { p.pickNetworks(picked); onClose() }
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = { done() }, containerColor = c.card, contentColor = c.text,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Charging networks", style = Type.stat, color = c.text)
                Text("Only charge at the ones you tick. With none ticked, all are used.", style = Type.small, color = c.muted)
            }
            Column(Modifier.weight(1f, fill = false).clip(RoundedCornerShape(20.dp)).background(c.raised).verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
                for (r in shown) {
                    val on = r.name in picked
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Checkbox) { picked = if (on) picked - r.name else picked + r.name }
                            .semantics { selected = on }.padding(start = 6.dp, end = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.Checkbox(on, null, Modifier.padding(12.dp), colors = androidx.compose.material3.CheckboxDefaults.colors(
                            checkedColor = c.accent, checkmarkColor = c.onAccent, uncheckedColor = c.muted))
                        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                            Plain(r.name, Type.body.copy(fontWeight = FontWeight.Medium), c.text)
                            if (r.count > 0) Text("${r.count} along the route", style = Type.tiny, color = c.muted)
                        }
                        r.price?.let { Plain(String.format(Locale.US, "%.2f %s/kWh", it, r.currency), Type.small, c.text2) }
                    }
                }
                if (shown.size < rows.size) Text("Show all (${rows.size})", style = Type.small.copy(fontWeight = FontWeight.SemiBold), color = c.accentInk,
                    modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { all = true }.padding(horizontal = 18.dp, vertical = 14.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (picked.isNotEmpty()) SecondaryButton("All networks", Modifier.weight(1f)) { picked = emptySet() }
                PrimaryButton("Done", Modifier.weight(1f)) { done() }
            }
        }
    }
}

/** The trip needs a network that wasn't picked: why, and what would make it work without. */
@Composable
private fun OtherNetworks(p: Planner) {
    val c = LocalLf.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.raised).border(1.dp, c.orange, RoundedCornerShape(18.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LfIcon(LfIcons.Plug, c.orangeInk, 18.dp)
            Text("Not possible with only ${p.networks.sorted().joinToString(", ")}", style = Type.label, color = c.text)
        }
        Text("Where none of them is within reach, LionFlow uses the cheapest other charger that gets you on.", style = Type.small, color = c.text2)
        p.networkTarget?.let { t -> SecondaryButton("Charge to $t % to use only yours", Modifier.fillMaxWidth()) { p.setTarget(t) } }
    }
}

private fun leaveText(dep: Long?): String {
    if (dep == null) return L10n.tr("Now")
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = dep }
    val today = java.util.Calendar.getInstance()
    val sameDay = cal.get(java.util.Calendar.DAY_OF_YEAR) == today.get(java.util.Calendar.DAY_OF_YEAR) && cal.get(java.util.Calendar.YEAR) == today.get(java.util.Calendar.YEAR)
    return (if (sameDay) "" else java.text.SimpleDateFormat("EEE ", L10n.locale).format(java.util.Date(dep))) +
        TimeFmt.hm(cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE))
}

@Composable
private fun Choice(icon: ImageVector, text: String, label: String?, on: Boolean, onClick: () -> Unit) {
    val c = LocalLf.current
    Row(
        Modifier.heightIn(min = 40.dp).shadow(4.dp, CircleShape).clip(CircleShape).background(if (on) c.accent else c.card).border(1.dp, if (on) c.accent else c.line, CircleShape)
            .clickable(role = Role.Button, onClick = onClick).semantics { selected = on; if (label != null) contentDescription = L10n.tr(label) + " " + text }.padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        LfIcon(icon, if (on) c.onAccent else c.accentInk, 16.dp)
        Plain(text, Type.small.copy(fontWeight = FontWeight.SemiBold), if (on) c.onAccent else c.text)
    }
}

/** The battery numbers, the stays and the way back, on a sheet of their own. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TripOptionsSheet(p: Planner, onClose: () -> Unit) {
    val c = LocalLf.current
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onClose, containerColor = c.card, contentColor = c.text,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Trip options", style = Type.stat, color = c.text, modifier = Modifier.padding(start = 4.dp))
            val start = p.startNow()
            OptionGroup(LfIcons.Bolt, "Battery") {
                OptionRow(if (p.startPct == null) "Start with (car now)" else "Start with", "$start %", { p.setStart(((start - 1) / 5) * 5) }, { p.setStart((start / 5 + 1) * 5) })
                if (p.startPct != null) OptionLink("Use the car's battery % now") { p.setStart(null) }
                OptionRow("Never below", "${p.minPct} %", { p.setMin(p.minPct - 5) }, { p.setMin(p.minPct + 5) })
                OptionRow("Charge to", "${p.targetPct} %", { p.setTarget(p.targetPct - 5) }, { p.setTarget(p.targetPct + 5) })
                // The car's top charging speed: worked out from its fast charges, or set by hand (e.g. "my car does 100 kW").
                OptionRow("Top charging speed", if (p.userKw > 0) "${p.userKw} kW" else if (p.carKw > 0) L10n.tr("Auto ({0} kW)").replace("{0}", p.carKw.roundToInt().toString()) else L10n.tr("Auto"),
                    { p.stepKw(false) }, { p.stepKw(true) })
                if (p.userKw > 0) OptionLink("Work it out from my fast charges") { p.setKw(0) }
            }
            // Round trip: plan the drive back to the start too, after a stay at the destination.
            OptionGroup(LfIcons.Loop, "Round trip") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Drive back to the start afterwards", style = Type.body, color = c.text2, modifier = Modifier.weight(1f))
                    Toggle(p.roundTrip, "Round trip") { p.setRound(it) }
                }
                if (p.roundTrip) {
                    val m = p.destStay
                    OptionRow(p.to?.let { "Stay at ${placeName(it)}" } ?: "Stay at the destination", stayText(m), { p.changeDestStay(stayLess(m)) }, { p.changeDestStay(stayMore(m)) })
                }
            }
            val stops = p.vias.withIndex().filter { it.value != null }
            if (stops.isNotEmpty()) OptionGroup(LfIcons.Pin, "Via") {
                for ((i, v) in stops) {
                    val m = p.stays.getOrElse(i) { 0 }
                    OptionRow("Stay at ${placeName(v!!)}", stayText(m), { p.setStay(i, stayLess(m)) }, { p.setStay(i, stayMore(m)) })
                }
            }
        }
    }
}

@Composable
private fun OptionGroup(icon: ImageVector, title: String, content: @Composable ColumnScope.() -> Unit) {
    val c = LocalLf.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.raised).padding(vertical = 8.dp)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LfIcon(icon, c.accentInk, 16.dp)
            Text(title, style = Type.label, color = c.text)
        }
        content()
    }
}

@Composable
private fun OptionLink(text: String, onClick: () -> Unit) {
    val c = LocalLf.current
    Text(text, style = Type.small.copy(fontWeight = FontWeight.SemiBold), color = c.accentInk,
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp))
}

/** Stay steps: 5 min up to 30, 10 min up to 1 h, then 1 h 30 min and half hours (2 h, 2 h 30 min …). */
private fun stayMore(m: Int) = when { m < 30 -> (m / 5 + 1) * 5; m < 60 -> (m / 10 + 1) * 10; m < 90 -> 90; else -> (m / 30 + 1) * 30 }
private fun stayLess(m: Int) = when { m <= 30 -> ((m - 1) / 5) * 5; m <= 60 -> ((m - 1) / 10) * 10; m <= 90 -> 60; else -> ((m - 1) / 30) * 30 }.coerceAtLeast(0)
private fun stayText(m: Int) = if (m < 60) "$m min" else if (m % 60 == 0) "${m / 60}h" else "${m / 60}h ${m % 60}m"

@Composable
private fun OptionRow(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    val c = LocalLf.current
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Type.body, color = c.text2, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        StepButton(LfIcons.Minus, "Less", onMinus)
        Plain(value, Type.label, c.text, Modifier.widthIn(min = 64.dp), align = TextAlign.Center)
        StepButton(LfIcons.Plus, "More", onPlus)
    }
}

@Composable
private fun StepButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    val c = LocalLf.current
    Box(
        Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = L10n.tr(label) },
        contentAlignment = Alignment.Center,
    ) { LfIcon(icon, c.accentInk, 16.dp) }
}

@Composable
private fun Stepper(label: String, value: String, modifier: Modifier, onMinus: () -> Unit, onPlus: () -> Unit) {
    val c = LocalLf.current
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(c.raised).padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = Type.tiny, color = c.muted, maxLines = 1)
        Row(verticalAlignment = Alignment.CenterVertically) {
            StepButton(LfIcons.Minus, "Less", onMinus)
            Plain(value, Type.label, c.text, Modifier.weight(1f), align = TextAlign.Center)
            StepButton(LfIcons.Plus, "More", onPlus)
        }
    }
}

@Composable
private fun SaveChoice(title: String, text: String, onClick: () -> Unit) {
    val c = LocalLf.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.raised).clickable(role = Role.Button, onClick = onClick).padding(14.dp)) {
        Text(title, style = Type.body.copy(fontWeight = FontWeight.SemiBold), color = c.text)
        Text(text, style = Type.small, color = c.muted)
    }
}

@Composable
private fun Tag(text: String, bg: Color, fg: Color, line: Color? = null) {
    val m = Modifier.clip(CircleShape).background(bg)
    Box((if (line != null) m.border(1.dp, line, CircleShape) else m).padding(horizontal = 12.dp, vertical = 6.dp)) {
        Text(text, style = Type.small.copy(fontWeight = FontWeight.SemiBold), color = fg)
    }
}

/** Trips saved earlier: tap one to see it on the map, the cross deletes it. */
@Composable
fun SavedTrips(p: Planner, s: AppSettings, title: Boolean = true, onOpen: (SavedRoutes.Saved) -> Unit) {
    val c = LocalLf.current
    val list = p.savedTrips.filter { it.setup != null }
    if (list.isEmpty()) return
    if (title) Text("Saved trips", style = Type.label, color = c.text, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.raised).padding(vertical = 4.dp)) {
        for (t in list) {
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(t) }.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                LfIcon(LfIcons.Route, c.accentInk, 18.dp)
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Plain(t.name, Type.body, c.text)
                    Plain(tripLine(t, s), Type.tiny, c.muted)
                }
                Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button) { p.deleteTrip(t.id) }
                    .semantics { contentDescription = L10n.tr("Delete") }, contentAlignment = Alignment.Center) { LfIcon(LfIcons.Close, c.muted, 16.dp) }
            }
        }
    }
}

// ---------------- the plan ----------------

/** While there is no plan yet: what is being looked up, or what went wrong with a button to try again. */
@Composable
fun PlanWaiting(p: Planner, modifier: Modifier = Modifier) {
    val c = LocalLf.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val msg = p.busy
        if (msg != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { Busy(); Text(msg, style = Type.body, color = c.text2) }
        else {
            p.error?.let { Text(it, style = Type.body, color = c.danger) }
            PrimaryButton("Plan trip", Modifier.fillMaxWidth(), icon = LfIcons.Route, enabled = p.to != null) { p.go() }
        }
    }
}

/** What the trip comes to: how long, when you are there, and the battery and the price at the end of it. */
@Composable
fun PlanSummary(p: Planner, s: AppSettings, modifier: Modifier = Modifier) {
    val plan = p.plan ?: return
    val c = LocalLf.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Plain(dur(plan.totalMin), Type.stat.copy(fontSize = 28.sp), c.text, Modifier.weight(1f))
            if (p.busy != null) Busy()
            else if (plan.ok) Text("Arrive " + clockAt(p, plan.totalMin + p.farStay), style = Type.label.copy(fontSize = 17.sp), color = c.accentInk, maxLines = 1)
        }
        val charging = plan.stops.count { it.kwh > 0.01 }
        Plain(
            listOfNotNull(
                fmtDistance(plan.totalKm, s),
                L10n.tr(when (charging) { 0 -> "No charging needed"; 1 -> "1 stop"; else -> "$charging stops" }),
                if (plan.chargeMin > 0) L10n.tr("${dur(plan.chargeMin.toDouble())} charging") else null,
            ).joinToString(" · "), Type.small, c.muted,
        )
        val busy = p.busy
        if (busy != null) Text(busy, style = Type.small, color = c.accentInk)
        else if (plan.ok) Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tag("Arrive with ${plan.arrivePct.roundToInt()} %", c.okBg, c.okText)
            plan.cost?.let { Tag("≈ " + money(it, plan.currency) + if (plan.unpriced > 0) " +" else "", c.raised, c.text2) }
        }
    }
}

/** Everything under the summary: the battery along the way, the other routes, what to do with the plan, the stops, and how it was worked out. */
@Composable
fun PlanDetails(p: Planner, s: AppSettings, onOptions: () -> Unit, onShow: (Double, Double) -> Unit) {
    val plan = p.plan ?: return
    val c = LocalLf.current
    val platform = LocalPlatform.current
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        p.error?.let { Text(it, style = Type.small, color = c.danger) }
        if (!plan.ok) Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).border(1.dp, c.danger, RoundedCornerShape(18.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                if (p.startNow() <= p.minPct) "The start charge is at or below your minimum. Start with more, or lower the minimum."
                else "No fast charger within reach after ${fmtDistance(plan.failKm, s)}. Lower the minimum, raise Charge to, charge more before, or pick a charger on the map.",
                style = Type.small, color = c.text,
            )
            SecondaryButton("Trip options", Modifier.fillMaxWidth(), onClick = onOptions)
        }
        if (plan.ok) PlanButtons(p, plan)
        if (p.networks.isNotEmpty() && plan.stops.any { it.other }) OtherNetworks(p)
        BatteryLine(p, plan)
        if (p.alts.size > 1) AltChooser(p, s)
        if (p.ferryInfo.isNotEmpty()) FerryRows(p)
        StopList(p, plan, s, onShow)
        if (p.changed) Row(
            Modifier.clip(CircleShape).clickable(role = Role.Button) { p.resetStops() }.padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LfIcon(LfIcons.Undo, c.accentInk, 16.dp)
            Text("Undo my changes to the stops", style = Type.small.copy(fontWeight = FontWeight.SemiBold), color = c.accentInk)
        }
        AboutPlan(p, plan)
        Text("Map and chargers © OpenStreetMap contributors · Route: OSRM, Valhalla (FOSSGIS) · Address search: Photon", style = Type.tiny.copy(fontSize = 10.sp), color = c.muted,
            modifier = Modifier.clickable { platform.openUrl("https://www.openstreetmap.org/copyright") })
    }
}

/**
 * The battery from start to end as a line that falls while driving and jumps at each charging stop (numbered as on
 * the map and in the list), with the lowest the plan may go as a dotted line.
 */
@Composable
private fun BatteryLine(p: Planner, plan: Plan) {
    val c = LocalLf.current
    val r = p.route ?: return
    val soc = plan.socAt
    if (r.size < 2 || soc.size != r.size || r.totalKm <= 0.0) return
    val measurer = rememberTextMeasurer()
    val number = Type.tiny.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = c.onAccent)
    val stops = plan.stops.filter { it.kwh > 0.01 }
    val points = remember(r, plan) {
        // About 160 points are plenty; the points around each stop are always there, so the jumps stay upright.
        val every = maxOf(1, r.size / 160)
        ((0 until r.size).filter { it % every == 0 } + stops.flatMap { listOf(it.charger.idx - 1, it.charger.idx) } + (r.size - 1)).filter { it in 0 until r.size }.distinct().sorted()
    }
    val said = L10n.tr("Battery") + ": ${soc.first().roundToInt()} %, " + plan.stops.joinToString("") { "${it.arrivePct.roundToInt()} % → ${it.leavePct.roundToInt()} %, " } + "${plan.arrivePct.roundToInt()} %"
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.raised).padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 10.dp).semantics { contentDescription = said }) {
        Canvas(Modifier.fillMaxWidth().height(84.dp)) {
            val top = 14.dp.toPx(); val h = size.height - top
            fun x(i: Int) = (r.km[i] / r.totalKm * size.width).toFloat()
            fun y(pct: Double) = (top + h * (1 - pct / 100)).toFloat()
            val line = Path(); val area = Path()
            points.forEachIndexed { n, i ->
                val px = x(i); val py = y(soc[i])
                if (n == 0) { line.moveTo(px, py); area.moveTo(px, size.height); area.lineTo(px, py) } else { line.lineTo(px, py); area.lineTo(px, py) }
            }
            area.lineTo(size.width, size.height); area.close()
            drawPath(area, Brush.verticalGradient(listOf(c.accentInk.copy(alpha = 0.32f), c.accentInk.copy(alpha = 0.02f)), startY = top, endY = size.height))
            val low = y(p.minPct.toDouble())
            drawLine(c.danger.copy(alpha = 0.7f), Offset(0f, low), Offset(size.width, low), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 5.dp.toPx())))
            drawPath(line, c.accentInk, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            // On a very long trip the stops lie close: one that would cover the number before it is a small dot.
            var before = -1000f
            plan.stops.forEachIndexed { n, st ->
                if (st.charger.idx !in 0 until r.size) return@forEachIndexed
                val rad = 9.dp.toPx()
                val sx = x(st.charger.idx)
                if (sx - before < 2 * rad) { drawCircle(if (st.other) c.orange else c.accent, 4.dp.toPx(), Offset(sx, y(st.leavePct))); return@forEachIndexed }
                before = sx
                val at = Offset(x(st.charger.idx).coerceIn(rad, size.width - rad), y(st.leavePct).coerceIn(rad, size.height - rad))
                drawCircle(c.raised, rad + 2.dp.toPx(), at); drawCircle(if (st.other) c.orange else c.accent, rad, at)
                val t = measurer.measure("${n + 1}", if (st.other) number.copy(color = Color(0xFF0D0E10)) else number)
                drawText(t, topLeft = Offset(at.x - t.size.width / 2f, at.y - t.size.height / 2f))
            }
        }
        Row(Modifier.padding(top = 6.dp)) {
            Plain("${soc.first().roundToInt()} %", Type.tiny.copy(fontWeight = FontWeight.SemiBold), c.text2, Modifier.weight(1f))
            Plain(if (plan.ok) "${plan.arrivePct.roundToInt()} %" else "—", Type.tiny.copy(fontWeight = FontWeight.SemiBold), c.text2)
        }
    }
}

/** Off you go (Google Maps gets the charging stops and the places on the way as stops), or keep the trip for later. */
@Composable
private fun PlanButtons(p: Planner, plan: Plan) {
    val c = LocalLf.current
    val platform = LocalPlatform.current
    var saved by remember(plan) { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        p.googleMapsUrl()?.let { url -> PrimaryButton("Navigate", Modifier.weight(1f).semantics { contentDescription = L10n.tr("Navigate in Google Maps") }, icon = LfIcons.Locate) { platform.openUrl(url) } }
        SecondaryButton(if (saved) "Trip saved" else "Save trip", Modifier.weight(1f)) { if (!saved) ask = true }
    }
    if (ask) androidx.compose.material3.AlertDialog(
        onDismissRequest = { ask = false }, containerColor = c.card,
        title = { Text("Save trip", color = c.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SaveChoice("Exactly as planned now", "Opens at once with this route, these stops, times and battery %.") { ask = false; if (p.saveTrip(true)) saved = true }
                SaveChoice("Plan again when opened", "Keeps the places. Opening it plans again from the car's position and battery % at that time.") { ask = false; if (p.saveTrip(false)) saved = true }
            }
        },
        confirmButton = {},
        dismissButton = { androidx.compose.material3.TextButton(onClick = { ask = false }) { Text("Cancel", color = c.muted) } },
    )
}

/** The trip from top to bottom: the start, the charging stops and the places on the way as they come, and the destination. */
@Composable
private fun StopList(p: Planner, plan: Plan, s: AppSettings, onShow: (Double, Double) -> Unit) {
    val c = LocalLf.current
    val to = p.planTo
    Column(Modifier.fillMaxWidth()) {
        p.planFrom?.let { from ->
            Leg(false, true, { Dot(c.orangeInk) }, { onShow(from.lat, from.lon) }, "${p.startNow()} %") { Plain(placeName(from), Type.label, c.text); if (from.detail.isNotBlank()) Plain(from.detail, Type.tiny, c.muted) }
        }
        val rt = p.route
        val vias = if (rt == null) emptyList() else p.planVias.mapIndexed { k, v -> Triple(v, rt.km[no.lionflow.app.plan.Geo.project(rt, v.lat, v.lon).first], p.planStays.getOrElse(k) { 0 }) }.sortedBy { it.second }
        var vi = 0
        plan.stops.forEachIndexed { i, st ->
            while (vi < vias.size && vias[vi].second <= st.charger.km) { ViaLeg(p, vias[vi].first, vias[vi].third, s, onShow); vi++ }
            ChargeLeg(i + 1, st, p, s, onShow)
        }
        while (vi < vias.size) { ViaLeg(p, vias[vi].first, vias[vi].third, s, onShow); vi++ }
        if (to != null) {
            // On a round trip: how long the drive back takes (from leaving the destination).
            val back = if (p.planRound) p.planVias.lastOrNull()?.let { d -> p.minutesTo(d.lat, d.lon)?.let { plan.totalMin - it } } else null
            Leg(true, false, { Dot(c.accentInk) }, { onShow(to.lat, to.lon) }, if (plan.ok) "${plan.arrivePct.roundToInt()} %" else "—") {
                Plain(placeName(to), Type.label, c.text)
                if (back != null) Plain(L10n.tr("Back: {0}").replace("{0}", dur(back)) + " · " + L10n.tr("arrive {0}").replace("{0}", clockAt(p, plan.totalMin + p.farStay)), Type.tiny.copy(fontWeight = FontWeight.SemiBold), c.accentInk)
                else if (plan.ok) Plain(L10n.tr("arrive {0}").replace("{0}", clockAt(p, plan.totalMin)), Type.tiny, c.muted)
                if (to.detail.isNotBlank()) Plain(to.detail, Type.tiny, c.muted)
            }
        }
    }
}

@Composable
private fun Dot(color: Color) {
    val c = LocalLf.current
    Box(Modifier.size(16.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) { Box(Modifier.size(6.dp).clip(CircleShape).background(c.card)) }
}

/** One point of the trip, with the line that joins it to the one before and the one after. */
@Composable
private fun Leg(
    up: Boolean, down: Boolean, node: @Composable () -> Unit, onClick: () -> Unit, end: String,
    open: Boolean = false, more: @Composable ColumnScope.() -> Unit = { }, body: @Composable ColumnScope.() -> Unit,
) {
    val c = LocalLf.current
    Column(Modifier.fillMaxWidth().drawBehind {
        val x = 14.dp.toPx(); val y = 28.dp.toPx(); val w = 3.dp.toPx()
        if (up) drawLine(c.line2, Offset(x, 0f), Offset(x, y), w)
        if (down) drawLine(c.line2, Offset(x, y), Offset(x, size.height), w)
    }) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick), verticalAlignment = Alignment.Top) {
            Box(Modifier.size(28.dp, 56.dp), contentAlignment = Alignment.Center) { node() }
            Column(Modifier.weight(1f).heightIn(min = 56.dp).padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalArrangement = Arrangement.Center, content = body)
            Box(Modifier.height(56.dp).padding(end = 4.dp), contentAlignment = Alignment.Center) { Plain(end, Type.label, c.text2) }
        }
        if (open) Column(Modifier.fillMaxWidth().padding(start = 40.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = more)
    }
}

/** A stop on the way. With a stay, a fast charger within 1 km is suggested: charge while you are there. */
@Composable
private fun ViaLeg(p: Planner, v: Place, stay: Int, s: AppSettings, onShow: (Double, Double) -> Unit) {
    val c = LocalLf.current
    val dest = p.planRound && v === p.planVias.lastOrNull()
    // The battery when you get there.
    val pct = p.route?.let { r -> p.plan?.socAt?.getOrNull(no.lionflow.app.plan.Geo.project(r, v.lat, v.lon).first) }
    val near = if (stay <= 0) null else p.chargers.map { it to no.lionflow.app.plan.Geo.km(v.lat, v.lon, it.lat, it.lon) }.filter { it.second < 1.0 }.minByOrNull { it.second }
        ?.takeIf { n -> p.plan?.stops?.any { it.charger.id == n.first.id } != true }     // already a charging stop
    val line = listOfNotNull(arriveLine(p, p.minutesTo(v.lat, v.lon)), stay.takeIf { it > 0 }?.let { L10n.tr("Break") + " " + stayText(it) }).joinToString(" · ")
    Leg(true, true, { Dot(if (dest) c.accentInk else c.muted) }, { onShow(v.lat, v.lon) }, pct?.let { "${it.roundToInt()} %" } ?: "", near != null, {
        if (near != null) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.okBg).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Charge while you stay: ${near.first.name} (${fmtDistance(near.second, s)} away)", style = Type.small, color = c.okText)
            Text("Charge there for $stay min", style = Type.small.copy(fontWeight = FontWeight.SemiBold), color = c.accentInk,
                modifier = Modifier.clickable(role = Role.Button) { p.chargeDuringStay(near.first.id, stay) })
        }
    }) {
        Plain(placeName(v), Type.label, c.text)
        if (line.isNotEmpty()) Plain(line, Type.tiny.copy(fontWeight = FontWeight.SemiBold), c.accentInk)
        if (v.detail.isNotBlank()) Plain(v.detail, Type.tiny, c.muted)
    }
}

/** A charging stop. Tapped, it opens: how full to charge, how long to stay, another charger instead, or no stop here. */
@Composable
private fun ChargeLeg(n: Int, st: Stop, p: Planner, s: AppSettings, onShow: (Double, Double) -> Unit) {
    val c = LocalLf.current
    val ch = st.charger
    var open by remember(ch.id) { mutableStateOf(false) }
    var others by remember(ch.id) { mutableStateOf(false) }
    val arrive = st.arrivePct.roundToInt()
    val leave = st.leavePct.roundToInt()
    Leg(true, true, {
        // A network the user didn't pick stands out.
        Box(Modifier.size(28.dp).clip(CircleShape).background(if (st.other) c.orange else c.accent), contentAlignment = Alignment.Center) { Plain("$n", Type.label.copy(fontSize = 14.sp), if (st.other) Color(0xFF0D0E10) else c.onAccent) }
    }, { open = !open }, "${st.minutes} min", open, {
        val cost = st.cost
        Plain(listOfNotNull(chargerLine(ch, s), if (cost != null) (if (cost > 0.5) "≈ " + money(cost, ch.currency) else null) else if (st.kwh > 0.01) L10n.tr("Price unknown") else null).joinToString(" · "),
            Type.small, c.muted, maxLines = 3)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stepper("Charge to", "$leave %", Modifier.weight(1f),
                { p.chargeTo(ch.id, (((leave - 1) / 5) * 5).coerceAtLeast(ceil(st.arrivePct).toInt())) },
                { p.chargeTo(ch.id, ((leave / 5 + 1) * 5).coerceAtMost(100)) })
            Stepper("Break", "${st.minutes} min", Modifier.weight(1f),
                { p.stayFor(ch.id, st.minutes - 5) }, { p.stayFor(ch.id, (st.minutes / 5 + 1) * 5) })
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StopAction(LfIcons.Map, "Show on map", c.accentInk) { onShow(ch.lat, ch.lon) }
            StopAction(LfIcons.Close, "Remove this stop", c.danger) { p.removeStop(ch.id) }
        }
        if (st.alternatives.isNotEmpty()) StopAction(LfIcons.Swap, if (others) "Hide other chargers" else "Choose another charger", c.accentInk) { others = !others }
        if (others) for (a in st.alternatives) Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.raised).clickable(role = Role.Button) { others = false; p.swapStop(ch.id, a.id) }.padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Plain(a.name, Type.body, c.text)
            Plain(chargerLine(a, s), Type.tiny, c.muted)
        }
    }) {
        Plain(ch.name, Type.label, c.text)
        Plain(listOfNotNull("$arrive % → $leave %", if (ch.kw > 0) "${ch.kw.roundToInt()} kW" else null,
            ch.free?.let { f -> if (ch.points >= f && ch.points > 0) L10n.tr("$f of ${ch.points} free") else L10n.tr("$f free") }).joinToString(" · "), Type.small, c.muted)
        if (st.other) {
            Text("Another network: none of yours is within reach here.", style = Type.tiny, color = c.orangeInk)
            Plain(perKwh(ch) ?: L10n.tr("Price unknown"), Type.tiny.copy(fontWeight = FontWeight.SemiBold), c.orangeInk)
        }
    }
}

@Composable
private fun StopAction(icon: ImageVector, text: String, tint: Color, onClick: () -> Unit) {
    val c = LocalLf.current
    Row(
        Modifier.heightIn(min = 40.dp).clip(CircleShape).background(c.raised).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        LfIcon(icon, tint, 15.dp)
        Text(text, style = Type.small.copy(fontWeight = FontWeight.SemiBold), color = c.text, maxLines = 1)
    }
}

/** How the plan was worked out: behind one line, for those who want to know. */
@Composable
private fun AboutPlan(p: Planner, plan: Plan) {
    val c = LocalLf.current
    val platform = LocalPlatform.current
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.raised).animateContentSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { open = !open }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LfIcon(LfIcons.Info, c.muted, 17.dp)
            Text("About this plan", style = Type.small.copy(fontWeight = FontWeight.SemiBold), color = c.text2, modifier = Modifier.weight(1f))
            LfIcon(LfIcons.Chevron, c.muted, 16.dp, null, Modifier.graphicsLayer { rotationZ = if (open) 270f else 90f })
        }
        if (open) Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val lines = ArrayList<String>()
            if (p.autoPicked && p.altIndex != 0 && p.alts.size > 1) lines += "Switched to the route with the fewest charging stops and the least driving."
            lines += if (p.model.trips > 0) "Battery use is worked out from your ${p.model.trips} longest trips (${String.format(Locale.US, "%.1f", p.model.at(90.0))} kWh/100 km at 90 km/h)."
                else "Battery use is a typical figure until LionFlow has your trips."
            p.route?.let { rt ->
                val cd = rt.conditions
                lines += when {
                    cd == null -> listOf("Hills, wind and temperature are not counted (the forecast could not be fetched).")
                    cd.hasHills && cd.hasWeather -> listOf(
                        "Hills (${cd.climbM.roundToInt()} m up, ${cd.descentM.roundToInt()} m down, with regeneration downhill), wind and temperature along the route are included.",
                        "Forecast along the route: ${cd.tMin!!.roundToInt()} to ${cd.tMax!!.roundToInt()} °C, wind up to ${cd.windMax!!.roundToInt()} m/s.",
                    )
                    cd.hasHills -> listOf("Hills (${cd.climbM.roundToInt()} m up, ${cd.descentM.roundToInt()} m down, with regeneration downhill) are included. No forecast for wind and temperature (too far ahead, or not available).")
                    else -> listOf("Forecast along the route: ${cd.tMin!!.roundToInt()} to ${cd.tMax!!.roundToInt()} °C, wind up to ${cd.windMax!!.roundToInt()} m/s.")
                }
            }
            lines += if (p.userKw > 0) "Charging time uses the top speed you set (${p.userKw} kW)."
                else if (p.fitCount > 0) "Charging time matches your last ${p.fitCount} fast charges (top speed about ${p.carKw.roundToInt()} kW)."
                else "Charging time is a typical figure until LionFlow has seen your fast charges."
            if (plan.stops.any { it.cost != null }) lines += "Prices are the usual drop-in prices (checked ${p.pricesAsOf}), not live prices."
            if (p.planVias.size > (if (p.planRound) 1 else 0)) lines += "Drag a stop on the way on the map to move it"
            for (l in lines) Text(l, style = Type.tiny, color = c.muted)
            if (p.ferryInfo.isNotEmpty()) Text("Ferry times: Entur and Transitous where the operator publishes them, otherwise a typical wait is assumed.", style = Type.tiny, color = c.muted,
                modifier = Modifier.clickable { platform.openUrl("https://transitous.org/sources/") })
        }
    }
}

/** Up to three routes side by side, each labelled with what it is best at (fastest, shortest, cheapest). */
@Composable
private fun AltChooser(p: Planner, s: AppSettings) {
    val c = LocalLf.current
    val alts = p.alts
    val done = alts.filter { it.plan?.ok == true }
    val fastest = done.minByOrNull { it.plan!!.totalMin }
    val shortest = done.minByOrNull { it.route.totalKm }
    val cheapest = done.filter { it.plan!!.cost != null }.minByOrNull { it.plan!!.cost!! }
    fun stops(a: Planner.AltRoute) = a.plan!!.stops.count { it.kwh > 0.01 }
    val fewest = done.minOfOrNull { stops(it) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        alts.forEachIndexed { i, a ->
            val sel = i == p.altIndex
            val pl = a.plan
            val tags = listOfNotNull(
                if (a.route.ferries.isNotEmpty()) "⛴ " + L10n.tr("Ferry") else null,
                if (pl?.ok == true && done.size > 1 && stops(a) == fewest && done.count { stops(it) == fewest } < done.size) L10n.tr("Fewest stops") else null,
                if (a === fastest) L10n.tr("Fastest") else null,
                if (a === shortest) L10n.tr("Shortest") else null,
                if (a === cheapest && done.size > 1) L10n.tr("Cheapest") else null,
            )
            Column(
                Modifier.widthIn(min = 156.dp, max = 230.dp).clip(RoundedCornerShape(18.dp)).background(if (sel) c.okBg else c.raised)
                    .border(if (sel) 1.5.dp else 1.dp, if (sel) c.accentInk else c.line, RoundedCornerShape(18.dp))
                    .clickable(role = Role.RadioButton) { p.selectRoute(i) }.semantics { selected = sel }.padding(horizontal = 14.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (pl == null) {
                    Text("Working it out…", style = Type.label, color = c.muted)
                    Plain(fmtDistance(a.route.totalKm, s), Type.tiny, c.muted)
                } else {
                    Plain(dur(pl.totalMin), Type.label.copy(fontSize = 17.sp), c.text)
                    Plain(listOf(fmtDistance(a.route.totalKm, s), stops(a).let { n -> L10n.tr(if (n == 1) "1 stop" else "$n stops") }).joinToString(" · "), Type.tiny, c.text2)
                    val last = listOfNotNull(if (pl.ok) L10n.tr("arrive ${pl.arrivePct.roundToInt()} %") else null, pl.cost?.let { "≈ " + money(it, pl.currency) }).joinToString(" · ")
                    if (last.isNotEmpty()) Plain(last, Type.tiny, c.muted)
                }
                if (tags.isNotEmpty()) Plain(tags.joinToString(" · "), Type.tiny.copy(fontWeight = FontWeight.SemiBold), c.accentInk, maxLines = 2)
            }
        }
    }
}

/** The car ferries on the way, with when they leave and how long the wait is. */
@Composable
private fun FerryRows(p: Planner) {
    val c = LocalLf.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        p.ferryInfo.forEach { f ->
            val at = f.departMs?.let { ms -> java.util.Calendar.getInstance().apply { timeInMillis = ms }.let { " · " + L10n.tr("leaves") + " " + TimeFmt.hm(it.get(java.util.Calendar.HOUR_OF_DAY), it.get(java.util.Calendar.MINUTE)) } } ?: ""
            Plain("⛴ ${f.ferry.name} · ${dur(f.ferry.minutes)} · ${L10n.tr("wait")} ${f.waitMin} min$at", Type.small, c.text2, maxLines = 2)
        }
    }
}

/** A charger tapped on the map while planning: add it as a stop, or take it out. */
@Composable
fun PlanChargerCard(ch: PlanCharger, isStop: Boolean, s: AppSettings, modifier: Modifier, onAdd: () -> Unit, onRemove: () -> Unit, onClose: () -> Unit) {
    val c = LocalLf.current
    Column(
        modifier.clip(RoundedCornerShape(26.dp)).background(c.card).border(1.dp, c.line, RoundedCornerShape(26.dp)).blockTouches().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Plain(ch.name, Type.label.copy(fontSize = 16.sp), c.text)
                Plain(chargerLine(ch, s), Type.small, c.muted, maxLines = 2)
            }
            LfIcon(LfIcons.Close, c.muted, 20.dp, "Close", Modifier.clip(CircleShape).clickable(onClick = onClose).padding(4.dp))
        }
        Box(
            Modifier.fillMaxWidth().height(44.dp).clip(CircleShape).background(if (isStop) c.raised else c.accent).clickable(role = Role.Button, onClick = if (isStop) onRemove else onAdd),
            contentAlignment = Alignment.Center,
        ) { Text(if (isStop) "Remove this stop" else "Charge here", style = Type.label, color = if (isStop) c.text else c.onAccent) }
    }
}

/**
 * A place the user held a finger on, on the map: its address, a star to keep it, and what to do with it. The name is
 * empty while the address is being found; everything works from the first moment.
 */
@Composable
fun PlaceCard(p: Planner, place: Place, modifier: Modifier, onNavigate: () -> Unit, onPlan: (() -> Unit)?, onAddStop: (() -> Unit)?, onClose: () -> Unit) {
    val c = LocalLf.current
    val waiting = place.name.isBlank()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Plain(if (waiting) L10n.tr("Finding the address…") else place.name, Type.label.copy(fontSize = 17.sp), if (waiting) c.muted else c.text, maxLines = 2)
                if (place.detail.isNotBlank()) Plain(place.detail, Type.small, c.muted, maxLines = 2)
            }
            if (!waiting) {
                val saved = p.isSaved(place)
                Box(
                    Modifier.size(36.dp).clip(CircleShape).clickable(role = Role.Button) { p.toggleSaved(place) }
                        .semantics { contentDescription = L10n.tr(if (saved) "Remove from saved places" else "Save this place") },
                    contentAlignment = Alignment.Center,
                ) { LfIcon(if (saved) IconStarOn else IconStar, if (saved) c.orangeInk else c.icon, 20.dp) }
            }
            LfIcon(LfIcons.Close, c.muted, 20.dp, "Close", Modifier.clip(CircleShape).clickable(onClick = onClose).padding(8.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (onAddStop != null) no.lionflow.app.ui.components.PrimaryButton("Add a stop on the way", Modifier.weight(1f), icon = LfIcons.Plus, onClick = onAddStop)
            else {
                no.lionflow.app.ui.components.PrimaryButton("Navigate", Modifier.weight(1f), icon = LfIcons.Locate, onClick = onNavigate)
                if (onPlan != null) no.lionflow.app.ui.components.SecondaryButton("Plan trip", Modifier.weight(1f), onClick = onPlan)
            }
        }
    }
}

/** Pick the day (today and the next six) and the time to leave, or "Now". */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun DepartPicker(current: Long?, onSet: (Long?) -> Unit, onClose: () -> Unit) {
    val c = LocalLf.current
    val start = java.util.Calendar.getInstance().apply { timeInMillis = current ?: (System.currentTimeMillis() + 15 * 60_000L) }
    val today = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }
    var day by remember { mutableStateOf(((start.timeInMillis - today.timeInMillis) / 86_400_000L).toInt().coerceIn(0, 6)) }
    val time = androidx.compose.material3.rememberTimePickerState(
        initialHour = start.get(java.util.Calendar.HOUR_OF_DAY),
        initialMinute = start.get(java.util.Calendar.MINUTE) / 5 * 5,
        is24Hour = TimeFmt.use24,
    )
    fun chosen(): Long = (today.clone() as java.util.Calendar).apply {
        add(java.util.Calendar.DAY_OF_YEAR, day); set(java.util.Calendar.HOUR_OF_DAY, time.hour); set(java.util.Calendar.MINUTE, time.minute)
    }.timeInMillis
    val past = chosen() <= System.currentTimeMillis()
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onClose, containerColor = c.card,
        title = { Text("Leave at", color = c.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (0..6).forEach { i ->
                        val on = i == day
                        val label = when (i) {
                            0 -> L10n.tr("Today"); 1 -> L10n.tr("Tomorrow")
                            else -> java.text.SimpleDateFormat("EEE d", L10n.locale).format(java.util.Date(today.timeInMillis + i * 86_400_000L + 3_600_000L * 12))
                        }
                        Box(
                            Modifier.clip(RoundedCornerShape(50)).background(if (on) c.accent else c.raised)
                                .border(1.dp, if (on) c.accent else c.line, RoundedCornerShape(50))
                                .clickable { day = i }.padding(horizontal = 12.dp, vertical = 8.dp),
                        ) { Plain(label, Type.small.copy(fontWeight = FontWeight.SemiBold), if (on) c.onAccent else c.text) }
                    }
                }
                androidx.compose.material3.TimePicker(state = time, colors = androidx.compose.material3.TimePickerDefaults.colors(
                    clockDialColor = c.raised, clockDialSelectedContentColor = c.onAccent, clockDialUnselectedContentColor = c.text,
                    selectorColor = c.accent, containerColor = c.card,
                    timeSelectorSelectedContainerColor = c.accent, timeSelectorUnselectedContainerColor = c.raised,
                    timeSelectorSelectedContentColor = c.onAccent, timeSelectorUnselectedContentColor = c.text,
                    periodSelectorSelectedContainerColor = c.accent, periodSelectorUnselectedContainerColor = c.raised,
                    periodSelectorSelectedContentColor = c.onAccent, periodSelectorUnselectedContentColor = c.text,
                ))
                if (past) Text("That time has passed. Pick a later time or a later day.", style = Type.tiny, color = c.danger)
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(enabled = !past, onClick = { onSet(chosen()) }) { Text("Set", color = if (past) c.muted else c.accentInk) }
        },
        dismissButton = {
            Row {
                androidx.compose.material3.TextButton(onClick = { onSet(null) }) { Text("Now", color = c.accentInk) }
                androidx.compose.material3.TextButton(onClick = onClose) { Text("Cancel", color = c.muted) }
            }
        },
    )
}
