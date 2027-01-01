import XCTest
@testable import LionFlowCore

/// The same cases, with the same values, as the Android app's FuelLogTest.kt.
final class FuelLogTests: XCTestCase {
    private let h: Int64 = 3_600_000
    private var day: Int64 { 24 * h }

    private func fill(_ at: Int64, _ price: Double?, legacy: Bool = false, source: String = FuelFill.live) -> FuelFill {
        FuelFill(id: at, at: at, fromPct: 20, toPct: 90, price: price, source: source, legacy: legacy, asked: true)
    }

    private func trip(_ id: String, _ start: Int64, _ liters: Double?, fuelStart: Double? = nil, fuelEnd: Double? = nil) -> Trip {
        Trip(id: id, startMillis: start, endMillis: start + h / 2, distanceKm: 30, durationSec: 1800, kwh: nil, avgKwhPer100: nil,
             avgSpeedKmh: 60, liters: liters, fuelStartPct: fuelStart, fuelEndPct: fuelEnd)
    }

    // MARK: Which price a trip gets

    func testATripUsesTheFillUpBeforeIt() {
        let fills = [fill(10 * day, 1.90), fill(20 * day, 1.75)]
        XCTAssertEqual(FuelPrices.at(15 * day, fills), FuelPrice(perLiter: 1.90, borrowed: false))
        XCTAssertEqual(FuelPrices.at(25 * day, fills), FuelPrice(perLiter: 1.75, borrowed: false))
        XCTAssertEqual(FuelPrices.at(20 * day, fills), FuelPrice(perLiter: 1.75, borrowed: false))
    }

    func testAFillUpWithoutPriceBorrowsTheNearestOlderOne() {
        let fills = [fill(5 * day, 2.10), fill(10 * day, 1.90), fill(20 * day, nil), fill(30 * day, 1.70)]
        XCTAssertEqual(FuelPrices.at(25 * day, fills), FuelPrice(perLiter: 1.90, borrowed: true))
    }

    func testWithNothingOlderPricedTheNearestNewerIsBorrowed() {
        let fills = [fill(10 * day, nil), fill(20 * day, 1.80), fill(30 * day, 1.70)]
        XCTAssertEqual(FuelPrices.at(15 * day, fills), FuelPrice(perLiter: 1.80, borrowed: true))
    }

    func testTripsOlderThanEveryFillUpBorrowTheOldestPrice() {
        let fills = [fill(10 * day, 1.90), fill(20 * day, 1.80)]
        XCTAssertEqual(FuelPrices.at(5 * day, fills), FuelPrice(perLiter: 1.90, borrowed: true))
    }

    func testAFirstRunFillUpWithoutPriceBorrowsTheNewestPrice() {
        let fills = [fill(10 * day, nil, legacy: true), fill(20 * day, 1.80), fill(30 * day, 1.65)]
        XCTAssertEqual(FuelPrices.at(15 * day, fills), FuelPrice(perLiter: 1.65, borrowed: true))
    }

    func testNoPriceAnywhereGivesNoCost() {
        let fills = [fill(10 * day, nil), fill(20 * day, nil)]
        XCTAssertNil(FuelPrices.at(15 * day, fills))
        XCTAssertNil(FuelPrices.trip(trip("a", 15 * day, 3.0), fills))
    }

    func testCostsAddUpTripByTrip() {
        let fills = [fill(10 * day, 2.0), fill(20 * day, nil), fill(30 * day, 1.5)]
        let trips = [trip("a", 12 * day, 4.0), trip("b", 22 * day, 2.0), trip("c", 32 * day, 10.0), trip("d", 33 * day, nil)]
        let cost = FuelPrices.trips(trips, fills)!
        XCTAssertEqual(cost.total, 4 * 2.0 + 2 * 2.0 + 10 * 1.5, accuracy: 1e-9)
        XCTAssertTrue(cost.borrowed)
        XCTAssertFalse(FuelPrices.trips([trips[0], trips[2]], fills)!.borrowed)
        XCTAssertNil(FuelPrices.trips([trips[3]], fills))
    }

