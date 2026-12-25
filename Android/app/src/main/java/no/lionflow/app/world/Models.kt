package no.lionflow.app.world

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Shapes made up of corners in the code: the car (an SUV of no particular make), trees and lamps. */
class Mesh {
    class Face(val p: Array<DoubleArray>, val col: Int, val what: Int)
    val faces = ArrayList<Face>()

    fun quad(a: DoubleArray, b: DoubleArray, c: DoubleArray, d: DoubleArray, col: Int, what: Int) { faces += Face(arrayOf(a, b, c), col, what); faces += Face(arrayOf(a, c, d), col, what) }
    fun tri(a: DoubleArray, b: DoubleArray, c: DoubleArray, col: Int, what: Int) { faces += Face(arrayOf(a, b, c), col, what) }

    fun box(x: Double, y: Double, z: Double, w: Double, l: Double, h: Double, col: Int, what: Int) {
        fun p(i: Int, j: Int, k: Int) = doubleArrayOf(x + w * i, y + l * j, z + h * k)
        quad(p(-1, -1, -1), p(1, -1, -1), p(1, -1, 1), p(-1, -1, 1), col, what); quad(p(1, 1, -1), p(-1, 1, -1), p(-1, 1, 1), p(1, 1, 1), col, what)
        quad(p(1, -1, -1), p(1, 1, -1), p(1, 1, 1), p(1, -1, 1), col, what); quad(p(-1, 1, -1), p(-1, -1, -1), p(-1, -1, 1), p(-1, 1, 1), col, what)
        quad(p(-1, -1, 1), p(1, -1, 1), p(1, 1, 1), p(-1, 1, 1), col, what)
    }

    /** Round where faces meet at less than [crease] degrees, sharp elsewhere. Corners: place, direction + what, colour (20 bytes). */
    fun build(crease: Double): Pair<Verts, Idx> {
        val v = Verts(faces.size * 15); val ix = Idx(maxOf(12, faces.size * 3))
        val lim = cos(Math.toRadians(crease))
        val norm = faces.map { f -> val a = f.p; Mat.cross(doubleArrayOf(a[1][0] - a[0][0], a[1][1] - a[0][1], a[1][2] - a[0][2]), doubleArrayOf(a[2][0] - a[0][0], a[2][1] - a[0][1], a[2][2] - a[0][2])) }
        val unit = norm.map { Mat.unit(it) }
        fun key(p: DoubleArray) = Triple(Math.round(p[0] * 2000), Math.round(p[1] * 2000), Math.round(p[2] * 2000))
        val at = HashMap<Triple<Long, Long, Long>, ArrayList<Int>>()
        faces.forEachIndexed { i, f -> for (p in f.p) at.getOrPut(key(p)) { ArrayList() } += i }
        faces.forEachIndexed { i, f ->
            for (p in f.p) {
                val n = doubleArrayOf(0.0, 0.0, 0.0)
                for (o in at[key(p)]!!) if (Mat.dot(unit[o], unit[i]) > lim) for (q in 0..2) n[q] += norm[o][q]
                val u = Mat.unit(n)
                v.f(p[0]).f(p[1]).f(p[2]).i(Verts.dir(u[0], u[1], u[2], f.what)).i(f.col)
            }
            ix.tri(i * 3, i * 3 + 1, i * 3 + 2)
        }
        return v to ix
    }
}

object Models {
    const val PAINT = 0; const val GLASS = 1; const val BLACK = 2; const val RIM = 3; const val FRONT = 4; const val REAR = 5; const val CHROME = 6

    /**
     * A kind of car. [slices], from the tail to the nose: how far along, half width, underside, waist, top, half width of the
     * top. The pairs say where along it the windows are.
     */
    private class Body(val slices: Array<DoubleArray>, val rear: Pair<Double, Double>, val sides: Pair<Double, Double>, val front: Pair<Double, Double>, val roof: Pair<Double, Double>, val wheel: Double, val axles: Pair<Double, Double>, val rails: Boolean, val bed: Pair<Double, Double>? = null)
    private fun d(vararg v: Double) = v

