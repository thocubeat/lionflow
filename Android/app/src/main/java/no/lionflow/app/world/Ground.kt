package no.lionflow.app.world

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sinh
import kotlin.math.tan

/** Where things are fetched from. Called on working threads, never on the one that draws. */
interface Source {
    /** The map as lines and areas. An empty answer means there is nothing there; null that it couldn't be had. */
    fun map(z: Int, x: Int, y: Int): ByteArray?
    /** Heights, 256 × 256, as colours ("terrarium" tiles). Null when there are none. */
    fun heights(z: Int, x: Int, y: Int): IntArray?
    /** A satellite picture of the tile, [n] × [n] (red lowest), or null. */
    fun photo(z: Int, x: Int, y: Int, n: Int): IntArray?
    /** Fetches what will soon be needed of a tile, so it is there in time. */
    fun warm(z: Int, x: Int, y: Int) {}
    /** What building a tile needs from the net, in parts that can be fetched at the same time. */
    fun parts(z: Int, x: Int, y: Int): List<() -> Unit> = emptyList()
    /** The tunnels in a tile with their lanes, or null when it couldn't be had. */
    fun tunnels(z: Int, x: Int, y: Int): List<Bored>? = null
}

/** The flat map of the world: 0–1 from west to east and from north to south. */
object Merc {
    const val ROUND = 40_075_016.7
    fun x(lon: Double) = (lon + 180.0) / 360.0
    fun y(lat: Double): Double { val r = Math.toRadians(lat); return (1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0 }
    fun lat(y: Double) = Math.toDegrees(atan(sinh(PI * (1.0 - 2.0 * y))))
    fun lon(x: Double) = x * 360.0 - 180.0
    /** Metres for the whole width of the map at a latitude. */
    fun span(y: Double) = ROUND * cos(Math.toRadians(lat(y)))
}

/** Heights of the land, from the height tiles, smoothed a little so roads don't bump along. */
class Dem(private val src: Source, private val most: Int = 40) {
    private class Tile(val h: FloatArray?)
    private val kept = object : LinkedHashMap<Long, Tile>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Long, Tile>?) = size > most
    }

    private fun tile(z: Int, x: Int, y: Int): FloatArray? {
        val n = 1 shl z
        if (y < 0 || y >= n) return null
        val xx = ((x % n) + n) % n
        val key = (z.toLong() shl 50) or (xx.toLong() shl 25) or y.toLong()
        synchronized(kept) { kept[key] }?.let { return it.h }
        val px = src.heights(z, xx, y)
        // Below the sea is left out: the water lies at 0.
        val h = px?.let { p -> FloatArray(65_536) { i -> val c = p[i]; max(0f, ((c shr 16) and 255) * 256f + ((c shr 8) and 255) + (c and 255) / 256f - 32_768f) } }
        if (h != null) synchronized(kept) { kept[key] = Tile(h) }
        return h
    }

    /** Fetched once for a whole mesh: the height at a place (0–1 on the map), or null where there is none. */
    inner class Reader(private val z: Int) {
        private val here = HashMap<Long, FloatArray?>()
        private var missing = false
        val any: Boolean get() = !missing
        private fun px(x: Int, y: Int): Float {
            val tx = x shr 8; val ty = y shr 8
            val k = (tx.toLong() shl 32) or (ty.toLong() and 0xffffffffL)
            val t = if (here.containsKey(k)) here[k] else tile(z, tx, ty).also { here[k] = it }
            if (t == null) { missing = true; return 0f }
            return t[(y and 255) * 256 + (x and 255)]
        }
        private fun one(u: Double, v: Double): Float {
            val x = floor(u).toInt(); val y = floor(v).toInt(); val fx = (u - x).toFloat(); val fy = (v - y).toFloat()
            return (px(x, y) * (1 - fx) + px(x + 1, y) * fx) * (1 - fy) + (px(x, y + 1) * (1 - fx) + px(x + 1, y + 1) * fx) * fy
        }
        fun at(mx: Double, my: Double, soft: Double): Float {
            val s = 256.0 * (1 shl z); val u = mx * s - 0.5; val v = my * s - 0.5
            if (soft <= 0) return one(u, v)
            var sum = 0f; var w = 0f
            for (j in -1..1) for (i in -1..1) { val k = (if (i == 0) 2f else 1f) * (if (j == 0) 2f else 1f); sum += one(u + i * soft, v + j * soft) * k; w += k }
            return sum / w
        }
    }
}

