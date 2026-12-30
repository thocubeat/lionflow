import SwiftUI

// The trip planner on the Map tab, in the order it is used: the search (favourites, saved trips, the latest places),
// the trip's addresses with a row of choices under them, and the plan: what it comes to, the battery along the way
// and the stops on a line. Everything that explains or fine-tunes is one tap away, not on the page.
// The same screens as in the Android app (ui/screens/TripPlan.kt).

func placeName(_ p: Place) -> String {
    p.detail.isEmpty && (p.name == "Car's position" || p.name == "My position" || p.name == "Where the car was") ? tr(p.name) : p.name
}

private func planDur(_ minutes: Double) -> String {
    let m = max(minutes.roundToInt, 0)
    return m >= 60 ? "\(m / 60) h \(m % 60) min" : "\(m) min"
}

private func planMoney(_ v: Double, _ cur: String) -> String {
    cur == "€" || cur == "£" || cur == "CHF" ? Fmt.fixed(v, 2) + " " + cur : "\(v.roundToInt) \(cur)"
}

private func chargerLine(_ c: PlanCharger, _ s: AppSettings) -> String {
    var bits: [String] = []
    if !c.operator.isEmpty && !c.name.lowercased().contains(c.operator.lowercased()) { bits.append(c.operator) }
    if c.kw > 0 { bits.append("\(c.kw.roundToInt) kW") }
    if let f = c.free { bits.append(tr(c.points >= f && c.points > 0 ? "\(f) of \(c.points) free" : "\(f) free")) }
    bits.append(fmtDistance(c.km, s))
    if let p = c.price { bits.append(Fmt.fixed(p, 2) + " " + c.currency + "/kWh") }
    return bits.joined(separator: " · ")
}

/** Stay steps: 5 min up to 30, 10 min up to 1 h, then 1 h 30 min and half hours (2 h, 2 h 30 min …). */
private func stayMore(_ m: Int) -> Int { m < 30 ? (m / 5 + 1) * 5 : m < 60 ? (m / 10 + 1) * 10 : m < 90 ? 90 : (m / 30 + 1) * 30 }
private func stayLess(_ m: Int) -> Int { max(m <= 30 ? ((m - 1) / 5) * 5 : m <= 60 ? ((m - 1) / 10) * 10 : m <= 90 ? 60 : ((m - 1) / 30) * 30, 0) }
private func stayText(_ m: Int) -> String { m < 60 ? "\(m) min" : m % 60 == 0 ? "\(m / 60)h" : "\(m / 60)h \(m % 60)m" }

private func clockOf(_ ms: Int64) -> String {
    let p = Calendar.current.dateComponents([.hour, .minute], from: Date(timeIntervalSince1970: Double(ms) / 1000))
    return TimeFmt.hm(p.hour ?? 0, p.minute ?? 0)
}

/** The time so many minutes after leaving, with the day when that is another day than the one of leaving. */
@MainActor private func clockAt(_ p: Planner, _ minutes: Double) -> String {
    let start = p.departMillis()
    let at = start + Int64(minutes.roundToInt) * 60_000
    let day = Date(timeIntervalSince1970: Double(at) / 1000)
    if Calendar.current.isDate(day, inSameDayAs: Date(timeIntervalSince1970: Double(start) / 1000)) { return clockOf(at) }
    let f = DateFormatter()
    f.locale = L10n.locale
    f.dateFormat = "EEE"
    return f.string(from: day) + " " + clockOf(at)
}

/** A grey rounded box, the look of every group of rows in the planner. */
private struct PlanBox<Content: View>: View {
    @Environment(\.lf) private var c
    var color: Color? = nil
    @ViewBuilder var content: () -> Content
    var body: some View {
        VStack(alignment: .leading, spacing: 0) { content() }
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(color ?? c.raised))
    }
}

/** A round button that is only a symbol; `label` is what it is called for those who can't see it. */
struct IconSpot: View {
    let icon: String
    let label: String
    let tint: Color
    var size: CGFloat = 19
    var box: CGFloat = 44
    let action: () -> Void
    var body: some View {
        Button(action: action) { LfIcon(icon, tint, size).frame(width: box, height: box).contentShape(Rectangle()) }
            .buttonStyle(LfPress())
            .accessibilityLabel(Text(verbatim: tr(label)))
    }
}

/** "412 km · 2 charging stops" */
private func tripLine(_ t: SavedTrip, _ s: AppSettings) -> String {
    fmtDistance(t.totalKm, s) + " · " + tr(t.stops == 0 ? "no charging stops" : t.stops == 1 ? "1 charging stop" : "\(t.stops) charging stops")
}

private struct Heading: View {
    @Environment(\.lf) private var c
    let text: String
    var body: some View {
        T(text).font(.system(size: 13, weight: .semibold)).foregroundColor(c.muted)
            .padding(.horizontal, 20).padding(.top, 18).padding(.bottom, 8)
    }
}

// ---------------- the search ----------------

/// Finds an address for the trip: a box to type in, and under it the favourites, the saved trips and the latest places
/// until something is typed. A place that is tapped goes straight into the trip.
struct PlanSearch: View {
    @ObservedObject var p: Planner
    @EnvironmentObject private var model: AppModel
    @Environment(\.lf) private var c
    /** Which address is looked for (see `Planner.field`). */
    let which: Int
    @State private var query = ""
    @FocusState private var typing: Bool

    private var typed: String { query.trimmingCharacters(in: .whitespaces) }
    private var carName: String { tr(model.ui.status?.lat != nil ? "Car's position" : "My position") }

    private var hint: String {
        if which == 0 { return p.from.map { placeName($0) } ?? carName }
        if which == 1 { return p.to.map { placeName($0) } ?? tr("Where to?") }
        let i = which - 2
        if p.vias.indices.contains(i), let v = p.vias[i] { return placeName(v) }
        return tr("Add a stop on the way")
    }

    private var found: [Place] {
        let q = typed.lowercased()
        if q.count < 2 { return [] }
        var rows: [Place] = []
        let kept = p.saved.filter { $0.name.lowercased().contains(q) || $0.detail.lowercased().contains(q) }
        for place in kept + p.results where !rows.contains(where: { $0.name == place.name && $0.detail == place.detail }) { rows.append(place) }
        return Array(rows.prefix(10))
    }

    private func pick(_ place: Place?) {
        typing = false
        p.choose(place)
    }

    var body: some View {
        VStack(spacing: 0) {
            box
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    if typed.count >= 2 { answers } else { kept }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.bottom, 20)
            }
        }
        .onAppear { DispatchQueue.main.asyncAfter(deadline: .now() + 0.15) { typing = true } }
    }

    private var box: some View {
        HStack(spacing: 0) {
            IconSpot(icon: "chevron.left", label: "Back", tint: c.text) { typing = false; p.leaveSearch() }
            TextField("", text: $query, prompt: Text(verbatim: hint))
                .focused($typing)
                .disableAutocorrection(true)
                .submitLabel(.search)
                .font(.system(size: 16))
                .foregroundColor(c.text)
                .accentColor(c.accentInk)
                .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                .onChange(of: query) { q in
                    if q.count > 80 { query = String(q.prefix(80)) }
                    p.search(q)
                }
                .onSubmit { if let first = found.first { pick(first) } }
            if !query.isEmpty { IconSpot(icon: LfIcons.close, label: "Remove", tint: c.muted, size: 16) { query = ""; p.clearSearch() } }
        }
        .padding(.horizontal, 4)
        .frame(minHeight: 54)
        .background(Capsule().fill(c.card))
        .overlay(Capsule().strokeBorder(c.line2, lineWidth: 1))
        .softShadow(c, 6)
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
    }

    @ViewBuilder private var answers: some View {
        let rows = found
        ForEach(Array(rows.enumerated()), id: \.offset) { _, place in
            let isSaved = p.isSaved(place)
            PlaceRow(icon: isSaved ? "star.fill" : LfIcons.pin, tint: isSaved ? c.orangeInk : c.accentInk, name: place.name, detail: place.detail, saved: isSaved,
                     onStar: { p.toggleSaved(place) }, onRemove: nil) { pick(place) }
        }
        if rows.isEmpty { T(p.searching ? "Searching…" : "No places found").font(LfType.body).foregroundColor(c.muted).padding(20) }
    }

    /** What is there before anything is typed: the favourites, the saved trips and the latest places. */
    @ViewBuilder private var kept: some View {
        if which == 0 {
            PlaceRow(icon: LfIcons.car, tint: c.orangeInk, name: carName, detail: "", saved: nil, onStar: {}, onRemove: nil) { pick(nil) }
        }
        if !p.saved.isEmpty {
            Heading(text: "Favourites")
            tiles {
                ForEach(Array(p.saved.enumerated()), id: \.offset) { _, place in
                    Tile(name: place.name, detail: place.detail, icon: "star.fill", iconLabel: "Remove from saved places", tint: c.orangeInk, onIcon: { p.toggleSaved(place) }) { pick(place) }
                }
            }
        }
        if which == 1 && !p.savedTrips.isEmpty {
            Heading(text: "Saved trips")
            tiles {
                ForEach(p.savedTrips) { t in
                    Tile(name: t.name, detail: tripLine(t, model.prefs), icon: LfIcons.close, iconLabel: "Delete", tint: c.muted, onIcon: { p.deleteTrip(t.id) }) { typing = false; p.openTrip(t) }
                }
            }
        }
        latest
    }

    @ViewBuilder private var latest: some View {
        let rows = p.latest
        if !rows.isEmpty {
            Heading(text: "Recent")
            ForEach(Array(rows.enumerated()), id: \.offset) { _, place in
                PlaceRow(icon: LfIcons.clock, tint: c.text2, name: place.name, detail: place.detail, saved: false,
                         onStar: { p.toggleSaved(place) }, onRemove: { p.removeRecent(place) }) { pick(place) }
            }
        } else if p.saved.isEmpty {
            T("Type an address or a place. Tap the star to save one.").font(LfType.small).foregroundColor(c.muted).ownHeight().padding(20)
        }
    }

    private func tiles<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) { content() }.padding(.horizontal, 16)
        }
    }
}

