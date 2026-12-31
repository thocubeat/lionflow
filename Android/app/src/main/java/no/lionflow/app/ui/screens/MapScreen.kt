package no.lionflow.app.ui.screens

import android.content.Context
import android.graphics.PointF
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import no.lionflow.app.plan.Planner
import no.lionflow.app.plan.RouteData
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.SymbolLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import no.lionflow.app.ui.l10n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import no.lionflow.app.api.Charger
import no.lionflow.app.data.AppSettings
import no.lionflow.app.ui.AppViewModel
import no.lionflow.app.ui.LocalPlatform
import no.lionflow.app.ui.UiState
import no.lionflow.app.ui.components.LfIcon
import no.lionflow.app.ui.components.LfIcons
import no.lionflow.app.ui.components.PrimaryButton
import no.lionflow.app.ui.components.SecondaryButton
import no.lionflow.app.ui.theme.LocalLf
import no.lionflow.app.ui.theme.Type
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

private const val STYLE_LIGHT = "https://tiles.openfreemap.org/styles/positron"
private const val STYLE_DARK = "https://tiles.openfreemap.org/styles/dark"
private const val STYLE_FALLBACK = "https://tiles.openfreemap.org/styles/liberty"

@Composable
fun MapScreen(vm: AppViewModel, ui: UiState, s: AppSettings) {
    val c = LocalLf.current
    val ctx = LocalContext.current
    val platform = LocalPlatform.current
    val density = LocalDensity.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val p = vm.planner
    /** The trip planner is for fully electric cars. */
    val electric = ui.status?.energyType == "Electric"
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleLoaded by remember { mutableStateOf<Style?>(null) }
    var is3d by remember { mutableStateOf(false) }
    // Satellite pictures under the roads and names; the same choice as in the car.
    var satellite by remember { mutableStateOf(no.lionflow.app.car.CarMap.satellite(ctx)) }
    var filter by remember { mutableStateOf(if (vm.mapFast) "fast" else "all") }
    var selected by remember { mutableStateOf<Charger?>(null) }
    /** A charger along the planned route that was tapped on the map. */
    var selPlan by remember { mutableStateOf<String?>(null) }
    /** The place a finger was held on, with a pin on the map (its name is empty while the address is found). */
    var held by remember { mutableStateOf<no.lionflow.app.plan.Place?>(null) }
    var bearing by remember { mutableStateOf(0f) }
    /** The list of saved trips, opened from its chip on the map. */
    var showSaved by remember { mutableStateOf(false) }
    /** The battery numbers and stays of the trip, on a sheet of their own. */
    var showOptions by remember { mutableStateOf(false) }
    val styleUrl = if (c.isDark) STYLE_DARK else STYLE_LIGHT

    val mapView = remember {
        MapLibre.getInstance(ctx)
        MapView(ctx).apply { onCreate(null) }
    }
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> {}
            }
        }
        lifecycle.addObserver(obs) // replays ON_START/ON_RESUME for the current state
        onDispose {
            lifecycle.removeObserver(obs)
            mapView.onPause(); mapView.onStop(); mapView.onDestroy()
        }
    }

    // A stop on the way on a planned route: put a finger on its pin and drag it to another place.
    // [0] = which stop (-1 = none), [1] [2] = where the finger went down.
    val viaDrag = remember { FloatArray(3).also { it[0] = -1f } }
    fun dragVia(m: MapLibreMap, e: android.view.MotionEvent): Boolean {
        val k = viaDrag[0].toInt()
        if (k < 0 && e.actionMasked != android.view.MotionEvent.ACTION_DOWN) return false
        val st = m.style ?: return false
        fun show(ll: LatLng?) {
            var src = st.getSourceAs<GeoJsonSource>("lf-drag-src")
            if (src == null) {
                src = GeoJsonSource("lf-drag-src")
                st.addSource(src)
                st.addLayer(SymbolLayer("lf-drag", "lf-drag-src").withProperties(
                    PropertyFactory.iconImage("lf-via"), PropertyFactory.iconSize(1.5f),
                    PropertyFactory.iconAllowOverlap(true), PropertyFactory.iconIgnorePlacement(true)))
            }
            src.setGeoJson(FeatureCollection.fromFeatures(if (ll == null) emptyList() else listOf(Feature.fromGeometry(Point.fromLngLat(ll.longitude, ll.latitude)))))
        }
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                if (!p.open || p.route == null) return false
                val n = p.planVias.size - (if (p.planRound) 1 else 0)
                var best = -1
                var bestD = 28f * ctx.resources.displayMetrics.density
                for (i in 0 until n) {
                    val v = p.planVias[i]
                    val s = m.projection.toScreenLocation(LatLng(v.lat, v.lon))
                    val d = kotlin.math.hypot(s.x - e.x, s.y - e.y)
                    if (d <= bestD) { bestD = d; best = i }
                }
                if (best < 0) return false
                viaDrag[0] = best.toFloat(); viaDrag[1] = e.x; viaDrag[2] = e.y
                return true
            }
            android.view.MotionEvent.ACTION_MOVE -> show(m.projection.fromScreenLocation(PointF(e.x, e.y)))
            android.view.MotionEvent.ACTION_UP -> {
                viaDrag[0] = -1f
                show(null)
                val moved = kotlin.math.hypot(e.x - viaDrag[1], e.y - viaDrag[2]) > 12f * ctx.resources.displayMetrics.density
                if (moved) { val at = m.projection.fromScreenLocation(PointF(e.x, e.y)); p.dragStop(k, at.latitude, at.longitude) }
            }
            android.view.MotionEvent.ACTION_CANCEL -> { viaDrag[0] = -1f; show(null) }
        }
        return true
    }

    // Load map + style (re-load when theme changes)
    LaunchedEffect(styleUrl) {
        mapView.getMapAsync { m ->
            val first = map == null
            map = m
            m.uiSettings.isCompassEnabled = false
            m.uiSettings.isAttributionEnabled = false
            m.uiSettings.isLogoEnabled = false
            if (first) {
                m.addOnCameraMoveListener { bearing = m.cameraPosition.bearing.toFloat() }
                // Chargers follow the map: wherever it is moved to (zoomed in enough), its chargers are loaded.
                m.addOnCameraIdleListener {
                    if (m.cameraPosition.zoom >= 10.0) {
                        val b = m.projection.visibleRegion.latLngBounds
                        vm.loadChargersInView(b.latitudeSouth, b.longitudeWest, b.latitudeNorth, b.longitudeEast)
                    }
                }
                mapView.setOnTouchListener { _, e -> try { dragVia(m, e) } catch (_: Exception) { viaDrag[0] = -1f; false } }
                // Hold a finger anywhere: a pin lands there, and the card tells what it is and takes you there.
                m.addOnMapLongClickListener { pt ->
                    mapView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    held = no.lionflow.app.plan.Place("", "", pt.latitude, pt.longitude)
                    selected = null; selPlan = null; showSaved = false
                    // The cards cover the bottom of the map: a pin down there is brought up into view.
                    if (m.projection.toScreenLocation(pt).y > mapView.height * 0.66f) m.animateCamera(CameraUpdateFactory.newLatLng(pt), 400)
                    true
                }
                m.addOnMapClickListener { pt ->
                    held = null
                    val at: PointF = m.projection.toScreenLocation(pt)
                    val planHit = try { m.queryRenderedFeatures(at, "lf-plan-stops", "lf-plan-chargers").firstOrNull()?.getStringProperty("id") } catch (_: Exception) { null }
                    if (planHit != null) { selPlan = planHit; selected = null; true }
                    else {
                        val id = try { m.queryRenderedFeatures(at, "lf-chargers").firstOrNull()?.getStringProperty("id") } catch (_: Exception) { null }
                        selected = vm.ui.value.chargers.firstOrNull { it.id == id }
                        selPlan = null
                        id != null
                    }
                }
                mapView.addOnDidFailLoadingMapListener { _ -> m.setStyle(Style.Builder().fromUri(STYLE_FALLBACK)) { st -> styleLoaded = st } }
                // Opened from "Show on map" or "Find car": on the car. Otherwise on the phone, or the car.
                val carLat = ui.status?.lat
                val carLon = ui.status?.lon
                val onCar = vm.mapOnCar && carLat != null && carLon != null
                val fast = vm.mapFast
                vm.mapOnCar = false; vm.mapFast = false
                val center = if (onCar) LatLng(carLat!!, carLon!!)
                    else ui.myLat?.let { LatLng(it, ui.myLon ?: 0.0) } ?: carLat?.let { LatLng(it, carLon ?: 0.0) } ?: LatLng(59.91, 10.75)
                // The fast chargers: far enough out to have the nearest ones in view (a point is 78 km / 2^zoom wide at the equator).
                val wide = if (!fast) 0.0 else kotlin.math.log2(78_271.0 * Math.cos(Math.toRadians(center.latitude)) * ctx.resources.configuration.screenWidthDp / 2 / (vm.fastHalfKm() * 1000))
                m.cameraPosition = CameraPosition.Builder().target(center).zoom(if (fast) wide.coerceIn(5.0, 13.0) else if (onCar) 15.0 else 13.0).build()
            }
            m.setStyle(Style.Builder().fromUri(styleUrl)) { st -> no.lionflow.app.ui.map.MapLook.apply(st, styleUrl == STYLE_DARK); styleLoaded = st }
        }
    }
    LaunchedEffect(Unit) {
        // By itself only the first time; after "Not now" the position button asks.
        if (ui.myLat == null && !vm.settings.state.value.mapLocationAsked) platform.requestLocation()
        if (ui.chargers.isEmpty()) vm.loadChargers()
    }

    // Keep data layers in sync
    val planning = p.open && p.route != null
    val routeJson = remember(p.route) { p.route?.let { lineJson(it) } }
    val visible = if (planning) emptyList() else ui.chargers.filter { filter == "all" || it.maxKw >= 50 }
    LaunchedEffect(styleLoaded, visible, ui.myLat, ui.status?.lat, is3d, satellite, c.isDark, routeJson, p.plan, p.chargers, p.networks, planning) {
        val st = styleLoaded ?: return@LaunchedEffect
        if (satellite && st.getLayer("lf-sat") == null) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { no.lionflow.app.car.CarMap.checkSatellite(ctx) }
        try { updateLayers(ctx, st, visible, ui, c.accent, c.isDark, is3d, if (planning) routeJson else null, if (planning) p else null, satellite) } catch (_: Exception) { }
    }
    // The pin of the place held on the map, and its address.
    LaunchedEffect(styleLoaded, held?.lat, held?.lon) {
        val st = styleLoaded ?: return@LaunchedEffect
        try { showPin(ctx, st, held) } catch (_: Exception) { }
    }
    LaunchedEffect(held?.lat, held?.lon) {
        val h = held ?: return@LaunchedEffect
        if (h.name.isBlank()) held = p.placeAt(h.lat, h.lon)
    }
    // While the map is on show: the car's position as often as it is worth asking while the car drives (every
    // 5 seconds), and the whole status every 30 seconds, which also tells when it starts or stops driving.
    LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var n = 0
            while (true) {
                if (n % 6 == 0) vm.refresh() else if (vm.ui.value.status?.moving == true) vm.refreshPosition()
                n++
                kotlinx.coroutines.delay(5_000L)
            }
        }
    }

    LaunchedEffect(is3d) {
        map?.let { m ->
            m.animateCamera(CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder(m.cameraPosition).tilt(if (is3d) 60.0 else 0.0).zoom(if (is3d) maxOf(m.cameraPosition.zoom, 15.0) else m.cameraPosition.zoom).build()
            ), 600)
        }
    }
    // The trip was closed: the map, zoomed out to show all of it, goes back to the car (or the phone).
    var hadTrip by remember { mutableStateOf(false) }
    LaunchedEffect(p.open, planning) {
        if (planning) hadTrip = true
        else {
            selPlan = null; showOptions = false
            if (hadTrip && !p.open) {
                hadTrip = false
                val at = ui.status?.lat?.let { LatLng(it, ui.status?.lon ?: 0.0) } ?: ui.myLat?.let { LatLng(it, ui.myLon ?: 0.0) }
                if (at != null) map?.animateCamera(CameraUpdateFactory.newLatLngZoom(at, 13.0), 700)
            }
        }
    }

    /** The map's own choices (type of map, 2D or 3D), opened from their button. */
    var showType by remember { mutableStateOf(false) }
    fun planTo(place: no.lionflow.app.plan.Place) {
        held = null; selected = null; showSaved = false
        if (ui.trips.isEmpty() && !ui.tripsLoading) vm.loadTrips()
        p.driveTo(if (place.name.isBlank()) place.copy(name = String.format(java.util.Locale.US, "%.5f, %.5f", place.lat, place.lon)) else place)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Big screens: the planner sits beside the map. Phones: the search fills the screen, and a trip lies over the
        // map: its addresses on top, the plan on a sheet at the bottom.
        val wide = maxWidth >= 720.dp
        val fullH = maxHeight
        val searching = p.open && p.field >= 0
        val showSearch = searching && !wide
        val tripOnMap = p.open && !wide && !searching
        /** How much of the map the things on top and at the bottom of it cover. */
        var headH by remember { mutableStateOf(0.dp) }
        var footH by remember { mutableStateOf(0.dp) }
        /** The plan's sheet: 0 = only what the trip comes to, 1 = half the screen, 2 = nearly all of it. */
        var level by remember { mutableStateOf(1) }
        fun showOnMap(la: Double, lo: Double) { map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(la, lo), 13.5), 700) }

        BackHandler(enabled = p.open || held != null || selected != null || showSaved) {
            when {
                searching -> p.leaveSearch()
                held != null -> held = null
                selPlan != null -> selPlan = null
                p.open -> p.close()
                selected != null -> selected = null
                else -> showSaved = false
            }
        }

        // Show the whole route when a new one arrives.
        LaunchedEffect(p.route, map, wide) {
            val r = p.route ?: return@LaunchedEffect
            val m = map ?: return@LaunchedEffect
            if (r.size < 2) return@LaunchedEffect
            level = 1
            val b = LatLngBounds.Builder()
            val step = maxOf(1, r.size / 300)
            var i = 0
            while (i < r.size) { b.include(LatLng(r.lat[i], r.lon[i])); i += step }
            b.include(LatLng(r.lat[r.size - 1], r.lon[r.size - 1]))
            fun px(dp: androidx.compose.ui.unit.Dp) = with(density) { dp.toPx() }.toInt()
            try {
                m.animateCamera(CameraUpdateFactory.newLatLngBounds(b.build(), px(if (wide) 430.dp else 36.dp), px(if (wide) 110.dp else headH + 24.dp), px(72.dp), px(if (wide) 48.dp else sheetHeight(1, fullH, headH) + 20.dp)), 900)
            } catch (_: Exception) {
                try { m.animateCamera(CameraUpdateFactory.newLatLngBounds(b.build(), px(40.dp)), 900) } catch (_: Exception) { }
            }
        }

        AndroidView({ mapView }, Modifier.fillMaxSize())

        // ---- On top: the search and the filters, or the trip's addresses and choices
        if (!p.open || tripOnMap) Column(
            Modifier.fillMaxWidth().onGloballyPositioned { headH = with(density) { it.size.height.toDp() } }.windowInsetsPadding(WindowInsets.statusBars).padding(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (tripOnMap) {
                TripStops(p, ui, Modifier.padding(horizontal = 12.dp).widthIn(max = 560.dp)) { p.close() }
                TripChoices(p, { showOptions = true }, PaddingValues(horizontal = 12.dp, vertical = 2.dp))
            } else {
                if (electric) Row(
                    Modifier.padding(horizontal = 12.dp).widthIn(max = 560.dp).fillMaxWidth().heightIn(min = 54.dp).shadow(8.dp, CircleShape).clip(CircleShape).background(c.card).border(1.dp, c.line, CircleShape)
                        .clickable(role = Role.Button) {
                            selected = null; held = null; showSaved = false; showType = false
                            p.begin()
                            if (ui.trips.isEmpty() && !ui.tripsLoading) vm.loadTrips()
                        }.semantics { contentDescription = no.lionflow.app.ui.l10n.L10n.tr("Plan a trip: where to?") }.padding(start = 18.dp, end = 7.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LfIcon(LfIcons.Search, c.text2, 20.dp)
                    Text("Where to?", style = Type.body.copy(fontSize = 16.sp), color = c.muted, modifier = Modifier.weight(1f), maxLines = 1)
                    Box(Modifier.size(40.dp).clip(CircleShape).background(c.accent), contentAlignment = Alignment.Center) { LfIcon(LfIcons.Route, c.onAccent, 18.dp) }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(no.lionflow.app.ui.l10n.L10n.tr("All"), filter == "all") { filter = "all" }
                    FilterChip(no.lionflow.app.ui.l10n.L10n.tr("Fast 50 kW+"), filter == "fast", LfIcons.Bolt) { filter = "fast" }
                    val n = p.savedTrips.count { it.setup != null }
                    if (electric && n > 0) FilterChip(no.lionflow.app.ui.l10n.L10n.tr("Saved trips") + " · $n", showSaved, LfIcons.Route) { showSaved = !showSaved; selected = null; held = null }
                }
                // The saved trips, right on the map: tap one and its route and stops are shown.
                if (showSaved && electric) Column(
                    Modifier.padding(start = 12.dp, end = 72.dp).widthIn(max = 420.dp).fillMaxWidth().heightIn(max = 320.dp).shadow(8.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp)).background(c.card)
                        .border(1.dp, c.line, RoundedCornerShape(24.dp)).blockTouches().verticalScroll(rememberScrollState()).padding(8.dp),
                ) {
                    SavedTrips(p, s, title = false) { t -> showSaved = false; selected = null; held = null; p.open = true; p.openTrip(t) }
                }
                ui.chargerError?.let {
                    Text(it, style = Type.small, color = c.text, maxLines = 2, modifier = Modifier.padding(start = 12.dp, end = 72.dp).clip(RoundedCornerShape(14.dp)).background(c.card).clickable { vm.loadChargers() }.padding(horizontal = 14.dp, vertical = 9.dp))
                }
            }
        }

        // ---- At the bottom: the place or charger that was tapped, the plan's sheet, or the car and the latest places
        val planPick = selPlan?.let { id -> p.chargers.firstOrNull { it.id == id } }
        val h = held
        val card = RoundedCornerShape(26.dp)
        val atBottom = (if (p.open && wide) Modifier.align(Alignment.BottomCenter).padding(start = 416.dp, end = 12.dp, bottom = 12.dp) else Modifier.align(Alignment.BottomCenter).padding(12.dp)).widthIn(max = 520.dp).fillMaxWidth()
        val sheetShows = tripOnMap && h == null && planPick == null && p.plan != null
        if (!showSearch) when {
            // A place held on the map while a trip is on show: make it a stop on the way.
            p.open && h != null -> PlaceCard(
                p, h, atBottom.onGloballyPositioned { footH = with(density) { it.size.height.toDp() } }.shadow(12.dp, card).clip(card).background(c.card).border(1.dp, c.line, card).blockTouches().padding(16.dp),
                onNavigate = { platform.openUrl(String.format(java.util.Locale.US, "google.navigation:q=%.6f,%.6f", h.lat, h.lon)) },
                onPlan = null,
                onAddStop = if (planning && p.canAddStop) ({
                    held = null
                    p.addVia(if (h.name.isBlank()) h.copy(name = String.format(java.util.Locale.US, "%.5f, %.5f", h.lat, h.lon)) else h)
                }) else null,
                onClose = { held = null },
            )
            // A charger along the route that was tapped on the map.
            p.open && planPick != null -> PlanChargerCard(
                planPick, p.plan?.stops?.any { it.charger.id == planPick.id } == true, s, atBottom.onGloballyPositioned { footH = with(density) { it.size.height.toDp() } }.shadow(12.dp, card),
                onAdd = { p.addStop(planPick.id); selPlan = null }, onRemove = { p.removeStop(planPick.id); selPlan = null }, onClose = { selPlan = null },
            )
            sheetShows -> PlanSheet(p, s, Modifier.align(Alignment.BottomCenter), level, { level = it }, { sheetHeight(it, fullH, headH) }, { showOptions = true }) { la, lo -> level = 0; showOnMap(la, lo) }
            tripOnMap -> PlanWaiting(p, atBottom.onGloballyPositioned { footH = with(density) { it.size.height.toDp() } }.shadow(12.dp, card).clip(card).background(c.card).border(1.dp, c.line, card).blockTouches().padding(18.dp))
            !p.open -> Column(
                atBottom.onGloballyPositioned { footH = with(density) { it.size.height.toDp() } }.shadow(12.dp, card).clip(card).background(c.card).border(1.dp, c.line, card).blockTouches().padding(vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val sel = selected
                if (h != null) PlaceCard(
                    p, h, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    onNavigate = { platform.openUrl(String.format(java.util.Locale.US, "google.navigation:q=%.6f,%.6f", h.lat, h.lon)) },
                    // The trip planner is for fully electric cars.
                    onPlan = if (electric) ({ planTo(h) }) else null,
                    onAddStop = null, onClose = { held = null },
                ) else if (sel != null) Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(42.dp).clip(CircleShape).background(c.accent), contentAlignment = Alignment.Center) { LfIcon(LfIcons.BoltFilled, c.onAccent, 20.dp) }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(sel.name, style = Type.label.copy(fontSize = 17.sp), color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(listOfNotNull(sel.address.ifBlank { null }, if (sel.maxKw > 0) "${sel.maxKw.toInt()} kW" else null, "${sel.points} points").joinToString(" · "), style = Type.small, color = c.muted)
                        }
                        LfIcon(LfIcons.Close, c.muted, 20.dp, "Close", Modifier.clip(CircleShape).clickable { selected = null }.padding(8.dp).size(20.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryButton("Navigate", Modifier.weight(1f), icon = LfIcons.Locate) { platform.openUrl("google.navigation:q=${sel.lat},${sel.lon}") }
                        if (electric) SecondaryButton("Plan trip", Modifier.weight(1f)) { planTo(no.lionflow.app.plan.Place(sel.name, sel.address, sel.lat, sel.lon)) }
                    }
                } else CarAndLatest(p, ui, electric, { la, lo -> map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(la, lo), 15.0)) }) { planTo(it) }
                Text((if (satellite) no.lionflow.app.car.CarMap.satelliteCredit(ctx) + " · " else "") + "Map © OpenStreetMap contributors · OpenFreeMap" + if (ui.chargers.isNotEmpty()) (if (s.chargerSource == "nobil") " · Chargers: NOBIL" else if (ui.chargers.any { it.id.startsWith("irve-") }) " · Chargers: IRVE (data.gouv.fr)" else " · Chargers: OpenStreetMap") else "", style = Type.tiny.copy(fontSize = 10.sp), color = c.muted,
                    modifier = Modifier.padding(horizontal = 16.dp).clickable { platform.openUrl("https://www.openstreetmap.org/copyright") })
            }
        }

        // ---- On the right: the type of map, zoom, north up, and where I am. When a trip leaves little of the map,
        // the zoom and north wait until its sheet is pulled down.
        if (!showSearch && !(sheetShows && level == 2)) {
            val top = if (p.open && wide) 12.dp else headH
            val free = fullH - top - (if (sheetShows) sheetHeight(level, fullH, headH) else footH + 24.dp)
            if (free > 116.dp) MapControls(
                Modifier.align(Alignment.TopEnd).then(if (p.open && wide) Modifier.windowInsetsPadding(WindowInsets.statusBars) else Modifier).padding(top = top, end = 12.dp),
                all = free > 296.dp, type = showType, onType = { showType = !showType }, satellite = satellite, is3d = is3d, bearing = bearing,
                onSatellite = { satellite = it; no.lionflow.app.car.CarMap.setSatellite(ctx, it) }, on3d = { is3d = it },
                onZoom = { map?.animateCamera(if (it) CameraUpdateFactory.zoomIn() else CameraUpdateFactory.zoomOut()) },
                onNorth = { map?.animateCamera(CameraUpdateFactory.bearingTo(0.0)) },
                onMe = {
                    vm.loadLocationAndWeather()
                    val t = ui.myLat?.let { LatLng(it, ui.myLon ?: 0.0) } ?: ui.status?.lat?.let { LatLng(it, ui.status?.lon ?: 0.0) }
                    if (t != null) map?.animateCamera(CameraUpdateFactory.newLatLngZoom(t, 14.0)) else platform.requestLocation()
                },
            )
        }

        // ---- Big screens: a panel beside the map with the search, or the addresses with the plan under them
        if (p.open && wide) Column(
            Modifier.align(Alignment.TopStart).width(392.dp).fillMaxHeight().windowInsetsPadding(WindowInsets.systemBars).padding(12.dp)
                .shadow(10.dp, card).clip(card).background(c.bg).border(1.dp, c.line, card).blockTouches(),
        ) {
            if (searching) PlanSearch(p, ui, s, Modifier.fillMaxSize())
            else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TripStops(p, ui, Modifier.padding(horizontal = 12.dp)) { p.close() }
                TripChoices(p, { showOptions = true }, PaddingValues(horizontal = 12.dp))
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (p.plan == null) PlanWaiting(p) else {
                        PlanSummary(p, s)
                        PlanDetails(p, s, { showOptions = true }) { la, lo -> showOnMap(la, lo) }
                    }
                }
            }
        }

        // ---- Phones: the search fills the screen, so the keyboard has room
        if (showSearch) Box(Modifier.fillMaxSize().background(c.bg).blockTouches().windowInsetsPadding(WindowInsets.statusBars).imePadding(), contentAlignment = Alignment.TopCenter) {
            // On a screen between phone and tablet size (a folded-out phone held upright) it keeps a readable width, in the middle.
            PlanSearch(p, ui, s, Modifier.widthIn(max = 600.dp).fillMaxSize())
        }

        if (showOptions && p.open) TripOptionsSheet(p) { showOptions = false }
    }
}

