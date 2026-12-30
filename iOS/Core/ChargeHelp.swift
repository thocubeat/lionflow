import Foundation

/// Why the car isn't charging, as far as what it reports tells: something that holds it back on purpose (a scheduled
/// start, LionFlow's limit or charging times), a fault the car reports itself, or no power although it says it charges.
/// The same as in the Android app (model/ChargeHelp.kt).
enum ChargeHelp {
    enum Why {
        case schedule, limit, times, fault, noPower, low12v, unknown
        /** Something the user (or LionFlow for them) set holds it back: nothing is wrong. */
        var onPurpose: Bool { self == .schedule || self == .limit || self == .times }
    }

    /** So long at the same level means no power comes in: even a 2 kW socket fills 1 % in about 20 minutes. */
    static let stuckMin = 60

    /// Nil when nothing is wrong: it charges, it is full, or it isn't plugged in.
    /// - stuck: how many minutes it says it has charged without the level going up (see `stuckMinutes`)
    static func why(_ st: VehicleStatus, scheduled: Bool, heldAtLimit: Bool, outsideTimes: Bool, low12v: Bool, stuck: Int) -> Why? {
        if st.energyType == "Fuel" { return nil }
        let pct = st.batteryPct ?? 0
        if st.isCharging { return stuck >= stuckMin && pct < 97 ? .noPower : nil }
        if st.chargingStatus == "Failure" { return .fault }
        if !st.plugged || st.chargingStatus == "Finished" || pct >= 99 { return nil }
        if heldAtLimit { return .limit }
        if outsideTimes { return .times }
        if scheduled { return .schedule }
        return low12v ? .low12v : .unknown
    }

    private static func field(_ line: String, _ name: String) -> String {
        guard let r = line.range(of: " \(name)=") else { return "" }
        return String(line[r.upperBound...].prefix { $0 != " " })
    }

    /// Minutes from the first report of the level the car charges at now, to its newest report at `reportedAt`; 0 when
    /// the energy in the battery went up meanwhile. `history` is ChargePower's list, newest first; a report that says
    /// the same as the one before isn't in it again.
    static func stuckMinutes(_ history: [String], _ reportedAt: Int64?) -> Int {
        guard let now = history.first, let at = reportedAt else { return 0 }
        let level = field(now, "level")
        let same = history.prefix { field($0, "status") == "InProgress" && field($0, "level") == level }
        guard let first = same.last else { return 0 }
        if let before = Double(field(first, "residual")), let after = Double(field(now, "residual")), after > before + 0.25 { return 0 }
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = ChargePower.timeZone
        let numbers = first.prefix(11).split { !("0"..."9").contains($0) }.compactMap { Int($0) }   // "30.12 18:00"
        guard numbers.count == 4 else { return 0 }
        let end = Date(timeIntervalSince1970: Double(at) / 1000)
        var c = DateComponents()
        c.year = cal.component(.year, from: end)
        c.day = numbers[0]; c.month = numbers[1]; c.hour = numbers[2]; c.minute = numbers[3]
        guard var since = cal.date(from: c) else { return 0 }
        // The lines have no year: one that would lie ahead is from last year.
        if since > end.addingTimeInterval(60) {
            c.year = (c.year ?? 0) - 1
            guard let earlier = cal.date(from: c) else { return 0 }
            since = earlier
        }
        return min(max(Int(end.timeIntervalSince(since) / 60), 0), 100_000)
    }
}
