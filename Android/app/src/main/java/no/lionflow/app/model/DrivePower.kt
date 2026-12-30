package no.lionflow.app.model

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * How hard the car works right now, in kW: over 0 it uses energy, under 0 it charges itself as it slows down.
 *
 * Android Auto tells apps the speed, the battery and the range, but not the motor's power. So it is worked out from what
 * moving a car of this weight takes: speeding up or slowing down, going up or down a hill, and the air and the tyres.
 * It is a good picture of the driving, not a measurement.
 */
class DrivePower {
    /** Weight with a driver (kg), and the air's grip on the car (drag × front area, m²). */
    @Volatile private var mass = 2000.0
    @Volatile private var drag = 0.72

    private class Sample(val t: Long, val v: Double)
    private class Height(val along: Double, val h: Double)

    private val speeds = ArrayDeque<Sample>()
    private var fromCar = false
    private var carAt = -10_000L
    /** The real speed against the one the car tells: some cars tell Android Auto one that is far off. */
    private var ratio: Double? = null
    private var carRaw = 0.0
    private var along = 0.0
    private val heights = ArrayDeque<Height>()
    private var barometerAt = -10_000L

    /** The car's size, as far as the battery tells it. Electric cars weigh more the bigger the battery is. */
    fun car(energyType: String, usableKwh: Double) {
        mass = when (energyType) { "Electric" -> (1600 + (usableKwh - 50) * 29).coerceIn(1450.0, 2500.0); "Hybrid" -> 1850.0; else -> 1500.0 }
        drag = if (mass > 1900) 0.80 else 0.66
    }

    /** The most in each direction, in kW: about what the motor of a car this heavy gives, and takes back. */
    val top: Double get() = mass * 0.068
    val bottom: Double get() = mass * 0.036

    /** The made-up speed of a test drive, which goes before the real one of the parked car. */
    @Synchronized fun pretend(v: Double, t: Long) {
        if (t - pretendAt > 2_000) { speeds.clear(); forget() }
        pretendAt = t; fromCar = false; add(v, t)
    }
    private var pretendAt = -10_000L

    /** Back on the real road: what the test drive used isn't part of it. */
    private fun real() { if (pretendAt > -10_000L) { pretendAt = -10_000L; speeds.clear(); forget() } }

    /** The speed the car tells (m/s), at [t] in ms. */
    @Synchronized fun carSpeed(v: Double, t: Long) {
        if (t - pretendAt < 2_000) return
        real(); carRaw = v; carAt = t
        if (!fromCar) { fromCar = true; speeds.clear() }
        add(v * (ratio ?: 1.0), t)
    }

    /** The phone's position: its speed (m/s) and height above the sea (m), when it has them. */
    @Synchronized fun gps(v: Double?, height: Double?, t: Long) {
        if (t - pretendAt < 2_000) return
        real()
        if (v != null) {
            // Which speed is right shows best when both are well over walking pace and the car doesn't change its speed much.
            if (fromCar && t - carAt < 1_500 && carRaw > 6 && v > 6 && abs(accel(t)) < 0.6) {
                val r = (v / carRaw).coerceIn(0.4, 2.6); val was = ratio
                ratio = if (was == null) r else was + (r - was) * 0.15
                if (was == null) speeds.clear()
            }
            if (t - carAt > 5_000) { if (fromCar) { fromCar = false; speeds.clear() }; add(v, t) }
        }
        if (height != null && t - barometerAt > 5_000) add(height, 250.0)
    }

    /** The air pressure (hPa) from the phone's barometer: it feels a slope long before the satellites do. */
    @Synchronized fun pressure(hPa: Double, t: Long) {
        if (hPa !in 500.0..1100.0) return
        if (t - barometerAt > 5_000) heights.clear()
        barometerAt = t
        add(44_330.0 * (1 - (hPa / 1013.25).pow(0.190295)), 90.0)
    }

    private fun add(v: Double, t: Long) {
        val last = speeds.lastOrNull(); var dt = 0.0
        if (last != null) {
            if (t - last.t < 40) return
            if (t - last.t > 6_000) { speeds.clear(); heights.clear() } else { dt = (t - last.t) / 1000.0; along += (v + last.v) / 2 * dt }
        }
        speeds.addLast(Sample(t, max(0.0, v)))
        while (speeds.size > 60 || t - speeds.first().t > 4_000) speeds.removeFirst()
        if (dt > 0) mark(last!!.v, max(0.0, v), dt) else { ran = 0.0; took = 0.0; work = 0.0 }
    }

    private fun add(h: Double, keep: Double) {
        val last = heights.lastOrNull()
        // One height for every two metres or so is plenty, and standing still says nothing about the slope.
        if (last != null && along - last.along < 2.0) return
        heights.addLast(Height(along, h))
        while (heights.size > 2 && along - heights.first().along > keep) heights.removeFirst()
    }

