package no.lionflow.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow
import kotlin.math.sin

/** The power worked out for the driver's display (DrivePower). */
class DrivePowerTest {
    /** An E-5008 of 2.35 tonnes. */
    private fun meter() = DrivePower().apply { car("Electric", 76.0) }
    private fun hPa(h: Double) = 1013.25 * (1 - h / 44_330.0).pow(1 / 0.190295)

    /** Drives [sec] seconds from [t0]; returns the power at the end and the biggest seen in the last half. */
    private fun drive(p: DrivePower, t0: Long, sec: Int, car: Boolean = true, scale: Double = 1.0, grade: Double = 0.0, barometer: Boolean = false, v: (Double) -> Double): Double {
        var h = 50.0; var last = 0.0
        for (i in 0..sec * 10) {
            val s = i / 10.0; val t = t0 + i * 100L
            h += v(s) * grade * 0.1
            if (car && i % 2 == 0) p.carSpeed(v(s) * scale, t)
            if (barometer && i % 2 == 0) p.pressure(hPa(h + 0.1 * sin(i * 1.7)), t)
            if (i % 10 == 0) p.gps(v(s), if (barometer) null else h, t)
            last = p.kw(t) ?: Double.NaN
        }
        return last
    }

    @Test fun steadyDriving() {
        // An E-5008 at 80 km/h on the flat uses some 15 kWh for 100 km: 12 kW.
        assertEquals(12.0, drive(meter(), 0, 10) { 80 / 3.6 }, 3.0)
        assertEquals(27.0, drive(meter(), 0, 10) { 120 / 3.6 }, 6.0)
        assertEquals(0.0, drive(meter(), 0, 10) { 0.0 }, 0.0)
        // With the phone's GPS alone as well.
        assertEquals(12.0, drive(meter(), 0, 10, car = false) { 80 / 3.6 }, 3.0)
    }

    @Test fun pullingAwayAndSlowingDown() {
        val p = meter()
        assertTrue("2 m/s² at 50 km/h is a lot of power", drive(p, 0, 7) { 2.0 * it } > 55)
        val q = meter()
        val kw = drive(q, 0, 6) { 20 - 1.5 * it }
        assertTrue("slowing down charges: $kw", kw < -15 && kw >= -q.bottom)
        assertTrue("and with GPS alone", drive(meter(), 0, 6, car = false) { 20 - 1.5 * it } < -15)
    }

    @Test fun hills() {
        // 60 km/h with 6 % up and down, 2.35 tonnes: some 26 kW more, or most of 23 kW back.
        val flat = drive(meter(), 0, 15) { 60 / 3.6 }
        val up = drive(meter(), 0, 15, grade = 0.06, barometer = true) { 60 / 3.6 }
        val down = drive(meter(), 0, 15, grade = -0.06, barometer = true) { 60 / 3.6 }
        assertEquals(flat + 26, up, 4.0)
        assertTrue("downhill charges: $down", down < -5)
        assertEquals("without a barometer too", flat + 26, drive(meter(), 0, 25, grade = 0.06) { 60 / 3.6 }, 4.0)
    }

    @Test fun aCarThatTellsHalfItsSpeed() {
        assertEquals(12.0, drive(meter(), 0, 15, scale = 0.5) { 80 / 3.6 }, 3.0)
        val p = meter(); drive(p, 0, 15, scale = 0.5) { 80 / 3.6 }
        val kw = drive(p, 15_100, 4, scale = 0.5) { 80 / 3.6 - 2 * it }
        assertTrue("slowing down after that: $kw", kw < -30)
    }

    @Test fun nothingToGoBy() {
        val p = meter()
        assertNull(p.kw(0))
        drive(p, 0, 5) { 10.0 }
        assertNull("the car has gone quiet", p.kw(20_000))
    }

    @Test fun theAverageOfTheLastKilometre() {
        val p = meter()
        assertNull("nothing driven yet", p.average(1_000.0))
        drive(p, 0, 5) { 80 / 3.6 }
        assertNull("only a hundred metres", p.average(1_000.0))
        drive(p, 5_100, 60) { 80 / 3.6 }
        assertEquals(12.0, p.average(1_000.0)!!, 2.0)
        // Speeding up and slowing down again (three times in 1257 metres) mostly evens out: what is lost on the way is left.
        drive(p, 65_200, 60) { 80 / 3.6 + 4 * sin(it / 3) }
        assertEquals(18.6, p.average(1_257.0)!!, 3.0)
        drive(p, 125_300, 60) { 80 / 3.6 }
        // Waiting at a light doesn't change it.
        drive(p, 185_400, 5) { (80 / 3.6 - 5 * it).coerceAtLeast(0.0) }
        val was = p.average(1_000.0)!!
        drive(p, 190_500, 30) { 0.0 }
        assertEquals(was, p.average(1_000.0)!!, 0.01)
        // Two kilometres on at 120 km/h, the slower part is out of it.
        drive(p, 225_500, 80) { 120 / 3.6 }
        assertEquals(27.0, p.average(1_000.0)!!, 6.0)
        // Down a long hill more comes back than is used.
        val d = meter(); drive(d, 0, 90, grade = -0.06, barometer = true) { 60 / 3.6 }
        assertTrue("downhill: ${d.average(1_000.0)}", d.average(1_000.0)!! < -5)
    }

    @Test fun aTestDriveInAParkedCar() {
        val p = meter()
        for (i in 0..100) { val t = 10_000L + i * 50; if (i % 10 == 0) p.carSpeed(0.0, t); p.pretend(80 / 3.6, t) }
        assertEquals(12.0, p.kw(15_000)!!, 3.0)
        // Back on the road, the test drive isn't part of the average.
        drive(p, 20_000, 3) { 10.0 }
        assertNull(p.average(1_000.0))
    }
}
