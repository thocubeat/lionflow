import XCTest
@testable import LionFlowCore

/// The battery level at a stop comes from the owner's own driving, like the range "Your driving".
final class OwnDrivingTests: XCTestCase {
    private let now: Int64 = 1_800_000_000_000
    private let day: Int64 = 86_400_000
    private func trip(_ daysAgo: Int64, _ km: Double, _ kwh: Double, _ speed: Double) -> Trip {
        Trip(id: "t\(daysAgo)-\(km)", startMillis: now - daysAgo * day, endMillis: now - daysAgo * day + 3_600_000,
             distanceKm: km, durationSec: km / speed * 3600, kwh: kwh, avgKwhPer100: nil, avgSpeedKmh: speed)
    }

    func testTheLevelAgreesWithTheRangeOfYourDriving() {
        // Winter: 26 kWh/100 km the last weeks; the summer's long trips at 16 must not count.
        var trips = [trip(2, 60, 15.6, 60), trip(5, 40, 10.4, 60)]
        for i in 1...6 { trips.append(trip(150 + Int64(i), 200, 32, 80)) }
        let m = Consumption.of(trips, energyType: "Electric", batteryKwh: 73, now: now)
        XCTAssertTrue(m.own)
        XCTAssertEqual(m.trips, 2)
        // At the speed the trips were driven (counted a tenth higher), the model gives their own consumption back.
        XCTAssertEqual(m.at(66), 26, accuracy: 0.001)
        XCTAssertEqual(RealRange.estimate(trips, batteryPct: 80, energyType: "Electric", usableKwh: 73, now: now)?.kwhPer100 ?? 0, 26, accuracy: 0.001)
    }

    func testTooLittleDrivingAndHybridsAsBefore() {
        let few = [trip(1, 20, 4, 60)]
        XCTAssertFalse(Consumption.of(few, energyType: "Electric", batteryKwh: 73, now: now).own)
        XCTAssertEqual(Consumption.of(few, energyType: "Electric", batteryKwh: 73, now: now).trips, 0)
        XCTAssertFalse(Consumption.of([trip(1, 100, 20, 60)], energyType: "Hybrid", batteryKwh: 12, now: now).own)
    }
}
