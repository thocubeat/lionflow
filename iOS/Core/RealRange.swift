import Foundation

/// Range from the owner's own driving: the battery's level now at the consumption of the trips that have their
/// energy, the last 30 days (or all of them when the last 30 days hold less than 50 km). Short trips (under 5 km)
/// are left out when there are enough longer ones: a cold start and a warm-up use a lot for few kilometres, which
/// says little about how far a full battery goes. The car's own figure is often far too high, as it assumes mild
/// weather and gentle driving.
enum RealRange {
    struct Estimate: Equatable {
        let km: Double
        let kwhPer100: Double
    }

    private static let day: Int64 = 86_400_000
    /// Trips shorter than this are left out (see above).
    static let shortKm = 5.0

    /// `energyType` as the car reports it: only fully electric cars, as a hybrid's trips also burn fuel.
    static func estimate(_ trips: [Trip], batteryPct: Double?, energyType: String, usableKwh: Double, now: Int64 = nowMillis()) -> Estimate? {
        guard energyType == "Electric", let pct = batteryPct, pct > 0, usableKwh > 0 else { return nil }
        guard let average = per100(used(trips, now: now)) else { return nil }
        return Estimate(km: pct / 100.0 * usableKwh / average * 100, kwhPer100: average)
    }

    /// What these trips used on average (kWh/100 km); nil when they are too few or the figure can't be right.
    static func per100(_ used: [Trip]) -> Double? {
        let km = used.reduce(0.0) { $0 + $1.distanceKm }
        let kwh = used.reduce(0.0) { $0 + ($1.kwh ?? 0) }
        guard km >= 50, kwh > 0 else { return nil }
        let value = kwh / km * 100
        return value >= 8 && value <= 45 ? value : nil
    }

    /// The trips the estimate is made from (see above).
    static func used(_ trips: [Trip], now: Int64 = nowMillis()) -> [Trip] {
        let all = trips.filter { ($0.kwh ?? 0) > 0 && $0.distanceKm > 0 }
        let longer = all.filter { $0.distanceKm >= shortKm }
        let withEnergy = longer.reduce(0.0) { $0 + $1.distanceKm } >= 50 ? longer : all
        let recent = withEnergy.filter { ($0.startMillis ?? 0) >= now - 30 * day }
        return recent.reduce(0.0) { $0 + $1.distanceKm } >= 50 ? recent : withEnergy
    }
}