/** A place in a list: tap it to go there, the star keeps it, the cross takes it off the list. */
private struct PlaceRow: View {
    @Environment(\.lf) private var c
    let icon: String
    let tint: Color
    let name: String
    let detail: String
    let saved: Bool?
    let onStar: () -> Void
    let onRemove: (() -> Void)?
    let onClick: () -> Void

    var body: some View {
        HStack(spacing: 0) {
            HStack(spacing: 14) {
                LfIcon(icon, tint, 16).frame(width: 36, height: 36).background(Circle().fill(c.raised))
                VStack(alignment: .leading, spacing: 1) {
                    Plain(name).font(.system(size: 15, weight: .medium)).foregroundColor(c.text).lineLimit(1)
                    if !detail.isEmpty { Plain(detail).font(LfType.tiny).foregroundColor(c.muted).lineLimit(1) }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .frame(minHeight: 56)
            .tap(onClick)
            if let remove = onRemove { IconSpot(icon: LfIcons.close, label: "Remove from recent places", tint: c.icon, size: 14, box: 40, action: remove) }
            if let s = saved {
                IconSpot(icon: s ? "star.fill" : "star", label: s ? "Remove from saved places" : "Save this place", tint: s ? c.orangeInk : c.icon, size: 18, box: 40, action: onStar)
            }
        }
        .padding(.leading, 16)
        .padding(.trailing, 8)
    }
}

/** A favourite or a saved trip: a small card in a row that scrolls sideways. */
private struct Tile: View {
    @Environment(\.lf) private var c
    let name: String
    let detail: String
    let icon: String
    let iconLabel: String
    let tint: Color
    let onIcon: () -> Void
    let onClick: () -> Void

    var body: some View {
        HStack(spacing: 0) {
            VStack(alignment: .leading, spacing: 1) {
                Plain(name).font(LfType.label).foregroundColor(c.text).lineLimit(1)
                if !detail.isEmpty { Plain(detail).font(LfType.tiny).foregroundColor(c.muted).lineLimit(1) }
            }
            .frame(maxWidth: .infinity, minHeight: 60, alignment: .leading)
            .tap(onClick)
            IconSpot(icon: icon, label: iconLabel, tint: tint, size: 15, box: 40, action: onIcon)
        }
        .padding(.leading, 14)
        .padding(.trailing, 2)
        .frame(width: 184)
        .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(c.card))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(c.line, lineWidth: 1))
    }
}

// ---------------- the trip's addresses and the choices under them ----------------

/// From, the stops on the way and the destination, on a line from top to bottom. Tap one to change it; with stops on
/// the way, take one by its handle and drag it to change the order.
struct TripStops: View {
    @ObservedObject var p: Planner
    @EnvironmentObject private var model: AppModel
    @Environment(\.lf) private var c
    let onBack: () -> Void
    /** Three stops and a plan under them would leave little of the map: they fold into one line until tapped. */
    @State private var unfolded = false
    /** A stop being dragged by its handle: its place in the list (-1 = none) and how far it went. */
    @State private var dragging = -1
    @State private var dragY: CGFloat = 0
    private let rowH: CGFloat = 46

    private var count: Int { p.vias.count + 1 }
    private var folded: Bool { p.vias.count > 1 && p.plan != nil && !unfolded }
    private var canDrag: Bool { p.to != nil && !p.vias.isEmpty && !folded }

    var body: some View {
        HStack(alignment: .top, spacing: 0) {
            IconSpot(icon: "chevron.left", label: "Close the trip", tint: c.text, action: onBack)
            VStack(spacing: 0) {
                fromLine
                if folded {
                    StopLine(dot: c.muted, up: true, down: true, name: tr("\(p.vias.count) stops"), onOpen: { unfolded = true }) { LfIcon("chevron.down", c.muted, 14).padding(.trailing, 8) }
                    StopLine(dot: c.accentInk, up: true, down: false, name: p.to.map { placeName($0) } ?? tr("Where to?"), onOpen: { p.edit(1) }) { EmptyView() }
                } else {
                    ForEach(0..<count, id: \.self) { pos in stop(pos) }
                }
            }
            IconSpot(icon: "arrow.up.arrow.down", label: "Swap start and destination", tint: c.text2, size: 17) { p.turnAround() }
        }
        .padding(4)
        .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(c.card))
        .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).strokeBorder(c.line, lineWidth: 1))
        .softShadow(c, 8)
    }

    private var fromLine: some View {
        let carHere = model.ui.status?.lat != nil
        return StopLine(dot: c.orangeInk, up: false, down: true, name: p.from.map { placeName($0) } ?? tr(carHere ? "Car's position" : "My position"), onOpen: { p.edit(0) }) {
            if p.from != nil {
                IconSpot(icon: LfIcons.car, label: carHere ? "Start from the car's position now" : "Start from my position now", tint: c.orangeInk, size: 17, box: 40) { p.startAtCar() }
            }
        }
    }

    private func name(_ pos: Int) -> String {
        if pos == count - 1 { return p.to.map { placeName($0) } ?? tr("Where to?") }
        return p.vias[pos].map { placeName($0) } ?? tr("Via")
    }

    private func stop(_ pos: Int) -> some View {
        let last = pos >= count - 1
        return StopLine(dot: last ? c.accentInk : c.muted, up: true, down: !last, name: pos < count ? name(pos) : "", onOpen: { p.edit(last ? 1 : pos + 2) }) {
            if !last { IconSpot(icon: LfIcons.close, label: "Remove this stop", tint: c.icon, size: 14, box: 38) { p.dropVia(pos) } }
            if canDrag { handle(pos) }
        }
        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(pos == dragging ? c.raised : Color.clear))
        .offset(y: pos == dragging ? dragY : shift(pos))
        .zIndex(pos == dragging ? 1 : 0)
    }

    private func handle(_ pos: Int) -> some View {
        LfIcon("line.3.horizontal", c.icon, 16)
            .frame(width: 34, height: 40)
            .contentShape(Rectangle())
            .gesture(DragGesture(minimumDistance: 2, coordinateSpace: .global)
                .onChanged { g in dragging = pos; dragY = g.translation.height }
                .onEnded { _ in
                    let to = target()
                    let from = dragging
                    dragging = -1
                    dragY = 0
                    if from >= 0, to >= 0, to != from { p.moveStop(from, to) }
                })
            .accessibilityLabel(Text(verbatim: tr("Drag to change the order")))
    }

    /** Where the stop being dragged would land. */
    private func target() -> Int {
        if dragging < 0 { return -1 }
        return min(max(dragging + Int((dragY / rowH).rounded()), 0), count - 1)
    }

    /** While a stop is dragged, the other rows make room for it. */
    private func shift(_ pos: Int) -> CGFloat {
        if dragging < 0 || pos == dragging { return 0 }
        let t = target()
        if pos > dragging && pos <= t { return -rowH }
        if pos >= t && pos < dragging { return rowH }
        return 0
    }
}

/** One address on the line: its dot, with the line going up and down from it. */
private struct StopLine<End: View>: View {
    @Environment(\.lf) private var c
    let dot: Color
    let up: Bool
    let down: Bool
    let name: String
    let onOpen: () -> Void
    @ViewBuilder var end: () -> End

