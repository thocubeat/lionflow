package no.lionflow.app.nav

import no.lionflow.app.plan.Geo
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** What the driver does at a point of the route. */
enum class Turn {
    START, DESTINATION, DESTINATION_RIGHT, DESTINATION_LEFT, STRAIGHT,
    SLIGHT_RIGHT, RIGHT, SHARP_RIGHT, UTURN_RIGHT, UTURN_LEFT, SHARP_LEFT, LEFT, SLIGHT_LEFT,
    RAMP, RAMP_RIGHT, RAMP_LEFT, EXIT_RIGHT, EXIT_LEFT, KEEP_STRAIGHT, KEEP_RIGHT, KEEP_LEFT,
    MERGE, MERGE_RIGHT, MERGE_LEFT, ROUNDABOUT, FERRY, FERRY_OFF;

    val arrives: Boolean get() = this == DESTINATION || this == DESTINATION_RIGHT || this == DESTINATION_LEFT
}

/** One lane before a junction: the ways it goes (bits, see [LaneWay]), and the way to take in it (0: not this lane). */
class NavLane(val ways: Int, val take: Int)

object LaneWay {
    const val THROUGH = 2
    const val SHARP_LEFT = 4
    const val LEFT = 8
    const val SLIGHT_LEFT = 16
    const val SLIGHT_RIGHT = 32
    const val RIGHT = 64
    const val SHARP_RIGHT = 128
    const val REVERSE = 256
    val ALL = intArrayOf(REVERSE, SHARP_LEFT, LEFT, SLIGHT_LEFT, THROUGH, SLIGHT_RIGHT, RIGHT, SHARP_RIGHT)
}

/** Something to do on the way, at point [idx] of the route, [m] metres from its start. */
class NavStep(
    val turn: Turn, val idx: Int, val m: Double,
    /** Which part of the trip it belongs to: 0 up to the first stop, 1 to the next, … */
    val leg: Int,
    /** As shown: "Turn right onto Storgata." */
    val text: String,
    /** As said well before, right before, and after it ("Continue for 3 kilometres"); empty when there is nothing to say. */
    val early: String, val now: String, val after: String,
    /** The road it leads to, and what the sign says it leads towards. */
    val road: String = "", val toward: String = "",
    /** The number of a motorway exit. */
    val exitNumber: String = "",
    /** Roundabouts: which exit (0 when not known), the way out as degrees clockwise from straight ahead, and driven clockwise (left-hand traffic). */
    val roundaboutExit: Int = 0, val exitAngle: Int = 0, val clockwise: Boolean = false,
    val lanes: List<NavLane> = emptyList(),
)

/** A place to drive to: a stop on the way, or the destination. */
data class NavPoint(val name: String, val lat: Double, val lon: Double, val charging: Boolean = false, val minutes: Int = 0)

/** A route to be guided along. */
class NavRoute(
    val lat: DoubleArray, val lon: DoubleArray,
    /** Metres and seconds from the start to each point. */
    val m: DoubleArray, val sec: DoubleArray,
    val steps: List<NavStep>,
    /** The stops and the destination, and the route point where each is reached. */
    val points: List<NavPoint>, val ends: IntArray,
    /** What is said when setting off: "Drive north on Storgata." */
    val startText: String,
) {
    val size: Int get() = lat.size
    val totalM: Double get() = m[size - 1]
    val totalSec: Double get() = sec[size - 1]
    /** kWh used from the start to each point, once worked out (electric cars). */
    @Volatile var kwh: DoubleArray? = null

    /** The point of the route [metres] from its start: the point before it, and how far on towards the next (0 to 1). */
    fun at(metres: Double): Pair<Int, Double> {
        if (metres <= 0.0) return 0 to 0.0
        if (metres >= totalM) return (size - 2) to 1.0
        var lo = 0; var hi = size - 1
        while (hi - lo > 1) { val mid = (lo + hi) / 2; if (m[mid] <= metres) lo = mid else hi = mid }
        val d = m[lo + 1] - m[lo]
        return lo to (if (d <= 0.0) 0.0 else ((metres - m[lo]) / d).coerceIn(0.0, 1.0))
    }

    /** The way the road goes at [metres], in degrees from north. */
    fun headingAt(metres: Double): Double {
        // Over some 12 metres, so a tiny kink in the line doesn't turn the map.
        val (a, fa) = at((metres - 3.0).coerceAtLeast(0.0)); val (b, fb) = at((metres + 9.0).coerceAtMost(totalM))
        val la1 = lat[a] + (lat[a + 1] - lat[a]) * fa; val lo1 = lon[a] + (lon[a + 1] - lon[a]) * fa
        val la2 = lat[b] + (lat[b + 1] - lat[b]) * fb; val lo2 = lon[b] + (lon[b + 1] - lon[b]) * fb
        return NavGeo.bearing(la1, lo1, la2, lo2)
    }

    /** The name of the road being driven at [metres] ("" when it has none). */
    fun roadAt(metres: Double): String = steps.lastOrNull { it.m <= metres + 1.0 && !it.turn.arrives }?.road ?: ""
}

