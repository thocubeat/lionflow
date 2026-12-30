package no.lionflow.app.world

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A road as the map has it: its name and its number; either may be empty. */
data class RoadName(val name: String, val ref: String) {
    fun same(o: RoadName) = (name.isNotEmpty() && name == o.name) || (ref.isNotEmpty() && ref == o.ref)
}

/**
 * What the road the car is on is called, and which road crosses it next, from the map tiles around the car. For when there
 * is no route to tell it.
 */
class RoadNames(tiles: List<Triple<Mvt, Int, Int>>, private val z: Int, lat: Double) {
    private val span = Merc.ROUND * cos(Math.toRadians(lat))

    /** One stretch of a road: its points in metres, x to the east and y to the south. */
    private class Way(val road: RoadName, val kind: String, val level: String, val x: DoubleArray, val y: DoubleArray) {
        val x0 = x.min(); val x1 = x.max(); val y0 = y.min(); val y1 = y.max()
        fun near(px: Double, py: Double, d: Double) = px > x0 - d && px < x1 + d && py > y0 - d && py < y1 + d
    }
    private val ways = ArrayList<Way>()

    init {
        for ((m, tx, ty) in tiles) m.layers["transportation_name"]?.let { l ->
            val s = span / (1 shl z) / l.extent; val ox = tx * span / (1 shl z); val oy = ty * span / (1 shl z)
            for (f in l.features) {
                if (f.type != Mvt.LINE) continue
                val kind = l.text(f, "class"); if (kind !in KINDS) continue
                val road = RoadName(l.text(f, "name").trim(), l.text(f, "ref").trim()); if (road.name.isEmpty() && road.ref.isEmpty()) continue
                for (p in f.parts) if (p.size >= 4) ways += Way(road, kind, l.text(f, "brunnel"), DoubleArray(p.size / 2) { ox + p[2 * it] * s }, DoubleArray(p.size / 2) { oy + p[2 * it + 1] * s })
            }
        }
    }

    /** Where on which road, and which way along it the car drives: as it is drawn, the other way, or not known. */
    class Spot internal constructor(val road: RoadName, internal val way: Any, internal val seg: Int, internal val f: Double, /** +1, −1 or 0. */ val dir: Int)

    /** The road at a place, for a car that drives towards [heading] (degrees from north). [likely]: roads to choose when others lie as near. */
    fun at(lat: Double, lon: Double, heading: Double?, likely: (RoadName) -> Boolean = { false }): Spot? {
        val px = Merc.x(lon) * span; val py = Merc.y(lat) * span
        val hx = heading?.let { sin(Math.toRadians(it)) } ?: 0.0; val hy = heading?.let { -cos(Math.toRadians(it)) } ?: 0.0
        var best = 28.0; var got: Spot? = null
        for (w in ways) {
            if (!w.near(px, py, 28.0)) continue
            val bonus = if (likely(w.road)) 8.0 else 0.0
            for (i in 0 until w.x.size - 1) {
                val vx = w.x[i + 1] - w.x[i]; val vy = w.y[i + 1] - w.y[i]; val l = hypot(vx, vy); if (l < 0.01) continue
                val f = (((px - w.x[i]) * vx + (py - w.y[i]) * vy) / (l * l)).coerceIn(0.0, 1.0)
                val d = hypot(px - w.x[i] - vx * f, py - w.y[i] - vy * f); if (d > 28) continue
                val c = (vx * hx + vy * hy) / l
                // A road across the way the car goes isn't the one it is on.
                val cost = d - bonus + (if (heading != null && abs(c) < 0.77) 24.0 else 0.0)
                if (cost < best) { best = cost; got = Spot(w.road, w, i, f, if (heading == null) 0 else if (c >= 0) 1 else -1) }
            }
        }
        return got
    }

    class Cross(val road: RoadName, val metres: Double)