    var body: some View {
        HStack(spacing: 0) {
            HStack(spacing: 13) {
                ZStack {
                    VStack(spacing: 18) {
                        dash(up)
                        dash(down)
                    }
                    Circle().strokeBorder(dot, lineWidth: 3).frame(width: 13, height: 13)
                }
                .frame(width: 20, height: 46)
                Plain(name).font(.system(size: 15, weight: .medium)).foregroundColor(c.text).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
            }
            .tap(onOpen)
            end()
        }
        .frame(height: 46)
    }

    private func dash(_ on: Bool) -> some View {
        VStack(spacing: 3) {
            ForEach(0..<3, id: \.self) { _ in Circle().fill(on ? c.bar : Color.clear).frame(width: 2.5, height: 2.5) }
        }
        .frame(maxHeight: .infinity)
    }
}

/** What can be chosen for the trip, as one row of buttons: when to leave, the options, there and back, a stop more, and planning it again. */
struct TripChoices: View {
    @ObservedObject var p: Planner
    @Environment(\.lf) private var c
    let onOptions: () -> Void
    @State private var pickTime = false
    @State private var pickNetworks = false

    /** "Ionity, Recharge", or "Ionity +2" when there are more; none picked: what the button is for. */
    private var networkText: String {
        let list = p.networks.sorted()
        switch list.count {
        case 0: return tr("Charging networks")
        case 1, 2: return list.joined(separator: ", ")
        default: return "\(list[0]) +\(list.count - 1)"
        }
    }

    private var dep: Int64? { p.departAt.flatMap { $0 > nowMillis() ? $0 : nil } }

    private var leaveText: String {
        guard let dep = dep else { return tr("Now") }
        let d = Date(timeIntervalSince1970: Double(dep) / 1000)
        if Calendar.current.isDateInToday(d) { return clockOf(dep) }
        let f = DateFormatter()
        f.locale = L10n.locale
        f.dateFormat = "EEE"
        return f.string(from: d) + " " + clockOf(dep)
    }

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                Choice(icon: LfIcons.clock, text: leaveText, label: tr("Leave at") + " " + leaveText, on: dep != nil) { pickTime = true }
                Choice(icon: "slider.horizontal.3", text: tr("Trip options"), action: onOptions)
                Choice(icon: LfIcons.plug, text: networkText, label: tr("Charging networks") + " " + p.networks.sorted().joined(separator: ", "), on: !p.networks.isEmpty) { pickNetworks = true }
                Choice(icon: "repeat", text: tr("Round trip"), on: p.roundTrip) { p.setRound(!p.roundTrip) }
                if p.to != nil && p.vias.count < 3 { Choice(icon: LfIcons.plus, text: tr("Add stop")) { p.newVia() } }
                if p.plan != nil { Choice(icon: LfIcons.refresh, text: tr("Plan again")) { p.go() } }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 4)
        }
        .sheet(isPresented: $pickTime) {
            DepartSheet(current: dep, onSet: { p.setDepart($0); pickTime = false }, onClose: { pickTime = false })
        }
        .background(Color.clear.sheet(isPresented: $pickNetworks) { NetworkSheet(p: p) { pickNetworks = false } })
    }
}

/** Which charging networks to use: a tick for each one along the route, with how many chargers it has there and its price. */
private struct NetworkSheet: View {
    @ObservedObject var p: Planner
    @Environment(\.lf) private var c
    let onClose: () -> Void
    @State private var picked: Set<String>
    @State private var all = false

    init(p: Planner, onClose: @escaping () -> Void) {
        self.p = p
        self.onClose = onClose
        _picked = State(initialValue: p.networks)
    }

    var body: some View {
        let rows = p.networkRows()
        // What was picked before stays in sight, however few chargers it has here.
        let shown = all ? rows : rows.enumerated().filter { $0.offset < 12 || p.networks.contains($0.element.name) }.map { $0.element }
        VStack(spacing: 0) {
            VStack(alignment: .leading, spacing: 4) {
                T("Charging networks").font(LfType.stat).foregroundColor(c.text)
                T("Only charge at the ones you tick. With none ticked, all are used.").font(LfType.small).foregroundColor(c.muted).ownHeight()
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 20).padding(.top, 22).padding(.bottom, 12)
            ScrollView {
                VStack(spacing: 0) {
                    ForEach(shown) { r in row(r) }
                    if shown.count < rows.count {
                        T("Show all (\(rows.count))").font(.system(size: 13, weight: .semibold)).foregroundColor(c.accentInk)
                            .padding(.horizontal, 18).padding(.vertical, 14)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .tap { all = true }
                    }
                }
                .padding(.vertical, 6)
                .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(c.raised))
                .padding(.horizontal, 16)
                .padding(.bottom, 12)
            }
            HStack(spacing: 10) {
                if !picked.isEmpty { SecondaryButton("All networks") { picked = [] } }
                PrimaryButton("Done") { onClose() }
            }
            .padding(16)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .background(c.card.ignoresSafeArea())
        // Also when the sheet is pulled down.
        .onDisappear { p.pickNetworks(picked) }
    }

    private func row(_ r: Planner.NetworkRow) -> some View {
        let on = picked.contains(r.name)
        return Button(action: { if on { picked.remove(r.name) } else { picked.insert(r.name) } }) {
            HStack(spacing: 14) {
                LfIcon(on ? "checkmark.square.fill" : "square", on ? c.accentInk : c.muted, 21)
                VStack(alignment: .leading, spacing: 1) {
                    Plain(r.name).font(.system(size: 15, weight: .medium)).foregroundColor(c.text).lineLimit(1)
                    if r.count > 0 { T("\(r.count) along the route").font(LfType.tiny).foregroundColor(c.muted) }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                if let price = r.price { Plain(Fmt.fixed(price, 2) + " " + r.currency + "/kWh").font(LfType.small).foregroundColor(c.text2) }
            }
            .padding(.horizontal, 18).padding(.vertical, 6)
            .frame(minHeight: 52)
            .contentShape(Rectangle())
        }
        .buttonStyle(LfPress())
        .accessibilityLabel(Text(verbatim: r.name))
        .accessibilityAddTraits(on ? [.isSelected] : [])
    }
}

/** The trip needs a network that wasn't picked: why, and what would make it work without. */
private struct OtherNetworks: View {
    @ObservedObject var p: Planner
    @Environment(\.lf) private var c

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 10) {
                LfIcon(LfIcons.plug, c.orangeInk, 17)
                T("Not possible with only \(p.networks.sorted().joined(separator: ", "))").font(LfType.label).foregroundColor(c.text).ownHeight()
            }
            T("Where none of them is within reach, LionFlow uses the cheapest other charger that gets you on.").font(LfType.small).foregroundColor(c.text2).ownHeight()
            if let t = p.networkTarget { SecondaryButton("Charge to \(t) % to use only yours") { p.setTarget(t) } }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(c.raised))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(c.orange, lineWidth: 1))
    }
}

private struct Choice: View {
    @Environment(\.lf) private var c
    let icon: String
    let text: String
    var label: String? = nil
    var on = false
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 7) {
                LfIcon(icon, on ? c.onAccent : c.accentInk, 15)
                Plain(text).font(.system(size: 13, weight: .semibold)).foregroundColor(on ? c.onAccent : c.text).lineLimit(1)
            }
            .padding(.horizontal, 14)
            .frame(minHeight: 40)
            .background(Capsule().fill(on ? c.accent : c.card))
            .overlay(Capsule().strokeBorder(on ? c.accent : c.line, lineWidth: 1))
            .softShadow(c, 4)
            .contentShape(Capsule())
        }
        .buttonStyle(LfPress())
        .accessibilityLabel(Text(verbatim: label ?? text))
        .accessibilityAddTraits(on ? [.isSelected] : [])
    }
}

