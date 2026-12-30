import XCTest
@testable import LionFlowCore

/// Charging only at the networks the user picked, and what happens where none of them is within reach.
/// The same tests as in the Android app (NetworksTest.kt).
final class NetworksTests: XCTestCase {
    func testOneNameForEachNetwork() {
        XCTAssertEqual(Networks.of("IONITY Lier", "IONITY GmbH", 59.7), "Ionity")
        // The operator says it, not the place it stands at.
        XCTAssertEqual(Networks.of("Circle K Sira", "Recharge AS", 58.4), "Recharge")
        XCTAssertEqual(Networks.of("Circle K Sira", "", 58.4), "Circle K")
        XCTAssertEqual(Networks.of("Lillehammer", "Mer Norway AS", 61.1), "Mer")
        XCTAssertEqual(Networks.of("Shell Recharge Lengerich", "", 52.2), "Shell Recharge")
        XCTAssertEqual(Networks.of("A1", "Fastned Deutschland GmbH & Co. KG", 53.0), "Fastned")
        XCTAssertEqual(Networks.of("Holdorf", "E.ON Drive Infrastructure GmbH", 52.6), "E.ON")
        // Everyday words are not networks.
        XCTAssertEqual(Networks.of("Station de recharge Mairie", "", 48.1), "")
        XCTAssertEqual(Networks.of("Boulogne-sur-Mer", "Izivia", 50.7), "Izivia")
        // One LionFlow doesn't know keeps its own name, without the kind of company.
        XCTAssertEqual(Networks.of("Parkhaus", "Stadtwerke Kiel AG", 54.3), "Stadtwerke Kiel")
    }

    // 500 km at 90 km/h, a point each kilometre. From 80 to 20 % the car gets 228 km.
    private let road = RouteData([Double](repeating: 60.0, count: 501), (0...500).map { 5.0 + Double($0) / 55.6 }, (0...500).map { Double($0) },
                                 (0...500).map { Double($0) / 1.5 }, [Double](repeating: 90.0, count: 501))
    private let model = Consumption.Model(factor: 1.0, trips: 0)

    private func at(_ km: Int, _ network: String, _ price: Double? = nil) -> PlanCharger {
        PlanCharger(id: "\(network)-\(km)", name: "\(network) \(km)", operator: network, lat: 60.0, lon: 5.0, kw: 300.0, points: 6, idx: km, km: Double(km), offKm: 0.0,
                    price: price, currency: price == nil ? "" : "kr", free: nil, network: network)
    }

    private func plan(_ chargers: [PlanCharger], _ picked: String..., target: Int = 80) -> Plan {
        let only: Set<String>? = picked.isEmpty ? nil : Set(chargers.filter { picked.contains($0.network) }.map { $0.id })
        let o = PlanOptions(startPct: 80.0, minPct: 20, targetPct: target, batteryKwh: 73.0, carMaxKw: 150.0)
        return TripPlanner.plan(road, road.energy(1.0), chargers, o, [], [], model, [], only: only)
    }

    private func kms(_ p: Plan) -> [Int] { p.stops.map { Int($0.charger.km) } }

    func testOnlyThePickedOnes() {
        let all = [at(150, "Ionity", 5.32), at(200, "Mer", 4.0), at(220, "Tesla", 5.42), at(350, "Ionity", 5.32), at(420, "Tesla", 5.42)]
        let p = plan(all, "Ionity")
        XCTAssertTrue(p.ok)
        XCTAssertEqual(kms(p), [150, 350])
        XCTAssertFalse(p.stops.contains { $0.other })
        for s in p.stops where s.alternatives.contains(where: { $0.network == "Ionity" }) {
            XCTAssertTrue(s.alternatives.allSatisfy { $0.network == "Ionity" })
        }
        // Two networks: either will do.
        XCTAssertFalse(plan(all, "Ionity", "Tesla").stops.contains { $0.other })
    }

    func testTheCheapestOtherWhereNoneIsWithinReach() {
        // Between the two of Ionity it is 300 km: too far. The one at 160 km is the cheapest, but leads nowhere.
        let all = [at(150, "Ionity", 5.32), at(160, "Lidl", 3.0), at(300, "Kople", 6.12), at(340, "Mer", 6.49), at(345, "Recharge", 6.79), at(360, "Unknown"), at(450, "Ionity", 5.32)]
        let p = plan(all, "Ionity")
        XCTAssertTrue(p.ok)
        XCTAssertEqual(kms(p), [150, 300])
        XCTAssertEqual(p.stops.map { $0.other }, [false, true])
        // Charged fuller at the first one, the car gets to the next without another network.
        XCTAssertFalse(plan(all, "Ionity", target: 100).stops.contains { $0.other })
    }

    func testWithNothingPickedNothingChanges() {
        let all = [at(150, "Ionity"), at(200, "Mer"), at(220, "Tesla"), at(350, "Ionity"), at(420, "Tesla")]
        let p = plan(all)
        XCTAssertTrue(p.ok)
        XCTAssertFalse(p.stops.contains { $0.other })
        XCTAssertEqual(kms(p), kms(plan(all, "Ionity", "Mer", "Tesla")))
    }

    func testNoChargerAtAllIsStillNoTrip() {
        XCTAssertFalse(plan([at(150, "Ionity")], "Ionity").ok)
        XCTAssertFalse(plan([], "Ionity").ok)
    }

    /** The choice is kept, and the trip's screen knows which chargers to show. */
    @MainActor func testTheChoiceIsKept() {
        let suite = "lionflow-networks-test-" + UUID().uuidString
        defer { UserDefaults().removePersistentDomain(forName: suite) }
        let store = SettingsStore(UserDefaults(suiteName: suite)!)
        func planner() -> Planner { Planner(settings: store, pricesJson: "{}", status: { nil }, trips: { [] }, myPos: { nil }) }
        let p = planner()
        XCTAssertTrue(p.wanted(at(1, "Mer")))
        XCTAssertTrue(p.networkRows().contains { $0.name == "Ionity" })
        p.pickNetworks(["Recharge", "Ionity"])
        let again = planner()
        XCTAssertEqual(again.networks, ["Ionity", "Recharge"])
        XCTAssertTrue(again.wanted(at(1, "Ionity")))
        XCTAssertFalse(again.wanted(at(1, "Mer")))
        again.pickNetworks([])
        XCTAssertTrue(planner().networks.isEmpty)
    }
}
