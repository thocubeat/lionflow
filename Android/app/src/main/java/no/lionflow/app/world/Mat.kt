package no.lionflow.app.world

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** The few sums with 4 × 4 numbers that a camera needs (column by column, as the graphics chip reads them). */
object Mat {
    fun mul(a: FloatArray, b: FloatArray): FloatArray { val o = FloatArray(16); for (c in 0..3) for (r in 0..3) { var s = 0f; for (k in 0..3) s += a[k * 4 + r] * b[c * 4 + k]; o[c * 4 + r] = s }; return o }

    /** [sx], [sy]: moves the whole picture, −1 to 1 from edge to edge (the middle of what is free isn't the middle of the screen). */
    fun lens(fovDeg: Double, aspect: Double, near: Double, far: Double, sx: Double, sy: Double): FloatArray {
        val f = 1 / tan(Math.toRadians(fovDeg) / 2)
        val m = FloatArray(16)
        m[0] = (f / aspect).toFloat(); m[5] = f.toFloat(); m[8] = (-sx).toFloat(); m[9] = (-sy).toFloat()
        m[10] = ((far + near) / (near - far)).toFloat(); m[11] = -1f; m[14] = (2 * far * near / (near - far)).toFloat()
        return m
    }

    fun box(w: Double, h: Double, near: Double, far: Double): FloatArray { val m = FloatArray(16); m[0] = (1 / w).toFloat(); m[5] = (1 / h).toFloat(); m[10] = (-2 / (far - near)).toFloat(); m[14] = (-(far + near) / (far - near)).toFloat(); m[15] = 1f; return m }

    class View(val eye: DoubleArray, val fwd: DoubleArray, val right: DoubleArray, val up: DoubleArray) {
        fun matrix(): FloatArray {
            val m = FloatArray(16)
            for (i in 0..2) { m[i * 4] = right[i].toFloat(); m[i * 4 + 1] = up[i].toFloat(); m[i * 4 + 2] = (-fwd[i]).toFloat() }
            m[12] = (-dot(right, eye)).toFloat(); m[13] = (-dot(up, eye)).toFloat(); m[14] = dot(fwd, eye).toFloat(); m[15] = 1f
            return m
        }
    }

    fun look(eye: DoubleArray, at: DoubleArray, upHint: DoubleArray = doubleArrayOf(0.0, 0.0, 1.0)): View {
        val f = unit(doubleArrayOf(at[0] - eye[0], at[1] - eye[1], at[2] - eye[2])); val r = unit(cross(f, upHint))
        return View(eye, f, r, cross(r, f))
    }

    fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
    fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
    fun unit(a: DoubleArray): DoubleArray { val q = sqrt(dot(a, a)).coerceAtLeast(1e-12); return doubleArrayOf(a[0] / q, a[1] / q, a[2] / q) }

    /** Turned [a] (from the y axis towards x, like a compass), [k] times as big, and put at x, y, z. */
    fun place(x: Double, y: Double, z: Double, a: Double, k: Double): FloatArray {
        val s = (sin(a) * k).toFloat(); val c = (cos(a) * k).toFloat()
        return floatArrayOf(c, -s, 0f, 0f, s, c, 0f, 0f, 0f, 0f, k.toFloat(), 0f, x.toFloat(), y.toFloat(), z.toFloat(), 1f)
    }
}
