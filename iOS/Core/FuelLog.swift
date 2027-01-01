import Foundation

/// One fill-up: the fuel gauge went up from `fromPct` to `toPct`. Seen live from the car's reports (`FuelFill.live`),
/// or between two trips (`FuelFill.trips`: the gauge at a trip's start is clearly higher than at the end of the one
/// before), in which case it sits just before the trip it showed up on. A port of the Android app's FuelLog.kt.
struct FuelFill: Equatable, Identifiable {
    static let live = "live"
    static let trips = "trips"
    /// Not a fill-up: the starting price, the oldest record, for the trips before the first fill-up found.
    static let start = "start"
    static let startId: Int64 = 1

    /** When it was first seen (live) or the start of the trip it showed up on: it stays the same. */
    var id: Int64
    /** Where it sits among the trips: the trips after it are priced with it. */
    var at: Int64
    var fromPct: Double
    var toPct: Double
    /** What a litre cost, or nil when no price was given. */
    var price: Double? = nil
    var source: String = FuelFill.live
    /** Made from the saved trips the first time this version ran; its price (if any) is the old fuel price setting. */
    var legacy = false
    /** The price was given, or the question was put away: LionFlow doesn't ask again. */
    var asked = false
    var lat: Double? = nil
    var lon: Double? = nil

    /** The litres it took, from the gauge and the tank size (nil without a tank size). */
    func liters(_ tankLiters: Double?) -> Double? {
        guard let tank = tankLiters, tank > 0 else { return nil }
        return (toPct - fromPct) / 100 * tank
    }

    func toJson() -> JSONObject {
        let j = JSONObject()
        j.put("id", id)
        j.put("at", at)
        j.put("from", fromPct)
        j.put("to", toPct)
        j.put("source", source)
        j.put("legacy", legacy)
        j.put("asked", asked)
        if let p = price { j.put("price", p) }
        if let la = lat { j.put("lat", la) }
        if let lo = lon { j.put("lon", lo) }
        return j
    }

    static func fromJson(_ j: JSONObject) -> FuelFill? {
        guard j.has("id"), let from = j.num("from"), let to = j.num("to") else { return nil }
        let id = j.optLong("id")
        return FuelFill(id: id, at: j.has("at") ? j.optLong("at") : id, fromPct: from, toPct: to, price: j.num("price"),
                        source: j.optString("source", FuelFill.live), legacy: j.optBoolean("legacy", false),
                        asked: j.optBoolean("asked", false), lat: j.num("lat"), lon: j.num("lon"))
    }
}

/** The price per litre a trip is counted at. `borrowed`: its own fill-up has no price, so another fill-up's is used. */
struct FuelPrice: Equatable {
    var perLiter: Double
    var borrowed: Bool
}

/** The fuel cost of some trips. `borrowed`: some of it is counted at a price borrowed from another fill-up. */
struct FuelCost: Equatable {
    var total: Double
    var borrowed: Bool
}

/** The fuel gauge as last seen, and the fill-up still going on (the gauge may rise over a few reports). */
struct FuelGauge: Equatable {
    var t: Int64
    var pct: Double
    var openId: Int64? = nil
    var openT: Int64 = 0
}

/** What one report of the fuel gauge changed: a new fill-up, or a higher level for the one going on. */
enum GaugeChange: Equatable {
    case new(id: Int64, fromPct: Double, toPct: Double)
    case grow(id: Int64, toPct: Double)
}

/** The rules, without storage: which price a trip gets, spotting fill-ups live and in the trips. */
enum FuelPrices {
    /** The gauge has to rise this much (points) to count as a fill-up, so it doesn't jump at noise. */
    static let minJump = 5.0
    /** Reports this close after a fill-up was seen, with the gauge still rising, belong to the same fill-up. */
    static let openMs: Int64 = 30 * 60_000
    /** Fill-ups and charges are asked about for this long after they happen. */
    static let askMs: Int64 = 3 * 24 * 3_600_000
    private static let slackMs: Int64 = 15 * 60_000

    private static func ascending(_ fills: [FuelFill]) -> [FuelFill] { stableSorted(fills) { $0.at < $1.at } }

