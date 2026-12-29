package no.lionflow.app.world

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * A tunnel as OpenStreetMap has it, for its number of lanes: the map tiles don't tell that. [ahead]: lanes the way it is
 * drawn, [back]: the other way. [lane]: how wide one lane is, in metres.
 */
class Bored(val lat: DoubleArray, val lon: DoubleArray, val ahead: Int, val back: Int, val lane: Double) {
    companion object {
        /** From the map's own words ([tag]: empty when it says nothing). Null when it doesn't tell the number of lanes. */
        fun of(lat: DoubleArray, lon: DoubleArray, tag: (String) -> String): Bored? {
            if (lat.size < 2 || lat.size != lon.size) return null
            fun n(k: String) = tag(k).substringBefore(';').trim().toIntOrNull()?.takeIf { it in 1..8 }
            val kind = tag("highway"); val to = n("lanes:forward"); val fro = n("lanes:backward")
            val one = tag("oneway").let { if (it == "-1" || it == "reverse") -1 else if (it == "yes" || it == "true" || it == "1") 1 else if (it.isEmpty() && (kind == "motorway" || kind == "motorway_link" || tag("junction") == "roundabout")) 1 else 0 }
            val all = n("lanes") ?: if (to != null && fro != null) to + fro else return null
            val (a, b) = if (one > 0) all to 0 else if (one < 0) 0 to all else if (all == 1) 1 to 0
                else { val x = to ?: fro?.let { all - it } ?: ((all + 1) / 2); x.coerceIn(1, all - 1).let { it to all - it } }
            val wide = tag("width").replace(',', '.').removeSuffix("m").trim().toDoubleOrNull()?.let { (it - 0.7) / all }
            return Bored(lat, lon, a, b, if (all == 1) 4.2 else wide?.takeIf { it in 2.7..4.0 } ?: if (kind.startsWith("motorway") || kind.startsWith("trunk")) 3.5 else 3.25)
        }
    }
}

/**
 * The road inside a tunnel, for a car driving through: half its width, the lanes the same way and those the other way, how
 * wide each is (0: no lines between them), and how far from the middle one drives: in the lane at the side.
 */
class Dims(val half: Double, val ahead: Int, val back: Int, val lane: Double, val side: Double) {
    companion object {
        fun of(r: Road, head: Double, metres: Double, all: Bores?): Dims {
            all?.at(r.x, r.y, head, metres)?.let { (b, same) ->
                var a = if (same) b.ahead else b.back; var o = if (same) b.back else b.ahead; if (a == 0) { a = o; o = 0 }
                val n = a + o; return if (n == 1) Dims(b.lane / 2 + 0.35, 1, 0, 0.0, 0.0) else Dims(n * b.lane / 2 + 0.35, a, o, b.lane, (n - 1) * b.lane / 2)
            }
            // Not known: as the kind of road mostly has it.
            val half = r.half.coerceIn(2.6, 9.0)
            return if (r.one != 0) { if (r.wide) Dims(half, 2, 0, r.lane * 2, r.lane) else Dims(half, 1, 0, 0.0, r.lane) }
                else if (half >= 3.4 && r.lane > 0) Dims(half, 1, 1, half - 0.35, (half - 0.35) / 2) else Dims(half, 1, 1, 0.0, r.lane)
        }
    }
}

/** The tunnels around here, to look up which one a place is in. */
class Bores(list: List<Bored>) {
    private class Way(val x: DoubleArray, val y: DoubleArray, val w: Bored) { val x0 = x.min(); val x1 = x.max(); val y0 = y.min(); val y1 = y.max() }
    private val all = list.map { b -> Way(DoubleArray(b.lon.size) { Merc.x(b.lon[it]) }, DoubleArray(b.lat.size) { Merc.y(b.lat[it]) }, b) }

    /** The tunnel at a place on the flat map where one drives the way [head], and whether that is the way it is drawn. */
    fun at(x: Double, y: Double, head: Double, metres: Double): Pair<Bored, Boolean>? {
        val e = 9 / metres; val hx = sin(head); val hy = -cos(head); var best = 1e9; var got: Pair<Bored, Boolean>? = null
        for (w in all) {
            if (x < w.x0 - e || x > w.x1 + e || y < w.y0 - e || y > w.y1 + e) continue
            for (i in 0 until w.x.size - 1) {
                val vx = w.x[i + 1] - w.x[i]; val vy = w.y[i + 1] - w.y[i]; val l = hypot(vx, vy); if (l == 0.0) continue
                val f = (((x - w.x[i]) * vx + (y - w.y[i]) * vy) / (l * l)).coerceIn(0.0, 1.0); val d = hypot(x - w.x[i] - vx * f, y - w.y[i] - vy * f) * metres
                val c = (vx * hx + vy * hy) / l; if (d > 9 || abs(c) < 0.85) continue
                // The other tube beside it runs the other way.
                val cost = d + (if (w.w.back == 0 && c < 0 || w.w.ahead == 0 && c > 0) 5 else 0)
                if (cost < best) { best = cost; got = w.w to (c > 0) }
            }
        }
        return got
    }
}
