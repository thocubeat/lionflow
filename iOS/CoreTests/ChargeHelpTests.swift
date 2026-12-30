import XCTest
@testable import LionFlowCore

/// Why the car isn't charging: what holds it back on purpose comes first, then what is wrong.
/// The same tests as in the Android app (ChargeHelpTest.kt).
final class ChargeHelpTests: XCTestCase {
    private func car(_ status: String, plugged: Bool = true, level: Int = 38) throws -> VehicleStatus {
        VehicleStatus.parse(try JSONObject(
            "{\"energies\":[{\"type\":\"Electric\",\"level\":\(level),\"autonomy\":117,\"extension\":{\"electric\":{\"charging\":{\"plugged\":\(plugged),\"status\":\"\(status)\"}}}}]}"), nil)
    }

    private func why(_ st: VehicleStatus, scheduled: Bool = false, held: Bool = false, outside: Bool = false, low: Bool = false, stuck: Int = 0) -> ChargeHelp.Why? {
        ChargeHelp.why(st, scheduled: scheduled, heldAtLimit: held, outsideTimes: outside, low12v: low, stuck: stuck)
    }

    func testNothingToSayWhenAllIsWell() throws {
        XCTAssertNil(why(try car("InProgress")))
        XCTAssertNil(why(try car("Disconnected", plugged: false)))
        XCTAssertNil(why(try car("Finished", level: 100)))
        XCTAssertNil(why(try car("InProgress", level: 98), stuck: 300))   // the last per cents take their time
    }

    func testWhatHoldsItBack() throws {
        XCTAssertEqual(why(try car("Stopped"), scheduled: true), .schedule)
        XCTAssertEqual(why(try car("Stopped"), scheduled: true, held: true), .limit)
        XCTAssertEqual(why(try car("Stopped"), scheduled: true, outside: true), .times)
        XCTAssertEqual(why(try car("Stopped"), low: true), .low12v)
        XCTAssertEqual(why(try car("Disconnected")), .unknown)
    }

    func testFaults() throws {
        XCTAssertEqual(why(try car("Failure"), scheduled: true), .fault)
        XCTAssertEqual(why(try car("Failure", plugged: false)), .fault)
        XCTAssertEqual(why(try car("InProgress"), stuck: 60), .noPower)
        XCTAssertNil(why(try car("InProgress"), stuck: 59))
    }

    private func at(_ text: String) -> Int64 {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = ChargePower.timeZone
        f.dateFormat = "dd.MM.yyyy HH:mm"
        return Int64((f.date(from: text)?.timeIntervalSince1970 ?? 0) * 1000)
    }

    private func line(_ t: String, _ level: Int, _ status: String = "InProgress", residual: String = "null") -> String {
        "\(t) level=\(level) residual=\(residual) status=\(status) type=null plugged=true preheat=false"
    }

    func testHowLongTheLevelHasStoodStill() {
        let now = at("30.12.2026 19:28")
        XCTAssertEqual(ChargeHelp.stuckMinutes([line("30.12 18:00", 38), line("30.12 17:50", 38, "Stopped")], now), 88)
        // Another detail changed in between, the level didn't: from the first of them.
        XCTAssertEqual(ChargeHelp.stuckMinutes([line("30.12 19:00", 38, residual: "17.1"), line("30.12 17:30", 38, residual: "17.0"), line("30.12 17:00", 37)], now), 118)
        // The energy went up: it does charge.
        XCTAssertEqual(ChargeHelp.stuckMinutes([line("30.12 19:00", 38, residual: "17.6"), line("30.12 17:30", 38, residual: "17.0")], now), 0)
        XCTAssertEqual(ChargeHelp.stuckMinutes([line("30.12 18:00", 38, "Stopped")], now), 0)
        XCTAssertEqual(ChargeHelp.stuckMinutes([], now), 0)
        // Over New Year: the line has no year.
        XCTAssertEqual(ChargeHelp.stuckMinutes([line("31.12 23:30", 40)], at("01.01.2027 01:00")), 90)
    }
}