    /// The price for fuel burned at `t`: the price of the fill-up before it (the line just below it in the history).
    /// Without one (no price given, or not a real fill-up), the price is taken as unchanged: the nearest older priced
    /// fill-up is borrowed, or, when there is none, the nearest newer one.
    /// A fill-up from the first run without a price borrows the newest price instead. Nil when no fill-up has a price.
    static func at(_ t: Int64, _ fills: [FuelFill]) -> FuelPrice? {
        let asc = ascending(fills)
        let i = asc.lastIndex { $0.at <= t } ?? -1
        let base: FuelFill? = i >= 0 ? asc[i] : nil
        if let p = base?.price { return FuelPrice(perLiter: p, borrowed: false) }
        let priced = asc.filter { $0.price != nil }
        guard let newest = priced.last else { return nil }
        if let b = base, b.legacy { return FuelPrice(perLiter: newest.price!, borrowed: true) }
        let older = i > 0 ? asc[..<i].last { $0.price != nil } : nil
        let newer = asc[(i + 1)...].first { $0.price != nil }
        guard let pick = older ?? newer else { return nil }
        return FuelPrice(perLiter: pick.price!, borrowed: true)
    }

    private static func time(_ t: Trip) -> Int64? { t.startMillis ?? t.endMillis }

    /** A trip's fuel cost, or nil without litres or without any price. */
    static func trip(_ t: Trip, _ fills: [FuelFill]) -> FuelCost? {
        guard let l = t.liters, l > 0, let when = time(t), let p = at(when, fills) else { return nil }
        return FuelCost(total: l * p.perLiter, borrowed: p.borrowed)
    }

    /** These trips' fuel cost, or nil when none of them can be priced. */
    static func trips(_ trips: [Trip], _ fills: [FuelFill]) -> FuelCost? {
        let each = trips.compactMap { trip($0, fills) }
        if each.isEmpty { return nil }
        return FuelCost(total: each.reduce(0.0) { $0 + $1.total }, borrowed: each.contains { $0.borrowed })
    }

    /** The average of the prices given, for figures that can't be split by trip (the fuel since new). */
    static func average(_ fills: [FuelFill]) -> Double? {
        let p = fills.compactMap { $0.price }
        return p.isEmpty ? nil : p.reduce(0.0, +) / Double(p.count)
    }

    /** One report of the gauge. Returns how the gauge stands now, and the fill-up it showed, if any. */
    static func watch(_ g: FuelGauge?, _ t: Int64, _ pct: Double) -> (FuelGauge, GaugeChange?) {
        guard let g = g else { return (FuelGauge(t: t, pct: pct), nil) }
        if t <= g.t { return (g, nil) }
        let open: Int64? = g.openId.flatMap { t - g.openT <= openMs ? $0 : nil }
        if let o = open, pct > g.pct { return (FuelGauge(t: t, pct: pct, openId: o, openT: t), .grow(id: o, toPct: pct)) }
        if pct - g.pct >= minJump { return (FuelGauge(t: t, pct: pct, openId: t, openT: t), .new(id: t, fromPct: g.pct, toPct: pct)) }
        return (FuelGauge(t: t, pct: pct, openId: open, openT: open != nil ? g.openT : 0), nil)
    }