/** The battery numbers, the stays and the way back, on a sheet of their own. */
struct TripOptionsSheet: View {
    @ObservedObject var p: Planner
    @Environment(\.lf) private var c
    let onClose: () -> Void

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                T("Trip options").font(LfType.stat).foregroundColor(c.text).frame(maxWidth: .infinity, alignment: .leading)
                IconSpot(icon: LfIcons.close, label: "Close", tint: c.muted, size: 18, action: onClose)
            }
            .padding(.leading, 20).padding(.trailing, 8).padding(.top, 14).padding(.bottom, 6)
            ScrollView {
                VStack(spacing: 14) {
                    battery
                    round
                    stays
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 24)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .background(c.card.ignoresSafeArea())
    }

    private var battery: some View {
        let start = p.startNow()
        return group(LfIcons.bolt, "Battery") {
            OptionRow(label: p.startPct == nil ? "Start with (car now)" : "Start with", value: "\(start) %",
                      onMinus: { p.setStart(((start - 1) / 5) * 5) }, onPlus: { p.setStart((start / 5 + 1) * 5) })
            if p.startPct != nil { link("Use the car's battery % now") { p.setStart(nil) } }
            OptionRow(label: "Never below", value: "\(p.minPct) %", onMinus: { p.setMin(p.minPct - 5) }, onPlus: { p.setMin(p.minPct + 5) })
            OptionRow(label: "Charge to", value: "\(p.targetPct) %", onMinus: { p.setTarget(p.targetPct - 5) }, onPlus: { p.setTarget(p.targetPct + 5) })
            // The car's top charging speed: worked out from its fast charges, or set by hand (e.g. "my car does 100 kW").
            OptionRow(label: "Top charging speed", value: speed, onMinus: { p.stepKw(false) }, onPlus: { p.stepKw(true) })
            if p.userKw > 0 { link("Work it out from my fast charges") { p.setKw(0) } }
        }
    }

    private var speed: String {
        if p.userKw > 0 { return "\(p.userKw) kW" }
        return p.carKw > 0 ? tr("Auto ({0} kW)").replacingOccurrences(of: "{0}", with: "\(p.carKw.roundToInt)") : tr("Auto")
    }

    /** Round trip: plan the drive back to the start too, after a stay at the destination. */
    private var round: some View {
        group("repeat", "Round trip") {
            HStack {
                T("Drive back to the start afterwards").font(LfType.body).foregroundColor(c.text2).frame(maxWidth: .infinity, alignment: .leading)
                LfToggle(on: p.roundTrip, label: "Round trip") { p.setRound($0) }
            }
            .padding(.horizontal, 14)
            .frame(minHeight: 48)
            if p.roundTrip {
                let m = p.destStay
                OptionRow(label: p.to.map { "Stay at \(placeName($0))" } ?? "Stay at the destination", value: stayText(m),
                          onMinus: { p.changeDestStay(stayLess(m)) }, onPlus: { p.changeDestStay(stayMore(m)) })
            }
        }
    }

    /** How long to stay at each stop on the way. */
    @ViewBuilder private var stays: some View {
        let rows = Array(p.vias.enumerated()).filter { $0.element != nil }
        if !rows.isEmpty {
            group(LfIcons.pin, "Via") {
                ForEach(rows, id: \.offset) { i, v in
                    let m = i < p.stays.count ? p.stays[i] : 0
                    let name = v.map { placeName($0) } ?? ""
                    OptionRow(label: "Stay at \(name)", value: stayText(m), onMinus: { p.setStay(i, stayLess(m)) }, onPlus: { p.setStay(i, stayMore(m)) })
                }
            }
        }
    }

    private func group<Content: View>(_ icon: String, _ title: String, @ViewBuilder _ content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 8) {
                LfIcon(icon, c.accentInk, 15)
                T(title).font(LfType.label).foregroundColor(c.text)
            }
            .padding(.horizontal, 14).padding(.vertical, 6)
            content()
        }
        .padding(.vertical, 8)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(c.raised))
    }

    private func link(_ text: String, _ action: @escaping () -> Void) -> some View {
        T(text).font(.system(size: 13, weight: .semibold)).foregroundColor(c.accentInk).padding(.horizontal, 14).padding(.vertical, 8).tap(action)
    }
}

/** Trips saved earlier: tap one to see it on the map, the cross deletes it. */
struct SavedTripsList: View {
    @ObservedObject var p: Planner
    @EnvironmentObject private var model: AppModel
    @Environment(\.lf) private var c
    var title = true
    let onOpen: (SavedTrip) -> Void

    var body: some View {
        if !p.savedTrips.isEmpty {
            VStack(alignment: .leading, spacing: 8) {
                if title { T("Saved trips").font(LfType.label).foregroundColor(c.text).padding(.leading, 4).padding(.top, 8) }
                PlanBox {
                    ForEach(p.savedTrips) { t in
                        HStack(spacing: 0) {
                            HStack(spacing: 10) {
                                LfIcon(LfIcons.route, c.accentInk, 18)
                                VStack(alignment: .leading, spacing: 1) {
                                    Plain(t.name).font(LfType.body).foregroundColor(c.text).lineLimit(1)
                                    Plain(tripLine(t, model.prefs))
                                        .font(LfType.tiny).foregroundColor(c.muted).lineLimit(1)
                                }
                                .frame(maxWidth: .infinity, alignment: .leading)
                            }
                            .frame(minHeight: 48)
                            .tap { onOpen(t) }
                            Button(action: { p.deleteTrip(t.id) }) { LfIcon(LfIcons.close, c.muted, 14).frame(width: 44, height: 44).contentShape(Rectangle()) }
                                .buttonStyle(LfPress())
                                .accessibilityLabel(Text(verbatim: tr("Delete")))
                        }
                        .padding(.leading, 14)
                        .padding(.trailing, 4)
                    }
                }
            }
        }
    }
}

private struct OptionRow: View {
    @Environment(\.lf) private var c
    let label: String
    let value: String
    let onMinus: () -> Void
    let onPlus: () -> Void
    var body: some View {
        HStack(spacing: 0) {
            T(label).font(LfType.body).foregroundColor(c.text2).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
            StepButton(icon: "minus", label: "Less", action: onMinus)
            Plain(value).font(LfType.label).foregroundColor(c.text).frame(minWidth: 64)
            StepButton(icon: LfIcons.plus, label: "More", action: onPlus)
        }
        .padding(.leading, 14)
        .padding(.trailing, 4)
    }
}

private struct StepButton: View {
    @Environment(\.lf) private var c
    let icon: String
    let label: String
    let action: () -> Void
    var body: some View {
        Button(action: action) { LfIcon(icon, c.accentInk, 16).frame(width: 40, height: 44).contentShape(Rectangle()) }
            .buttonStyle(LfPress())
            .accessibilityLabel(Text(verbatim: tr(label)))
    }
}

/** Pick the day (today and the next six) and the time to leave, or "Now". */
private struct DepartSheet: View {
    @Environment(\.lf) private var c
    let onSet: (Int64?) -> Void
    let onClose: () -> Void
    @State private var time: Date

    init(current: Int64?, onSet: @escaping (Int64?) -> Void, onClose: @escaping () -> Void) {
        self.onSet = onSet
        self.onClose = onClose
        _time = State(initialValue: current.map { Date(timeIntervalSince1970: Double($0) / 1000) } ?? Date().addingTimeInterval(15 * 60))
    }

    var body: some View {
        let past = time <= Date()
        VStack(spacing: 14) {
            T("Leave at").font(LfType.stat).foregroundColor(c.text)
            DatePicker("", selection: $time, in: Date()...Date().addingTimeInterval(6 * 86_400), displayedComponents: [.date, .hourAndMinute])
                .datePickerStyle(WheelDatePickerStyle())
                .labelsHidden()
                .environment(\.locale, L10n.locale)
            if past { T("That time has passed. Pick a later time or a later day.").font(LfType.tiny).foregroundColor(c.danger) }
            HStack(spacing: 18) {
                Button(action: { onSet(nil) }) { T("Now").font(LfType.label).foregroundColor(c.accentInk) }
                Spacer()
                Button(action: onClose) { T("Cancel").foregroundColor(c.muted) }
                Button(action: { onSet(Int64(time.timeIntervalSince1970 * 1000)) }) { T("Set").font(LfType.label).foregroundColor(past ? c.muted : c.accentInk) }
                    .disabled(past)
            }
        }
        .padding(24)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(c.bg.ignoresSafeArea())
    }
}

// ---------------- the plan ----------------