/** How tall the plan's sheet is at each of its three steps. Half way it leaves room for the route under the addresses ([head]). */
private fun sheetHeight(level: Int, full: androidx.compose.ui.unit.Dp, head: androidx.compose.ui.unit.Dp) =
    when (level) { 0 -> 152.dp; 1 -> minOf(full * 0.5f, full - head - 200.dp).coerceAtLeast(270.dp); else -> full * 0.92f }

/** The plan as a sheet over the map: drag its top up or down, or tap it, to see more of the plan or more of the map. */
@Composable
private fun PlanSheet(p: Planner, s: AppSettings, modifier: Modifier, level: Int, onLevel: (Int) -> Unit, heightAt: (Int) -> androidx.compose.ui.unit.Dp, onOptions: () -> Unit, onShow: (Double, Double) -> Unit) {
    val c = LocalLf.current
    var drag by remember { mutableStateOf(0f) }
    val step = with(LocalDensity.current) { 24.dp.toPx() }
    val far = with(LocalDensity.current) { (heightAt(2) * 0.45f).toPx() }
    val tall by animateDpAsState(heightAt(level), label = "sheet")
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    Column(modifier.fillMaxWidth().height(tall).shadow(18.dp, shape).clip(shape).background(c.card).blockTouches(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier.fillMaxWidth()
                .draggable(rememberDraggableState { drag += it }, Orientation.Vertical, onDragStopped = {
                    val by = if (kotlin.math.abs(drag) > far) 2 else if (kotlin.math.abs(drag) > step) 1 else 0
                    onLevel((level + if (drag < 0) by else -by).coerceIn(0, 2)); drag = 0f
                })
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onLevel(if (level == 1) 0 else 1) },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.padding(top = 10.dp, bottom = 8.dp).width(40.dp).height(4.dp).clip(CircleShape).background(c.bar))
            PlanSummary(p, s, Modifier.widthIn(max = 600.dp).padding(start = 20.dp, end = 20.dp, bottom = 14.dp))
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) { PlanDetails(p, s, onOptions, onShow) }
        }
    }
}

