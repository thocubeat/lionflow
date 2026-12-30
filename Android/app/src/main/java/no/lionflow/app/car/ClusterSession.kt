package no.lionflow.app.car

import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import no.lionflow.app.R
import no.lionflow.app.car.ui.ClusterModel
import no.lionflow.app.car.ui.ClusterPaint
import no.lionflow.app.car.ui.Kit
import no.lionflow.app.car.ui.Palette
import no.lionflow.app.car.ui.RoadSign
import no.lionflow.app.car.ui.Stage
import no.lionflow.app.nav.NavShow
import no.lionflow.app.nav.Navigator
import no.lionflow.app.ui.fmtDistance
import no.lionflow.app.ui.l10n.tr
import kotlin.math.roundToInt

/**
 * LionFlow on the driver's display behind the steering wheel (#48), for cars whose Android Auto lets navigation apps
 * show something there: the map around the car, with the route while navigating (the car itself adds the next turn).
 * With "Next turn and range on the driver's display" on in Settings it shows the next turn, the road the car is on, the
 * range from the owner's own driving and the average power instead (see [ClusterPaint]). Cars that don't offer it never
 * ask for this session, so nothing changes there.
 */
internal class ClusterSession : Session() {
    override fun onCreateScreen(intent: Intent): Screen = ClusterScreen(carContext)
}

internal class ClusterScreen(ctx: CarContext) : Screen(ctx), SurfaceCallback {
    private var container: SurfaceContainer? = null
    private var visible: Rect? = null
    private val main = Handler(Looper.getMainLooper())
    private val icons = CarIcons(ctx)
    private val map = NavMap(ctx, lifecycleScope, { what, e -> log(what, e) }, { main.post { draw() } })
    private val roads = RoadHere(ctx, lifecycleScope, log = { what, e -> log(what, e) })
    /** The next turn, the road, the range and the power instead of the map. */
    private val signs: Boolean get() = CarHub.app(carContext).settings.value.clusterBattery

