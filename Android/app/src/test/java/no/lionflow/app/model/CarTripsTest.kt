package no.lionflow.app.model

import org.junit.Assert.assertEquals
import org.junit.Test

class CarTripsTest {
    private val min = 60_000L
    private val h = 3_600_000L
    // 30 December 2026 00:00 UTC.
    private val day = 1_798_588_800_000L

    private fun trip(id: String, start: Long, end: Long, km: Double) = Trip(id, start, end, km, (end - start) / 1000.0, null, null, null)

    // The carmaker's trips: two drives in the day, 27 and 26 km.
    private val server = listOf(
        trip("s2", day + 11 * h + 33 * min, day + 12 * h + 3 * min, 25.5),
        trip("s1", day + 7 * h + 46 * min, day + 8 * h + 17 * min, 27.3),
    )

    @Test fun aDriveOnlySeenLateIsNotAddedWhenTheCarmakersTripsCoverIt() {
        // The car reported at 12:54 the day before and next at 23:56: 53 km, its start estimated at 22:46.
        val own = listOf(trip("car-1", day + 22 * h + 46 * min, day + 23 * h + 56 * min, 53.0))
        assertEquals(emptyList<Trip>(), CarTrips.extra(server, own, mapOf("car-1" to day - 11 * h + 54 * min)))
        // Saved before the earliest start was kept: a day back is looked at.
        assertEquals(emptyList<Trip>(), CarTrips.extra(server, own, mapOf("car-1" to day + 23 * h + 56 * min - 24 * h)))
        // Without a window (seen live), nothing at that time: it is kept.
        assertEquals(own, CarTrips.extra(server, own, emptyMap()))
    }

    @Test fun aDriveTheCarmakerDoesntHaveIsKept() {
        // 120 km since the last report, the carmaker only has 53 of them: another drive, kept.
        val own = listOf(trip("car-2", day + 21 * h, day + 23 * h + 40 * min, 120.0))
        assertEquals(own, CarTrips.extra(server, own, mapOf("car-2" to day)))
        // At the same time as one of the carmaker's trips: left out.
        val same = listOf(trip("car-3", day + 7 * h + 50 * min, day + 8 * h + 20 * min, 27.0))
        assertEquals(emptyList<Trip>(), CarTrips.extra(server, same, emptyMap()))
    }
}