    func testAverageOfThePricesGiven() {
        let fills = [fill(30 * day, nil), fill(20 * day, 1.5), fill(10 * day, 2.0)]
        XCTAssertEqual(FuelPrices.average(fills)!, 1.75, accuracy: 1e-9)
        XCTAssertNil(FuelPrices.average([]))
    }

    // MARK: Watching the gauge

    func testAClearRiseOfTheGaugeIsAFillUp() {
        var (g, c) = FuelPrices.watch(nil, 0, 22.0)
        XCTAssertNil(c)
        (g, c) = FuelPrices.watch(g, 1000, 24.0)   // noise
        XCTAssertNil(c)
        (g, c) = FuelPrices.watch(g, 2000, 80.0)
        XCTAssertEqual(c, .new(id: 2000, fromPct: 24.0, toPct: 80.0))
        // The gauge settles higher a few minutes later: the same fill-up.
        (g, c) = FuelPrices.watch(g, 2000 + 10 * 60_000, 96.0)
        XCTAssertEqual(c, .grow(id: 2000, toPct: 96.0))
        // Driving: the gauge goes down, nothing new.
        (g, c) = FuelPrices.watch(g, 2000 + 5 * h, 70.0)
        XCTAssertNil(c)
        XCTAssertNil(g.openId)
    }

    func testARiseLongAfterTheFillUpIsANewOne() {
        let (g, _) = FuelPrices.watch(FuelGauge(t: 0, pct: 30.0), 1000, 90.0)
        let (g2, _) = FuelPrices.watch(g, 1000 + 3 * h, 40.0)
        let (_, c) = FuelPrices.watch(g2, 1000 + 4 * h, 85.0)
        XCTAssertEqual(c, .new(id: 1000 + 4 * h, fromPct: 40.0, toPct: 85.0))
    }

    func testAnOlderReportIsIgnored() {
        let g = FuelGauge(t: 5000, pct: 40.0)
        let (same, c) = FuelPrices.watch(g, 4000, 90.0)
        XCTAssertEqual(same, g)
        XCTAssertNil(c)
    }

    // MARK: Fill-ups from the trips

    private var trips: [Trip] {
        [
            trip("1", 1 * day, 3.0, fuelStart: 60.0, fuelEnd: 50.0),
            trip("2", 2 * day, 3.0, fuelStart: 50.0, fuelEnd: 40.0),
            trip("3", 3 * day, 3.0, fuelStart: 95.0, fuelEnd: 85.0),   // filled up before this one
            trip("4", 4 * day, 3.0, fuelStart: 85.0, fuelEnd: 75.0),
        ]
    }

    /// The fill-ups only, without the starting price.
    private func noStart(_ fills: [FuelFill]) -> [FuelFill] { fills.filter { $0.source != FuelFill.start } }

    func testAFillUpFromTheTripsSitsJustBeforeItsTrip() {
        let out = noStart(FuelPrices.mergeTrips([], trips, legacyBefore: 0, legacyPrice: 1.8))
        XCTAssertEqual(out.count, 1)
        let f = out[0]
        XCTAssertEqual(f.id, 3 * day)
        XCTAssertEqual(f.at, 3 * day - 1)
        XCTAssertEqual(f.source, FuelFill.trips)
        XCTAssertEqual(f.fromPct, 40.0)
        XCTAssertEqual(f.toPct, 95.0)
        XCTAssertNil(f.price)
        XCTAssertFalse(f.legacy)
        XCTAssertFalse(f.asked)
        // The trip after it is priced by it, the one before is not.
        let priced = out.map { p -> FuelFill in var e = p; e.price = 1.7; return e }
        XCTAssertFalse(FuelPrices.at(trips[2].startMillis!, priced)!.borrowed)
        XCTAssertTrue(FuelPrices.at(trips[1].startMillis!, priced)!.borrowed)
    }