    /// The fill-ups the trips show, merged into `fills`. One already seen live around then takes its place and gauge
    /// from the trips; a new one goes in just before the trip it showed up on. One from before `legacyBefore` (when
    /// this version first ran) is a first-run fill-up: it gets `legacyPrice`, the old fuel price setting, and isn't
    /// asked about.
    static func mergeTrips(_ fills: [FuelFill], _ trips: [Trip], legacyBefore: Int64, legacyPrice: Double?) -> [FuelFill] {
        let sorted = stableSorted(trips.filter { $0.startMillis != nil }) { $0.startMillis! < $1.startMillis! }
        var out = fills
        if sorted.count > 1 {
            for i in 1..<sorted.count {
                let prev = sorted[i - 1]
                let cur = sorted[i]
                guard let a = prev.fuelEndPct, let b = cur.fuelStartPct, b - a >= minJump else { continue }
                let start = cur.startMillis!
                let from = (prev.endMillis ?? prev.startMillis!) - slackMs
                let to = cur.endMillis ?? start
                if out.contains(where: { $0.source == FuelFill.trips && $0.id == start }) { continue }
                if let live = out.firstIndex(where: { $0.source == FuelFill.live && $0.at >= from && $0.at <= to }) {
                    var f = out[live]
                    f.at = start - 1
                    f.fromPct = min(f.fromPct, a)
                    f.toPct = max(f.toPct, b)
                    out[live] = f
                    continue
                }
                let legacy = start < legacyBefore
                let price = legacy ? legacyPrice.flatMap { $0 > 0 ? $0 : nil } : nil
                out.append(FuelFill(id: start, at: start - 1, fromPct: a, toPct: b, price: price, source: FuelFill.trips,
                                    legacy: legacy, asked: legacy))
            }
        }
        // Always a starting price as the oldest record, once there are trips with fuel figures (see the Kotlin
        // FuelPrices.mergeTrips): it moves back when older trips load, keeping its price, and is never asked about.
        let fuelTrips = sorted.filter { $0.liters != nil || $0.fuelStartPct != nil }
        if let firstTrip = fuelTrips.first, let first = firstTrip.startMillis {
            let oldest = min(first, out.filter { $0.source != FuelFill.start }.map { $0.at }.min() ?? first) - 1
            if let i = out.firstIndex(where: { $0.source == FuelFill.start }) {
                if oldest < out[i].at { out[i].at = oldest }
            } else {
                let legacy = first < legacyBefore
                let gauge = firstTrip.fuelStartPct ?? 0
                out.append(FuelFill(id: FuelFill.startId, at: oldest, fromPct: gauge, toPct: gauge,
                                    price: legacy ? legacyPrice.flatMap { $0 > 0 ? $0 : nil } : nil,
                                    source: FuelFill.start, legacy: legacy, asked: true))
            }
        }
        return stableSorted(out) { $0.at > $1.at }
    }

    /// Whether LionFlow asks for prices at all: only for cars with a tank (petrol, diesel, mild and plug-in hybrids).
    /// A fully electric car (or one not read yet) sees no price questions, on Home or as a notification, as before.
    static func asks(_ energyType: String?) -> Bool { energyType == "Fuel" || energyType == "Hybrid" }

    /** The newest fill-up still to ask about: no price yet, not put away, from the last few days. */
    static func toAsk(_ fills: [FuelFill], _ now: Int64) -> FuelFill? {
        fills.filter { !$0.asked && $0.price == nil && now - $0.at >= 0 && now - $0.at <= askMs }.max { $0.at < $1.at }
    }
}

/// The fill-ups of each car, kept on the phone with the charging log (the same store, so they go into backups with it).
enum FuelLog {
    private static let lock = NSRecursiveLock()
    private static var prefs: KeyValueStore?
    private static var realPrefs: KeyValueStore?
    private static var vin = ""
    private static var realVin = ""
    private static func k(_ name: String) -> String { vin.isEmpty ? name : "\(name)_\(vin)" }

    /** Newest first. */
    private(set) static var fills: [FuelFill] = []

    /** Told (on any thread) when the fill-ups changed. */
    static var onChange: (() -> Void)?
    static var clock: () -> Int64 = { nowMillis() }
    private static func changed() { onChange?() }

    static func start(_ store: KeyValueStore, _ currentVin: String?) {
        lock.lock()
        prefs = store
        vin = currentVin ?? ""
        fills = load()
        lock.unlock()
        changed()
    }

    /** Demo mode: the sample fill-ups in the demo's own store; the real log is untouched. */
    static func enterDemo(_ demoStore: KeyValueStore, _ demoVin: String, _ list: [FuelFill]) {
        lock.lock()
        if realPrefs == nil {
            realPrefs = prefs
            realVin = vin
        }
        prefs = demoStore
        vin = demoVin
        demoStore.set(k("gauge"), nil)
        demoStore.set(k("fillsSince"), "1")
        lock.unlock()
        save(list)
    }

