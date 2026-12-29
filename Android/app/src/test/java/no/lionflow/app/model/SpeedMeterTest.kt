package no.lionflow.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The speed on the car screen: right with a car that tells a wrong one, and without satellites. */
class SpeedMeterTest {
    /** Drives [v] (m/s, by second); the car tells [told] of it ten times a second, the satellites the speed a second ago, when [sky]. Gives the worst mistake from [from] seconds on. */
    private fun drive(m: SpeedMeter, sec: Int, from: Int, told: (Double) -> Double, sky: (Int) -> Boolean, start: Long = 1_000L, v: (Double) -> Double): Double {
        var worst = 0.0
        for (i in 0 until sec * 10) {
            val s = i / 10.0; val t = start + i * 100L
            m.car(told(v(s)), t)
            if (i % 10 == 3) m.satellites(v(s - 0.8), sky(i / 10), t)
            if (s >= from) worst = maxOf(worst, abs((m.now(t) ?: 99.0) - v(s)))
        }
        return worst
    }
    private val city = { s: Double -> if (s < 15) 13.9 else if (s < 21) 13.9 - (s - 15) * 1.5 else if (s < 24) 4.9 else if (s < 31) 4.9 + (s - 24) * 2.5 else 22.4 }

    @Test fun correctsACarThatTellsHalf() {
        for (k in listOf(0.55, 1.0, 1.8)) assertTrue("the car tells $k of it", drive(SpeedMeter(), 60, 8, { it * k }, { true }, v = city) < 0.9)
    }

    @Test fun keepsRightWithoutSatellites() {
        // The signal is gone after ten seconds, as in a tunnel; what the phone still tells is wrong.
        val m = SpeedMeter(); assertTrue(drive(m, 10, 8, { it * 0.55 }, { true }) { 20.0 } < 0.3)
        var t = 11_000L; for (i in 0 until 300) { t += 100; m.car(16.0 * 0.55, t); if (i % 10 == 0) m.satellites(20.0, false, t) }
        assertEquals(16.0, m.now(t)!!, 0.4)
        // The next drive starts with what was learned.
        val n = SpeedMeter(m.ratio); n.car(16.0 * 0.55, 5_000); assertEquals(16.0, n.now(5_100)!!, 0.4)
    }

    @Test fun learnsAnewInAnotherCar() { assertTrue(drive(SpeedMeter(1.8), 40, 15, { it }, { true }) { 20.0 } < 0.3) }

    @Test fun withoutTheCarTheSatellitesTell() {
        val m = SpeedMeter(); assertEquals(null, m.now(1_000)); m.satellites(12.0, true, 1_000); assertEquals(12.0, m.now(1_500)!!, 1e-9); assertEquals(null, m.now(9_000))
        // Standing still.
        m.car(0.0, 20_000); assertEquals(0.0, m.now(20_100)!!, 1e-9)
    }
}