    /** Speeding up (+) or slowing down (−), in m/s², from the last second or so. */
    private fun accel(now: Long): Double {
        val last = speeds.lastOrNull() ?: return 0.0
        var part = speeds.filter { last.t - it.t <= 800 }
        if (part.size < 3) part = speeds.toList().takeLast(3).filter { last.t - it.t <= 3_500 }
        if (part.size < 2) return 0.0
        val a = slope(part.size, { part[it].t / 1000.0 - last.t / 1000.0 }, { part[it].v }) ?: return 0.0
        // Cars tell a new speed when it changes. When nothing has come for a while, it hasn't.
        val quiet = now - last.t - (if (fromCar) 600 else 1_600)
        return a.coerceIn(-9.0, 6.0) * (1 - quiet / 900.0).coerceIn(0.0, 1.0)
    }

    /** How steep the road is (0.05 = 5 % up), or 0 when the heights don't say. */
    internal fun grade(): Double {
        val n = heights.size
        if (n < 6) return 0.0
        val barometer = speeds.lastOrNull()?.let { it.t - barometerAt < 5_000 } == true
        val span = heights.last().along - heights.first().along
        if (span < (if (barometer) 35.0 else 140.0)) return 0.0
        val x0 = heights.first().along; val h0 = heights.first().h
        val g = slope(n, { heights[it].along - x0 }, { heights[it].h - h0 }) ?: return 0.0
        // Heights that jump about (a fan, a tunnel, a poor fix) aren't a slope.
        val mx = heights.sumOf { it.along - x0 } / n; val mh = heights.sumOf { it.h - h0 } / n
        val off = sqrt(heights.sumOf { val d = (it.h - h0) - (mh + g * ((it.along - x0) - mx)); d * d } / n)
        if (off > (if (barometer) 0.7 else 2.5)) return 0.0
        return g.coerceIn(-0.14, 0.14)
    }

    private inline fun slope(n: Int, x: (Int) -> Double, y: (Int) -> Double): Double? {
        var sx = 0.0; var sy = 0.0
        for (i in 0 until n) { sx += x(i); sy += y(i) }
        val mx = sx / n; val my = sy / n; var up = 0.0; var down = 0.0
        for (i in 0 until n) { val d = x(i) - mx; up += d * (y(i) - my); down += d * d }
        return if (down < 1e-9) null else up / down
    }

    /** The power now in kW, or null when there is no fresh speed. */
    @Synchronized fun kw(now: Long): Double? {
        val last = speeds.lastOrNull() ?: return null
        if (now - last.t > 5_000) return null
        val v = last.v
        if (v < 0.4) return 0.0
        val force = mass * 1.05 * accel(now) + mass * G * grade() + mass * G * 0.010 + 0.5 * 1.25 * drag * v * v
        val wheels = force * v / 1000.0
        // Some is lost on the way from the battery to the wheels, and again on the way back.
        val kw = if (wheels > 0) wheels / 0.88 else wheels * 0.75
        return kw.coerceIn(-bottom, top)
    }

    // ---------------- the average over the last kilometre or mile ----------------

    /** What has been used (kWs) and how long the car has been moving (s), at each place along the way. */
    private class Mark(val along: Double, val used: Double, val sec: Double)
    private val marks = ArrayDeque<Mark>()
    private var used = 0.0; private var moving = 0.0

    /** The stretch being driven now, some 25 metres at a time: the speed it began with, its length, the time and the work (J). */
    private var beganV = 0.0; private var ran = 0.0; private var took = 0.0; private var work = 0.0

    /**
     * Counts what a stretch takes from the speed at its two ends, not from how hard the car speeds up at each moment: a
     * speed that comes in steps would otherwise look like much speeding up and braking, which costs.
     */
    private fun mark(was: Double, v: Double, dt: Double) {
        if (was < 0.4 && v < 0.4) { beganV = v; ran = 0.0; took = 0.0; work = 0.0; return }
        if (took == 0.0) beganV = was
        val m = (was + v) / 2 * dt
        ran += m; took += dt; work += m * (mass * G * grade() + mass * G * 0.010 + 0.5 * 1.25 * drag * v * v)
        if (ran < 25.0 && v >= 0.4) return
        val wheels = work + 0.5 * mass * 1.05 * (v * v - beganV * beganV)
        used += (if (wheels > 0) wheels / 0.88 else wheels * 0.75) / 1000.0; moving += took
        beganV = v; ran = 0.0; took = 0.0; work = 0.0
        marks.addLast(Mark(along, used, moving))
        while (marks.size > 2 && along - marks[1].along > 1_700.0) marks.removeFirst()
    }

    private fun forget() { marks.clear(); beganV = 0.0; ran = 0.0; took = 0.0; work = 0.0 }

    /** The average power in kW over the last [metres] driven (under 0: more came back than was used). Null until the car has driven a little. */
    @Synchronized fun average(metres: Double): Double? {
        val last = marks.lastOrNull() ?: return null
        val from = marks.lastOrNull { last.along - it.along >= metres } ?: marks.first()
        if (last.along - from.along < 150.0 || last.sec - from.sec < 1.0) return null
        return (last.used - from.used) / (last.sec - from.sec)
    }

    private companion object { const val G = 9.81 }
}