    private val BODIES = mapOf(
        "small" to Body(arrayOf(
            d(-1.95, 0.72, 0.44, 0.82, 0.86, 0.66), d(-1.90, 0.81, 0.34, 0.94, 0.98, 0.72), d(-1.79, 0.845, 0.28, 1.00, 1.08, 0.72), d(-1.60, 0.86, 0.25, 1.00, 1.38, 0.66), d(-1.36, 0.865, 0.23, 0.99, 1.47, 0.65),
            d(-0.90, 0.87, 0.22, 0.97, 1.50, 0.65), d(-0.35, 0.87, 0.22, 0.95, 1.51, 0.645), d(0.05, 0.87, 0.22, 0.935, 1.49, 0.64), d(0.36, 0.87, 0.22, 0.925, 1.42, 0.625), d(1.05, 0.865, 0.23, 0.90, 0.97, 0.70),
            d(1.42, 0.85, 0.24, 0.86, 0.92, 0.70), d(1.74, 0.82, 0.27, 0.79, 0.85, 0.67), d(1.89, 0.75, 0.33, 0.70, 0.75, 0.62), d(1.95, 0.64, 0.42, 0.60, 0.64, 0.56)),
            -1.80 to -1.35, -1.61 to 1.06, 0.35 to 1.06, 9.0 to 9.0, 0.325, -1.26 to 1.24, false),
        "estate" to Body(arrayOf(
            d(-2.38, 0.79, 0.44, 0.80, 0.84, 0.73), d(-2.32, 0.88, 0.34, 0.92, 0.96, 0.79), d(-2.18, 0.91, 0.28, 0.98, 1.06, 0.78), d(-1.94, 0.925, 0.25, 0.98, 1.34, 0.71), d(-1.66, 0.93, 0.23, 0.97, 1.42, 0.69),
            d(-1.00, 0.93, 0.22, 0.95, 1.46, 0.685), d(-0.30, 0.93, 0.22, 0.935, 1.47, 0.68), d(0.10, 0.93, 0.22, 0.925, 1.45, 0.675), d(0.42, 0.93, 0.22, 0.92, 1.38, 0.66), d(1.22, 0.925, 0.23, 0.90, 0.96, 0.76),
            d(1.72, 0.915, 0.24, 0.86, 0.92, 0.76), d(2.10, 0.88, 0.27, 0.79, 0.84, 0.73), d(2.30, 0.80, 0.33, 0.69, 0.74, 0.67), d(2.38, 0.69, 0.42, 0.59, 0.63, 0.59)),
            -2.19 to -1.65, -1.95 to 1.23, 0.41 to 1.23, 9.0 to 9.0, 0.345, -1.42 to 1.44, true),
        "suv" to Body(arrayOf(
            d(-2.30, 0.80, 0.46, 0.88, 0.92, 0.74), d(-2.24, 0.89, 0.36, 1.00, 1.04, 0.80), d(-2.10, 0.93, 0.31, 1.08, 1.14, 0.80), d(-1.94, 0.95, 0.28, 1.10, 1.47, 0.72), d(-1.70, 0.955, 0.26, 1.09, 1.62, 0.70),
            d(-1.20, 0.96, 0.25, 1.06, 1.68, 0.71), d(-0.60, 0.96, 0.24, 1.04, 1.70, 0.71), d(0.00, 0.96, 0.24, 1.02, 1.685, 0.705), d(0.35, 0.96, 0.24, 1.01, 1.62, 0.69), d(1.12, 0.955, 0.25, 1.00, 1.075, 0.78),
            d(1.60, 0.95, 0.26, 0.965, 1.025, 0.78), d(2.02, 0.92, 0.28, 0.90, 0.96, 0.76), d(2.22, 0.86, 0.33, 0.81, 0.86, 0.72), d(2.30, 0.76, 0.43, 0.69, 0.73, 0.66)),
            -2.11 to -1.69, -1.95 to 1.13, 0.34 to 1.13, -1.30 to 0.36, 0.38, -1.42 to 1.42, true),
        "pickup" to Body(arrayOf(
            d(-2.70, 0.86, 0.54, 1.05, 1.07, 0.80), d(-2.65, 0.94, 0.46, 1.08, 1.10, 0.86), d(-2.58, 0.95, 0.44, 1.08, 1.10, 0.87), d(-2.55, 0.95, 0.44, 1.08, 0.72, 0.90), d(-1.08, 0.955, 0.36, 1.08, 0.72, 0.90),
            d(-1.05, 0.955, 0.36, 1.08, 1.12, 0.86), d(-0.98, 0.96, 0.35, 1.08, 1.62, 0.72), d(-0.84, 0.96, 0.35, 1.08, 1.76, 0.70), d(-0.30, 0.96, 0.34, 1.07, 1.80, 0.71), d(0.32, 0.96, 0.34, 1.06, 1.79, 0.705),
            d(0.66, 0.96, 0.34, 1.055, 1.71, 0.69), d(1.32, 0.955, 0.35, 1.05, 1.13, 0.81), d(2.05, 0.95, 0.36, 1.03, 1.10, 0.81), d(2.44, 0.92, 0.40, 0.98, 1.04, 0.79), d(2.60, 0.86, 0.46, 0.88, 0.93, 0.75), d(2.67, 0.78, 0.56, 0.76, 0.80, 0.69)),
            -1.06 to -0.83, -0.99 to 1.33, 0.65 to 1.33, 9.0 to 9.0, 0.42, -1.62 to 1.66, false, -2.59 to -1.04),
    )
    /** The kinds of car there are to choose from. */
    val KINDS = listOf("small", "estate", "suv", "pickup")

