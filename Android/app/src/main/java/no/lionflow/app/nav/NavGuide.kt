package no.lionflow.app.nav

import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max

/**
 * Keeps the navigation on the road that was chosen in the trip planner. The route service only knows the stops and
 * the destination, and may find another way between them: where the two part, points of the planned road are added
 * for the route to pass through.
 */
object NavGuide {
    /** The planned road. */
    class Line(val lat: DoubleArray, val lon: DoubleArray)

    /** A point to pass through without stopping, the way the road goes there, and how many stops come before it. */
    class Through(val lat: Double, val lon: Double, val heading: Double, val stopsBefore: Int)

    private const val MAX_POINTS = 8

    /** Marks where a line runs, in cells about 200 m wide, for quick "is this near the line". */
    private class Near(lat: DoubleArray, lon: DoubleArray) {
        private val dLat = 0.002
        private val dLon = 0.002 / cos(Math.toRadians(lat[lat.size / 2])).coerceAtLeast(0.1)
        private val cells = HashSet<Long>()
        private fun key(y: Long, x: Long) = y * 10_000_000L + x
        init {
            for (i in lat.indices) {
                add(lat[i], lon[i])
                if (i + 1 < lat.size) {
                    val n = ceil(NavGeo.metres(lat[i], lon[i], lat[i + 1], lon[i + 1]) / 120.0).toInt()
                    for (k in 1 until n) { val f = k.toDouble() / n; add(lat[i] + (lat[i + 1] - lat[i]) * f, lon[i] + (lon[i + 1] - lon[i]) * f) }
                }
            }
        }
        private fun add(la: Double, lo: Double) { cells += key(floor(la / dLat).toLong(), floor(lo / dLon).toLong()) }
        /** Within about 220 to 440 m. */
        fun has(la: Double, lo: Double): Boolean {
            val y = floor(la / dLat).toLong(); val x = floor(lo / dLon).toLong()
            for (a in -1..1) for (b in -1..1) if (key(y + a, x + b) in cells) return true
            return false
        }
    }

    /** The point of the line nearest to a place, looking from point [from] on; and how far off it is, in metres. */
    private fun nearest(l: Line, lat: Double, lon: Double, from: Int): Pair<Int, Double> {
        var best = from; var bestD = Double.MAX_VALUE
        for (i in from until l.lat.size) { val d = NavGeo.metres(lat, lon, l.lat[i], l.lon[i]); if (d < bestD) { bestD = d; best = i } }
        return best to bestD
    }

    /** Where [route] leaves the planned road for a kilometre or more: a point in the middle of each such stretch. */
    fun through(plan: Line, route: NavRoute): List<Through> {
        val n = plan.lat.size
        if (n < 3) return emptyList()
        // From where the car is on the planned road; far from it, there is nothing to hold on to at first.
        val (start, off) = nearest(plan, route.lat[0], route.lon[0], 0)
        val stopIdx = ArrayList<Int>(); var at = if (off < 3_000.0) start else 0
        val first = at
        for (p in route.points.dropLast(1)) { at = nearest(plan, p.lat, p.lon, at).first; stopIdx += at }
        val near = Near(route.lat, route.lon)
        val out = ArrayList<Pair<Through, Double>>()
        var i = first; var from = -1; var len = 0.0
        fun close(to: Int) {
            if (from >= 0 && len >= 1_000.0) {
                // The middle of the stretch, by length.
                var run = 0.0; var mid = from
                while (mid < to && run < len / 2) { run += NavGeo.metres(plan.lat[mid], plan.lon[mid], plan.lat[mid + 1], plan.lon[mid + 1]); mid++ }
                val a = max(mid - 1, 0); val b = (mid + 1).coerceAtMost(n - 1)
                out += Through(plan.lat[mid], plan.lon[mid], NavGeo.bearing(plan.lat[a], plan.lon[a], plan.lat[b], plan.lon[b]), stopIdx.count { it < mid }) to len
            }
            from = -1; len = 0.0
        }
        while (i < n) {
            if (near.has(plan.lat[i], plan.lon[i])) close(i)
            else { if (from < 0) from = i else len += NavGeo.metres(plan.lat[i - 1], plan.lon[i - 1], plan.lat[i], plan.lon[i]) }
            i++
        }
        close(n - 1)
        if (out.size <= MAX_POINTS) return out.map { it.first }
        // Too many to ask for: the longest stretches, still in the order they are driven.
        val least = out.map { it.second }.sortedDescending()[MAX_POINTS - 1]
        return out.filter { it.second >= least }.take(MAX_POINTS).map { it.first }
    }
}
