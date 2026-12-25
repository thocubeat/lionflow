package no.lionflow.app.car

import androidx.car.app.CarContext
import androidx.car.app.model.CarIcon
import androidx.car.app.model.CarText
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.model.Distance
import androidx.car.app.navigation.NavigationManager
import androidx.car.app.navigation.NavigationManagerCallback
import androidx.car.app.navigation.model.Destination
import androidx.car.app.navigation.model.Lane
import androidx.car.app.navigation.model.LaneDirection
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.car.app.navigation.model.Trip
import no.lionflow.app.nav.LaneWay
import no.lionflow.app.nav.NavPoint
import no.lionflow.app.nav.NavShow
import no.lionflow.app.nav.NavStep
import no.lionflow.app.nav.Navigator
import no.lionflow.app.nav.Turn
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * Tells Android Auto about the drive: that LionFlow navigates now (so other navigation stops), and the next turn, the
 * time and the distance left, which the car also shows on the driver's display. And listens to it: another app has
 * taken over the navigation, or a test drive is asked for.
 */
internal class NavLink(private val ctx: CarContext, private val log: (String, Throwable?) -> Unit) : Navigator.Listener {
    private val manager: NavigationManager? = try { ctx.getCarService(NavigationManager::class.java) } catch (e: Exception) { log("navigation service", e); null }
    private var on = false

    fun open() {
        try {
            manager?.setNavigationManagerCallback(object : NavigationManagerCallback {
                override fun onStopNavigation() { on = false; Navigator.stop() }
                override fun onAutoDriveEnabled() { log("test drive asked for", null); Navigator.startTestDrive() }
            })
        } catch (e: Exception) { log("navigation service", e) }
        Navigator.listener = this
        if (Navigator.active) { started(); Navigator.state.value?.let { changed(it) } }
    }

    fun close() {
        if (Navigator.listener === this) Navigator.listener = null
        ended()
        try { manager?.clearNavigationManagerCallback() } catch (_: Exception) { }
    }

    override fun started() {
        if (on) return
        try { manager?.navigationStarted(); on = manager != null } catch (e: Exception) { log("starting the navigation", e) }
    }

    override fun ended() {
        if (!on) return
        on = false
        try { manager?.navigationEnded() } catch (e: Exception) { log("ending the navigation", e) }
    }

    override fun changed(s: Navigator.State) {
        if (!on) return
        try { manager?.updateTrip(trip(ctx, s)) } catch (e: Exception) { log("telling the car about the trip", e) }
    }