/** While there is no plan yet: what is being looked up, or what went wrong with a button to try again. */
struct PlanWaiting: View {
    @ObservedObject var p: Planner
    @Environment(\.lf) private var c
    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if let msg = p.busy {
                HStack(spacing: 12) { Busy(); T(msg).font(LfType.body).foregroundColor(c.text2) }
            } else {
                if let e = p.error { T(e).font(LfType.body).foregroundColor(c.danger).ownHeight() }
                PrimaryButton("Plan trip", icon: LfIcons.route, enabled: p.to != nil) { p.go() }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/** What the trip comes to: how long, when you are there, and the battery and the price at the end of it. */
struct PlanSummary: View {
    @ObservedObject var p: Planner
    @EnvironmentObject private var model: AppModel
    @Environment(\.lf) private var c

    var body: some View {
        if let plan = p.plan {
            VStack(alignment: .leading, spacing: 4) {
                HStack(alignment: .center) {
                    Plain(planDur(plan.totalMin)).font(LfType.display(28)).foregroundColor(c.text).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
                    if p.busy != nil { Busy() }
                    else if plan.ok { T("Arrive " + clockAt(p, plan.totalMin + Double(p.farStay))).font(.system(size: 17, weight: .semibold)).foregroundColor(c.accentInk).lineLimit(1) }
                }
                Plain(line(plan)).font(LfType.small).foregroundColor(c.muted).lineLimit(1)
                if let busy = p.busy {
                    T(busy).font(LfType.small).foregroundColor(c.accentInk)
                } else if plan.ok {
                    HStack(spacing: 8) {
                        PlanTag(text: tr("Arrive with \(plan.arrivePct.roundToInt) %"), bg: c.okBg, fg: c.okText, line: nil)
                        if let cost = plan.cost { PlanTag(text: "≈ " + planMoney(cost, plan.currency) + (plan.unpriced > 0 ? " +" : ""), bg: c.raised, fg: c.text2, line: nil) }
                    }
                    .padding(.top, 4)
                }
            }
        }
    }

    private func line(_ plan: Plan) -> String {
        let charging = plan.stops.filter { $0.kwh > 0.01 }.count
        var bits = [fmtDistance(plan.totalKm, model.prefs), tr(charging == 0 ? "No charging needed" : charging == 1 ? "1 stop" : "\(charging) stops")]
        if plan.chargeMin > 0 { bits.append(tr("\(planDur(Double(plan.chargeMin))) charging")) }
        return bits.joined(separator: " · ")
    }
}

/** Everything under the summary: the battery along the way, the other routes, what to do with the plan, the stops, and how it was worked out. */
struct PlanDetails: View {
    @ObservedObject var p: Planner
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var platform: Platform
    @Environment(\.lf) private var c
    let onOptions: () -> Void
    let onShow: (Double, Double) -> Void

    var body: some View {
        if let plan = p.plan {
            VStack(alignment: .leading, spacing: 16) {
                if let e = p.error { T(e).font(LfType.small).foregroundColor(c.danger).ownHeight() }
                if !plan.ok { cannot(plan) }
                if plan.ok { PlanButtons(p: p, plan: plan) }
                if !p.networks.isEmpty && plan.stops.contains(where: { $0.other }) { OtherNetworks(p: p) }
                BatteryLine(p: p, plan: plan)
                if p.alts.count > 1 { AltChooser(p: p) }
                if !p.ferryInfo.isEmpty { FerryRows(p: p) }
                StopList(p: p, plan: plan, onShow: onShow)
                if p.changed { undo }
                AboutPlan(p: p, plan: plan)
                T("Map: Apple Maps · Chargers © OpenStreetMap contributors · Route: OSRM, Valhalla (FOSSGIS) · Address search: Photon").font(.system(size: 10)).foregroundColor(c.muted).ownHeight()
                    .tap { platform.openUrl("https://www.openstreetmap.org/copyright") }
            }
        }
    }

    private var undo: some View {
        HStack(spacing: 8) {
            LfIcon("arrow.uturn.backward", c.accentInk, 15)
            T("Undo my changes to the stops").font(.system(size: 13, weight: .semibold)).foregroundColor(c.accentInk)
        }
        .padding(.horizontal, 6).padding(.vertical, 8)
        .tap { p.resetStops() }
    }

    private func cannot(_ plan: Plan) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            T(p.startNow() <= p.minPct ? "The start charge is at or below your minimum. Start with more, or lower the minimum."
                : "No fast charger within reach after \(fmtDistance(plan.failKm, model.prefs)). Lower the minimum, raise Charge to, charge more before, or pick a charger on the map.")
                .font(LfType.small).foregroundColor(c.text).ownHeight()
            SecondaryButton("Trip options", action: onOptions)
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(c.danger, lineWidth: 1))
    }
}

/// The battery from start to end as a line that falls while driving and jumps at each charging stop (numbered as on
/// the map and in the list), with the lowest the plan may go as a dotted line.
private struct BatteryLine: View {
    @ObservedObject var p: Planner
    @Environment(\.lf) private var c
    let plan: Plan

    /** About 160 points are plenty; the points around each stop are always there, so the jumps stay upright. */
    private func points(_ r: RouteData) -> [Int] {
        let every = max(1, r.size / 160)
        var out = Set(stride(from: 0, to: r.size, by: every))
        out.insert(r.size - 1)
        for st in plan.stops where st.kwh > 0.01 { out.insert(st.charger.idx - 1); out.insert(st.charger.idx) }
        return out.filter { $0 >= 0 && $0 < r.size }.sorted()
    }

    private var said: String {
        let legs = plan.stops.map { "\($0.arrivePct.roundToInt) % → \($0.leavePct.roundToInt) %" }
        return tr("Battery") + ": " + ((["\((plan.socAt.first ?? 0).roundToInt) %"] + legs + ["\(plan.arrivePct.roundToInt) %"]).joined(separator: ", "))
    }

    var body: some View {
        if let r = p.route, r.size > 1, plan.socAt.count == r.size, r.totalKm > 0 {
            VStack(spacing: 6) {
                GeometryReader { g in chart(r, g.size) }.frame(height: 84)
                HStack {
                    Plain("\((plan.socAt.first ?? 0).roundToInt) %")
                    Spacer()
                    Plain(plan.ok ? "\(plan.arrivePct.roundToInt) %" : "—")
                }
                .font(.system(size: 12, weight: .semibold)).foregroundColor(c.text2)
            }
            .padding(.horizontal, 14).padding(.top, 12).padding(.bottom, 10)
            .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(c.raised))
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(Text(verbatim: said))
        }
    }

    private func chart(_ r: RouteData, _ size: CGSize) -> some View {
        let top: CGFloat = 14
        let h = size.height - top
        func at(_ i: Int, _ pct: Double) -> CGPoint {
            CGPoint(x: CGFloat(r.km[i] / r.totalKm) * size.width, y: top + h * CGFloat(1 - pct / 100))
        }
        let spots = points(r).map { at($0, plan.socAt[$0]) }
        let line = Path { q in q.addLines(spots) }
        let area = Path { q in
            q.move(to: CGPoint(x: 0, y: size.height))
            for s in spots { q.addLine(to: s) }
            q.addLine(to: CGPoint(x: size.width, y: size.height))
            q.closeSubpath()
        }
        let low = at(0, Double(p.minPct)).y
        let dotted = Path { q in
            q.move(to: CGPoint(x: 0, y: low))
            q.addLine(to: CGPoint(x: size.width, y: low))
        }
        let stops = Array(plan.stops.enumerated()).filter { $0.element.charger.idx >= 0 && $0.element.charger.idx < r.size }
        // On a very long trip the stops lie close: one that would cover the number before it is a small dot.
        var small = Set<Int>()
        var before: CGFloat = -1000
        for (n, st) in stops {
            let x = at(st.charger.idx, 0).x
            if x - before < 18 { small.insert(n) } else { before = x }
        }
        let dots = small
        return ZStack(alignment: .topLeading) {
            area.fill(LinearGradient(colors: [c.accentInk.opacity(0.32), c.accentInk.opacity(0.02)], startPoint: .top, endPoint: .bottom))
            dotted.stroke(c.danger.opacity(0.7), style: StrokeStyle(lineWidth: 1, dash: [3, 5]))
            line.stroke(c.accentInk, style: StrokeStyle(lineWidth: 2.5, lineCap: .round, lineJoin: .round))
            ForEach(stops, id: \.offset) { n, st in
                let spot = at(st.charger.idx, st.leavePct)
                if dots.contains(n) {
                    Circle().fill(st.other ? c.orange : c.accent).frame(width: 8, height: 8).position(spot)
                } else {
                    Plain("\(n + 1)").font(.system(size: 11, weight: .bold)).foregroundColor(st.other ? Color(hex: 0xFF0D0E10) : c.onAccent)
                        .frame(width: 18, height: 18)
                        .background(Circle().fill(st.other ? c.orange : c.accent))
                        .overlay(Circle().strokeBorder(c.raised, lineWidth: 2).padding(-2))
                        .position(x: min(max(spot.x, 9), size.width - 9), y: min(max(spot.y, 9), size.height - 9))
                }
            }
        }
    }
}

/** Off you go (with the charging stops and the places on the way as stops), or keep the trip for later. */
private struct PlanButtons: View {
    @ObservedObject var p: Planner
    @EnvironmentObject private var platform: Platform
    let plan: Plan
    @State private var askSave = false
    @State private var askMaps = false
    @State private var savedFor: Double? = nil