    /** The car, standing on the ground with its nose to the north. */
    fun car(paint: Int, kind: String): Mesh {
        val o = BODIES[kind] ?: BODIES.getValue("suv"); val s = o.slices
        val m = Mesh()
        // Around each slice: sill, lower side, waist, shoulder, side of the top, edge of the top, middle.
        fun ring(q: DoubleArray): Array<DoubleArray> {
            val (y, w, lo, waist, top) = q; val r = q[5]
            val cabin = top - waist > 0.2
            return arrayOf(
                doubleArrayOf(0.0, y, lo), doubleArrayOf(w * 0.90, y, lo), doubleArrayOf(w, y, lo + 0.14), doubleArrayOf(w * 1.005, y, lo + (waist - lo) * 0.55),
                doubleArrayOf(w * 0.975, y, waist - 0.05), doubleArrayOf(w * 0.93, y, waist),
                doubleArrayOf(if (cabin) r + 0.03 else minOf(r + (w * 0.93 - r) * 0.5, w * 0.93 - 0.02), y, if (cabin) top - 0.09 else waist + (top - waist) * 0.6), doubleArrayOf(r * (if (top < waist - 0.1) 0.96 else 0.86), y, top - 0.01), doubleArrayOf(0.0, y, top + 0.02),
            )
        }
        val rings = s.map { ring(it) }
        fun mir(p: DoubleArray) = doubleArrayOf(-p[0], p[1], p[2])
        for (i in 0 until rings.size - 1) for (k in 0 until 8) {
            val a = rings[i][k]; val b = rings[i][k + 1]; val c = rings[i + 1][k + 1]; val e = rings[i + 1][k]
            val y0 = s[i][0]; val y1 = s[i + 1][0]
            fun within(p: Pair<Double, Double>) = y0 >= p.first - 0.001 && y1 <= p.second + 0.001
            val cabin = s[i][4] - s[i][3] > 0.2 || s[i + 1][4] - s[i + 1][3] > 0.2
            val what = when {
                k <= 1 -> BLACK
                o.bed != null && k >= 5 && within(o.bed) -> BLACK
                k == 5 && cabin && within(o.sides) -> GLASS
                k >= 6 && within(o.front) -> GLASS
                k >= 6 && within(o.rear) -> GLASS
                k >= 6 && cabin && within(o.roof) -> BLACK            // a dark glass roof
                else -> PAINT
            }
            val col = if (what == PAINT) paint else 0
            m.quad(a, e, c, b, col, what); m.quad(mir(b), mir(c), mir(e), mir(a), col, what)
        }
        for (e in listOf(0, rings.size - 1)) for (k in 0 until 8) {
            val r = rings[e]; val mid = doubleArrayOf(0.0, s[e][0], (s[e][2] + s[e][4]) / 2); val a = r[k]; val b = r[k + 1]
            val what = if (k <= 2) BLACK else PAINT; val col = if (what == PAINT) paint else 0
            if (e == 0) { m.tri(mid, a, b, col, what); m.tri(mid, mir(b), mir(a), col, what) } else { m.tri(mid, b, a, col, what); m.tri(mid, mir(a), mir(b), col, what) }
        }
        // Lights, following the body: a thin line across the tail with a wider end, and two slim ones at the front.
        val t = s.first(); val n = s.last(); val tw = t[1]; val up = t[3] + 0.03; val hi = s[s.size - 3][3] - 0.10
        if (kind != "pickup") m.box(0.0, t[0] + 0.025, up, tw * 0.78, 0.04, 0.022, 0, REAR)
        val screen = o.front.second - 0.44; val sw = s.first { it[0] >= screen }[1]; val waist = s.first { it[0] >= screen }[3]
        for (x in listOf(-1.0, 1.0)) {
            if (kind == "pickup") m.box(x * tw * 0.965, t[0] + 0.045, up - 0.13, 0.055, 0.05, 0.17, 0, REAR) else m.box(x * tw * 0.88, t[0] + 0.055, up - 0.02, 0.16, 0.055, 0.06, 0, REAR)
            m.box(x * n[1] * 0.87, n[0] - 0.075, hi, 0.17, 0.05, 0.035, 0, FRONT)
            m.box(x * n[1] * 1.04, n[0] - 0.18, hi - 0.14, 0.05, 0.06, 0.10, 0, FRONT)
            m.box(x * (sw + 0.09), screen, waist + 0.05, 0.10, 0.07, 0.07, paint, PAINT)      // mirrors
            if (o.rails) { val top = s[6]; m.box(x * top[5] * 0.93, -0.60, top[4] - 0.052, 0.022, 0.92, 0.022, 0, CHROME) }
        }
        m.box(0.0, t[0] + 0.01, up - 0.29, 0.26, 0.03, 0.06, 0xDDDDDD, CHROME)          // number plate
        for (x in listOf(-1.0, 1.0)) for (y in listOf(o.axles.first, o.axles.second)) wheel(m, x, y, o.wheel, s.minByOrNull { kotlin.math.abs(it[0] - y) }!![1])
        return m
    }

