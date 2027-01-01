import SwiftUI
import UIKit

// The garage door on the iPhone: setting it up (Settings → Integrations), the card on Home and the question before
// anything moves. The same as in the Android app.

/** Redraws the screens when a garage door changes (it can change on any thread). */
final class GarageObserver: ObservableObject {
    static let shared = GarageObserver()
    private init() {
        for door in GarageDoor.all {
            door.onChange = { [weak self] in
                DispatchQueue.main.async { self?.objectWillChange.send() }
            }
        }
        // The iPhone shows the number and asks before it calls.
        GarageDoor.dial = { url in await Self.call(url) }
    }

    @MainActor private static func call(_ url: URL) async -> Bool {
        await UIApplication.shared.open(url)
    }
}

/** The garage door's symbol (iOS 16 and newer have one; before that, a house). */
var garageIcon: String {
    if #available(iOS 16.0, *) { return "door.garage.closed" }
    return "house.fill"
}

/** The line in Settings: what is set up, and the way into setting it up. */
func garageSummary(_ door: GarageDoor = .shared) -> String {
    guard let c = door.config else { return tr("Not set up · phone call, ismartgate, Home Assistant and more") }
    let name = c.kind != "links" && !c.doorName.isEmpty ? " · " + c.doorName : ""
    return tr(GarageDoor.kindName(c.kind)) + name
}

/// Setting up the garage door (`door`: the first or the second), in two steps: how it opens, then only the fields for
/// that, and one button at the bottom that goes on ("Connect", then "Save"). A door that is set up opens on the second.
/// The card on Home is shared by both doors; the watch has a menu for the first. The same as in the Android app.
struct GarageSetupSheet: View {
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var platform: Platform
    @Environment(\.lf) private var c
    @ObservedObject private var observer = GarageObserver.shared
    var door: GarageDoor = .shared
    let onClose: () -> Void

    private var first: Bool { door === GarageDoor.shared }
    @State private var name = ""

    /** The opener chosen; nil while choosing. */
    @State private var kind: String? = nil
    @State private var host = ""
    @State private var user = ""
    @State private var secret = ""
    @State private var openUrl = ""
    @State private var closeUrl = ""
    @State private var doors: [Door]? = nil
    @State private var picked: String? = nil
    @State private var connecting = false
    @State private var error: String? = nil
    @State private var homeCard = true
    @State private var watchMenu = true
    @State private var confirmRemove = false
    @State private var loaded = false

    private var saved: GarageDoor.Config? { door.config }

    private var filled: Bool {
        switch kind {
        case "ismartgate", "gogogate2": return !host.trimmingCharacters(in: .whitespaces).isEmpty && !user.trimmingCharacters(in: .whitespaces).isEmpty && !secret.isEmpty
        case "homeassistant": return !host.trimmingCharacters(in: .whitespaces).isEmpty && !secret.trimmingCharacters(in: .whitespaces).isEmpty
        case "phone": return !secret.trimmingCharacters(in: .whitespaces).isEmpty
        default: return !openUrl.trimmingCharacters(in: .whitespaces).isEmpty && !closeUrl.trimmingCharacters(in: .whitespaces).isEmpty
        }
    }

    private func config() -> GarageDoor.Config {
        GarageDoor.Config(kind: kind ?? "links", host: host, user: user, door: picked ?? "1", doorName: doors?.first { $0.id == picked }?.name ?? "",
                          name: name.trimmingCharacters(in: .whitespacesAndNewlines))
    }

    private func secrets() -> GarageDoor.Secrets { GarageDoor.Secrets(secret: secret, openUrl: openUrl, closeUrl: closeUrl) }

    /** Anything changed in the login means connecting again. */
    private func edited() {
        doors = nil
        picked = nil
        error = nil
    }