object NavGeo {
    fun metres(la1: Double, lo1: Double, la2: Double, lo2: Double) = Geo.km(la1, lo1, la2, lo2) * 1000.0

    fun bearing(la1: Double, lo1: Double, la2: Double, lo2: Double): Double {
        val y = (lo2 - lo1) * cos(Math.toRadians((la1 + la2) / 2)); val x = la2 - la1
        if (abs(x) < 1e-12 && abs(y) < 1e-12) return 0.0
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    /** The turn from [a] to [b], −180 to 180 (right is positive). */
    fun turn(a: Double, b: Double): Double = ((b - a + 540.0) % 360.0) - 180.0

    /** A place [metres] from here in direction [bearing]. */
    fun ahead(lat: Double, lon: Double, bearing: Double, metres: Double): Pair<Double, Double> {
        val b = Math.toRadians(bearing)
        return (lat + metres * cos(b) / 110_570.0) to (lon + metres * sin(b) / (111_320.0 * cos(Math.toRadians(lat)).coerceAtLeast(0.01)))
    }
}

/** Reads the route services' answers. */
object NavParse {
    /**
     * An answer from Valhalla, with instructions in the language asked for. [points] are the stops and the
     * destination in order; the answer has one part ("leg") for each.
     */
    fun valhalla(j: JSONObject, points: List<NavPoint>): NavRoute? {
        val trip = j.optJSONObject("trip") ?: return null
        val legs = trip.optJSONArray("legs") ?: return null
        if (legs.length() != points.size) return null
        val lat = ArrayList<Double>(); val lon = ArrayList<Double>(); val segS = ArrayList<Double>()
        val steps = ArrayList<NavStep>(); val ends = IntArray(points.size)
        var startText = ""
        class Raw(val o: JSONObject, val begin: Int, val end: Int, val leg: Int)
        val raws = ArrayList<Raw>()
        for (li in 0 until legs.length()) {
            val leg = legs.optJSONObject(li) ?: return null
            val (la, lo) = Geo.decodePolyline(leg.optString("shape"), 6)
            if (la.isEmpty()) return null
            val skip = if (lat.isEmpty()) 0 else 1   // each part starts where the last one ended
            val base = lat.size - skip
            for (k in skip until la.size) { lat += la[k]; lon += lo[k] }
            val sec = DoubleArray((la.size - 1).coerceAtLeast(0))
            val ms = leg.optJSONArray("maneuvers") ?: return null
            for (mi in 0 until ms.length()) {
                val m = ms.optJSONObject(mi) ?: continue
                val s0 = m.optInt("begin_shape_index").coerceIn(0, la.size - 1); val s1 = m.optInt("end_shape_index").coerceIn(s0, la.size - 1)
                // The time is spread over its stretch by length.
                val lens = (s0 until s1).map { NavGeo.metres(la[it], lo[it], la[it + 1], lo[it + 1]) }
                val tot = lens.sum()
                val t = m.optDouble("time", 0.0).takeIf { !it.isNaN() } ?: 0.0
                for (k in s0 until s1) sec[k] += if (tot > 0) t * lens[k - s0] / tot else t / (s1 - s0)
                raws += Raw(m, base + s0, base + s1, li)
            }
            segS += sec.toList()
            ends[li] = lat.size - 1
        }
        if (lat.size < 2 || segS.size != lat.size - 1) return null
        val la = lat.toDoubleArray(); val lo = lon.toDoubleArray()
        val (m, s) = totals(la, lo, segS)

        raws.forEachIndexed { i, r ->
            val o = r.o
            val type = o.optInt("type")
            if (type in 1..3) { if (r.leg == 0 && startText.isEmpty()) startText = o.text("verbal_pre_transition_instruction").ifEmpty { o.text("instruction") }; return@forEachIndexed }
            val turn = valhallaTurn(type) ?: return@forEachIndexed
            // Leaving a roundabout is told together with entering it.
            val out = if (turn == Turn.ROUNDABOUT) raws.getOrNull(i + 1)?.takeIf { it.o.optInt("type") == 27 && it.leg == r.leg } else null
            val sign = o.optJSONObject("sign") ?: out?.o?.optJSONObject("sign")
            val names = (out?.o ?: o).names("street_names").ifEmpty { o.names("street_names") }
            val branch = sign.elements("exit_branch_elements")
            val before = o.optDouble("bearing_before", Double.NaN).takeIf { !it.isNaN() } ?: bearingInto(la, lo, r.begin)
            val after = out?.let { it.o.optDouble("bearing_after", Double.NaN).takeIf { b -> !b.isNaN() } ?: bearingFrom(la, lo, it.begin) }
            steps += NavStep(
                turn, r.begin, m[r.begin], r.leg,
                text = o.text("instruction"),
                early = o.text("verbal_transition_alert_instruction").ifEmpty { o.text("verbal_pre_transition_instruction") },
                now = o.text("verbal_pre_transition_instruction").ifEmpty { o.text("instruction") },
                after = (out?.o ?: o).text("verbal_post_transition_instruction"),
                road = names.ifEmpty { branch }.take(2).joinToString(" / "),
                toward = sign.elements("exit_toward_elements").take(2).joinToString(" / "),
                exitNumber = sign.elements("exit_number_elements").firstOrNull() ?: "",
                roundaboutExit = o.optInt("roundabout_exit_count", 0).coerceAtLeast(0),
                exitAngle = if (after != null) ((NavGeo.turn(before, after) + 360.0) % 360.0).toInt() else 0,
                clockwise = turn == Turn.ROUNDABOUT && drivenClockwise(la, lo, r.begin, r.end),
                lanes = lanes(o.optJSONArray("lanes")),
            )
        }
        return NavRoute(la, lo, m, s, steps, points, ends, startText)
    }