    /** Drawn again while the screen is on: often as the car moves, else now and then. */
    private val tick = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            val moving = (Navigator.pos.value?.speed ?: CarHub.here.value?.speed?.toDouble() ?: 0.0) > 1.0
            if (signs) {
                listen(true)
                val s = Navigator.state.value
                if (s?.testDrive == true) Navigator.pos.value?.speed?.let { CarHub.power.pretend(it, now) }
                roads.look(here(), s?.progress?.let { s.route?.roadAt(it.along) } ?: "", now)
                // Nothing is drawn when nothing would look different.
                val m = model(now); val looks = looks(m)
                if (looks != drawn) { drawn = looks; draw() }
                main.postDelayed(this, if (moving) maxOf(200L, cost * 4) else 500L)
                return
            }
            listen(false); drawn = ""
            draw()
            // While moving, as often as the phone can draw it without being kept busy (up to 20 pictures a second, as on the main screen),
            // so the map glides along instead of jumping (#89).
            main.postDelayed(this, if (moving) maxOf(50L, cost * 2) else 2_000L)
        }
    }
    /** How long one picture takes, in ms. */
    private var cost = 0L

    private fun log(what: String, e: Throwable?) {
        android.util.Log.w("LionFlowCluster", what, e)
        try { CarHub.app(carContext).remote.addLog("Android Auto driver display: $what" + (e?.let { ": ${it.javaClass.simpleName} ${it.message}" } ?: "")) } catch (_: Exception) { }
    }

    init {
        try { ctx.getCarService(AppManager::class.java).setSurfaceCallback(this) } catch (e: Exception) { log("no surface", e) }
        log("shown", null)
        CarHub.refresh(ctx)
        CarHub.loadTrips(ctx)   // for the range from the owner's own driving
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { map.on = true; main.removeCallbacks(tick); main.post(tick) }
            override fun onStop(owner: LifecycleOwner) { map.on = false; main.removeCallbacks(tick); listen(false) }
            override fun onDestroy(owner: LifecycleOwner) {
                main.removeCallbacks(tick); listen(false)
                try { carContext.getCarService(AppManager::class.java).setSurfaceCallback(null) } catch (_: Exception) { }
            }
        })
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { CarHub.status.collect { main.post { draw() } } }
        }
    }

    // The driver's display only shows the map part of the navigation template; the button is there because the
    // template needs one.
    override fun onGetTemplate(): Template = NavigationTemplate.Builder()
        .setActionStrip(ActionStrip.Builder().addAction(Action.Builder()
            .setIcon(carContext.icon(R.drawable.ic_car_refresh))
            .setOnClickListener { CarHub.refresh(carContext, force = true) }.build()).build())
        .build()

    override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
        container = surfaceContainer; draw()
        log("${surfaceContainer.width} x ${surfaceContainer.height}, ${surfaceContainer.dpi} dpi", null)
    }
    override fun onVisibleAreaChanged(visibleArea: Rect) {
        if (visibleArea != visible) log("free part ${visibleArea.toShortString()}", null)
        visible = Rect(visibleArea); draw()
    }
    override fun onStableAreaChanged(stableArea: Rect) { }
    override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) { if (container === surfaceContainer) container = null }

    private fun draw() {
        val sc = container ?: return
        val s = sc.surface ?: return
        if (!s.isValid || sc.width <= 0 || sc.height <= 0) return
        val began = SystemClock.elapsedRealtime()
        val c = try { s.lockCanvas(null) } catch (e: Exception) { log("couldn't draw", e); return }
        try { if (signs) paint(c, sc.width, sc.height, sc.dpi) else paintMap(c, sc) } catch (e: Throwable) { log("drawing", e) }
        finally { try { s.unlockCanvasAndPost(c) } catch (_: Exception) { } }
        cost = SystemClock.elapsedRealtime() - began
    }

    /** Only the map (as Android Auto asks of the driver's display): the area around the car, and the route when there is one. */
    private fun paintMap(c: Canvas, sc: SurfaceContainer) {
        val st = Stage(sc.width, sc.height, sc.dpi, visible, visible, 0, 0)
        val free = visible?.takeIf { it.width() > sc.width / 4 && it.height() > sc.height / 4 } ?: Rect(0, 0, sc.width, sc.height)
        val here = here() ?: CarHub.status.value?.let { s -> s.lat?.let { la -> s.lon?.let { lo -> Navigator.Pos(la, lo, null, null, 50.0, 0L) } } }
        map.draw(c, Kit(CarTheme.refresh(carContext), st, icons), RectF(0f, 0f, sc.width.toFloat(), sc.height.toFloat()), RectF(free), Navigator.state.value, here, false)
    }

    /** Where the car is now, as far as the phone tells. */
    private fun here(): Navigator.Pos? = Navigator.pos.value?.takeIf { Navigator.active } ?: CarHub.here.value?.let { l ->
        Navigator.Pos(l.latitude, l.longitude, if (l.hasSpeed()) l.speed.toDouble() else null, if (l.hasBearing() && l.speed > 1.5f) l.bearing.toDouble() else null, l.accuracy.toDouble(), l.elapsedRealtimeNanos / 1_000_000L)
    }

    // ---------------- the next turn, the road, the range and the power ----------------

    /** What changes slowly, worked out every other second. */
    private class Slow(val range: String?, val unit: String, val from: String, val kw: String?, val kwFrom: String)
    private var slow: Slow? = null; private var slowAt = 0L
    private var drawn = ""

    /** The phone's barometer tells hills, so going down one isn't taken for using a lot. */
    private val barometer = object : android.hardware.SensorEventListener {
        override fun onSensorChanged(e: android.hardware.SensorEvent) { CarHub.power.pressure(e.values[0].toDouble(), SystemClock.elapsedRealtime()) }
        override fun onAccuracyChanged(s: android.hardware.Sensor?, a: Int) { }
    }
    private var sensing = false
    /** Only listened with here when LionFlow isn't open on the car's other screen, which does it too. */
    private val guard = ParkGuard(ctx)

    private fun listen(on: Boolean) {
        if (on && ParkGuard.running == 0) guard.start() else if (!on) guard.stop()
        if (on == sensing) return
        sensing = on
        try {
            val sm = carContext.getSystemService(android.hardware.SensorManager::class.java) ?: return
            if (on) sm.getDefaultSensor(android.hardware.Sensor.TYPE_PRESSURE)?.let { sm.registerListener(barometer, it, 200_000, main) } else sm.unregisterListener(barometer)
        } catch (e: Exception) { log("barometer", e) }
    }

    private fun slow(now: Long): Slow {
        slow?.takeIf { now - slowAt < 2_000 }?.let { return it }
        slowAt = now
        val s = CarHub.app(carContext).settings.value
        val st = CarHub.status.value; val live = CarHub.live.value
        val fuel = st?.energyType == "Fuel"
        val pct = if (fuel) st?.fuelPct ?: st?.batteryPct else live.pct ?: st?.batteryPct
        val miles = s.distanceUnit == "mi"
        val usable = st?.let { no.lionflow.app.model.ChargePower.usableKwh(it) } ?: 60.0
        CarHub.power.car(st?.energyType ?: "Electric", usable)
        // The range from the owner's own driving, as on the phone; the car's own until there are enough trips.
        val own = st?.let { no.lionflow.app.model.RealRange.estimate(CarHub.trips.value.orEmpty(), pct, it.energyType, usable)?.km }
        val km = own ?: if (fuel) st?.fuelRangeKm ?: st?.rangeKm else live.rangeKm ?: st?.rangeKm
        val text = fmtDistance(km ?: 0.0, s)
        // The average of the last kilometre or mile: what the car uses this very moment jumps about too much to be of use.
        val kw = CarHub.power.average(if (miles) 1_609.344 else 1_000.0)?.roundToInt()
        return Slow(if (km == null) null else text.substringBeforeLast(' '), text.substringAfterLast(' '), tr(if (own != null) "Your driving" else "Est. range"),
            kw?.let { if (it < 0) "+${-it}" else "$it" }, tr(if (miles) "Average, last mile" else "Average, last km")).also { slow = it }
    }

    /** A distance as a figure and its unit. */
    private fun distance(m: Double, miles: Boolean): Pair<String, String> {
        fun one(v: Double) = String.format(no.lionflow.app.ui.l10n.L10n.locale, "%.1f", v)
        if (miles) {
            val mi = m / 1609.344
            return if (mi < 0.19) "${(m * 3.28084 / 50).roundToInt() * 50}" to "ft" else if (mi < 10) one(mi) to "mi" else "${mi.roundToInt()}" to "mi"
        }
        val r = NavShow.round(m)
        return if (r < 1_000) "$r" to "m" else if (r < 10_000) one(r / 1000.0) to "km" else "${(m / 1000).roundToInt()}" to "km"
    }

    internal fun model(now: Long): ClusterModel {
        val s = slow(now); val miles = CarHub.app(carContext).settings.value.distanceUnit == "mi"
        val nav = Navigator.state.value?.takeIf { it.phase == Navigator.Phase.DRIVING && !it.rerouting }
        val p = nav?.progress; val step = nav?.step
        val seen = roads.now
        val turn = if (p == null || step == null) null else {
            val (d, unit) = distance(p.toStep, miles)
            val to = if (step.turn.arrives) RoadSign(emptyList(), nav.points.firstOrNull()?.name ?: "") else RoadSign.of(step.road).takeIf { !it.empty } ?: RoadSign(emptyList(), step.toward)
            ClusterModel.Turning(d, unit, (1 - p.toStep / NEAR).toFloat().coerceIn(0f, 1f), to, if (step.turn.arrives) "" else listOf(step.exitNumber, step.toward).filter { it.isNotEmpty() }.joinToString(" · "),
                { c, x, y, size, color -> TurnArt.paint(c, step, x, y, size, color) },
                step.lanes.takeIf { it.size >= 2 && p.toStep < LANES }?.let { l -> { c, x, y, w, h, color -> TurnArt.paintLanes(c, l, x, y, w, h, color) } })
        }
        val road = seen.road?.let { RoadSign.of(it.ref, it.name) } ?: p?.let { RoadSign.of(nav.route?.roadAt(it.along) ?: "") }
        val cross = if (Navigator.active) null else seen.next?.let { x -> ClusterModel.Crossing(tr("Next junction"), distance(x.metres, miles).let { "${it.first} ${it.second}" }, RoadSign.of(x.road.ref, x.road.name)) }
        return ClusterModel(s.range, s.unit, s.from, s.kw, s.kwFrom, road, turn, cross)
    }

    private fun looks(m: ClusterModel) = "${m.range}|${m.unit}|${m.rangeFrom}|${m.kw}|${m.kwFrom}|${m.road}|${m.cross?.let { it.distance + it.road }}|" +
        m.turn?.let { "${it.distance}|${it.unit}|${(it.near * 100).roundToInt()}|${it.to}|${it.toward}|${it.lanes != null}|${Navigator.state.value?.progress?.next}" }

    internal fun paint(c: Canvas, w: Int, h: Int, dpi: Int) {
        c.drawColor(Color.BLACK)
        val area = visible?.takeIf { it.width() > 0 && it.height() > 0 && it.right <= w && it.bottom <= h } ?: Rect(0, 0, w, h)
        val accent = try { CarHub.app(carContext).settings.value.accent } catch (_: Exception) { "lime" }
        ClusterPaint.draw(c, Kit(Palette.DARK.withAccent(accent), Stage(w, h, dpi, visible, visible, 0, 0), icons), RectF(area), model(SystemClock.elapsedRealtime()))
    }

    private companion object {
        /** From here on (m) the line under the turn fills up, and the lanes show. */
        const val NEAR = 1_000.0; const val LANES = 700.0
    }
}
