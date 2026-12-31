import SwiftUI

// What a fill-up cost: the editor for a fill-up in the trip history. The same rules and words as the Android app.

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