/** A picture that areas and lines are painted on, with soft edges. Colours are kept with red lowest, as the graphics chip wants them. */
class Raster(val n: Int) {
    val px = IntArray(n * n)

    fun clear(c: Int) = px.fill(c)

    /** Goes over every dot of the areas in [parts] (x and y by turns, [k] dots per unit) with how much of it is covered, 0–1. */
    inline fun cover(parts: List<IntArray>, k: Double, dot: (Int, Float) -> Unit) {
        val sub = 4
        var lo = Double.MAX_VALUE; var hi = -Double.MAX_VALUE
        for (p in parts) { var i = 1; while (i < p.size) { val y = p[i] * k; if (y < lo) lo = y; if (y > hi) hi = y; i += 2 } }
        val y0 = max(0, floor(lo).toInt()); val y1 = min(n - 1, floor(hi).toInt())
        if (y1 < y0) return
        val rows = (y1 - y0 + 1) * sub
        val at = IntArray(rows + 1)
        // First how many edges cross each fine row, then where: in one list, row by row.
        for (pass in 0..1) {
            if (pass == 1) { var s = 0; for (r in 0..rows) { val c = at[r]; at[r] = s; s += c } }
            for (p in parts) {
                val m = p.size / 2
                if (m < 3) continue
                var j = m - 1
                for (i in 0 until m) {
                    var xa = p[2 * j] * k; var ya = p[2 * j + 1] * k; var xb = p[2 * i] * k; var yb = p[2 * i + 1] * k
                    j = i
                    if (ya == yb) continue
                    if (ya > yb) { val tx = xa; xa = xb; xb = tx; val ty = ya; ya = yb; yb = ty }
                    val from = max(0, ceil((ya - y0) * sub - 0.5).toInt()); val to = min(rows - 1, ceil((yb - y0) * sub - 0.5).toInt() - 1)
                    if (to < from) continue
                    val step = (xb - xa) / (yb - ya)
                    if (pass == 0) for (r in from..to) at[r]++
                    else for (r in from..to) { val x = xa + ((r + 0.5) / sub + y0 - ya) * step; hits[at[r]++] = x.toFloat() }
                }
            }
            if (pass == 0) { var s = 0; for (r in 0 until rows) s += at[r]; if (hits.size < s) hits = FloatArray(s * 2) }
        }
        // at[r] is now where row r ends (and r + 1 begins).
        var start = 0
        for (y in y0..y1) {
            var a = n; var b = -1
            for (r in (y - y0) * sub until (y - y0 + 1) * sub) {
                val end = at[r]
                for (q in start + 1 until end) { val v = hits[q]; var w = q - 1; while (w >= start && hits[w] > v) { hits[w + 1] = hits[w]; w-- }; hits[w + 1] = v }
                var q = start
                while (q + 1 < end) {
                    val xa = max(0f, hits[q]); val xb = min(n.toFloat(), hits[q + 1]); q += 2
                    if (xb <= xa) continue
                    val ia = xa.toInt(); val ib = min(n - 1, xb.toInt())
                    if (ia == ib) row[ia] += xb - xa else { row[ia] += ia + 1 - xa; for (x in ia + 1 until ib) row[x] += 1f; row[ib] += xb - ib }
                    if (ia < a) a = ia; if (ib > b) b = ib
                }
                start = end
            }
            for (x in a..b) { val c = row[x] / sub; row[x] = 0f; if (c > 0.004f) dot(y * n + x, if (c > 1f) 1f else c) }
        }
    }
    @PublishedApi internal var hits = FloatArray(1024)
    @PublishedApi internal val row = FloatArray(n + 1)

    /** Paints the areas in a colour, let through by [strength]. The fourth part of what is there (water) stays unless [water] is given. */
    fun paint(parts: List<IntArray>, k: Double, rgb: Int, strength: Float = 1f, water: Int = -1) = cover(parts, k) { i, c ->
        val t = c * strength; val o = px[i]
        fun mix(s: Int): Int { val a = (o ushr s) and 255; val b = (rgb ushr s) and 255; return (a + (b - a) * t).toInt() and 255 }
        val w = (o ushr 24) and 255
        px[i] = mix(0) or (mix(8) shl 8) or (mix(16) shl 16) or ((if (water < 0) w else (w + (water - w) * c).toInt() and 255) shl 24)
    }