/** Where the car is, and the latest places from the search: tap one and the trip there is planned. */
@Composable
private fun CarAndLatest(p: Planner, ui: UiState, electric: Boolean, onCar: (Double, Double) -> Unit, onPlace: (no.lionflow.app.plan.Place) -> Unit) {
    val c = LocalLf.current
    val lat = ui.status?.lat
    val lon = ui.status?.lon
    Row(
        Modifier.fillMaxWidth().then(if (lat != null && lon != null) Modifier.clickable(role = Role.Button) { onCar(lat, lon) } else Modifier).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(c.raised), contentAlignment = Alignment.Center) { LfIcon(LfIcons.Car, c.accentInk, 21.dp) }
        Column(Modifier.weight(1f)) {
            Text("Your car", style = Type.label, color = c.text)
            Text(if (lat == null) "Position not available yet" else if (ui.status?.moving == true) "Driving" else "Parked", style = Type.small, color = c.muted)
        }
        if (lat != null) Box(Modifier.size(40.dp).clip(CircleShape).background(c.raised).semantics { contentDescription = no.lionflow.app.ui.l10n.L10n.tr("Show on map") }, contentAlignment = Alignment.Center) { LfIcon(LfIcons.Pin, c.accentInk, 18.dp) }
    }
    val latest = if (electric) p.latest else emptyList()
    if (latest.isEmpty()) Text("Tap a charger, or hold the map to choose a place", style = Type.small, color = c.muted, modifier = Modifier.padding(horizontal = 16.dp))
    else Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (place in latest) Row(
            Modifier.heightIn(min = 40.dp).widthIn(max = 220.dp).clip(CircleShape).background(c.raised).clickable(role = Role.Button) { onPlace(place) }.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            LfIcon(LfIcons.Clock, c.muted, 15.dp)
            androidx.compose.material3.Text(placeName(place), style = Type.small.copy(fontWeight = FontWeight.SemiBold), color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The buttons on the right of the map, in one line: the type of map (street or satellite, flat or 3D), zoom, north up and where I am. */
@Composable
private fun MapControls(
    modifier: Modifier, all: Boolean, type: Boolean, onType: () -> Unit, satellite: Boolean, is3d: Boolean, bearing: Float,
    onSatellite: (Boolean) -> Unit, on3d: (Boolean) -> Unit, onZoom: (Boolean) -> Unit, onNorth: () -> Unit, onMe: () -> Unit,
) {
    val c = LocalLf.current
    val shape = RoundedCornerShape(18.dp)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        if (type) Column(
            Modifier.shadow(8.dp, shape).clip(shape).background(c.card).border(1.dp, c.line, shape).blockTouches().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            no.lionflow.app.ui.components.Segmented(listOf("map" to "Map", "sat" to "Satellite"), if (satellite) "sat" else "map") { onSatellite(it == "sat") }
            no.lionflow.app.ui.components.Segmented(listOf("2" to "2D", "3" to "3D"), if (is3d) "3" else "2") { on3d(it == "3") }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MapGroup { IconMapButton(LfIcons.Layers, "Map type", if (type) c.accentInk else c.text, onType) }
            if (all) MapGroup {
                IconMapButton(LfIcons.Plus, "Zoom in", c.text) { onZoom(true) }
                Box(Modifier.width(48.dp).height(1.dp).background(c.line))
                IconMapButton(LfIcons.Minus, "Zoom out", c.text) { onZoom(false) }
            }
            if (all) MapGroup {
                Box(Modifier.size(48.dp).clickable(role = Role.Button, onClick = onNorth).semantics { contentDescription = no.lionflow.app.ui.l10n.L10n.tr("Reset rotation to north") }, contentAlignment = Alignment.Center) { CompassNeedle(bearing) }
            }
            MapGroup { IconMapButton(LfIcons.Locate, "Show my location", Color(0xFF3D7BE0), onMe) }
        }
    }
}

@Composable
private fun MapGroup(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val c = LocalLf.current
    val shape = RoundedCornerShape(18.dp)
    Column(Modifier.shadow(6.dp, shape).clip(shape).background(c.card).border(1.dp, c.line, shape), content = content)
}

/** The route as a GeoJSON line (points closer than ~30 m are skipped to keep it light). */
private fun lineJson(r: RouteData): String {
    val sb = StringBuilder("""{"type":"Feature","properties":{},"geometry":{"type":"LineString","coordinates":[""")
    var last = -1.0
    var first = true
    for (i in 0 until r.size) {
        if (i != r.size - 1 && last >= 0 && r.km[i] - last < 0.03) continue
        if (!first) sb.append(',')
        sb.append('[').append(String.format(java.util.Locale.US, "%.5f,%.5f", r.lon[i], r.lat[i])).append(']')
        last = r.km[i]; first = false
    }
    return sb.append("]}}").toString()
}

private const val EMPTY = """{"type":"FeatureCollection","features":[]}"""

/** Round map symbols drawn here, so the map needs no icon files or fonts. */
private fun addSymbols(ctx: Context, style: Style, accent: Int) {
    if (style.getImage("lf-ch") != null) return
    val d = ctx.resources.displayMetrics.density
    val dark = android.graphics.Color.parseColor("#0D0E10")
    val white = android.graphics.Color.WHITE
    fun disc(dp: Float, ring: Int, ringDp: Float, fill: Int, draw: (android.graphics.Canvas, Float) -> Unit): android.graphics.Bitmap {
        val px = (dp * d).toInt().coerceAtLeast(8)
        val bmp = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888)
        val cv = android.graphics.Canvas(bmp)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        val r = px / 2f
        paint.color = ring; cv.drawCircle(r, r, r - 0.5f, paint)
        paint.color = fill; cv.drawCircle(r, r, r - ringDp * d, paint)
        draw(cv, px.toFloat())
        return bmp
    }
    fun bolt(cv: android.graphics.Canvas, size: Float, color: Int) {
        val k = size / 24f * 0.6f
        val path = android.graphics.Path().apply { moveTo(13f, 2f); lineTo(4f, 14f); lineTo(11f, 14f); lineTo(10f, 22f); lineTo(19f, 10f); lineTo(12f, 10f); close() }
        path.transform(android.graphics.Matrix().apply { setScale(k, k); postTranslate(size / 2f - 11.5f * k, size / 2f - 12f * k) })
        cv.drawPath(path, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { this.color = color; this.style = android.graphics.Paint.Style.FILL })
    }
    fun number(cv: android.graphics.Canvas, size: Float, text: String, color: Int) {
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; textAlign = android.graphics.Paint.Align.CENTER; textSize = size * 0.5f
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
        }
        cv.drawText(text, size / 2f, size / 2f - (paint.descent() + paint.ascent()) / 2f, paint)
    }
    style.addImage("lf-ch-fast", disc(26f, dark, 2f, accent) { cv, sz -> bolt(cv, sz, dark) })
    style.addImage("lf-ch", disc(20f, accent, 1.5f, android.graphics.Color.parseColor("#16181B")) { cv, sz -> bolt(cv, sz, accent) })
    style.addImage("lf-start", disc(22f, white, 3f, android.graphics.Color.parseColor("#FFB547")) { _, _ -> })
    style.addImage("lf-via", disc(20f, white, 3f, android.graphics.Color.parseColor("#6B7280")) { _, _ -> })
    style.addImage("lf-end", disc(26f, white, 3f, dark) { cv, sz ->
        cv.drawCircle(sz / 2f, sz / 2f, sz * 0.14f, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = white })
    })
    for (n in 0..12) style.addImage("lf-stop-$n", disc(34f, white, 3f, accent) { cv, sz -> if (n == 0) bolt(cv, sz, dark) else number(cv, sz, "$n", dark) })
    addCarSymbols(ctx, style, accent)
}