    /** The next road with a name or a number that crosses or meets the one the car is on, and how far it is. Null when the map doesn't tell. */
    fun next(from: Spot, most: Double = 2_000.0): Cross? {
        if (from.dir == 0) return null
        var w = from.way as Way
        // The exits of a motorway are told by signs, not by the roads that cross it.
        if (w.kind == "motorway" || w.kind == "trunk") return null
        var dir = from.dir; var i = from.seg; var x = w.x[i] + (w.x[i + 1] - w.x[i]) * from.f; var y = w.y[i] + (w.y[i + 1] - w.y[i]) * from.f
        var gone = 0.0; var changes = 0
        while (gone < most) {
            val k = if (dir > 0) i + 1 else i; val bx = w.x[k]; val by = w.y[k]
            val l = hypot(bx - x, by - y)
            if (l > 0.05) {
                var at = 2.0; var road: RoadName? = null
                for (o in ways) {
                    if (o.road.same(from.road) || o.road.same(w.road) || min(x, bx) > o.x1 + 4 || max(x, bx) < o.x0 - 4 || min(y, by) > o.y1 + 4 || max(y, by) < o.y0 - 4) continue
                    // One goes over the other: no junction.
                    if (o.level == "bridge" || o.level == "tunnel" || w.level == "bridge" || w.level == "tunnel") continue
                    for (j in 0 until o.x.size - 1) {
                        val t = meet(x, y, bx, by, o.x[j], o.y[j], o.x[j + 1], o.y[j + 1]) ?: continue
                        if (t < at && gone + t * l > 15) { at = t; road = o.road }
                    }
                }
                road?.let { return Cross(it, gone + at * l) }
                gone += l
            }
            x = bx; y = by
            val n = i + dir
            if (n in 0 until w.x.size - 1) { i = n; continue }
            // The road goes on as another line on the map (the next tile, say).
            if (++changes > 12) return null
            val ux = if (dir > 0) w.x[i + 1] - w.x[i] else w.x[i] - w.x[i + 1]; val uy = if (dir > 0) w.y[i + 1] - w.y[i] else w.y[i] - w.y[i + 1]; val ul = hypot(ux, uy)
            var bestD = 5.0; var on: Triple<Way, Int, Int>? = null
            for (o in ways) {
                if (o === w || !o.road.same(w.road) || !o.near(x, y, 5.0)) continue
                for (j in 0 until o.x.size - 1) {
                    val vx = o.x[j + 1] - o.x[j]; val vy = o.y[j + 1] - o.y[j]; val vl = hypot(vx, vy); if (vl < 0.01) continue
                    val f = (((x - o.x[j]) * vx + (y - o.y[j]) * vy) / (vl * vl)).coerceIn(0.0, 1.0)
                    val c = if (ul > 0) (vx * ux + vy * uy) / (vl * ul) else 0.0; val d = hypot(x - o.x[j] - vx * f, y - o.y[j] - vy * f)
                    // Only onwards: not back the way it came, and not where the other line ends too.
                    val left = if (c > 0) (1 - f) * vl + (if (j < o.x.size - 2) 9.0 else 0.0) else f * vl + (if (j > 0) 9.0 else 0.0)
                    if (abs(c) > 0.35 && left > 1 && d < bestD) { bestD = d; on = Triple(o, j, if (c > 0) 1 else -1) }
                }
            }
            val (o, j, s) = on ?: return null
            w = o; i = j; dir = s
        }
        return null
    }

    companion object {
        private val KINDS = setOf("motorway", "trunk", "primary", "secondary", "tertiary", "minor")

        /** How far along a–b it meets c–d, or comes within 4 metres of it (0 to 1); null when it doesn't. */
        private fun meet(ax: Double, ay: Double, bx: Double, by: Double, cx: Double, cy: Double, dx: Double, dy: Double): Double? {
            val rx = bx - ax; val ry = by - ay; val sx = dx - cx; val sy = dy - cy; val q = rx * sy - ry * sx
            if (abs(q) > 1e-9) {
                val t = ((cx - ax) * sy - (cy - ay) * sx) / q; val u = ((cx - ax) * ry - (cy - ay) * rx) / q
                if (t in 0.0..1.0 && u in 0.0..1.0) return t
            }
            fun off(px: Double, py: Double, x0: Double, y0: Double, vx: Double, vy: Double): Pair<Double, Double> {
                val l = vx * vx + vy * vy; val f = if (l < 1e-9) 0.0 else (((px - x0) * vx + (py - y0) * vy) / l).coerceIn(0.0, 1.0)
                return f to hypot(px - x0 - vx * f, py - y0 - vy * f)
            }
            var best: Double? = null
            for ((px, py) in listOf(cx to cy, dx to dy)) { val (f, d) = off(px, py, ax, ay, rx, ry); if (d < 4 && (best == null || f < best)) best = f }
            if (best == null && off(bx, by, cx, cy, sx, sy).second < 4) best = 1.0
            return best
        }
    }
}