    /** A line [wide] dots across, piece by piece. */
    fun line(p: IntArray, k: Double, wide: Double, rgb: Int, strength: Float = 1f) {
        val q = 16.0; val quad = IntArray(8)
        for (i in 0 until p.size / 2 - 1) {
            val ax = p[2 * i] * k; val ay = p[2 * i + 1] * k; val bx = p[2 * i + 2] * k; val by = p[2 * i + 3] * k
            val d = kotlin.math.hypot(bx - ax, by - ay); if (d < 1e-6) continue
            val nx = -(by - ay) / d * wide / 2; val ny = (bx - ax) / d * wide / 2; val ex = (bx - ax) / d * wide * 0.3; val ey = (by - ay) / d * wide * 0.3
            fun set(j: Int, x: Double, y: Double) { quad[j] = (x * q).toInt(); quad[j + 1] = (y * q).toInt() }
            set(0, ax + nx - ex, ay + ny - ey); set(2, bx + nx + ex, by + ny + ey); set(4, bx - nx + ex, by - ny + ey); set(6, ax - nx - ex, ay - ny - ey)
            paint(listOf(quad), 1 / q, rgb, strength)
        }
    }

    companion object { fun rgb(hex: Int) = ((hex shr 16) and 255) or (hex and 0xff00) or ((hex and 255) shl 16) }
}

/** Yes or no for every spot of a tile: is there forest, a road, a house? */
class Mask(val n: Int) {
    val b = ByteArray(n * n)
    private val r = Raster(n)
    fun area(parts: List<IntArray>, k: Double, v: Int) = r.cover(parts, k) { i, c -> if (c > 0.4f) b[i] = v.toByte() }
    fun line(p: IntArray, k: Double, wide: Double, v: Int) {
        val q = 16.0
        for (i in 0 until p.size / 2 - 1) {
            val ax = p[2 * i] * k; val ay = p[2 * i + 1] * k; val bx = p[2 * i + 2] * k; val by = p[2 * i + 3] * k
            val d = kotlin.math.hypot(bx - ax, by - ay); if (d < 1e-6) continue
            val nx = -(by - ay) / d * wide / 2; val ny = (bx - ax) / d * wide / 2
            val quad = intArrayOf(((ax + nx) * q).toInt(), ((ay + ny) * q).toInt(), ((bx + nx) * q).toInt(), ((by + ny) * q).toInt(), ((bx - nx) * q).toInt(), ((by - ny) * q).toInt(), ((ax - nx) * q).toInt(), ((ay - ny) * q).toInt())
            r.cover(listOf(quad), 1 / q) { j, _ -> b[j] = v.toByte() }
        }
    }
    /** [u], [v]: 0–1 over the tile. */
    fun at(u: Double, v: Double): Int { val x = (u * n).toInt(); val y = (v * n).toInt(); return if (x < 0 || y < 0 || x >= n || y >= n) 0 else b[y * n + x].toInt() }

    /** How much there is around each spot, 0–1, on a coarser grid of [m] × [m]: averaged twice over [r] spots of it each way. */
    fun around(m: Int, r: Int): FloatArray {
        val k = n / m; var a = FloatArray(m * m); val each = 1f / (k * k)
        for (y in 0 until n) { val row = y / k * m; val at = y * n; for (x in 0 until n) if (b[at + x] != 0.toByte()) a[row + x / k] += each }
        var o = FloatArray(m * m); val w = 1f / (2 * r + 1)
        for (pass in 0 until 4) {
            val step = if (pass % 2 == 0) 1 else m; val line = if (pass % 2 == 0) m else 1
            for (j in 0 until m) {
                val at = j * line; var s = a[at] * (r + 1)
                for (i in 1..r) s += a[at + minOf(i, m - 1) * step]
                for (i in 0 until m) { o[at + i * step] = s * w; s += a[at + minOf(i + r + 1, m - 1) * step] - a[at + maxOf(i - r, 0) * step] }
            }
            val t = a; a = o; o = t
        }
        return a
    }
}

/** A value between the spots of a square grid. [u], [v]: 0–1. */
internal fun FloatArray.between(m: Int, u: Float, v: Float): Float {
    val x = (u * m - 0.5f).coerceIn(0f, m - 1.001f); val y = (v * m - 0.5f).coerceIn(0f, m - 1.001f); val i = x.toInt(); val j = y.toInt(); val fx = x - i; val fy = y - j; val at = j * m + i
    return (this[at] * (1 - fx) + this[at + 1] * fx) * (1 - fy) + (this[at + m] * (1 - fx) + this[at + m + 1] * fx) * fy
}