    var body: some View {
        let saved = savedFor == plan.totalMin
        HStack(spacing: 10) {
            if p.googleMapsUrl() != nil { navigate }
            SecondaryButton(saved ? "Trip saved" : "Save trip") { if !saved { askSave = true } }
                .confirmationDialog(Text(verbatim: tr("Save trip")), isPresented: $askSave, titleVisibility: .visible) {
                    Button(tr("Exactly as planned now")) { if p.saveTrip(true) { savedFor = plan.totalMin } }
                    Button(tr("Plan again when opened")) { if p.saveTrip(false) { savedFor = plan.totalMin } }
                    Button(tr("Cancel"), role: .cancel) {}
                } message: {
                    Text(verbatim: tr("Exactly as planned now") + ": " + tr("Opens at once with this route, these stops, times and battery %.") + "\n\n" +
                        tr("Plan again when opened") + ": " + tr("Keeps the places. Opening it plans again from the car's position and battery % at that time."))
                }
        }
    }

    /** Google Maps takes all the stops; Apple Maps takes one stop at a time. */
    private var navigate: some View {
        PrimaryButton("Navigate", icon: "location.fill") { askMaps = true }
            .confirmationDialog(Text(verbatim: tr("Navigate")), isPresented: $askMaps, titleVisibility: .visible) {
                if let google = p.googleMapsUrl() { Button(tr("Navigate in Google Maps")) { platform.openUrl(google) } }
                if let apple = p.appleMapsUrl() {
                    Button(tr(apple.firstStop ? "Navigate to the first stop in Apple Maps" : "Navigate in Apple Maps")) { platform.openUrl(apple.url) }
                }
                Button(tr("Cancel"), role: .cancel) {}
            }
    }
}

/** The trip from top to bottom: the start, the charging stops and the places on the way as they come, and the destination. */
private struct StopList: View {
    @ObservedObject var p: Planner
    @Environment(\.lf) private var c
    let plan: Plan
    let onShow: (Double, Double) -> Void

    /** One thing along the way: a charging stop, or a place the user asked to pass through. */
    private enum Step: Identifiable {
        case via(Int, Place, Int)
        case stop(Int, Stop)
        var id: String {
            switch self {
            case .via(let n, _, _): return "via\(n)"
            case .stop(_, let st): return "stop" + st.charger.id
            }
        }
    }

    /** Charging stops and the places the user asked to pass through, in the order they come along the road. */
    private func steps() -> [Step] {
        var vias: [(Place, Double, Int, Int)] = []
        if let rt = p.route {
            for (k, v) in p.planVias.enumerated() { vias.append((v, rt.km[Geo.project(rt, v.lat, v.lon).idx], k < p.planStays.count ? p.planStays[k] : 0, k)) }
            vias = stableSorted(vias) { $0.1 < $1.1 }
        }
        var out: [Step] = []
        var vi = 0
        for (i, st) in plan.stops.enumerated() {
            while vi < vias.count && vias[vi].1 <= st.charger.km { out.append(.via(vias[vi].3, vias[vi].0, vias[vi].2)); vi += 1 }
            out.append(.stop(i + 1, st))
        }
        while vi < vias.count { out.append(.via(vias[vi].3, vias[vi].0, vias[vi].2)); vi += 1 }
        return out
    }

    var body: some View {
        VStack(spacing: 0) {
            if let from = p.planFrom {
                Leg(up: false, down: true, end: "\(p.startNow()) %", onClick: { onShow(from.lat, from.lon) }, node: { Dot(color: c.orangeInk) }) {
                    LegText(name: placeName(from), detail: from.detail)
                } more: { EmptyView() }
            }
            ForEach(steps()) { step in
                switch step {
                case .via(let n, let v, let stay): ViaLeg(p: p, v: v, stay: stay, last: n == p.planVias.count - 1, onShow: onShow)
                case .stop(let n, let st): ChargeLeg(p: p, n: n, st: st, onShow: onShow)
                }
            }
            if let to = p.planTo {
                Leg(up: true, down: false, end: plan.ok ? "\(plan.arrivePct.roundToInt) %" : "—", onClick: { onShow(to.lat, to.lon) }, node: { Dot(color: c.accentInk) }) {
                    LegText(name: placeName(to), time: arrival, detail: to.detail)
                } more: { EmptyView() }
            }
        }
    }

    /** When the car is there; on a round trip also how long the drive back takes (from leaving the destination). */
    private var arrival: String? {
        let at = tr("arrive {0}").replacingOccurrences(of: "{0}", with: clockAt(p, plan.totalMin + Double(p.farStay)))
        if p.planRound, let d = p.planVias.last, let there = p.minutesTo(d.lat, d.lon) {
            return tr("Back: {0}").replacingOccurrences(of: "{0}", with: planDur(plan.totalMin - there)) + " · " + at
        }
        return plan.ok ? at : nil
    }
}

private struct Dot: View {
    @Environment(\.lf) private var c
    let color: Color
    var body: some View { Circle().fill(color).frame(width: 16, height: 16).overlay(Circle().fill(c.card).frame(width: 6, height: 6)) }
}

private struct LegText: View {
    @Environment(\.lf) private var c
    let name: String
    var time: String? = nil
    var detail = ""
    var body: some View {
        VStack(alignment: .leading, spacing: 1) {
            Plain(name).font(LfType.label).foregroundColor(c.text).lineLimit(1)
            if let t = time, !t.isEmpty { Plain(t).font(.system(size: 12, weight: .semibold)).foregroundColor(c.accentInk).lineLimit(1) }
            if !detail.isEmpty { Plain(detail).font(LfType.tiny).foregroundColor(c.muted).lineLimit(1) }
        }
    }
}

/** One point of the trip, with the line that joins it to the one before and the one after. */
private struct Leg<Node: View, Body2: View, More: View>: View {
    @Environment(\.lf) private var c
    let up: Bool
    let down: Bool
    let end: String
    let onClick: () -> Void
    @ViewBuilder var node: () -> Node
    @ViewBuilder var text: () -> Body2
    @ViewBuilder var more: () -> More

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .center, spacing: 12) {
                node().frame(width: 28)
                text().frame(maxWidth: .infinity, alignment: .leading)
                Plain(end).font(LfType.label).foregroundColor(c.text2)
            }
            .padding(.vertical, 6)
            .padding(.trailing, 4)
            .frame(minHeight: 56)
            .background(alignment: .leading) { rail(up, down).frame(width: 28) }
            .tap(onClick)
            more()
                .padding(.leading, 40)
                .background(alignment: .leading) { rail(down, down).frame(width: 28) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func rail(_ upper: Bool, _ lower: Bool) -> some View {
        VStack(spacing: 0) {
            Rectangle().fill(upper ? c.line2 : Color.clear).frame(width: 3).frame(maxHeight: .infinity)
            Rectangle().fill(lower ? c.line2 : Color.clear).frame(width: 3).frame(maxHeight: .infinity)
        }
    }
}

/** A stop on the way. With a stay, a fast charger within 1 km is suggested: charge while you are there. */
private struct ViaLeg: View {
    @ObservedObject var p: Planner
    @EnvironmentObject private var model: AppModel
    @Environment(\.lf) private var c
    let v: Place
    let stay: Int
    /** The last place on the way: on a round trip that is the destination. */
    let last: Bool
    let onShow: (Double, Double) -> Void

    /** The battery when you get there. */
    private var pct: String {
        guard let r = p.route, let soc = p.plan?.socAt else { return "" }
        let i = Geo.project(r, v.lat, v.lon).idx
        return i < soc.count ? "\(soc[i].roundToInt) %" : ""
    }

    private var time: String {
        var bits: [String] = []
        if let m = p.minutesTo(v.lat, v.lon) { bits.append(planDur(m)); bits.append(tr("arrive {0}").replacingOccurrences(of: "{0}", with: clockAt(p, m))) }
        if stay > 0 { bits.append(tr("Break") + " " + stayText(stay)) }
        return bits.joined(separator: " · ")
    }

    private var nearby: (PlanCharger, Double)? {
        if stay <= 0 { return nil }
        var best: (PlanCharger, Double)? = nil
        for ch in p.chargers {
            let d = Geo.km(v.lat, v.lon, ch.lat, ch.lon)
            if d < 1.0 && (best == nil || d < best!.1) { best = (ch, d) }
        }
        guard let b = best, p.plan?.stops.contains(where: { $0.charger.id == b.0.id }) != true else { return nil }   // already a charging stop
        return b
    }