    private fun totals(la: DoubleArray, lo: DoubleArray, segS: List<Double>): Pair<DoubleArray, DoubleArray> {
        val m = DoubleArray(la.size); val s = DoubleArray(la.size)
        for (i in 1 until la.size) { m[i] = m[i - 1] + NavGeo.metres(la[i - 1], lo[i - 1], la[i], lo[i]); s[i] = s[i - 1] + segS[i - 1].coerceAtLeast(0.0) }
        return m to s
    }

    private fun JSONObject.text(key: String): String = if (isNull(key)) "" else optString(key).trim()
    private fun JSONObject.names(key: String): List<String> = optJSONArray(key).strings()
    private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { optString(it).trim() }.filter { it.isNotEmpty() }
    private fun JSONObject?.elements(key: String): List<String> {
        val a = this?.optJSONArray(key) ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("text")?.trim()?.takeIf { t -> t.isNotEmpty() } }
    }

    private fun lanes(a: JSONArray?): List<NavLane> {
        if (a == null || a.length() < 2) return emptyList()
        val out = (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            NavLane(o.optInt("directions"), o.optInt("active").let { if (it != 0) it else o.optInt("valid") })
        }
        // Shown only when they help: some lane is right and some isn't, and what they do is known.
        val known = LaneWay.ALL.sum()
        return if (out.any { it.take != 0 } && out.any { it.take == 0 } && out.all { it.ways and known != 0 }) out else emptyList()
    }