    private func load() {
        if loaded { return }
        loaded = true
        let s = model.prefs
        let keep = door.savedSecrets()
        if let c = saved {
            name = c.name
            kind = c.kind
            host = c.host
            user = c.user
            doors = [Door(id: c.door, name: c.doorName, state: .unknown)]
            picked = c.door
        }
        // The card is shared by both doors: what it is now counts once either door is set up, and a first door gets one.
        if GarageDoor.anyConfigured { homeCard = !HomeLayout.hidden(s.homeHidden).contains("garage") }
        secret = keep.secret
        openUrl = keep.openUrl
        closeUrl = keep.closeUrl
        watchMenu = !HomeLayout.hidden(s.watchHidden).contains("garage")
    }

    private var note: String {
        switch kind {
        case "phone": return "LionFlow rings the number, and the door opens or closes when it knows yours. The iPhone asks before it calls."
        case "ismartgate": return "Use the same username and password as in the ismartgate app. The UDI is in the ismartgate app under Settings → Device; with it the door works from anywhere. The IP address only works on your home Wi-Fi."
        case "gogogate2": return "Use the same username and password as in the Gogogate app. Works on the same Wi-Fi as the opener."
        case "homeassistant": return "Make a token in Home Assistant: your profile → Security → Long-lived access tokens. Use the address you reach Home Assistant at from outside to open the door away from home."
        default: return "LionFlow calls the first link to open and the second to close. Works with IFTTT, Homey, Shelly and most other services that have web links."
        }
    }

    /** A number or two links have nothing to sign in to: they are checked as they are saved. */
    private var plain: Bool { kind == "phone" || kind == "links" }

    /** The openers as they are offered: a symbol and a few words on what each is for. */
    private static let openers: [(String, String, String)] = [
        ("phone", "phone.fill", "Openers with a SIM card, which you ring to open"),
        ("ismartgate", "", "Works from anywhere"),
        ("gogogate2", "", "Works on your home Wi-Fi"),
        ("homeassistant", "house.fill", "Doors and gates you have there"),
        ("links", "globe", "IFTTT, Homey, Shelly and others"),
    ]

    private func store() {
        door.save(config(), secrets())
        let card = homeCard, menu = watchMenu, both = first
        model.update {
            $0.homeHidden = HomeLayout.toggle($0.homeHidden, "garage", show: card)
            if both { $0.watchHidden = HomeLayout.toggle($0.watchHidden, "garage", show: menu) }
        }
        onClose()
    }

    private func goOn() {
        if connecting || !filled { return }
        if doors != nil && !plain { store(); return }
        connecting = true
        error = nil
        let svc = GarageDoor.serviceFor(config(), secrets())
        Task { @MainActor in
            do {
                let found = try await svc.doors()
                if found.isEmpty { error = tr("No doors are set up on the opener") } else {
                    doors = found
                    picked = found.first?.id
                    if plain { store() }
                }
            } catch let e as DoorError {
                error = tr(e.message)
            } catch {
                self.error = Http.describe(error)
            }
            connecting = false
        }
    }

    /** One opener to choose; with `end`, the one that is chosen and the word for choosing another. */
    private func openerRow(_ o: (String, String, String), end: String? = nil, _ action: @escaping () -> Void) -> some View {
        HStack(spacing: 14) {
            LfIcon(o.1.isEmpty ? garageIcon : o.1, end != nil ? c.onAccent : c.accentInk, 18)
                .frame(width: 40, height: 40)
                .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(end != nil ? c.accent : c.card))
            VStack(alignment: .leading, spacing: 2) {
                T(GarageDoor.kindName(o.0)).font(LfType.label).foregroundColor(c.text)
                T(o.2).font(LfType.tiny).foregroundColor(c.muted)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if let end = end { T(end).font(LfType.small).foregroundColor(c.accentInk) } else { LfIcon("chevron.right", c.muted, 13) }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(c.raised))
        .tap(action)
    }