/**
 * The car seen from above: a rounded rectangle with a small arrow at the front. Drawn pointing north; the map turns it
 * to the way the car points ("lf-car-plain" without the arrow, when the car doesn't say).
 */
private fun addCarSymbols(ctx: Context, style: Style, accent: Int) {
    if (style.getImage("lf-car") != null) return
    val d = ctx.resources.displayMetrics.density
    fun car(arrow: Boolean): android.graphics.Bitmap {
        val w = (30 * d).toInt(); val h = (44 * d).toInt()
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val cv = android.graphics.Canvas(bmp)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        val body = android.graphics.RectF(6 * d, 13 * d, w - 6 * d, h - 3 * d)
        paint.color = android.graphics.Color.WHITE
        cv.drawRoundRect(android.graphics.RectF(body.left - 2.5f * d, body.top - 2.5f * d, body.right + 2.5f * d, body.bottom + 2.5f * d), 7 * d, 7 * d, paint)
        paint.color = android.graphics.Color.parseColor("#0D0E10")
        cv.drawRoundRect(body, 5 * d, 5 * d, paint)
        paint.color = accent
        cv.drawRoundRect(android.graphics.RectF(body.left + 2.5f * d, body.top + 2.5f * d, body.right - 2.5f * d, body.bottom - 2.5f * d), 3.5f * d, 3.5f * d, paint)
        // The windscreen, so the front is clear even without the arrow.
        paint.color = android.graphics.Color.parseColor("#0D0E10")
        cv.drawRoundRect(android.graphics.RectF(body.left + 5 * d, body.top + 6 * d, body.right - 5 * d, body.top + 11 * d), 2 * d, 2 * d, paint)
        if (arrow) {
            val tip = android.graphics.Path().apply { moveTo(w / 2f, 1 * d); lineTo(w / 2f + 7 * d, 10 * d); lineTo(w / 2f - 7 * d, 10 * d); close() }
            paint.color = android.graphics.Color.WHITE
            paint.style = android.graphics.Paint.Style.STROKE; paint.strokeWidth = 2.5f * d; paint.strokeJoin = android.graphics.Paint.Join.ROUND
            cv.drawPath(tip, paint)
            paint.style = android.graphics.Paint.Style.FILL; paint.color = accent
            cv.drawPath(tip, paint)
        }
        return bmp
    }
    style.addImage("lf-car", car(true))
    style.addImage("lf-car-plain", car(false))
}