    /** What Valhalla's number for a manoeuvre means; null for those that need nothing from the driver (or belong to the one before). */
    private fun valhallaTurn(type: Int): Turn? = when (type) {
        4 -> Turn.DESTINATION; 5 -> Turn.DESTINATION_RIGHT; 6 -> Turn.DESTINATION_LEFT
        8 -> Turn.STRAIGHT; 9 -> Turn.SLIGHT_RIGHT; 10 -> Turn.RIGHT; 11 -> Turn.SHARP_RIGHT
        12 -> Turn.UTURN_RIGHT; 13 -> Turn.UTURN_LEFT; 14 -> Turn.SHARP_LEFT; 15 -> Turn.LEFT; 16 -> Turn.SLIGHT_LEFT
        17 -> Turn.RAMP; 18 -> Turn.RAMP_RIGHT; 19 -> Turn.RAMP_LEFT; 20 -> Turn.EXIT_RIGHT; 21 -> Turn.EXIT_LEFT
        22 -> Turn.KEEP_STRAIGHT; 23 -> Turn.KEEP_RIGHT; 24 -> Turn.KEEP_LEFT
        25 -> Turn.MERGE; 37 -> Turn.MERGE_RIGHT; 38 -> Turn.MERGE_LEFT
        26 -> Turn.ROUNDABOUT; 28 -> Turn.FERRY; 29 -> Turn.FERRY_OFF
        else -> null
    }

    private fun bearingInto(la: DoubleArray, lo: DoubleArray, i: Int): Double {
        var a = i - 1
        while (a > 0 && NavGeo.metres(la[a], lo[a], la[i], lo[i]) < 8.0) a--
        return if (i <= 0) bearingFrom(la, lo, 0) else NavGeo.bearing(la[a.coerceAtLeast(0)], lo[a.coerceAtLeast(0)], la[i], lo[i])
    }

    private fun bearingFrom(la: DoubleArray, lo: DoubleArray, i: Int): Double {
        var b = i + 1
        while (b < la.size - 1 && NavGeo.metres(la[i], lo[i], la[b], lo[b]) < 8.0) b++
        return if (i >= la.size - 1) bearingInto(la, lo, la.size - 1) else NavGeo.bearing(la[i], lo[i], la[b.coerceAtMost(la.size - 1)], lo[b.coerceAtMost(la.size - 1)])
    }

    /** Whether the stretch inside a roundabout bends to the right: driven clockwise, as where one drives on the left. */
    private fun drivenClockwise(la: DoubleArray, lo: DoubleArray, a: Int, b: Int): Boolean {
        var sum = 0.0; var prev: Double? = null
        for (i in a until b) {
            if (NavGeo.metres(la[i], lo[i], la[i + 1], lo[i + 1]) < 0.5) continue
            val d = NavGeo.bearing(la[i], lo[i], la[i + 1], lo[i + 1])
            prev?.let { sum += NavGeo.turn(it, d) }
            prev = d
        }
        return sum > 25.0
    }