    @ViewBuilder private func fields(_ k: String) -> some View {
        switch k {
        case "phone":
            LfField(label: "The door's phone number", text: Binding(get: { secret }, set: { secret = $0; edited() }), keyboard: .phonePad)
        case "ismartgate", "gogogate2":
            LfField(label: k == "ismartgate" ? "UDI or IP address" : "IP address", text: Binding(get: { host }, set: { host = $0; edited() }), keyboard: .URL)
            LfField(label: "Username", text: Binding(get: { user }, set: { user = $0; edited() }))
            LfField(label: "Password", text: Binding(get: { secret }, set: { secret = $0; edited() }), secure: true)
        case "homeassistant":
            LfField(label: "Home Assistant address", text: Binding(get: { host }, set: { host = $0; edited() }), keyboard: .URL)
            LfField(label: "Access token", text: Binding(get: { secret }, set: { secret = $0.trimmingCharacters(in: .whitespacesAndNewlines); edited() }), secure: true)
        default:
            LfField(label: "Link to open", text: Binding(get: { openUrl }, set: { openUrl = $0; edited() }), keyboard: .URL)
            LfField(label: "Link to close", text: Binding(get: { closeUrl }, set: { closeUrl = $0; edited() }), keyboard: .URL)
        }
    }

    @ViewBuilder private func answer(_ list: [Door]) -> some View {
        if list.count > 1 {
            T("Which door?").font(LfType.label).foregroundColor(c.text)
            ForEach(list, id: \.id) { d in
                HStack(spacing: 10) {
                    Circle().fill(d.id == picked ? c.accent : c.line2).frame(width: 20, height: 20)
                        .overlay(Circle().fill(c.onAccent).frame(width: 8, height: 8).opacity(d.id == picked ? 1 : 0))
                    Plain(d.name).font(LfType.body).foregroundColor(c.text).frame(maxWidth: .infinity, alignment: .leading)
                    let st = GarageDoor.label(d.state)
                    if !st.isEmpty { T(st).font(LfType.tiny).foregroundColor(c.muted) }
                }
                .padding(.vertical, 6)
                .tap { picked = d.id }
            }
        } else {
            HStack(spacing: 8) {
                LfIcon(LfIcons.check, c.accentInk, 18)
                Plain(tr("Connected") + (list.first.map { $0.name.isEmpty ? "" : " · " + $0.name } ?? "")).font(LfType.label).foregroundColor(c.accentInk)
            }
        }
    }

