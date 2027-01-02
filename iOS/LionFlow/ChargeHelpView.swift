import SwiftUI

// "Car not charging?": what holds it back as far as the car tells, and what to try, in the order that finds the fault.
// The same as in the Android app (ui/screens/ChargeHelpUi.kt).

private func headline(_ why: ChargeHelp.Why) -> String {
    switch why {
    case .fault: return "The car reports a charging fault"
    case .noPower: return "The car says it is charging, but the battery isn't filling"
    default: return "Plugged in, but not charging"
    }
}

private func reason(_ why: ChargeHelp.Why, _ st: VehicleStatus, _ s: AppSettings) -> String? {
    switch why {
    case .schedule:
        guard let t = ChargePower.scheduledStart(st) else { return nil }
        return "It waits for its scheduled start at \(TimeFmt.hm(t.hour, t.minute))."
    case .limit: return "LionFlow stopped it at your limit of \(s.chargeLimitPct) %."
    case .times: return "It is outside your charging times."
    case .low12v: return "The 12 V battery is weak (\(Battery12.reading(st.raw).map { Battery12.label($0) } ?? "?")). A weak one can keep the car from charging."
    case .unknown: return "No schedule, limit or charging time is holding it back."
    default: return nil
    }
}

/** On the Battery page when the car is plugged in and doesn't charge: why, and what to do about it. */
struct NotChargingCard: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.lf) private var c
    let st: VehicleStatus
    let why: ChargeHelp.Why
    let onHelp: () -> Void

    var body: some View {
        // Held back on purpose: said quietly. Anything else is a fault to find.
        let planned = why.onPurpose
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 12) {
                LfIcon(LfIcons.plug, planned ? c.accentInk : c.orangeInk, 20)
                VStack(alignment: .leading, spacing: 2) {
                    T(headline(why)).font(LfType.label).foregroundColor(c.text).ownHeight()
                    if let r = reason(why, st, model.prefs) { T(r).font(LfType.small).foregroundColor(c.muted).ownHeight() }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            if !planned { SecondaryButton("What can I do?", action: onHelp) }
        }
        .padding(18)
        .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(c.card))
        .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).strokeBorder(planned ? c.line : c.orange, lineWidth: 1))
    }
}

struct ChargeHelpSheet: View {
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var platform: Platform
    @Environment(\.lf) private var c
    let why: ChargeHelp.Why?
    /** Closes the sheet and shows the fast chargers on the map. */
    let onMap: () -> Void
    /** Closes the sheet and starts charging, after the same confirmation as on the Battery page. */
    let onCharge: () -> Void
    let onClose: () -> Void

    /** The nearest fast charger, by road roughly a third further than in a straight line. */
    private var nearest: String? {
        guard let st = model.ui.status, let lat = st.lat, let lon = st.lon else { return nil }
        var best: (name: String, km: Double)? = nil
        for ch in model.ui.chargers where ch.maxKw >= 50 {
            let km = Geo.km(lat, lon, ch.lat, ch.lon) * 1.3
            if best == nil || km < best!.km { best = (ch.name, km) }
        }
        guard let b = best else { return nil }
        return "Nearest: \(b.name), about \(fmtDistance(max(b.km, 1), model.prefs)) away. The car has \(fmtDistance(st.rangeKm, model.prefs)) left."
    }

    var body: some View {
        let ui = model.ui
        let st = ui.status
        VStack(spacing: 0) {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 4) {
                    T(why.map { headline($0) } ?? "Car not charging?").font(LfType.stat).foregroundColor(c.text).ownHeight()
                    if let why = why, let st = st, let r = reason(why, st, model.prefs) { T(r).font(LfType.small).foregroundColor(c.muted).ownHeight() }
                }
                .padding(.top, 8)
                .frame(maxWidth: .infinity, alignment: .leading)
                IconSpot(icon: LfIcons.close, label: "Close", tint: c.muted, size: 18, action: onClose)
            }
            .padding(.leading, 20).padding(.trailing, 8).padding(.top, 14).padding(.bottom, 10)
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    steps(st)
                    lastSessions
                    buttons(ui, st)
                }
                .padding(.horizontal, 20)
                .padding(.bottom, 28)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .background(c.card.ignoresSafeArea())
        .onAppear { model.loadFastChargers() }
    }

    @ViewBuilder private func steps(_ st: VehicleStatus?) -> some View {
        step(1, "Check the plug", "Take the cable out at both ends and push it all the way in again. Then start charging once more.")
        step(2, "Try another cable or charger", "If it only fails in one place, the fault is most likely in that charger or cable, not in the car.")
        step(3, "Try a fast charger", "If fast charging works but the slow kind doesn't, the car's on-board charger is probably faulty, a known fault on these cars.", nearest)
        step(4, "Look at the door locks", "Some owners found a faulty door or boot lock behind it. Tell the workshop if they lock or open on their own.")
        step(5, "Ask the workshop", "Have the fault codes read. The report below shows them what the car has told LionFlow.",
             st?.energyType == "Electric" ? "Stellantis has extended the cover for the on-board charger on many cars built from 2019 to 2023 (8 years or 160,000 km). Ask if yours is included, even if the warranty has run out." : nil)
    }

    private func step(_ n: Int, _ title: String, _ text: String, _ more: String? = nil) -> some View {
        HStack(alignment: .top, spacing: 14) {
            Plain("\(n)").font(.system(size: 14, weight: .semibold)).foregroundColor(c.accentInk).frame(width: 28, height: 28).background(Circle().fill(c.raised))
            VStack(alignment: .leading, spacing: 3) {
                T(title).font(LfType.label).foregroundColor(c.text).ownHeight()
                T(text).font(LfType.small).foregroundColor(c.muted).ownHeight()
                if let more = more { T(more).font(LfType.small).foregroundColor(c.text2).ownHeight() }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .accessibilityElement(children: .combine)
    }

    /** The last slow and the last fast charge side by side: whether only one of the two kinds works tells the most. */
    @ViewBuilder private var lastSessions: some View {
        let ac = ChargeLog.sessions.filter { $0.mode == "Slow" }.max { $0.end < $1.end }
        let dc = ChargeLog.sessions.filter { $0.mode == "Quick" }.max { $0.end < $1.end }
        if ac != nil || dc != nil {
            HStack(alignment: .top, spacing: 14) {
                last("Last AC charge", ac)
                last("Last fast charge", dc)
            }
            .padding(14)
            .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(c.raised))
        }
    }

    private func last(_ label: String, _ x: ChargeSession?) -> some View {
        var value = "—"
        if let x = x {
            let f = DateFormatter()
            f.locale = L10n.locale
            f.dateFormat = "d MMM"
            value = f.string(from: Date(timeIntervalSince1970: Double(x.end) / 1000)) + " · \(JSONValue.javaInt(x.startPct)) → \(JSONValue.javaInt(x.endPct)) %"
        }
        return VStack(alignment: .leading, spacing: 2) {
            T(label).font(LfType.tiny).foregroundColor(c.muted)
            Plain(value).font(LfType.label).foregroundColor(c.text).ownHeight()
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func buttons(_ ui: UiState, _ st: VehicleStatus?) -> some View {
        VStack(spacing: 10) {
            if model.remoteReady && st?.plugged == true && st?.isCharging != true && ui.commandInProgress == nil {
                PrimaryButton("Charge now", icon: LfIcons.bolt) { onCharge() }
            }
            SecondaryButton("Fast chargers on the map") { onMap() }
            SecondaryButton("Share a report for the workshop") { platform.share([model.chargeReport()]) }
        }
    }
}