    var body: some View {
        Leg(up: true, down: true, end: pct, onClick: { onShow(v.lat, v.lon) }, node: { Dot(color: p.planRound && last ? c.accentInk : c.muted) }) {
            LegText(name: placeName(v), time: time, detail: v.detail)
        } more: {
            if let near = nearby { tip(near.0, near.1) }
        }
    }

    private func tip(_ ch: PlanCharger, _ km: Double) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            T("Charge while you stay: \(ch.name) (\(fmtDistance(km, model.prefs)) away)").font(LfType.small).foregroundColor(c.okText).ownHeight()
            T("Charge there for \(stay) min").font(.system(size: 13, weight: .semibold)).foregroundColor(c.accentInk)
                .tap { p.chargeDuringStay(ch.id, stay) }
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(c.okBg))
        .padding(.bottom, 12)
    }
}

private struct PlanTag: View {
    let text: String
    let bg: Color
    let fg: Color
    let line: Color?
    var body: some View {
        Plain(text).font(.system(size: 13, weight: .semibold)).foregroundColor(fg)
            .padding(.horizontal, 10).padding(.vertical, 5)
            .background(Capsule().fill(bg))
            .overlay(Capsule().strokeBorder(line ?? Color.clear, lineWidth: 1))
    }
}

private struct PlanStepper: View {
    @Environment(\.lf) private var c
    let label: String
    let value: String
    let onMinus: () -> Void
    let onPlus: () -> Void
    var body: some View {
        VStack(spacing: 0) {
            T(label).font(LfType.tiny).foregroundColor(c.muted).padding(.top, 6)
            HStack(spacing: 0) {
                StepButton(icon: "minus", label: "Less", action: onMinus)
                Plain(value).font(LfType.label).foregroundColor(c.text).lineLimit(1).minimumScaleFactor(0.7).frame(maxWidth: .infinity)
                StepButton(icon: LfIcons.plus, label: "More", action: onPlus)
            }
        }
        .frame(maxWidth: .infinity)
        .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(c.raised))
    }
}

/** A charging stop. Tapped, it opens: how full to charge, how long to stay, another charger instead, or no stop here. */
private struct ChargeLeg: View {
    @ObservedObject var p: Planner
    @EnvironmentObject private var model: AppModel
    @Environment(\.lf) private var c
    let n: Int
    let st: Stop
    let onShow: (Double, Double) -> Void
    @State private var open = false
    @State private var others = false

    private var arrive: Int { st.arrivePct.roundToInt }
    private var leave: Int { st.leavePct.roundToInt }

    private var line: String {
        let ch = st.charger
        var bits = ["\(arrive) % → \(leave) %"]
        if ch.kw > 0 { bits.append("\(ch.kw.roundToInt) kW") }
        if let f = ch.free { bits.append(tr(ch.points >= f && ch.points > 0 ? "\(f) of \(ch.points) free" : "\(f) free")) }
        return bits.joined(separator: " · ")
    }

    private var details: String {
        var out = chargerLine(st.charger, model.prefs)
        if let cost = st.cost {
            if cost > 0.5 { out += " · ≈ " + planMoney(cost, st.charger.currency) }
        } else if st.kwh > 0.01 { out += " · " + tr("Price unknown") }
        return out
    }

    var body: some View {
        Leg(up: true, down: true, end: "\(st.minutes) min", onClick: { open.toggle() }, node: {
            // A network the user didn't pick stands out.
            Plain("\(n)").font(.system(size: 14, weight: .semibold)).foregroundColor(st.other ? Color(hex: 0xFF0D0E10) : c.onAccent)
                .frame(width: 28, height: 28).background(Circle().fill(st.other ? c.orange : c.accent))
        }) {
            VStack(alignment: .leading, spacing: 1) {
                Plain(st.charger.name).font(LfType.label).foregroundColor(c.text).lineLimit(1)
                Plain(line).font(LfType.small).foregroundColor(c.muted).lineLimit(1)
                if st.other {
                    T("Another network: none of yours is within reach here.").font(LfType.tiny).foregroundColor(c.orangeInk).ownHeight()
                    if let price = st.charger.price {
                        Plain(Fmt.fixed(price, 2) + " " + st.charger.currency + "/kWh").font(.system(size: 12, weight: .semibold)).foregroundColor(c.orangeInk)
                    }
                }
            }
        } more: {
            if open { opened.padding(.bottom, 12) }
        }
    }

    private var opened: some View {
        let ch = st.charger
        return VStack(alignment: .leading, spacing: 10) {
            Plain(details).font(LfType.small).foregroundColor(c.muted).lineLimit(3).ownHeight()
            HStack(spacing: 8) {
                PlanStepper(label: "Charge to", value: "\(leave) %",
                            onMinus: { p.chargeTo(ch.id, max(((leave - 1) / 5) * 5, Int(st.arrivePct.rounded(.up)))) },
                            onPlus: { p.chargeTo(ch.id, min((leave / 5 + 1) * 5, 100)) })
                PlanStepper(label: "Break", value: "\(st.minutes) min", onMinus: { p.stayFor(ch.id, st.minutes - 5) }, onPlus: { p.stayFor(ch.id, (st.minutes / 5 + 1) * 5) })
            }
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    action(LfIcons.map, "Show on map", c.accentInk) { onShow(ch.lat, ch.lon) }
                    action(LfIcons.close, "Remove this stop", c.danger) { p.removeStop(ch.id) }
                }
            }
            if !st.alternatives.isEmpty { action("arrow.left.arrow.right", others ? "Hide other chargers" : "Choose another charger", c.accentInk) { others.toggle() } }
            if others { ForEach(st.alternatives) { a in other(a) } }
        }
    }

    private func other(_ a: PlanCharger) -> some View {
        VStack(alignment: .leading, spacing: 1) {
            Plain(a.name).font(LfType.body).foregroundColor(c.text).lineLimit(1)
            Plain(chargerLine(a, model.prefs)).font(LfType.tiny).foregroundColor(c.muted).lineLimit(1)
        }
        .padding(.horizontal, 14).padding(.vertical, 10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(c.raised))
        .tap { others = false; p.swapStop(st.charger.id, a.id) }
    }

    private func action(_ icon: String, _ text: String, _ tint: Color, _ run: @escaping () -> Void) -> some View {
        HStack(spacing: 7) {
            LfIcon(icon, tint, 14)
            T(text).font(.system(size: 13, weight: .semibold)).foregroundColor(c.text).lineLimit(1)
        }
        .padding(.horizontal, 14)
        .frame(minHeight: 40)
        .background(Capsule().fill(c.raised))
        .tap(run)
    }
}

/**
 * A place the user held a finger on, on the map: its address, a star to keep it, and what to do with it. The name is
 * empty while the address is being found; everything works from the first moment.
 */
struct PlaceCard: View {
    @ObservedObject var p: Planner
    @EnvironmentObject private var platform: Platform
    @Environment(\.lf) private var c
    let place: Place
    let onPlan: (() -> Void)?
    let onAddStop: (() -> Void)?
    let onClose: () -> Void

    var body: some View {
        let waiting = place.name.isEmpty
        let at = "\(Fmt.fixed(place.lat, 6)),\(Fmt.fixed(place.lon, 6))"
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .top, spacing: 4) {
                Plain(waiting ? tr("Finding the address…") : place.name).font(.system(size: 17, weight: .semibold)).foregroundColor(waiting ? c.muted : c.text).lineLimit(2)
                    .frame(maxWidth: .infinity, alignment: .leading)
                if !waiting {
                    let saved = p.isSaved(place)
                    Button(action: { p.toggleSaved(place) }) { LfIcon(saved ? "star.fill" : "star", saved ? c.orangeInk : c.icon, 19).frame(width: 36, height: 36).contentShape(Rectangle()) }
                        .buttonStyle(LfPress())
                        .accessibilityLabel(Text(verbatim: tr(saved ? "Remove from saved places" : "Save this place")))
                }
                Button(action: onClose) { LfIcon(LfIcons.close, c.muted, 20).frame(width: 36, height: 36).contentShape(Rectangle()) }
                    .buttonStyle(LfPress())
                    .accessibilityLabel(Text(verbatim: tr("Close")))
            }
            if let add = onAddStop {
                PrimaryButton("Add a stop on the way", icon: "plus", action: add)
            } else {
                HStack(spacing: 10) {
                    PrimaryButton("Navigate", icon: "location.fill") { platform.openUrl("https://maps.apple.com/?daddr=\(at)&dirflg=d") }
                    // Google Maps opens in its app when it is installed, else in the browser.
                    SecondaryButton("Google Maps") { platform.openUrl("https://www.google.com/maps/dir/?api=1&destination=\(at)&travelmode=driving") }
                }
                if let plan = onPlan { SecondaryButton("Plan trip", action: plan) }
            }
        }
    }
}

