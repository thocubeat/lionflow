package no.lionflow.app.model

import no.lionflow.app.plan.Conditions
import no.lionflow.app.plan.Consumption
import no.lionflow.app.plan.RouteData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The battery level at a stop comes from the owner's own driving, like the range "Your driving". */
class OwnDrivingTest {
    private val now = 1_800_000_000_000L
    private val day = 86_400_000L
    private fun trip(daysAgo: Int, km: Double, kwh: Double, speed: Double) =
        Trip("t$daysAgo-$km", now - daysAgo * day, now - daysAgo * day + 3_600_000, km, km / speed * 3600, kwh, null, speed)

    /** [km] in one go at [speed], in ten stretches. */
    private fun road(km: Double, speed: Double): RouteData {
        val n = 11
        return RouteData(DoubleArray(n) { 58.0 + it * 0.01 }, DoubleArray(n) { 7.0 }, DoubleArray(n) { km * it / 10 }, DoubleArray(n) { km / speed * 6 * it }, DoubleArray(n) { speed })
    }

    @Test fun theLevelAgreesWithTheRangeOfYourDriving() {
        // Winter: 26 kWh/100 km the last weeks; the summer's long trips at 16 must not count.
        val trips = listOf(trip(2, 60.0, 15.6, 60.0), trip(5, 40.0, 10.4, 60.0)) + (1..6).map { trip(150 + it, 200.0, 32.0, 80.0) }
        val m = Consumption.of(trips, "Electric", 73.0, now)
        assertTrue(m.own); assertEquals(2, m.trips)
        val range = RealRange.estimate(trips, 80.0, "Electric", 73.0, now)!!.km
        // Driving all of that range the way the trips were driven empties the battery (80 % of 73 kWh).
        assertEquals(0.8 * 73.0, road(range, 66.0).energy(m).last(), 0.01)
    }

    @Test fun tooLittleDrivingAndHybridsAsBefore() {
        val few = listOf(trip(1, 20.0, 4.0, 60.0))
        assertFalse(Consumption.of(few, "Electric", 73.0, now).own)
        assertEquals(0, Consumption.of(few, "Electric", 73.0, now).trips)
        assertFalse(Consumption.of(listOf(trip(1, 100.0, 20.0, 60.0)), "Hybrid", 12.0, now).own)
    }

    @Test fun theColdOfTheseWeeksIsNotCountedTwice() {
        val r = road(50.0, 80.0); val plain = r.energy(1.0).last()
        // As cold all the way as where the drive starts: already in the owner's own trips.
        r.conditions = Conditions(DoubleArray(11) { if (it == 0) 1.0 else 1.2 }, DoubleArray(11), 0.0, 0.0, 0.0, 0.0, 0.0)
        assertEquals(plain, r.energy(1.0, own = true).last(), 0.001)
        assertEquals(plain * 1.2, r.energy(1.0).last(), 0.001)
        // Colder up in the hills than at the start: that is added.
        r.conditions = Conditions(DoubleArray(11) { if (it <= 5) 1.0 else 1.2 }, DoubleArray(11), 0.0, 0.0, 0.0, 0.0, 0.0)
        assertEquals(plain * 1.1, r.energy(1.0, own = true).last(), 0.001)
    }
}