private fun updateLayers(ctx: Context, style: Style, chargers: List<Charger>, ui: UiState, accent: Color, dark: Boolean, is3d: Boolean, routeJson: String?, planner: Planner?, satellite: Boolean = false) {
    // Satellite pictures: above the land and water, under the roads and names (and everything LionFlow draws).
    val hasSat = style.getLayer("lf-sat") != null
    if (satellite && !hasSat) {
        if (style.getSource("lf-sat-src") == null) style.addSource(org.maplibre.android.style.sources.RasterSource("lf-sat-src",
            org.maplibre.android.style.sources.TileSet("2.2.0", no.lionflow.app.car.CarMap.satelliteTiles(ctx)).apply {
                attribution = no.lionflow.app.car.CarMap.satelliteCredit(ctx); maxZoom = 19f
            }, no.lionflow.app.car.CarMap.satelliteTileSize(ctx)))
        val layer = org.maplibre.android.style.layers.RasterLayer("lf-sat", "lf-sat-src")
        val firstAbove = style.layers.firstOrNull { it is org.maplibre.android.style.layers.LineLayer || it is org.maplibre.android.style.layers.SymbolLayer }?.id
        if (firstAbove != null) style.addLayerBelow(layer, firstAbove) else style.addLayer(layer)
    } else if (!satellite && hasSat) {
        style.removeLayer("lf-sat")
    }
    no.lionflow.app.ui.map.MapLook.seeThrough(style, "lf-sat", satellite)
    addSymbols(ctx, style, accent.toArgb())
    // All layers once, bottom to top: route, nearby chargers, chargers along the route, stops, car and phone.
    if (style.getSource("lf-route-src") == null) {
        style.addSource(GeoJsonSource("lf-route-src", EMPTY))
        style.addLayer(LineLayer("lf-route-case", "lf-route-src").withProperties(
            PropertyFactory.lineColor(if (dark) "#0B1730" else "#FFFFFF"), PropertyFactory.lineWidth(10f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)))
        style.addLayer(LineLayer("lf-route", "lf-route-src").withProperties(
            PropertyFactory.lineColor("#2F7CF6"), PropertyFactory.lineWidth(6f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)))
        style.addSource(GeoJsonSource("lf-chargers-src", EMPTY))
        style.addLayer(SymbolLayer("lf-chargers", "lf-chargers-src").withProperties(
            PropertyFactory.iconImage(Expression.get("icon")), PropertyFactory.iconAllowOverlap(true), PropertyFactory.iconIgnorePlacement(true)))
        style.addSource(GeoJsonSource("lf-plan-ch-src", EMPTY))
        style.addLayer(SymbolLayer("lf-plan-chargers", "lf-plan-ch-src").withProperties(
            PropertyFactory.iconImage(Expression.get("icon")), PropertyFactory.iconAllowOverlap(false), PropertyFactory.iconIgnorePlacement(false)))
        style.addSource(GeoJsonSource("lf-plan-stops-src", EMPTY))
        style.addLayer(SymbolLayer("lf-plan-stops", "lf-plan-stops-src").withProperties(
            PropertyFactory.iconImage(Expression.get("icon")), PropertyFactory.iconAllowOverlap(true), PropertyFactory.iconIgnorePlacement(true)))
        style.addSource(GeoJsonSource("lf-points-src", EMPTY))
        style.addLayer(CircleLayer("lf-points-halo", "lf-points-src").withProperties(
            PropertyFactory.circleRadius(20f),
            PropertyFactory.circleColor(android.graphics.Color.parseColor("#3D7BE0")),
            PropertyFactory.circleOpacity(0.18f),
        ))
        style.addLayer(CircleLayer("lf-points", "lf-points-src").withProperties(
            PropertyFactory.circleRadius(9f),
            PropertyFactory.circleColor(Expression.match(Expression.get("kind"), Expression.color(android.graphics.Color.parseColor("#FFB547")),
                Expression.stop("car", Expression.color(android.graphics.Color.parseColor("#FFB547"))),
                Expression.stop("me", Expression.color(android.graphics.Color.parseColor("#3D7BE0"))))),
            PropertyFactory.circleStrokeColor(android.graphics.Color.WHITE),
            PropertyFactory.circleStrokeWidth(3f),
        ))
    }

    // The car, turned the way it points (on top of everything else)
    addCarSymbols(ctx, style, accent.toArgb())
    if (style.getSource("lf-car-src") == null) {
        style.addSource(GeoJsonSource("lf-car-src", EMPTY))
        style.addLayer(SymbolLayer("lf-car", "lf-car-src").withProperties(
            PropertyFactory.iconImage(Expression.get("icon")),
            PropertyFactory.iconRotate(Expression.get("heading")),
            PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
            PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
            PropertyFactory.iconAllowOverlap(true), PropertyFactory.iconIgnorePlacement(true)))
    }
    val st = ui.status
    style.getSourceAs<GeoJsonSource>("lf-car-src")?.setGeoJson(FeatureCollection.fromFeatures(
        if (st?.lat != null && st.lon != null) listOf(Feature.fromGeometry(Point.fromLngLat(st.lon, st.lat)).apply {
            addStringProperty("icon", if (st.heading != null) "lf-car" else "lf-car-plain")
            addNumberProperty("heading", st.heading ?: 0.0)
        }) else emptyList()))

    // Nearby chargers
    style.getSourceAs<GeoJsonSource>("lf-chargers-src")?.setGeoJson(FeatureCollection.fromFeatures(chargers.map { ch ->
        Feature.fromGeometry(Point.fromLngLat(ch.lon, ch.lat)).apply {
            addStringProperty("id", ch.id)
            addStringProperty("icon", if (ch.maxKw >= 50) "lf-ch-fast" else "lf-ch")
        }
    }))

    // The planned trip: the road, the chargers along it, the stops, and both ends
    val route = planner?.route
    style.getSourceAs<GeoJsonSource>("lf-route-src")?.setGeoJson(if (route != null && routeJson != null) routeJson else EMPTY)
    val stops = planner?.plan?.stops.orEmpty()
    val stopIds = stops.map { it.charger.id }.toSet()
    style.getSourceAs<GeoJsonSource>("lf-plan-ch-src")?.setGeoJson(FeatureCollection.fromFeatures(
        if (route == null) emptyList() else planner?.chargers.orEmpty().filter { it.id !in stopIds && planner?.wanted(it) != false }.map { ch ->
            Feature.fromGeometry(Point.fromLngLat(ch.lon, ch.lat)).apply {
                addStringProperty("id", ch.id)
                addStringProperty("icon", if (ch.kw >= 100) "lf-ch-fast" else "lf-ch")
            }
        }))
    val marks = ArrayList<Feature>()
    if (route != null && route.size >= 2) {
        marks += Feature.fromGeometry(Point.fromLngLat(route.lon[0], route.lat[0])).apply { addStringProperty("icon", "lf-start") }
        marks += Feature.fromGeometry(Point.fromLngLat(route.lon[route.size - 1], route.lat[route.size - 1])).apply { addStringProperty("icon", "lf-end") }
        planner?.planVias.orEmpty().forEach { v -> marks += Feature.fromGeometry(Point.fromLngLat(v.lon, v.lat)).apply { addStringProperty("icon", "lf-via") } }
        stops.forEachIndexed { i, st ->
            marks += Feature.fromGeometry(Point.fromLngLat(st.charger.lon, st.charger.lat)).apply {
                addStringProperty("id", st.charger.id)
                addStringProperty("icon", "lf-stop-${if (i + 1 <= 12) i + 1 else 0}")
            }
        }
    }
    style.getSourceAs<GeoJsonSource>("lf-plan-stops-src")?.setGeoJson(FeatureCollection.fromFeatures(marks))

    // Car + me
    val points = mutableListOf<Feature>()
    ui.myLat?.let { la -> ui.myLon?.let { lo -> points += Feature.fromGeometry(Point.fromLngLat(lo, la)).apply { addStringProperty("kind", "me") } } }
    style.getSourceAs<GeoJsonSource>("lf-points-src")?.setGeoJson(FeatureCollection.fromFeatures(points))

    // 3D buildings, on the street map only: on satellite pictures they would cover the real houses.
    val has3d = style.getLayer("lf-3d") != null
    if (is3d && !satellite && !has3d) {
        val sourceId = listOf("openmaptiles", "composite").firstOrNull { style.getSource(it) != null }
        if (sourceId != null) {
            val layer = FillExtrusionLayer("lf-3d", sourceId).apply {
                sourceLayer = "building"
                setProperties(
                    PropertyFactory.fillExtrusionColor(android.graphics.Color.parseColor(if (dark) "#353A43" else "#D7DBE0")),
                    PropertyFactory.fillExtrusionHeight(Expression.coalesce(Expression.get("render_height"), Expression.literal(8))),
                    PropertyFactory.fillExtrusionBase(Expression.coalesce(Expression.get("render_min_height"), Expression.literal(0))),
                    PropertyFactory.fillExtrusionOpacity(0.85f),
                )
            }
            if (style.getLayer("lf-route-case") != null) style.addLayerBelow(layer, "lf-route-case") else style.addLayer(layer)
        }
    } else if ((!is3d || satellite) && has3d) {
        style.removeLayer("lf-3d")
    }
}