    func testOnTheFirstRunTheOldPriceIsUsed() {
        let out = noStart(FuelPrices.mergeTrips([], trips, legacyBefore: 10 * day, legacyPrice: 1.8))
        XCTAssertEqual(out.count, 1)
        XCTAssertEqual(out[0].price, 1.8)
        XCTAssertTrue(out[0].legacy)
        XCTAssertTrue(out[0].asked)
        let none = noStart(FuelPrices.mergeTrips([], trips, legacyBefore: 10 * day, legacyPrice: 0.0))
        XCTAssertEqual(none.count, 1)
        XCTAssertNil(none[0].price)
        XCTAssertTrue(none[0].legacy)
    }

    func testMergingAgainChangesNothing() {
        let once = FuelPrices.mergeTrips([], trips, legacyBefore: 0, legacyPrice: nil)
        let edited = once.map { p -> FuelFill in var e = p; e.price = 1.66; e.asked = true; return e }
        XCTAssertEqual(FuelPrices.mergeTrips(edited, trips, legacyBefore: 0, legacyPrice: nil), edited)
    }

    func testAFillUpSeenLiveTakesItsPlaceFromTheTrips() {
        let live = FuelFill(id: 2 * day + 5 * h, at: 2 * day + 5 * h, fromPct: 45.0, toPct: 93.0, price: 1.79, source: FuelFill.live, asked: true)
        let out = noStart(FuelPrices.mergeTrips([live], trips, legacyBefore: 0, legacyPrice: nil))
        XCTAssertEqual(out.count, 1)
        let f = out[0]
        XCTAssertEqual(f.id, live.id)
        XCTAssertEqual(f.at, 3 * day - 1)
        XCTAssertEqual(f.fromPct, 40.0)
        XCTAssertEqual(f.toPct, 95.0)
        XCTAssertEqual(f.price, 1.79)
    }

    // MARK: The starting price

    func testTheStartingPriceIsTheOldestRecord() {
        let out = FuelPrices.mergeTrips([], trips, legacyBefore: 0, legacyPrice: nil)
        let s = out.last!
        XCTAssertEqual(s.source, FuelFill.start)
        XCTAssertEqual(s.id, FuelFill.startId)
        XCTAssertEqual(s.at, 1 * day - 1)
        XCTAssertNil(s.price)
        XCTAssertFalse(s.legacy)
        XCTAssertTrue(s.asked)
        XCTAssertNil(FuelPrices.toAsk(out, 1 * day))
        let first = FuelPrices.mergeTrips([], trips, legacyBefore: 10 * day, legacyPrice: 1.8).last!
        XCTAssertEqual(first.price, 1.8)
        XCTAssertTrue(first.legacy)
    }

    func testTheStartingPriceMovesBackKeepingItsPrice() {
        var once = FuelPrices.mergeTrips([], trips, legacyBefore: 0, legacyPrice: nil)
        once[once.count - 1].price = 1.6
        let older = [trip("0", day / 2, 3.0, fuelStart: 70.0, fuelEnd: 60.0)] + trips
        let out = FuelPrices.mergeTrips(once, older, legacyBefore: 0, legacyPrice: nil)
        let starts = out.filter { $0.source == FuelFill.start }
        XCTAssertEqual(starts.count, 1)
        XCTAssertEqual(starts[0].at, day / 2 - 1)
        XCTAssertEqual(starts[0].price, 1.6)
    }

    func testTripsBeforeTheFirstFillUpUseTheStartingPrice() {
        var out = FuelPrices.mergeTrips([], trips, legacyBefore: 0, legacyPrice: nil)
        out[out.count - 1].price = 1.6
        XCTAssertEqual(FuelPrices.at(trips[1].startMillis!, out), FuelPrice(perLiter: 1.6, borrowed: false))
    }

    func testNoStartingPriceWithoutFuelFigures() {
        let electric = [trip("a", 1 * day, nil), trip("b", 2 * day, nil)]
        XCTAssertTrue(FuelPrices.mergeTrips([], electric, legacyBefore: 0, legacyPrice: nil).isEmpty)
    }

