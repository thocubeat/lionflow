package no.lionflow.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FuelLogTest {
    private val h = 3_600_000L
    private val day = 24 * h

    private fun fill(at: Long, price: Double?, legacy: Boolean = false, source: String = FuelFill.LIVE) =
        FuelFill(at, at, 20.0, 90.0, price, source, legacy = legacy, asked = true)

    private fun trip(id: String, start: Long, liters: Double?, fuelStart: Double? = null, fuelEnd: Double? = null) =
        Trip(id, start, start + h / 2, 30.0, 1800.0, null, null, 60.0, liters = liters, fuelStartPct = fuelStart, fuelEndPct = fuelEnd)

    // ---------------- which price a trip gets ----------------

    @Test fun aTripUsesTheFillUpBeforeIt() {
        val fills = listOf(fill(10 * day, 1.90), fill(20 * day, 1.75))
        assertEquals(FuelPrice(1.90, false), FuelPrices.at(15 * day, fills))
        assertEquals(FuelPrice(1.75, false), FuelPrices.at(25 * day, fills))
        assertEquals(FuelPrice(1.75, false), FuelPrices.at(20 * day, fills))
    }

    @Test fun aFillUpWithoutPriceBorrowsTheNearestOlderOne() {
        val fills = listOf(fill(5 * day, 2.10), fill(10 * day, 1.90), fill(20 * day, null), fill(30 * day, 1.70))
        assertEquals(FuelPrice(1.90, true), FuelPrices.at(25 * day, fills))
    }

    @Test fun withNothingOlderPricedTheNearestNewerIsBorrowed() {
        val fills = listOf(fill(10 * day, null), fill(20 * day, 1.80), fill(30 * day, 1.70))
        assertEquals(FuelPrice(1.80, true), FuelPrices.at(15 * day, fills))
    }

    @Test fun tripsOlderThanEveryFillUpBorrowTheOldestPrice() {
        val fills = listOf(fill(10 * day, 1.90), fill(20 * day, 1.80))
        assertEquals(FuelPrice(1.90, true), FuelPrices.at(5 * day, fills))
    }

    @Test fun aFirstRunFillUpWithoutPriceBorrowsTheNewestPrice() {
        val fills = listOf(fill(10 * day, null, legacy = true), fill(20 * day, 1.80), fill(30 * day, 1.65))
        assertEquals(FuelPrice(1.65, true), FuelPrices.at(15 * day, fills))
    }

    @Test fun noPriceAnywhereGivesNoCost() {
        val fills = listOf(fill(10 * day, null), fill(20 * day, null))
        assertNull(FuelPrices.at(15 * day, fills))
        assertNull(FuelPrices.trip(trip("a", 15 * day, 3.0), fills))
    }

    @Test fun costsAddUpTripByTrip() {
        val fills = listOf(fill(10 * day, 2.0), fill(20 * day, null), fill(30 * day, 1.5))
        val trips = listOf(trip("a", 12 * day, 4.0), trip("b", 22 * day, 2.0), trip("c", 32 * day, 10.0), trip("d", 33 * day, null))
        val cost = FuelPrices.trips(trips, fills)!!
        assertEquals(4 * 2.0 + 2 * 2.0 + 10 * 1.5, cost.total, 1e-9)
        assertTrue(cost.borrowed)
        assertFalse(FuelPrices.trips(listOf(trips[0], trips[2]), fills)!!.borrowed)
        assertNull(FuelPrices.trips(listOf(trips[3]), fills))
    }

    @Test fun averageOfThePricesGiven() {
        val fills = listOf(fill(30 * day, null), fill(20 * day, 1.5), fill(10 * day, 2.0))
        assertEquals(1.75, FuelPrices.average(fills)!!, 1e-9)
        assertNull(FuelPrices.average(emptyList()))
    }

    // ---------------- watching the gauge ----------------

    @Test fun aClearRiseOfTheGaugeIsAFillUp() {
        var (g, c) = FuelPrices.watch(null, 0, 22.0)
        assertNull(c)
        FuelPrices.watch(g, 1000, 24.0).let { g = it.first; assertNull(it.second) }   // noise
        FuelPrices.watch(g, 2000, 80.0).let { g = it.first; c = it.second }
        assertEquals(GaugeChange.New(2000, 24.0, 80.0), c)
        // The gauge settles higher a few minutes later: the same fill-up.
        FuelPrices.watch(g, 2000 + 10 * 60_000L, 96.0).let { g = it.first; c = it.second }
        assertEquals(GaugeChange.Grow(2000, 96.0), c)
        // Driving: the gauge goes down, nothing new.
        FuelPrices.watch(g, 2000 + 5 * h, 70.0).let { g = it.first; c = it.second }
        assertNull(c)
        assertNull(g.openId)
    }

    @Test fun aRiseLongAfterTheFillUpIsANewOne() {
        val (g, _) = FuelPrices.watch(FuelGauge(0, 30.0), 1000, 90.0)
        val (g2, _) = FuelPrices.watch(g, 1000 + 3 * h, 40.0)
        val (_, c) = FuelPrices.watch(g2, 1000 + 4 * h, 85.0)
        assertEquals(GaugeChange.New(1000 + 4 * h, 40.0, 85.0), c)
    }

    @Test fun anOlderReportIsIgnored() {
        val g = FuelGauge(5000, 40.0)
        val (same, c) = FuelPrices.watch(g, 4000, 90.0)
        assertEquals(g, same)
        assertNull(c)
    }

    // ---------------- fill-ups from the trips ----------------

    private val trips = listOf(
        trip("1", 1 * day, 3.0, fuelStart = 60.0, fuelEnd = 50.0),
        trip("2", 2 * day, 3.0, fuelStart = 50.0, fuelEnd = 40.0),
        trip("3", 3 * day, 3.0, fuelStart = 95.0, fuelEnd = 85.0),   // filled up before this one
        trip("4", 4 * day, 3.0, fuelStart = 85.0, fuelEnd = 75.0),
    )

    /** The fill-ups only, without the starting price. */
    private fun List<FuelFill>.noStart() = filter { it.source != FuelFill.START }

    @Test fun aFillUpFromTheTripsSitsJustBeforeItsTrip() {
        val out = FuelPrices.mergeTrips(emptyList(), trips, legacyBefore = 0L, legacyPrice = 1.8).noStart()
        assertEquals(1, out.size)
        val f = out[0]
        assertEquals(3 * day, f.id)
        assertEquals(3 * day - 1, f.at)
        assertEquals(FuelFill.TRIPS, f.source)
        assertEquals(40.0, f.fromPct, 0.0); assertEquals(95.0, f.toPct, 0.0)
        assertNull(f.price)
        assertFalse(f.legacy); assertFalse(f.asked)
        // The trip after it is priced by it, the one before is not.
        val priced = out.map { it.copy(price = 1.7) }
        assertFalse(FuelPrices.at(trips[2].startMillis!!, priced)!!.borrowed)
        assertTrue(FuelPrices.at(trips[1].startMillis!!, priced)!!.borrowed)
    }

    @Test fun onTheFirstRunTheOldPriceIsUsed() {
        val out = FuelPrices.mergeTrips(emptyList(), trips, legacyBefore = 10 * day, legacyPrice = 1.8).noStart()
        assertEquals(1.8, out.single().price!!, 0.0)
        assertTrue(out.single().legacy); assertTrue(out.single().asked)
        val none = FuelPrices.mergeTrips(emptyList(), trips, legacyBefore = 10 * day, legacyPrice = 0.0).noStart()
        assertNull(none.single().price)
        assertTrue(none.single().legacy)
    }

    @Test fun mergingAgainChangesNothing() {
        val once = FuelPrices.mergeTrips(emptyList(), trips, 0L, null)
        val edited = once.map { it.copy(price = 1.66, asked = true) }
        assertEquals(edited, FuelPrices.mergeTrips(edited, trips, 0L, null))
    }

    @Test fun aFillUpSeenLiveTakesItsPlaceFromTheTrips() {
        val live = FuelFill(2 * day + 5 * h, 2 * day + 5 * h, 45.0, 93.0, 1.79, FuelFill.LIVE, asked = true)
        val out = FuelPrices.mergeTrips(listOf(live), trips, 0L, null).noStart()
        val f = out.single()
        assertEquals(live.id, f.id)
        assertEquals(3 * day - 1, f.at)
        assertEquals(40.0, f.fromPct, 0.0); assertEquals(95.0, f.toPct, 0.0)
        assertEquals(1.79, f.price!!, 0.0)
    }

    // ---------------- the starting price ----------------

    @Test fun theStartingPriceIsTheOldestRecord() {
        val out = FuelPrices.mergeTrips(emptyList(), trips, 0L, null)
        val s = out.last()
        assertEquals(FuelFill.START, s.source)
        assertEquals(FuelFill.START_ID, s.id)
        assertEquals(1 * day - 1, s.at)
        assertNull(s.price)
        assertFalse(s.legacy); assertTrue(s.asked)
        assertNull(FuelPrices.toAsk(out, 1 * day))
        val first = FuelPrices.mergeTrips(emptyList(), trips, 10 * day, 1.8).last()
        assertEquals(1.8, first.price!!, 0.0)
        assertTrue(first.legacy)
    }

    @Test fun theStartingPriceMovesBackKeepingItsPrice() {
        val once = FuelPrices.mergeTrips(emptyList(), trips, 0L, null).map { if (it.source == FuelFill.START) it.copy(price = 1.6) else it }
        val older = listOf(trip("0", day / 2, 3.0, fuelStart = 70.0, fuelEnd = 60.0)) + trips
        val starts = FuelPrices.mergeTrips(once, older, 0L, null).filter { it.source == FuelFill.START }
        assertEquals(1, starts.size)
        assertEquals(day / 2 - 1, starts[0].at)
        assertEquals(1.6, starts[0].price!!, 0.0)
    }

    @Test fun tripsBeforeTheFirstFillUpUseTheStartingPrice() {
        val out = FuelPrices.mergeTrips(emptyList(), trips, 0L, null).map { if (it.source == FuelFill.START) it.copy(price = 1.6) else it }
        assertEquals(FuelPrice(1.6, false), FuelPrices.at(trips[1].startMillis!!, out))
    }

    @Test fun noStartingPriceWithoutFuelFigures() {
        val electric = listOf(trip("a", 1 * day, null), trip("b", 2 * day, null))
        assertTrue(FuelPrices.mergeTrips(emptyList(), electric, 0L, null).isEmpty())
    }

    // ---------------- asking ----------------

    @Test fun onlyRecentFillUpsWithoutPriceAreAsked() {
        val now = 100 * day
        val open = FuelFill(now - h, now - h, 20.0, 90.0)
        assertEquals(open, FuelPrices.toAsk(listOf(open), now))
        assertNull(FuelPrices.toAsk(listOf(open.copy(asked = true)), now))
        assertNull(FuelPrices.toAsk(listOf(open.copy(price = 1.8)), now))
        assertNull(FuelPrices.toAsk(listOf(open.copy(at = now - 4 * day)), now))
    }

    @Test fun recentChargesAreAskedOnceEvenAtAKnownPlace() {
        val now = 100 * day
        val s = ChargeSession(1, now - 3 * h, now - h, 20.0, 80.0, 40.0, null, "Slow", null, null, null, null, placeId = "home")
        assertEquals(s, ChargeLog.toAsk(listOf(s), now))
        assertNull(ChargeLog.toAsk(listOf(s.copy(asked = true)), now))
        assertNull(ChargeLog.toAsk(listOf(s.copy(end = now - 4 * day)), now))
        assertTrue(ChargeSession.fromJson(s.copy(asked = true).toJson()).asked)
        assertFalse(ChargeSession.fromJson(s.toJson()).asked)
    }

    @Test fun aFillUpSurvivesTheTripThroughJson() {
        val f = FuelFill(5, 4, 12.5, 97.0, 1.849, FuelFill.TRIPS, legacy = true, asked = true, lat = 48.1, lon = 2.3)
        assertEquals(f, FuelFill.fromJson(f.toJson()))
        val bare = FuelFill(5, 5, 12.5, 97.0)
        assertEquals(bare, FuelFill.fromJson(bare.toJson()))
        assertEquals(42.25, bare.liters(50.0)!!, 1e-9)
        assertNull(bare.liters(null))
    }

    /** Only cars with a tank are asked for prices: a fully electric car (or one not read yet) sees nothing new. */
    @Test fun onlyCarsWithATankAreAskedForPrices() {
        assertTrue(FuelPrices.asks("Fuel"))
        assertTrue(FuelPrices.asks("Hybrid"))
        assertFalse(FuelPrices.asks("Electric"))
        assertFalse(FuelPrices.asks(null))
    }
}