/** The red pin of the place held on the map, standing on its point; none when [at] is null. */
private fun showPin(ctx: Context, style: Style, at: no.lionflow.app.plan.Place?) {
    if (style.getSource("lf-held-src") == null) {
        if (at == null) return
        val d = ctx.resources.displayMetrics.density
        val w = 34 * d; val h = 46 * d; val r = 14 * d
        val bmp = android.graphics.Bitmap.createBitmap(w.toInt(), h.toInt(), android.graphics.Bitmap.Config.ARGB_8888)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        val shape = android.graphics.Path().apply {
            // Round on top, down to a point at the bottom.
            moveTo(w / 2, h - 2 * d)
            cubicTo(w / 2 - 3 * d, h - 12 * d, w / 2 - r, 2 * d + r * 1.75f, w / 2 - r, 2 * d + r)
            arcTo(android.graphics.RectF(w / 2 - r, 2 * d, w / 2 + r, 2 * d + 2 * r), 180f, 180f)
            cubicTo(w / 2 + r, 2 * d + r * 1.75f, w / 2 + 3 * d, h - 12 * d, w / 2, h - 2 * d)
            close()
        }
        android.graphics.Canvas(bmp).apply {
            paint.color = android.graphics.Color.parseColor("#E5484D"); drawPath(shape, paint)
            paint.style = android.graphics.Paint.Style.STROKE; paint.strokeWidth = 2 * d; paint.strokeJoin = android.graphics.Paint.Join.ROUND
            paint.color = android.graphics.Color.WHITE; drawPath(shape, paint)
            paint.style = android.graphics.Paint.Style.FILL; drawCircle(w / 2, 2 * d + r, 5 * d, paint)
        }
        style.addImage("lf-held", bmp)
        style.addSource(GeoJsonSource("lf-held-src", EMPTY))
        style.addLayer(SymbolLayer("lf-held", "lf-held-src").withProperties(
            PropertyFactory.iconImage("lf-held"), PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
            PropertyFactory.iconAllowOverlap(true), PropertyFactory.iconIgnorePlacement(true)))
    }
    style.getSourceAs<GeoJsonSource>("lf-held-src")?.setGeoJson(FeatureCollection.fromFeatures(
        if (at == null) emptyList() else listOf(Feature.fromGeometry(Point.fromLngLat(at.lon, at.lat)))))
}