    @ViewBuilder private func setup(_ k: String) -> some View {
        if let o = Self.openers.first(where: { $0.0 == k }) { openerRow(o, end: "Change") { kind = nil; edited() } }
        fields(k)
        T(note).font(LfType.tiny).foregroundColor(c.muted)
        if !plain, let list = doors { answer(list) }
        if plain || doors != nil {
            LfField(label: "Name", text: $name, placeholder: door.defaultName)
            // The watch has the first door only, and can't ring one.
            let watch = first && platform.watchPossible && k != "phone"
            VStack(spacing: 0) {
                ToggleRow(title: "Card on Home", subtitle: nil, on: homeCard, showDivider: watch) { homeCard = $0 }
                if watch { ToggleRow(title: "Menu on the watch", subtitle: nil, on: watchMenu, showDivider: false) { watchMenu = $0 } }
            }
            .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(c.raised))
        }
        if saved != nil {
            T(first ? "Remove the garage door" : "Remove the second door").font(.system(size: 13, weight: .semibold)).foregroundColor(c.danger).padding(.vertical, 8)
                .tap { confirmRemove = true }
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Plain(kind == nil ? tr(first ? "Add a garage door" : "Add a second door or gate") : (name.isEmpty ? tr(door.defaultName) : name))
                    .font(LfType.stat).foregroundColor(c.text).frame(maxWidth: .infinity, alignment: .leading)
                LfIcon(LfIcons.close, c.muted, 16).frame(width: 44, height: 44).tap(onClose).accessibilityLabel(Text(verbatim: tr("Cancel")))
            }
            .padding(.leading, 20).padding(.trailing, 8).padding(.top, 14)
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    if let k = kind { setup(k) } else {
                        T("How does it open?").font(LfType.small).foregroundColor(c.muted)
                        ForEach(Self.openers, id: \.0) { o in openerRow(o) { kind = o.0; edited() } }
                    }
                }
                .padding(.horizontal, 20).padding(.vertical, 12)
            }
            if kind != nil {
                VStack(alignment: .leading, spacing: 10) {
                    if let e = error { Plain(e).font(LfType.small).foregroundColor(c.danger) }
                    PrimaryButton(connecting ? "Connecting…" : (plain || doors != nil ? "Save" : "Connect"), enabled: filled && !connecting) { goOn() }
                }
                .padding(.horizontal, 20).padding(.vertical, 14)
            }
        }
        .background(c.card.ignoresSafeArea())
        .onAppear { load() }
        .alert(isPresented: $confirmRemove) {
            Alert(title: Text(verbatim: tr(first ? "Remove the garage door?" : "Remove the second door?")),
                  message: Text(verbatim: tr(first && !GarageDoor.second.configured ? "The login is deleted from the phone. The card on Home and the menu on the watch go away." : "The login is deleted from the phone.")),
                  primaryButton: .destructive(Text(verbatim: tr("Remove"))) { door.remove(); onClose() },
                  secondaryButton: .cancel(Text(verbatim: tr("Cancel"))))
        }
    }
}

/** The card on Home: where the door (`door`) stands, and a button that asks whether to open or close it. */
struct GarageCard: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.lf) private var c
    @ObservedObject private var observer = GarageObserver.shared
    var door: GarageDoor = .shared
    @State private var ask = false

    var body: some View {
        let door = self.door
        if let cfg = door.config {
            let state = door.state
            let lit = state == .open || state == .opening || state == .closing
            LfCard(radius: 24, padding: 18, onTap: { ask = true }) {
                HStack(spacing: 12) {
                    LfIcon(garageIcon, lit ? c.onAccent : c.text, 24)
                        .frame(width: 44, height: 44)
                        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(lit ? c.accent : c.raised))
                    VStack(alignment: .leading, spacing: 0) {
                        Plain(door.title).font(.system(size: 20, weight: .semibold)).foregroundColor(c.text)
                        let label = GarageDoor.label(state)
                        T(label.isEmpty ? GarageDoor.kindName(cfg.kind) : label).font(LfType.small).foregroundColor(state == .open ? c.orangeInk : c.muted)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    PrimaryButton(door.busy ? "…" : (door.rung ? "Call" : "Open / close"), enabled: !door.busy, fill: false) { ask = true }
                }
            }
            .task {
                // Fresh state while the card is on show.
                while !Task.isCancelled {
                    await door.refresh()
                    try? await Task.sleep(nanoseconds: 30_000_000_000)
                }
            }
            .confirmationDialog(Text(verbatim: door.title), isPresented: $ask, titleVisibility: .visible) {
                if door.oneButton {
                    // ismartgate and Gogogate 2: one button, like their remote.
                    Button(tr(door.rung ? "Call" : "Open / close")) { run { await door.toggle() } }
                } else {
                    Button(tr("Open")) { run { await door.send(true) } }
                    Button(tr("Close")) { run { await door.send(false) } }
                }
                Button(tr("Cancel"), role: .cancel) {}
            } message: {
                Text(verbatim: tr(door.rung ? "Call the garage door? It opens or closes by itself." : state == .open ? "The door is open. What do you want to do?" : state == .closed ? "The door is closed. What do you want to do?" : "Do you want to open or close the garage door?"))
            }
        }
    }

    private func run(_ action: @escaping @Sendable () async -> String) {
        Task { @MainActor in model.toastText(await action()) }
    }
}