    /** An answer from OSRM, used when Valhalla has none. It has no texts: [words] makes them. */
    fun osrm(j: JSONObject, points: List<NavPoint>, words: NavWords): NavRoute? {
        val r = j.optJSONArray("routes")?.optJSONObject(0) ?: return null
        val legs = r.optJSONArray("legs") ?: return null
        if (legs.length() != points.size) return null
        val lat = ArrayList<Double>(); val lon = ArrayList<Double>(); val segS = ArrayList<Double>()
        class Raw(val o: JSONObject, val idx: Int, val leg: Int)
        val raws = ArrayList<Raw>(); val ends = IntArray(points.size)
        for (li in 0 until legs.length()) {
            val steps = legs.optJSONObject(li)?.optJSONArray("steps") ?: return null
            for (k in 0 until steps.length()) {
                val st = steps.optJSONObject(k) ?: continue
                val (la, lo) = Geo.decodePolyline(st.optString("geometry"), 6)
                if (la.isEmpty()) continue
                // Each stretch starts where the one before ended.
                val skip = if (lat.isNotEmpty() && NavGeo.metres(lat.last(), lon.last(), la[0], lo[0]) < 1.0) 1 else 0
                raws += Raw(st, (lat.size - skip).coerceAtLeast(0), li)
                val from = lat.size
                for (i in skip until la.size) { lat += la[i]; lon += lo[i] }
                val t = st.optDouble("duration", 0.0)
                val n0 = (from - 1).coerceAtLeast(0)
                val lens = (n0 until lat.size - 1).map { NavGeo.metres(lat[it], lon[it], lat[it + 1], lon[it + 1]) }
                val tot = lens.sum()
                for (l in lens) segS += if (tot > 0) t * l / tot else 0.0
            }
            ends[li] = lat.size - 1
        }
        if (lat.size < 2 || segS.size != lat.size - 1) return null
        val la = lat.toDoubleArray(); val lo = lon.toDoubleArray()
        val (m, s) = totals(la, lo, segS)
        val out = ArrayList<NavStep>(); var startText = ""; var onFerry = false
        raws.forEachIndexed { i, rw ->
            val mo = rw.o.optJSONObject("maneuver") ?: return@forEachIndexed
            val ferry = rw.o.optString("mode") == "ferry"
            val road = listOf(rw.o.optString("ref"), rw.o.optString("name")).map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(2).joinToString(" / ")
            val turn = when {
                ferry && !onFerry -> Turn.FERRY
                !ferry && onFerry && mo.optString("type") != "arrive" -> Turn.FERRY_OFF
                else -> osrmTurn(mo.optString("type"), mo.optString("modifier"))
            }
            onFerry = ferry
            turn ?: return@forEachIndexed
            val toward = rw.o.optString("destinations").substringAfter(": ").split(",").map { it.trim() }.filter { it.isNotEmpty() }.take(2).joinToString(" / ")
            val exit = mo.optInt("exit", 0)
            val text = words.instruction(turn, road, toward, exit)
            if (turn == Turn.START) { if (rw.leg == 0) startText = text; return@forEachIndexed }
            val next = raws.getOrNull(i + 1)?.o?.optJSONObject("maneuver")
            val before = mo.optDouble("bearing_before", 0.0)
            val after = if (turn == Turn.ROUNDABOUT && next != null && next.optString("type").startsWith("exit ")) next.optDouble("bearing_after", 0.0) else mo.optDouble("bearing_after", 0.0)
            out += NavStep(turn, rw.idx, m[rw.idx], rw.leg, text, text, text, "", road, toward, rw.o.optString("exits").trim(),
                if (turn == Turn.ROUNDABOUT) exit else 0, ((NavGeo.turn(before, after) + 360.0) % 360.0).toInt(),
                turn == Turn.ROUNDABOUT && drivenClockwise(la, lo, rw.idx, raws.getOrNull(i + 1)?.idx ?: rw.idx))
        }
        return NavRoute(la, lo, m, s, out, points, ends, startText)
    }

    private fun osrmTurn(type: String, modifier: String): Turn? {
        val side = when { "right" in modifier -> 1; "left" in modifier -> -1; else -> 0 }
        fun pick(right: Turn, left: Turn, none: Turn?) = when (side) { 1 -> right; -1 -> left; else -> none }
        return when (type) {
            "depart" -> Turn.START
            "arrive" -> pick(Turn.DESTINATION_RIGHT, Turn.DESTINATION_LEFT, Turn.DESTINATION)
            "roundabout", "rotary" -> Turn.ROUNDABOUT
            "exit roundabout", "exit rotary", "new name", "notification", "use lane" -> null
            "merge" -> pick(Turn.MERGE_RIGHT, Turn.MERGE_LEFT, Turn.MERGE)
            "on ramp" -> pick(Turn.RAMP_RIGHT, Turn.RAMP_LEFT, Turn.RAMP)
            "off ramp" -> pick(Turn.EXIT_RIGHT, Turn.EXIT_LEFT, Turn.KEEP_STRAIGHT)
            "fork" -> pick(Turn.KEEP_RIGHT, Turn.KEEP_LEFT, Turn.KEEP_STRAIGHT)
            else -> when (modifier) {   // turn, end of road, continue, roundabout turn
                "uturn" -> Turn.UTURN_LEFT
                "sharp right" -> Turn.SHARP_RIGHT; "right" -> Turn.RIGHT; "slight right" -> Turn.SLIGHT_RIGHT
                "sharp left" -> Turn.SHARP_LEFT; "left" -> Turn.LEFT; "slight left" -> Turn.SLIGHT_LEFT
                else -> if (type == "continue") null else Turn.STRAIGHT
            }
        }
    }
}