struct PlanChargerCard: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.lf) private var c
    let ch: PlanCharger
    let isStop: Bool
    let onAdd: () -> Void
    let onRemove: () -> Void
    let onClose: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 2) {
                    Plain(ch.name).font(.system(size: 16, weight: .semibold)).foregroundColor(c.text).lineLimit(1)
                    Plain(chargerLine(ch, model.prefs)).font(LfType.small).foregroundColor(c.muted).lineLimit(2)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Button(action: onClose) { LfIcon(LfIcons.close, c.muted, 18).frame(width: 32, height: 32).contentShape(Rectangle()) }
                    .buttonStyle(LfPress())
                    .accessibilityLabel(Text(verbatim: tr("Close")))
            }
            T(isStop ? "Remove this stop" : "Charge here").font(LfType.label).foregroundColor(isStop ? c.text : c.onAccent)
                .frame(maxWidth: .infinity, minHeight: 44)
                .background(Capsule().fill(isStop ? c.raised : c.accent))
                .tap(isStop ? onRemove : onAdd)
        }
        .padding(16)
        .background(RoundedRectangle(cornerRadius: 26, style: .continuous).fill(c.card))
        .overlay(RoundedRectangle(cornerRadius: 26, style: .continuous).strokeBorder(c.line, lineWidth: 1))
        .softShadow(c)
    }
}

/** How the plan was worked out: behind one line, for those who want to know. */
private struct AboutPlan: View {
    @ObservedObject var p: Planner
    @EnvironmentObject private var platform: Platform
    @Environment(\.lf) private var c
    let plan: Plan
    @State private var open = false

    private var lines: [String] {
        var out: [String] = []
        if p.autoPicked && p.altIndex != 0 && p.alts.count > 1 { out.append("Switched to the route with the fewest charging stops and the least driving.") }
        out.append(p.model.trips > 0 ? "Battery use is worked out from your \(p.model.trips) longest trips (\(Fmt.fixed(p.model.at(90.0), 1)) kWh/100 km at 90 km/h)."
            : "Battery use is a typical figure until LionFlow has your trips.")
        out += conditionLines()
        out.append(p.userKw > 0 ? "Charging time uses the top speed you set (\(p.userKw) kW)."
            : p.fitCount > 0 ? "Charging time matches your last \(p.fitCount) fast charges (top speed about \(p.carKw.roundToInt) kW)."
            : "Charging time is a typical figure until LionFlow has seen your fast charges.")
        if plan.stops.contains(where: { $0.cost != nil }) { out.append("Prices are the usual drop-in prices (checked \(p.pricesAsOf)), not live prices.") }
        if p.planVias.count > (p.planRound ? 1 : 0) { out.append("Drag a stop on the way on the map to move it") }
        return out
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 10) {
                LfIcon(LfIcons.info, c.muted, 16)
                T("About this plan").font(.system(size: 13, weight: .semibold)).foregroundColor(c.text2).frame(maxWidth: .infinity, alignment: .leading)
                LfIcon(open ? "chevron.up" : "chevron.down", c.muted, 14)
            }
            .padding(.horizontal, 14)
            .frame(minHeight: 48)
            .tap { open.toggle() }
            if open {
                VStack(alignment: .leading, spacing: 8) {
                    ForEach(lines, id: \.self) { T($0).ownHeight() }
                    if !p.ferryInfo.isEmpty {
                        T("Ferry times: Entur and Transitous where the operator publishes them, otherwise a typical wait is assumed.").ownHeight()
                            .tap { platform.openUrl("https://transitous.org/sources/") }
                    }
                }
                .font(LfType.tiny).foregroundColor(c.muted)
                .padding(.horizontal, 14).padding(.bottom, 14)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(c.raised))
    }

    private func conditionLines() -> [String] {
        guard let rt = p.route else { return [] }
        guard let cd = rt.conditions else { return ["Hills, wind and temperature are not counted (the forecast could not be fetched)."] }
        let hills = "Hills (\(cd.climbM.roundToInt) m up, \(cd.descentM.roundToInt) m down, with regeneration downhill)"
        let forecast = "Forecast along the route: \((cd.tMin ?? 0).roundToInt) to \((cd.tMax ?? 0).roundToInt) °C, wind up to \((cd.windMax ?? 0).roundToInt) m/s."
        if cd.hasHills && cd.hasWeather { return [hills + ", wind and temperature along the route are included.", forecast] }
        if cd.hasHills { return [hills + " are included. No forecast for wind and temperature (too far ahead, or not available)."] }
        return [forecast]
    }
}

/** Up to three routes side by side, each labelled with what it is best at (fastest, shortest, cheapest). */
private struct AltChooser: View {
    @ObservedObject var p: Planner
    @EnvironmentObject private var model: AppModel
    @Environment(\.lf) private var c

    private func stops(_ pl: Plan) -> Int { pl.stops.filter { $0.kwh > 0.01 }.count }

    private func tags(_ i: Int) -> String {
        let alts = p.alts
        let done = alts.indices.filter { alts[$0].plan?.ok == true }
        func plan(_ k: Int) -> Plan { alts[k].plan! }
        let fastest = done.min { plan($0).totalMin < plan($1).totalMin }
        let shortest = done.min { alts[$0].route.totalKm < alts[$1].route.totalKm }
        let cheapest = done.filter { plan($0).cost != nil }.min { (plan($0).cost ?? 0) < (plan($1).cost ?? 0) }
        let fewest = done.map { stops(plan($0)) }.min()
        var out: [String] = []
        if !alts[i].route.ferries.isEmpty { out.append("⛴ " + tr("Ferry")) }
        if done.contains(i) && done.count > 1 && stops(plan(i)) == fewest && done.filter({ stops(plan($0)) == fewest }).count < done.count { out.append(tr("Fewest stops")) }
        if i == fastest { out.append(tr("Fastest")) }
        if i == shortest { out.append(tr("Shortest")) }
        if i == cheapest && done.count > 1 { out.append(tr("Cheapest")) }
        return out.joined(separator: " · ")
    }

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(alignment: .top, spacing: 8) {
                ForEach(Array(p.alts.enumerated()), id: \.offset) { i, a in card(i, a) }
            }
            .padding(1)
        }
    }

    private func card(_ i: Int, _ a: Planner.AltRoute) -> some View {
        let sel = i == p.altIndex
        let t = tags(i)
        return VStack(alignment: .leading, spacing: 2) {
            if let pl = a.plan {
                let n = stops(pl)
                let last = [pl.ok ? tr("arrive \(pl.arrivePct.roundToInt) %") : nil, pl.cost.map { "≈ " + planMoney($0, pl.currency) }].compactMap { $0 }.joined(separator: " · ")
                Plain(planDur(pl.totalMin)).font(.system(size: 17, weight: .semibold)).foregroundColor(c.text).lineLimit(1)
                Plain(fmtDistance(a.route.totalKm, model.prefs) + " · " + tr(n == 1 ? "1 stop" : "\(n) stops")).font(LfType.tiny).foregroundColor(c.text2).lineLimit(1)
                if !last.isEmpty { Plain(last).font(LfType.tiny).foregroundColor(c.muted).lineLimit(1) }
            } else {
                T("Working it out…").font(LfType.label).foregroundColor(c.muted)
                Plain(fmtDistance(a.route.totalKm, model.prefs)).font(LfType.tiny).foregroundColor(c.muted)
            }
            if !t.isEmpty { Plain(t).font(.system(size: 12, weight: .semibold)).foregroundColor(c.accentInk).lineLimit(1) }
        }
        .padding(.horizontal, 14).padding(.vertical, 11)
        .frame(minWidth: 156, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(sel ? c.okBg : c.raised))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(sel ? c.accentInk : c.line, lineWidth: sel ? 1.5 : 1))
        .tap { p.selectRoute(i) }
        .accessibilityAddTraits(sel ? [.isSelected] : [])
    }
}

/** The car ferries on the way, with when they leave and how long the wait is. */
private struct FerryRows: View {
    @ObservedObject var p: Planner
    @Environment(\.lf) private var c
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            ForEach(Array(p.ferryInfo.enumerated()), id: \.offset) { _, f in
                let at = f.departMs.map { " · " + tr("leaves") + " " + clockOf($0) } ?? ""
                Plain("⛴ \(f.ferry.name) · \(planDur(f.ferry.minutes)) · \(tr("wait")) \(f.waitMin) min\(at)").font(LfType.small).foregroundColor(c.text2).lineLimit(2)
            }
        }
    }
}