@Composable
private fun FilterChip(text: String, active: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    val c = LocalLf.current
    Row(
        Modifier.heightIn(min = 40.dp).shadow(4.dp, CircleShape).clip(CircleShape).background(if (active) c.text else c.card)
            .border(1.dp, if (active) c.text else c.line, CircleShape).clickable(role = Role.RadioButton, onClick = onClick).padding(horizontal = 15.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) LfIcon(icon, if (active) c.card else c.accentInk, 15.dp)
        androidx.compose.material3.Text(text, style = Type.small.copy(fontWeight = FontWeight.SemiBold), color = if (active) c.card else c.text, maxLines = 1)
    }
}

@Composable
private fun IconMapButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Box(Modifier.width(48.dp).height(48.dp).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = no.lionflow.app.ui.l10n.L10n.tr(label) }, contentAlignment = Alignment.Center) {
        LfIcon(icon, tint, 20.dp)
    }
}

@Composable
private fun CompassNeedle(bearing: Float) {
    val c = LocalLf.current
    androidx.compose.foundation.Canvas(Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        rotate(-bearing) {
            val north = androidx.compose.ui.graphics.Path().apply { moveTo(w / 2, 0f); lineTo(w * 0.68f, h / 2); lineTo(w * 0.32f, h / 2); close() }
            val south = androidx.compose.ui.graphics.Path().apply { moveTo(w / 2, h); lineTo(w * 0.32f, h / 2); lineTo(w * 0.68f, h / 2); close() }
            drawPath(north, Color(0xFFE5484D))
            drawPath(south, c.muted)
        }
    }
}

@Suppress("unused")
private fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()
