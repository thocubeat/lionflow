import XCTest
@testable import LionFlowCore

/// The places the trip planner's search shows before anything is typed, and what other servers get to know.
final class PlannerPlacesTests: XCTestCase {
    private let suite = "lionflow-planner-test-" + UUID().uuidString

    override func tearDown() {
        UserDefaults().removePersistentDomain(forName: suite)
        super.tearDown()
    }

    private func place(_ n: Int) -> Place { Place(name: "P\(n)", detail: "", lat: 59.0 + Double(n) / 10, lon: 10.0) }

    @MainActor private func planner(_ recent: [Place]) -> Planner {
        let store = SettingsStore(UserDefaults(suiteName: suite)!)
        let list = JSONArray()
        for p in recent { list.put(PlanStore.place(p)) }
        store.setRaw("planRecent", list.toString())
        return Planner(settings: store, pricesJson: "{}", status: { nil }, trips: { [] }, myPos: { nil })
    }

    @MainActor func testTheLatestTenWithoutTheFavourites() {
        let p = planner((1...14).map { place($0) })
        XCTAssertEqual(p.latest.map { $0.name }, (1...10).map { "P\($0)" })
        // A favourite has its own place in the search, and the next one moves up.
        p.toggleSaved(place(2))
        XCTAssertEqual(p.latest.map { $0.name }, ["P1"] + (3...11).map { "P\($0)" })
        p.removeRecent(place(1))
        XCTAssertEqual(p.latest.map { $0.name }, (3...12).map { "P\($0)" })
        // No longer a favourite: back among the latest.
        p.toggleSaved(place(2))
        XCTAssertEqual(p.latest.first?.name, "P2")
    }

    @MainActor func testTheSearchOpensAndCloses() {
        let p = planner([])
        p.begin()
        XCTAssertTrue(p.open)
        XCTAssertEqual(p.field, 1)
        // Nothing was picked: back on the map.
        p.leaveSearch()
        XCTAssertFalse(p.open)
        XCTAssertEqual(p.field, -1)
        // A new stop that stays empty goes again.
        p.begin()
        p.to = place(1)
        p.newVia()
        XCTAssertEqual(p.field, 2)
        XCTAssertEqual(p.vias.count, 1)
        p.leaveSearch()
        XCTAssertTrue(p.vias.isEmpty)
        XCTAssertTrue(p.open)
        XCTAssertEqual(p.field, -1)
    }

    func testAPositionIsRoundedToAboutOneKilometre() {
        XCTAssertEqual(Http.about(59.913868), 59.91, accuracy: 0.000001)
        XCTAssertEqual(Http.about(-3.70379), -3.7, accuracy: 0.000001)
    }
}