    private fun wheel(m: Mesh, side: Double, y: Double, r: Double, w: Double) {
        val n = 20; val x1 = side * (w + 0.018); val x0 = side * (w - 0.24); val z = r
        fun at(x: Double, a: Double, q: Double) = doubleArrayOf(x, y + cos(a) * q, z + sin(a) * q)
        for (i in 0 until n) {
            val a = 2 * PI * i / n; val b = 2 * PI * (i + 1) / n
            fun q(p: DoubleArray, q: DoubleArray, s: DoubleArray, t: DoubleArray, what: Int) = if (side > 0) m.quad(p, q, s, t, 0, what) else m.quad(q, p, t, s, 0, what)
            q(at(x0, a, r), at(x1, a, r), at(x1, b, r), at(x0, b, r), BLACK)
            q(at(x1, a, r), at(x1 + side * 0.012, a, r * 0.7), at(x1 + side * 0.012, b, r * 0.7), at(x1, b, r), BLACK)
            // Five spokes.
            val spoke = (i * 5 / n.toDouble()) % 1.0 < 0.62
            q(at(x1 + side * 0.012, a, r * 0.7), at(x1 - side * 0.01, a, 0.04), at(x1 - side * 0.01, b, 0.04), at(x1 + side * 0.012, b, r * 0.7), if (spoke) RIM else BLACK)
            // The dark arch around it, a little outside the body.
            if (sin(a) > -0.35 && sin(b) > -0.35) q(at(side * (w + 0.010), a, r + 0.075), at(side * (w + 0.010), a, r - 0.02), at(side * (w + 0.010), b, r - 0.02), at(side * (w + 0.010), b, r + 0.075), BLACK)
        }
    }

