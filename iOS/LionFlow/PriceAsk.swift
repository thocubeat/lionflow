import SwiftUI

// What a fill-up or a charge cost: the question at the top of Home after one, and the editor for a fill-up in the
// trip history. The same rules and words as the Android app.

/** Typed text as a price: digits and one point (a comma counts as one), or nil. */
func priceValue(_ text: String) -> Double? {
    guard let v = JSONValue.javaParseDouble(text.replacingOccurrences(of: ",", with: ".")), v >= 0, v < 100_000 else { return nil }
    return v
}

/** Keeps only what a price can hold. */
func priceText(_ v: String) -> String {
    String(v.replacingOccurrences(of: ",", with: ".").filter { $0.isNumber || $0 == "." }.prefix(7))
}

/** The tank size for litres: the one set in Settings, or the one worked out from the fuel gauge. */
@MainActor func tankFor(_ model: AppModel) -> Double? {
    model.prefs.tankLiters > 0 ? model.prefs.tankLiters : FuelStats.tankEstimate(model.ui.trips)
}

/** "18 % → 96 % · ≈ 37 l" for a fill-up. */
func fillLine(_ f: FuelFill, _ tank: Double?) -> String {
    var bits = ["\(f.fromPct.roundToLong) % → \(f.toPct.roundToLong) %"]
    if let l = f.liters(tank) { bits.append("≈ \(l.roundToLong) l") }
    return bits.joined(separator: " · ")
}

/** At the top of Home: the newest fill-up or charge (from the last days) whose price LionFlow would like to know. */
struct PriceAskCard: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        let _ = model.dataVersion
        let now = nowMillis()
        if !FuelPrices.asks(model.ui.status?.energyType) {
            EmptyView()
        } else if let f = FuelPrices.toAsk(FuelLog.fills, now) {
            FuelAsk(fill: f).id("fill\(f.id)")
        } else if let s = ChargeLog.toAsk(ChargeLog.sessions, now) {
            ChargeAsk(sess: s).id("charge\(s.id)")
        }
    }
}

private struct FuelAsk: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.lf) private var c
    let fill: FuelFill
    @State private var price = ""

    var body: some View {
        let currency = ChargeLog.places.currency
        let value = priceValue(price).flatMap { $0 > 0 ? $0 : nil }
        LfCard {
            HStack(spacing: 10) {
                LfIcon(LfIcons.fuel, c.accentInk, 20)
                T("Fill-up spotted").font(LfType.label).foregroundColor(c.text).frame(maxWidth: .infinity, alignment: .leading)
            }
            Plain(TimeFmt.format(fill.at, "EEE d MMM · HH:mm") + " · " + fillLine(fill, tankFor(model))).font(LfType.small).foregroundColor(c.muted)
            LfField(label: "Price per litre (\(currency)/l)", text: $price, keyboard: .decimalPad)
                .onChange(of: price) { v in
                    let clean = priceText(v)
                    if clean != v { price = clean }
                }
            HStack(spacing: 10) {
                SecondaryButton("Not now") { FuelLog.dismiss(fill.id) }
                PrimaryButton("Save", enabled: value != nil) { if let v = value { FuelLog.setPrice(fill.id, v) } }
            }
        }
    }
}

private struct ChargeAsk: View {
    @Environment(\.lf) private var c
    let sess: ChargeSession
    @State private var price: String
    private let placePrice: Double?

    init(sess: ChargeSession) {
        self.sess = sess
        let p = ChargeLog.match(sess).price
        placePrice = p
        _price = State(initialValue: p.map { Fmt.fixed($0, 2) } ?? "")
    }

    var body: some View {
        let m = ChargeLog.match(sess)
        let currency = ChargeLog.places.currency
        let value = priceValue(price)
        LfCard {
            HStack(spacing: 10) {
                LfIcon(LfIcons.bolt, c.accentInk, 20)
                T("Charge finished").font(LfType.label).foregroundColor(c.text).frame(maxWidth: .infinity, alignment: .leading)
            }
            Plain(TimeFmt.format(sess.start, "EEE d MMM") + " · " + Fmt.fixed(sess.kwh, 1) + " kWh · " + tr(m.label)).font(LfType.small).foregroundColor(c.muted)
            if placePrice != nil {
                T("The price is filled in from the place: confirm it or change it.").font(LfType.tiny).foregroundColor(c.muted)
            }
            LfField(label: "Price per kWh (\(currency))", text: $price, keyboard: .decimalPad)
                .onChange(of: price) { v in
                    let clean = priceText(v)
                    if clean != v { price = clean }
                }
            HStack(spacing: 10) {
                SecondaryButton("Not now") { ChargeLog.dismiss(sess.id) }
                PrimaryButton("Confirm", enabled: value != nil) {
                    guard let v = value else { return }
                    // Unchanged: the place's price stays, so a later change of the place's price still applies.
                    let same = placePrice.map { Fmt.fixed($0, 2) == Fmt.fixed(v, 2) } ?? false
                    ChargeLog.confirm(sess.id, price: same ? nil : v)
                }
            }
        }
    }
}

/** A fill-up in the trip history: its price set or changed. Fill-ups can't be deleted: one left without a price borrows the nearest price. */
struct FillEditor: View {
    @Environment(\.lf) private var c
    let fill: FuelFill
    let onClose: () -> Void
    @State private var price: String

    init(fill: FuelFill, onClose: @escaping () -> Void) {
        self.fill = fill
        self.onClose = onClose
        _price = State(initialValue: fill.price.map { Fmt.fixed($0, 2) } ?? "")
    }

    var body: some View {
        let currency = ChargeLog.places.currency
        // Empty clears the price; text that isn't a price can't be saved (it would clear it too).
        let ok = price.isEmpty || (priceValue(price) ?? 0) > 0
        ScrollView {
            VStack(alignment: .leading, spacing: 10) {
                T(fill.source == FuelFill.start ? "Starting price" : "Price of this fill-up").font(LfType.stat).foregroundColor(c.text).padding(.bottom, 4)
                if fill.source == FuelFill.start {
                    T("The price before your first fill-up: it is used for the oldest trips.").font(LfType.small).foregroundColor(c.muted)
                }
                LfField(label: "Price per litre (\(currency)/l)", text: $price, keyboard: .decimalPad)
                    .onChange(of: price) { v in
                        let clean = priceText(v)
                        if clean != v { price = clean }
                    }
                T("If you don't know the price, leave it empty: the nearest price is used.").font(LfType.small).foregroundColor(c.muted)
                HStack {
                    Spacer()
                    T("Cancel").font(LfType.label).foregroundColor(c.muted).padding(12).tap(onClose)
                    T("Save").font(LfType.label).foregroundColor(ok ? c.accentInk : c.muted).padding(12).tap {
                        guard ok else { return }
                        FuelLog.setPrice(fill.id, priceValue(price).flatMap { $0 > 0 ? $0 : nil })
                        onClose()
                    }
                }
            }
            .padding(24)
        }
        .background(c.card.ignoresSafeArea())
    }
}