    // MARK: Asking

    func testOnlyRecentFillUpsWithoutPriceAreAsked() {
        let now = 100 * day
        let open = FuelFill(id: now - h, at: now - h, fromPct: 20.0, toPct: 90.0)
        XCTAssertEqual(FuelPrices.toAsk([open], now), open)
        var asked = open; asked.asked = true
        XCTAssertNil(FuelPrices.toAsk([asked], now))
        var priced = open; priced.price = 1.8
        XCTAssertNil(FuelPrices.toAsk([priced], now))
        var old = open; old.at = now - 4 * day
        XCTAssertNil(FuelPrices.toAsk([old], now))
    }

    func testRecentChargesAreAskedOnceEvenAtAKnownPlace() {
        let now = 100 * day
        let s = ChargeSession(id: 1, start: now - 3 * h, end: now - h, startPct: 20.0, endPct: 80.0, kwh: 40.0, peakKw: nil, mode: "Slow",
                              lat: nil, lon: nil, address: nil, source: nil, placeId: "home")
        XCTAssertEqual(ChargeLog.toAsk([s], now), s)
        var asked = s; asked.asked = true
        XCTAssertNil(ChargeLog.toAsk([asked], now))
        var old = s; old.end = now - 4 * day
        XCTAssertNil(ChargeLog.toAsk([old], now))
        XCTAssertTrue(ChargeSession.fromJson(asked.toJson())!.asked)
        XCTAssertFalse(ChargeSession.fromJson(s.toJson())!.asked)
    }

    func testAFillUpSurvivesTheTripThroughJson() {
        let f = FuelFill(id: 5, at: 4, fromPct: 12.5, toPct: 97.0, price: 1.849, source: FuelFill.trips, legacy: true, asked: true, lat: 48.1, lon: 2.3)
        XCTAssertEqual(FuelFill.fromJson(f.toJson()), f)
        let bare = FuelFill(id: 5, at: 5, fromPct: 12.5, toPct: 97.0)
        XCTAssertEqual(FuelFill.fromJson(bare.toJson()), bare)
        XCTAssertEqual(bare.liters(50.0)!, 42.25, accuracy: 1e-9)
        XCTAssertNil(bare.liters(nil))
    }

    // MARK: The store (iOS only: the same flow the app goes through)

    func testTheStoreFollowsTheGaugeAndTheAnswers() {
        let store = MemoryStore()
        FuelLog.start(store, "VIN1")
        defer { FuelLog.start(MemoryStore(), nil) }
        var st = Demo.status()   // any status: only the fuel level and its time matter here
        st.energyType = "Fuel"
        st.fuelPct = 20
        st.updatedAtMillis = 1000
        FuelLog.observe(st)
        XCTAssertTrue(FuelLog.fills.isEmpty)
        st.fuelPct = 90
        st.updatedAtMillis = 2000
        FuelLog.observe(st)
        XCTAssertEqual(FuelLog.fills.count, 1)
        XCTAssertNotNil(store.string("fills_VIN1"))
        FuelLog.setPrice(2000, 1.9)
        XCTAssertEqual(FuelLog.fills.first?.price, 1.9)
        XCTAssertTrue(FuelLog.fills.first!.asked)
        // Left empty: no price, and the fill-up stays (it borrows the nearest price).
        FuelLog.setPrice(2000, nil)
        XCTAssertNil(FuelLog.fills.first?.price)
        XCTAssertEqual(FuelLog.fills.count, 1)
    }

    /// Only cars with a tank are asked for prices: a fully electric car (or one not read yet) sees nothing new.
    func testOnlyCarsWithATankAreAskedForPrices() {
        XCTAssertTrue(FuelPrices.asks("Fuel"))
        XCTAssertTrue(FuelPrices.asks("Hybrid"))
        XCTAssertFalse(FuelPrices.asks("Electric"))
        XCTAssertFalse(FuelPrices.asks(nil))
    }
}