    companion object {
        fun miles(ctx: CarContext): Boolean = CarHub.app(ctx).settings.value.distanceUnit == "mi"

        fun distance(m: Double, miles: Boolean): Distance {
            if (miles) {
                val mi = m / 1609.344
                return when {
                    mi < 0.19 -> Distance.create(((m * 3.28084 / 50).roundToInt() * 50).toDouble(), Distance.UNIT_FEET)
                    mi < 10 -> Distance.create((mi * 10).roundToInt() / 10.0, Distance.UNIT_MILES_P1)
                    else -> Distance.create(mi.roundToInt().toDouble(), Distance.UNIT_MILES)
                }
            }
            val r = NavShow.round(m)
            return when {
                r < 1_000 -> Distance.create(r.toDouble(), Distance.UNIT_METERS)
                r < 10_000 -> Distance.create(r / 1000.0, Distance.UNIT_KILOMETERS_P1)
                else -> Distance.create((m / 1000).roundToInt().toDouble(), Distance.UNIT_KILOMETERS)
            }
        }

        /** What is left, with the time of arrival in the phone's time zone. */
        fun estimate(m: Double, sec: Double, miles: Boolean, battery: Double? = null, icon: CarIcon? = null): TravelEstimate {
            val b = TravelEstimate.Builder(distance(m, miles), DateTimeWithZone.create(System.currentTimeMillis() + (sec * 1000).toLong(), TimeZone.getDefault()))
                .setRemainingTimeSeconds(sec.toLong().coerceAtLeast(0))
            if (battery != null) { b.setTripText(CarText.create("${battery.coerceIn(0.0, 100.0).roundToInt()} %")); icon?.let { b.setTripIcon(it) } }
            return b.build()
        }

        private fun type(s: NavStep): Int = when (s.turn) {
            Turn.START -> Maneuver.TYPE_DEPART
            Turn.DESTINATION -> Maneuver.TYPE_DESTINATION
            Turn.DESTINATION_RIGHT -> Maneuver.TYPE_DESTINATION_RIGHT
            Turn.DESTINATION_LEFT -> Maneuver.TYPE_DESTINATION_LEFT
            Turn.STRAIGHT, Turn.KEEP_STRAIGHT, Turn.RAMP -> Maneuver.TYPE_STRAIGHT
            Turn.SLIGHT_RIGHT -> Maneuver.TYPE_TURN_SLIGHT_RIGHT
            Turn.RIGHT -> Maneuver.TYPE_TURN_NORMAL_RIGHT
            Turn.SHARP_RIGHT -> Maneuver.TYPE_TURN_SHARP_RIGHT
            Turn.UTURN_RIGHT -> Maneuver.TYPE_U_TURN_RIGHT
            Turn.UTURN_LEFT -> Maneuver.TYPE_U_TURN_LEFT
            Turn.SHARP_LEFT -> Maneuver.TYPE_TURN_SHARP_LEFT
            Turn.LEFT -> Maneuver.TYPE_TURN_NORMAL_LEFT
            Turn.SLIGHT_LEFT -> Maneuver.TYPE_TURN_SLIGHT_LEFT
            Turn.RAMP_RIGHT -> Maneuver.TYPE_ON_RAMP_SLIGHT_RIGHT
            Turn.RAMP_LEFT -> Maneuver.TYPE_ON_RAMP_SLIGHT_LEFT
            Turn.EXIT_RIGHT -> Maneuver.TYPE_OFF_RAMP_SLIGHT_RIGHT
            Turn.EXIT_LEFT -> Maneuver.TYPE_OFF_RAMP_SLIGHT_LEFT
            Turn.KEEP_RIGHT -> Maneuver.TYPE_KEEP_RIGHT
            Turn.KEEP_LEFT -> Maneuver.TYPE_KEEP_LEFT
            Turn.MERGE -> Maneuver.TYPE_MERGE_SIDE_UNSPECIFIED
            Turn.MERGE_RIGHT -> Maneuver.TYPE_MERGE_RIGHT
            Turn.MERGE_LEFT -> Maneuver.TYPE_MERGE_LEFT
            Turn.ROUNDABOUT -> when {
                s.roundaboutExit > 0 && s.clockwise -> Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CW
                s.roundaboutExit > 0 -> Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW
                s.clockwise -> Maneuver.TYPE_ROUNDABOUT_ENTER_CW
                else -> Maneuver.TYPE_ROUNDABOUT_ENTER_CCW
            }
            Turn.FERRY -> Maneuver.TYPE_FERRY_BOAT
            Turn.FERRY_OFF -> Maneuver.TYPE_STRAIGHT
        }

        private fun shape(way: Int): Int = when (way) {
            LaneWay.THROUGH -> LaneDirection.SHAPE_STRAIGHT
            LaneWay.SHARP_LEFT -> LaneDirection.SHAPE_SHARP_LEFT
            LaneWay.LEFT -> LaneDirection.SHAPE_NORMAL_LEFT
            LaneWay.SLIGHT_LEFT -> LaneDirection.SHAPE_SLIGHT_LEFT
            LaneWay.SLIGHT_RIGHT -> LaneDirection.SHAPE_SLIGHT_RIGHT
            LaneWay.RIGHT -> LaneDirection.SHAPE_NORMAL_RIGHT
            LaneWay.SHARP_RIGHT -> LaneDirection.SHAPE_SHARP_RIGHT
            LaneWay.REVERSE -> LaneDirection.SHAPE_U_TURN_LEFT
            else -> LaneDirection.SHAPE_UNKNOWN
        }

        /** A step as Android Auto shows it: the arrow, what to do (or only the road, where there is little room), and the lanes when it is close. */
        fun step(s: NavStep, to: NavPoint?, lanes: Boolean): Step {
            val m = Maneuver.Builder(type(s)).setIcon(TurnArt.icon(s))
            if (s.turn == Turn.ROUNDABOUT && s.roundaboutExit > 0) m.setRoundaboutExitNumber(s.roundaboutExit)
            val short = when {
                s.turn.arrives && to != null && to.name.isNotBlank() -> to.name
                s.toward.isNotEmpty() -> listOf(s.exitNumber, s.toward).filter { it.isNotEmpty() }.joinToString(" · ")
                else -> s.road
            }
            val long = if (s.turn.arrives && to != null && to.name.isNotBlank()) to.name else s.text.trimEnd('.')
            val cue = CarText.Builder(long.ifBlank { short.ifBlank { "—" } })
            if (short.isNotBlank() && short.length < long.length) cue.addVariant(short)
            val b = Step.Builder(cue.build()).setManeuver(m.build())
            if (s.road.isNotEmpty()) b.setRoad(s.road)
            if (lanes && s.lanes.size >= 2) {
                for (l in s.lanes) {
                    val lane = Lane.Builder()
                    for (w in LaneWay.ALL) if (l.ways and w != 0) lane.addDirection(LaneDirection.create(shape(w), l.take and w != 0))
                    b.addLane(lane.build())
                }
                b.setLanesImage(TurnArt.lanes(s.lanes))
            }
            return b.build()
        }

        fun trip(ctx: CarContext, s: Navigator.State): Trip {
            val mi = miles(ctx)
            val b = Trip.Builder()
            val p = s.progress; val r = s.route
            val dest = Destination.Builder().setName(s.dest.name.ifBlank { "—" }).build()
            if (p == null || r == null || s.rerouting || s.phase != Navigator.Phase.DRIVING) {
                b.setLoading(true)
                if (p != null && r != null) b.addDestination(dest, estimate(p.toEnd, s.secLeft, mi))
                return b.build()
            }
            s.step?.let { st -> b.addStep(step(st, s.points.firstOrNull(), false), estimate(p.toStep, secTo(s, p.toStep), mi)) }
            // The next stop first, then the destination.
            if (s.points.size > 1) b.addDestination(Destination.Builder().setName(s.points[0].name.ifBlank { "—" }).build(), estimate(p.toPoint, p.secToPoint, mi))
            b.addDestination(dest, estimate(p.toEnd, s.secLeft, mi))
            r.roadAt(p.along).takeIf { it.isNotEmpty() }?.let { b.setCurrentRoad(it) }
            return b.build()
        }

        private fun secTo(s: Navigator.State, metres: Double): Double {
            val r = s.route ?: return 0.0; val p = s.progress ?: return 0.0
            val (i, f) = r.at(p.along + metres)
            return (r.sec[i] + (r.sec[i + 1] - r.sec[i]) * f - (r.totalSec - p.secToEnd)).coerceAtLeast(0.0)
        }
    }
}