    static func exitDemo() {
        lock.lock()
        guard let p = realPrefs else { lock.unlock(); return }
        prefs = p
        vin = realVin
        realPrefs = nil
        fills = load()
        lock.unlock()
        changed()
    }

    /** Reads the fill-ups again from the store (after a backup was put back). */
    static func reload() {
        lock.lock()
        fills = load()
        lock.unlock()
        changed()
    }

    static func setVin(_ v: String) {
        lock.lock()
        vin = v
        fills = load()
        lock.unlock()
        changed()
    }

    /** A report from the car: a clear rise of the fuel gauge is a fill-up. Cars that don't send the level are left to the trips. */
    static func observe(_ st: VehicleStatus) {
        lock.lock()
        defer { lock.unlock() }
        guard let p = prefs, let t = st.updatedAtMillis else { return }
        guard let pct = st.fuelPct ?? (st.energyType == "Fuel" ? st.batteryPct : nil), pct >= 0, pct <= 100 else { return }
        let (g, change) = FuelPrices.watch(loadGauge(), t, pct)
        let j = JSONObject()
        j.put("t", g.t)
        j.put("pct", g.pct)
        if let o = g.openId {
            j.put("openId", o)
            j.put("openT", g.openT)
        }
        p.set(k("gauge"), j.toString())
        switch change {
        case .new(let id, let from, let to)?:
            save([FuelFill(id: id, at: id, fromPct: from, toPct: to, lat: st.lat, lon: st.lon)] + load())
        case .grow(let id, let to)?:
            save(load().map { f in
                guard f.id == id, f.source == FuelFill.live else { return f }
                var e = f
                e.toPct = to
                return e
            })
        case nil:
            break
        }
    }

    /// The trips loaded: add the fill-ups they show. Those from before this version first ran (also ones found later,
    /// when older trips load) get the old fuel price setting.
    static func syncTrips(_ trips: [Trip], _ oldPrice: Double) {
        lock.lock()
        defer { lock.unlock() }
        guard let p = prefs, trips.count >= 2 else { return }
        var since = Int64(p.string(k("fillsSince")) ?? "") ?? 0
        if since <= 0 {
            since = clock()
            p.set(k("fillsSince"), String(since))
        }
        let before = load()
        // The same rounding as the Android app, which kept the old setting as a float.
        let merged = FuelPrices.mergeTrips(before, trips, legacyBefore: since, legacyPrice: Double((oldPrice * 1000).roundToLong) / 1000.0)
        if merged != before { save(merged) }
    }

    /** Sets a fill-up's price by hand (nil: no price). It is no longer a first-run fill-up then. */
    static func setPrice(_ id: Int64, _ price: Double?) {
        save(load().map { f in
            guard f.id == id else { return f }
            var e = f
            e.price = price
            e.asked = true
            e.legacy = false
            return e
        })
    }

    /** Not now: the question isn't put again for this fill-up. */
    static func dismiss(_ id: Int64) {
        save(load().map { f in
            guard f.id == id else { return f }
            var e = f
            e.asked = true
            return e
        })
    }

    private static func load() -> [FuelFill] {
        guard let a = try? JSONArray(prefs?.string(k("fills")) ?? "[]") else { return [] }
        return a.objects().compactMap { FuelFill.fromJson($0) }
    }

    private static func loadGauge() -> FuelGauge? {
        guard let text = prefs?.string(k("gauge")), let j = try? JSONObject(text), j.has("t"), let pct = j.num("pct") else { return nil }
        return FuelGauge(t: j.optLong("t"), pct: pct, openId: j.has("openId") ? j.optLong("openId") : nil, openT: j.optLong("openT", 0))
    }

    private static func save(_ list: [FuelFill]) {
        lock.lock()
        let sorted = Array(stableSorted(list) { $0.at > $1.at }.prefix(500))
        fills = sorted
        let a = JSONArray()
        for f in sorted { a.put(f.toJson()) }
        prefs?.set(k("fills"), a.toString())
        lock.unlock()
        changed()
    }
}