    /** A spruce, 1 m high (made as big as it should be when it is drawn). [fine]: 2 up close, 1 up close on older phones, 0 for far away. */
    fun conifer(fine: Int): Mesh {
        val m = Mesh(); val sides = intArrayOf(5, 7, 9)[fine]; val tiers = intArrayOf(2, 4, 7)[fine]
        if (fine > 0) cone(m, 5, 0.0, 0.2, 0.024, 0.018, 0.0, Raster.rgb(0x4E3D30), 1.0)
        for (t in 0 until tiers) {
            val f = t.toDouble() / tiers; val lo = 0.10 + 0.84 * f; val hi = if (t == tiers - 1) 1.0 else lo + 0.84 / tiers + 0.15 * (1 - f * 0.4)
            cone(m, sides, lo, hi, (if (fine == 2) 0.185 else 0.20) * (1 - f * 0.80), 0.0, t * 0.7, Raster.rgb(if (t % 2 == 0) 0x35512F else 0x3D5C36), if (fine == 2) 0.70 else 0.80)
        }
        return m
    }

    private fun cone(m: Mesh, n: Int, z0: Double, z1: Double, r0: Double, r1: Double, turn: Double, col: Int, inner: Double) {
        for (i in 0 until n) {
            val a = 2 * PI * i / n + turn; val b = 2 * PI * (i + 1) / n + turn
            // Every other corner lower and further out, so it looks like branches.
            fun p(q: Double, r: Double, z: Double) = doubleArrayOf(cos(q) * r, sin(q) * r, z)
            val mid = (a + b) / 2; val low = z0 - r0 * 0.16
            if (r1 == 0.0) { val top = p(0.0, 0.0, z1); m.tri(p(a, r0, low), p(mid, r0 * inner, z0 + r0 * 0.12), top, col, 0); m.tri(p(mid, r0 * inner, z0 + r0 * 0.12), p(b, r0, low), top, col, 0) }
            else m.quad(p(a, r0, z0), p(b, r0, z0), p(b, r1, z1), p(a, r1, z1), col, 0)
        }
    }

    /** A tree with leaves, 1 m high: a trunk and a crown of uneven clumps. [fine] as for [conifer]. */
    fun leafy(fine: Int): Mesh {
        val m = Mesh()
        if (fine > 0) cone(m, 6, 0.0, 0.46, 0.030, 0.020, 0.0, Raster.rgb(0x5C4B3A), 1.0)
        val balls = when (fine) {
            2 -> listOf(doubleArrayOf(0.0, 0.0, 0.70, 0.245), doubleArrayOf(0.17, 0.05, 0.56, 0.175), doubleArrayOf(-0.15, 0.10, 0.58, 0.180), doubleArrayOf(-0.05, -0.17, 0.55, 0.185), doubleArrayOf(0.10, 0.16, 0.66, 0.150), doubleArrayOf(0.12, -0.12, 0.72, 0.150), doubleArrayOf(-0.13, -0.05, 0.76, 0.145))
            1 -> listOf(doubleArrayOf(0.0, 0.0, 0.66, 0.30), doubleArrayOf(0.15, 0.07, 0.50, 0.20), doubleArrayOf(-0.14, 0.05, 0.53, 0.19), doubleArrayOf(0.01, -0.15, 0.56, 0.19))
            else -> listOf(doubleArrayOf(0.0, 0.0, 0.60, 0.33))
        }
        balls.forEachIndexed { q, b ->
            val rows = if (fine > 0) 4 else 3; val n = intArrayOf(5, 7, 8)[fine]
            fun p(i: Int, j: Int): DoubleArray {
                val lat = -PI / 2 + PI * j / rows; val lon = 2 * PI * (i % n) / n + j * 0.45 + q
                val jag = 1 + 0.12 * sin((i % n) * 12.9 + j * 7.7 + q * 3.1); val r = b[3] * if (j == 0 || j == rows) 0.92 else jag
                return doubleArrayOf(b[0] + cos(lat) * cos(lon) * r, b[1] + cos(lat) * sin(lon) * r, b[2] + sin(lat) * r * 0.92)
            }
            for (j in 0 until rows) for (i in 0 until n) {
                val c = Raster.rgb(if (fine == 2) intArrayOf(0x5E7D38, 0x567433, 0x66863E)[q % 3] else if ((i + j + q) % 3 == 0) 0x5F7F3A else 0x587636)
                if (j > 0) m.tri(p(i, j), p(i + 1, j), p(i + 1, j + 1), c, 0)
                if (j < rows - 1) m.tri(p(i, j), p(i + 1, j + 1), p(i, j + 1), c, 0)
            }
        }
        return m
    }

