package no.lionflow.app.model

import kotlin.math.abs

/**
 * How fast the car goes. The car tells Android Auto its speed at once, but some cars tell one that is far off; the phone's
 * satellites tell the right one, but not in a tunnel or with a poor signal. So while both are there it is learned how the
 * car's own figure has to be corrected, and from then on the corrected one is shown, also without satellites.
 *
 * Speeds in m/s, times in ms.
 */
class SpeedMeter(first: Double? = null) {
    /** The real speed against the one the car tells, or null when it isn't known yet. */
    var ratio: Double? = first?.takeIf { it in LEAST..MOST }; private set

    private class Told(val v: Double, val t: Long)
    private val car = ArrayDeque<Told>()
    private var gps: Told? = null; private var good: Told? = null
    /** Figures that agree with each other, but not with [ratio]. */
    private val other = ArrayList<Double>()
    /** How far the corrected speed has been from the satellites' lately. */
    private var error = 0.0

    @Synchronized fun car(v: Double, t: Long) {
        car.addLast(Told(abs(v), t))
        while (car.size > 1 && (car.size > 80 || t - car.first().t > 3_000)) car.removeFirst()
    }

    /** From the satellites. [sure]: with a good signal. */
    @Synchronized fun satellites(v: Double, sure: Boolean, t: Long) {
        gps = Told(v, t)
        if (!sure) return
        val was = good; good = Told(v, t)
        val c = car.lastOrNull()?.takeIf { t - it.t < FRESH } ?: return
        ratio?.let { r -> if (v > 3 || c.v > 3) error += (abs(c.v * r - v) - error) * 0.15 }
        // It shows best at an even speed, well over walking pace: the satellites are always a little behind.
        if (v < 7 || c.v < 2.5 || was == null || t - was.t !in 400L..2_600L || abs(v - was.v) > 0.5 * (t - was.t) / 1000.0) return
        if (car.maxOf { it.v } - car.minOf { it.v } > 0.05 * c.v + 0.3) return
        val now = v / c.v; if (now !in LEAST..MOST) return
        val r = ratio
        if (r != null && abs(now - r) < 0.10 * r) { other.clear(); ratio = r + (now - r) * 0.1; return }
        if (other.isNotEmpty() && abs(now - other.average()) > 0.06 * now) other.clear()
        other += now
        if (other.size >= (if (r == null) 3 else 5)) { ratio = other.average(); other.clear(); error = 0.0 }
    }

    /** The speed now, or null when nobody knows. */
    @Synchronized fun now(t: Long): Double? {
        val c = car.lastOrNull()?.takeIf { t - it.t < FRESH }; val r = ratio
        val sure = good?.takeIf { t - it.t < 3_000 }
        if (c != null && c.v < 0.3 && (sure == null || sure.v < 2)) return 0.0
        if (c != null && r != null && (error < 2.5 || sure == null)) return c.v * r
        return sure?.v ?: gps?.takeIf { t - it.t < 4_000 }?.v ?: c?.v
    }

    private companion object { const val LEAST = 0.4; const val MOST = 3.0; const val FRESH = 5_000L }
}
