import XCTest
@testable import LionFlowCore

final class CarTripsTests: XCTestCase {
    private let min: Int64 = 60_000
    private let h: Int64 = 3_600_000
    // 30 December 2026 00:00 UTC.
    private let day: Int64 = 1_798_588_800_000

    private func trip(_ id: String, _ start: Int64, _ end: Int64, _ km: Double) -> Trip {
        Trip(id: id, startMillis: start, endMillis: end, distanceKm: km, durationSec: Double(end - start) / 1000, kwh: nil, avgKwhPer100: nil, avgSpeedKmh: nil)
    }

    // The carmaker's trips: two drives in the day, 27 and 26 km.
    private var server: [Trip] {
        [trip("s2", day + 11 * h + 33 * min, day + 12 * h + 3 * min, 25.5),
         trip("s1", day + 7 * h + 46 * min, day + 8 * h + 17 * min, 27.3)]
    }

    func testADriveOnlySeenLateIsNotAddedWhenTheCarmakersTripsCoverIt() {
        // The car reported at 12:54 the day before and next at 23:56: 53 km, its start estimated at 22:46.
        let own = [trip("car-1", day + 22 * h + 46 * min, day + 23 * h + 56 * min, 53.0)]
        XCTAssertEqual(CarTrips.extra(server, own, ["car-1": day - 11 * h + 54 * min]), [])
        // Saved before the earliest start was kept: a day back is looked at.
        XCTAssertEqual(CarTrips.extra(server, own, ["car-1": day + 23 * h + 56 * min - 24 * h]), [])
        // Without a window (seen live), nothing at that time: it is kept.
        XCTAssertEqual(CarTrips.extra(server, own, [:]), own)
    }

    func testADriveTheCarmakerDoesntHaveIsKept() {
        // 120 km since the last report, the carmaker only has 53 of them: another drive, kept.
        let own = [trip("car-2", day + 21 * h, day + 23 * h + 40 * min, 120.0)]
        XCTAssertEqual(CarTrips.extra(server, own, ["car-2": day]), own)
        // At the same time as one of the carmaker's trips: left out.
        let same = [trip("car-3", day + 7 * h + 50 * min, day + 8 * h + 20 * min, 27.0)]
        XCTAssertEqual(CarTrips.extra(server, same, [:]), [])
    }
}