    /** A street lamp with its arm along x. */
    fun lamp(): Mesh {
        val m = Mesh(); val c = Raster.rgb(0x6E7276)
        m.box(0.0, 0.0, 3.4, 0.07, 0.07, 3.6, c, 0); m.box(0.75, 0.0, 7.0, 0.8, 0.05, 0.05, c, 0); m.box(1.55, 0.0, 6.96, 0.34, 0.13, 0.05, 0xffffff, 1)
        return m
    }

    /** Straight up from the ground in a ring, for the pillars of light: x, y on the ring and 0–1 up (12 bytes). */
    fun tube(n: Int): Pair<Verts, Idx> {
        val v = Verts(n * 8); val ix = Idx(n * 6)
        for (i in 0..n) for (k in 0..1) v.f(cos(2 * PI * i / n)).f(sin(2 * PI * i / n)).f(k.toDouble())
        for (i in 0 until n) { val a = i * 2; ix.tri(a, a + 2, a + 3); ix.tri(a, a + 3, a + 1) }
        return v to ix
    }

    /**
     * The arrow for the next turn: a thick band following [x], [y] on heights [z], ending in a point.
     * [w]: half its width, [h]: how thick. Corners as in [Mesh.build].
     */
    fun arrow(x: DoubleArray, y: DoubleArray, z: DoubleArray, w: Double, h: Double): Mesh {
        val m = Mesh(); val n = x.size; if (n < 3) return m
        // The point takes the last part.
        var end = n - 1; var d = 0.0
        while (end > 1 && d < w * 2.6) { d += hypot(x[end] - x[end - 1], y[end] - y[end - 1]); end-- }
        val nx = DoubleArray(n); val ny = DoubleArray(n)
        for (i in 0 until n) { val a = maxOf(0, i - 1); val b = minOf(n - 1, i + 1); val q = hypot(x[b] - x[a], y[b] - y[a]).coerceAtLeast(1e-6); nx[i] = -(y[b] - y[a]) / q; ny[i] = (x[b] - x[a]) / q }
        val top = 0xffffff; val side = Raster.rgb(0xAEB6BE)
        fun p(i: Int, o: Double, up: Double) = doubleArrayOf(x[i] + nx[i] * o, y[i] + ny[i] * o, z[i] + up)
        for (i in 0 until end) {
            m.quad(p(i, w, h), p(i, -w, h), p(i + 1, -w, h), p(i + 1, w, h), top, 0)
            m.quad(p(i, w, 0.0), p(i, w, h), p(i + 1, w, h), p(i + 1, w, 0.0), side, 0); m.quad(p(i, -w, h), p(i, -w, 0.0), p(i + 1, -w, 0.0), p(i + 1, -w, h), side, 0)
        }
        m.quad(p(0, -w, 0.0), p(0, -w, h), p(0, w, h), p(0, w, 0.0), side, 0)
        val q = sqrt((x[n - 1] - x[end]) * (x[n - 1] - x[end]) + (y[n - 1] - y[end]) * (y[n - 1] - y[end])).coerceAtLeast(1e-6)
        val dx = (x[n - 1] - x[end]) / q; val dy = (y[n - 1] - y[end]) / q; val b = w * 2.1
        fun t(o: Double, up: Double) = doubleArrayOf(x[end] - dy * o, y[end] + dx * o, z[end] + up)
        fun tip(up: Double) = doubleArrayOf(x[end] + dx * w * 3.2, y[end] + dy * w * 3.2, z[n - 1] + up)
        m.tri(t(b, h), t(-b, h), tip(h), top, 0)
        m.quad(t(-b, h), t(-b, 0.0), tip(0.0), tip(h), side, 0); m.quad(t(b, 0.0), t(b, h), tip(h), tip(0.0), side, 0); m.quad(t(-b, 0.0), t(-b, h), t(b, h), t(b, 0.0), side, 0)
        return m
    }
}
