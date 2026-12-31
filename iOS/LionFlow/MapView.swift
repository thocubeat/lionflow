import SwiftUI
import MapKit

// The Map tab: the car, the phone and the chargers nearby, on Apple's map.

/** Where the map should go next. Each one has its own number, so the same place can be asked for twice. */
private struct MapFocus: Equatable {
    let serial: Int
    let lat: Double
    let lon: Double
    let span: Double
}

private final class ChargerPin: NSObject, MKAnnotation {
    let charger: Charger
    init(_ charger: Charger) { self.charger = charger }
    var coordinate: CLLocationCoordinate2D { CLLocationCoordinate2D(latitude: charger.lat, longitude: charger.lon) }
    var title: String? { charger.name }
}

private final class CarPin: NSObject, MKAnnotation {
    @objc dynamic var coordinate: CLLocationCoordinate2D
    let title: String?
    /** The way the car points, in degrees (0 = north), when it says. */
    var heading: Double?
    init(_ coordinate: CLLocationCoordinate2D, _ title: String, _ heading: Double?) {
        self.coordinate = coordinate
        self.title = title
        self.heading = heading
    }
}

/**
 * The car seen from above: a rounded rectangle with a small arrow at the front, turned the way the car points
 * (without the arrow when the car doesn't say).
 */
private final class CarTopView: MKAnnotationView {
    static let accent = UIColor(red: 0.78, green: 0.95, blue: 0.42, alpha: 1)
    static let ink = UIColor(red: 0.05, green: 0.055, blue: 0.063, alpha: 1)

    static func picture(arrow: Bool) -> UIImage {
        UIGraphicsImageRenderer(size: CGSize(width: 30, height: 44)).image { _ in
            let body = CGRect(x: 6, y: 13, width: 18, height: 28)
            UIColor.white.setFill()
            UIBezierPath(roundedRect: body.insetBy(dx: -2.5, dy: -2.5), cornerRadius: 7).fill()
            ink.setFill()
            UIBezierPath(roundedRect: body, cornerRadius: 5).fill()
            accent.setFill()
            UIBezierPath(roundedRect: body.insetBy(dx: 2.5, dy: 2.5), cornerRadius: 3.5).fill()
            // The windscreen, so the front is clear even without the arrow.
            ink.setFill()
            UIBezierPath(roundedRect: CGRect(x: body.minX + 5, y: body.minY + 6, width: body.width - 10, height: 5), cornerRadius: 2).fill()
            if arrow {
                let tip = UIBezierPath()
                tip.move(to: CGPoint(x: 15, y: 1)); tip.addLine(to: CGPoint(x: 22, y: 10)); tip.addLine(to: CGPoint(x: 8, y: 10)); tip.close()
                tip.lineWidth = 2.5; tip.lineJoinStyle = .round
                UIColor.white.setStroke(); tip.stroke()
                accent.setFill(); tip.fill()
            }
        }
    }
    static let withArrow = picture(arrow: true)
    static let plain = picture(arrow: false)

    /** Turns the picture: the car's heading, less the way the map itself is turned. */
    func point(_ heading: Double?, mapHeading: Double) {
        image = heading == nil ? Self.plain : Self.withArrow
        let degrees = (heading ?? mapHeading) - mapHeading
        transform = CGAffineTransform(rotationAngle: CGFloat(degrees * .pi / 180))
    }
}

/** The height of the card at the bottom of the map. */
private struct CardHeight: PreferenceKey {
    static var defaultValue: CGFloat = 0
    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) { value = max(value, nextValue()) }
}

/** The height of what lies over the top of the map: the search, or the trip's addresses. */
private struct HeadHeight: PreferenceKey {
    static var defaultValue: CGFloat = 0
    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) { value = max(value, nextValue()) }
}

/** One thing the planner puts on the map: the start, a place on the way, the destination, a charging stop or a charger near the route. */
private struct PlanPinData: Equatable {
    enum Kind { case start, via, end, stop, charger }
    let kind: Kind
    let lat: Double
    let lon: Double
    var number = 0
    var chargerId: String? = nil
    var title = ""
    /** A charging stop of a network the user didn't pick. */
    var other = false
    var key: String { "\(other)|\(kind)|\(number)|\(chargerId ?? "")|\(lat),\(lon)" }
}

private final class PlanPin: NSObject, MKAnnotation {
    let data: PlanPinData
    /** Settable: a stop on the way can be dragged on the map. */
    @objc dynamic var coordinate: CLLocationCoordinate2D
    var title: String? { data.title }
    init(_ d: PlanPinData) {
        data = d
        coordinate = CLLocationCoordinate2D(latitude: d.lat, longitude: d.lon)
    }
}

/** The place a finger was held on. */
private final class HeldPin: NSObject, MKAnnotation {
    let coordinate: CLLocationCoordinate2D
    init(_ coordinate: CLLocationCoordinate2D) { self.coordinate = coordinate }
}

private struct CarMap: UIViewRepresentable {
    let car: CLLocationCoordinate2D?
    let carHeading: Double?
    let carName: String
    let chargers: [Charger]
    let showsUser: Bool
    let dark: Bool
    let focus: MapFocus?
    /** How much of the bottom of the map the card on top of it covers. */
    let covered: CGFloat
    /** How much of the top the search or the trip's addresses cover. */
    var coveredTop: CGFloat = 60
    /** The planned route (drawn as a line), what the plan puts on the map, and the room to leave around the route when it is shown whole. */
    var route: RouteData? = nil
    var pins: [PlanPinData] = []
    var fit = UIEdgeInsets(top: 110, left: 40, bottom: 40, right: 40)
    var onSelectPlan: (String?) -> Void = { _ in }
    /** A stop on the way (its number in the plan's stops on the way) was dragged to this position. */
    var onDragVia: (Int, Double, Double) -> Void = { _, _, _ in }
    /** The map stopped moving, zoomed in enough: the part on show (south, west, north, east), to load its chargers. */
    var onRegion: (Double, Double, Double, Double) -> Void = { _, _, _, _ in }
    /** Satellite pictures with the roads and names on top, instead of the street map. */
    var satellite = false
    /** The place a finger was held on (it gets a pin), and what to do when a finger is held somewhere. */
    var held: CLLocationCoordinate2D? = nil
    var onHold: (Double, Double) -> Void = { _, _ in }
    let onSelect: (Charger?) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    func makeUIView(context: Context) -> MKMapView {
        let map = MKMapView()
        map.delegate = context.coordinator
        map.showsCompass = true
        map.showsScale = true
        map.pointOfInterestFilter = .excludingAll
        map.register(MKMarkerAnnotationView.self, forAnnotationViewWithReuseIdentifier: "charger")
        map.register(MKMarkerAnnotationView.self, forAnnotationViewWithReuseIdentifier: "plan")
        map.register(CarTopView.self, forAnnotationViewWithReuseIdentifier: "car")
        map.register(MKMarkerAnnotationView.self, forAnnotationViewWithReuseIdentifier: "held")
        let hold = UILongPressGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.hold(_:)))
        hold.delegate = context.coordinator
        map.addGestureRecognizer(hold)
        return map
    }

    func updateUIView(_ map: MKMapView, context: Context) {
        let coordinator = context.coordinator
        coordinator.parent = self
        map.overrideUserInterfaceStyle = dark ? .dark : .light
        let type: MKMapType = satellite ? .hybridFlyover : .standard
        if map.mapType != type { map.mapType = type }
        map.showsUserLocation = showsUser
        // Apple's logo and legal link, the compass and the scale stay clear of the app's own buttons and card.
        let margins = UIEdgeInsets(top: coveredTop + 8, left: 4, bottom: covered, right: 66)
        if map.layoutMargins != margins { map.layoutMargins = margins }

        // The car.
        let carPin = map.annotations.compactMap { $0 as? CarPin }.first
        if let car = car {
            if let pin = carPin {
                if pin.coordinate.latitude != car.latitude || pin.coordinate.longitude != car.longitude { pin.coordinate = car }
                if pin.heading != carHeading {
                    pin.heading = carHeading
                    (map.view(for: pin) as? CarTopView)?.point(carHeading, mapHeading: map.camera.heading)
                }
            } else {
                map.addAnnotation(CarPin(car, carName, carHeading))
            }
        } else if let pin = carPin {
            map.removeAnnotation(pin)
        }

        // The place a finger was held on.
        let heldPin = map.annotations.compactMap { $0 as? HeldPin }.first
        if heldPin?.coordinate.latitude != held?.latitude || heldPin?.coordinate.longitude != held?.longitude {
            if let pin = heldPin { map.removeAnnotation(pin) }
            if let at = held { map.addAnnotation(HeldPin(at)) }
        }

        // The chargers: only what changed is added or taken away, so the map doesn't flicker.
        let wanted = Dictionary(chargers.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        let shown = map.annotations.compactMap { $0 as? ChargerPin }
        let gone = shown.filter { wanted[$0.charger.id] == nil }
        if !gone.isEmpty { map.removeAnnotations(gone) }
        let have = Set(shown.map { $0.charger.id })
        let fresh = chargers.filter { !have.contains($0.id) }
        if !fresh.isEmpty { map.addAnnotations(fresh.map { ChargerPin($0) }) }

        // What the trip planner shows: the same way, only what changed.
        let wantedPins = Dictionary(pins.map { ($0.key, $0) }, uniquingKeysWith: { first, _ in first })
        let shownPins = map.annotations.compactMap { $0 as? PlanPin }
        let gonePins = shownPins.filter { wantedPins[$0.data.key] == nil }
        if !gonePins.isEmpty { map.removeAnnotations(gonePins) }
        let havePins = Set(shownPins.map { $0.data.key })
        let freshPins = pins.filter { !havePins.contains($0.key) }
        if !freshPins.isEmpty { map.addAnnotations(freshPins.map { PlanPin($0) }) }

        // The planned route: drawn once per route, and shown whole when a new one arrives.
        let routeId = route.map { ObjectIdentifier($0) }
        if routeId != coordinator.routeId {
            coordinator.routeId = routeId
            map.removeOverlays(map.overlays)
            if let r = route, r.size > 1 {
                var coords: [CLLocationCoordinate2D] = []
                var last = -1.0
                for i in 0..<r.size {
                    // Points closer than ~30 m are skipped to keep it light.
                    if i != r.size - 1 && last >= 0 && r.km[i] - last < 0.03 { continue }
                    coords.append(CLLocationCoordinate2D(latitude: r.lat[i], longitude: r.lon[i]))
                    last = r.km[i]
                }
                let line = MKPolyline(coordinates: coords, count: coords.count)
                map.addOverlay(line, level: .aboveRoads)
                // `fit` is the whole room to leave. The map already keeps clear of its own margins (and always centres
                // between them), so only what `fit` asks for beyond those is added.
                let m = map.layoutMargins
                let room = UIEdgeInsets(top: max(fit.top - m.top, 0), left: max(fit.left - m.left, 0), bottom: max(fit.bottom - m.bottom, 0), right: max(fit.right - m.right, 0))
                map.setVisibleMapRect(line.boundingMapRect, edgePadding: room, animated: true)
            }
        }

        if let f = focus, f.serial != coordinator.lastFocus {
            let first = coordinator.lastFocus == nil
            coordinator.lastFocus = f.serial
            let region = MKCoordinateRegion(center: CLLocationCoordinate2D(latitude: f.lat, longitude: f.lon),
                                            span: MKCoordinateSpan(latitudeDelta: f.span, longitudeDelta: f.span))
            map.setRegion(region, animated: !first)
        }
    }

    final class Coordinator: NSObject, MKMapViewDelegate, UIGestureRecognizerDelegate {
        var parent: CarMap
        var lastFocus: Int?
        var routeId: ObjectIdentifier?
        init(_ parent: CarMap) { self.parent = parent }

        private static let lime = UIColor(red: 0.78, green: 0.95, blue: 0.42, alpha: 1)
        private static let amber = UIColor(red: 1.0, green: 0.71, blue: 0.28, alpha: 1)
        private static let ink = UIColor(red: 0.05, green: 0.055, blue: 0.063, alpha: 1)

        /** Hold a finger anywhere: a pin lands there, and the card tells what it is and takes you there. */
        @objc func hold(_ g: UILongPressGestureRecognizer) {
            guard g.state == .began, let map = g.view as? MKMapView else { return }
            let point = g.location(in: map)
            let at = map.convert(point, toCoordinateFrom: map)
            UIImpactFeedbackGenerator(style: .medium).impactOccurred()
            map.selectedAnnotations.forEach { map.deselectAnnotation($0, animated: false) }
            parent.onHold(at.latitude, at.longitude)
            // The cards cover the bottom of the map: a pin down there is brought up into view.
            if point.y > map.bounds.height * 0.62 { map.setCenter(at, animated: true) }
        }

        /** A finger on a pin belongs to the pin: a stop on the way is dragged like that. */
        func gestureRecognizer(_ g: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
            var v = touch.view
            while let view = v {
                if view is MKAnnotationView { return false }
                v = view.superview
            }
            return true
        }

        func mapView(_ mapView: MKMapView, viewFor annotation: MKAnnotation) -> MKAnnotationView? {
            if annotation is HeldPin {
                let view = mapView.dequeueReusableAnnotationView(withIdentifier: "held", for: annotation) as? MKMarkerAnnotationView
                view?.markerTintColor = UIColor(red: 0.90, green: 0.28, blue: 0.30, alpha: 1)
                view?.displayPriority = .required
                view?.clusteringIdentifier = nil
                view?.zPriority = .max
                view?.animatesWhenAdded = true
                return view
            }
            if let pin = annotation as? ChargerPin {
                let view = mapView.dequeueReusableAnnotationView(withIdentifier: "charger", for: annotation) as? MKMarkerAnnotationView
                let fast = pin.charger.maxKw >= 50
                view?.markerTintColor = fast ? Coordinator.amber : Coordinator.lime
                view?.glyphImage = UIImage(systemName: "bolt.fill")
                view?.glyphTintColor = Coordinator.ink
                view?.clusteringIdentifier = "charger"
                view?.displayPriority = .defaultHigh
                view?.titleVisibility = .hidden
                return view
            }
            if let pin = annotation as? PlanPin {
                let view = mapView.dequeueReusableAnnotationView(withIdentifier: "plan", for: annotation) as? MKMarkerAnnotationView
                view?.glyphText = nil
                view?.glyphImage = nil
                view?.clusteringIdentifier = nil
                view?.titleVisibility = .hidden
                view?.glyphTintColor = Coordinator.ink
                view?.displayPriority = .required
                view?.zPriority = .defaultUnselected
                view?.isDraggable = pin.data.kind == .via
                switch pin.data.kind {
                case .start:
                    view?.markerTintColor = Coordinator.amber
                    view?.glyphImage = UIImage(systemName: "car.fill")
                case .via:
                    view?.markerTintColor = UIColor.systemGray
                    view?.glyphImage = UIImage(systemName: "mappin")
                    view?.glyphTintColor = UIColor.white
                case .end:
                    view?.markerTintColor = Coordinator.ink
                    view?.glyphImage = UIImage(systemName: "flag.fill")
                    view?.glyphTintColor = UIColor.white
                case .stop:
                    view?.markerTintColor = pin.data.other ? Coordinator.amber : Coordinator.lime
                    view?.glyphText = "\(pin.data.number)"
                    view?.zPriority = .max
                case .charger:
                    view?.markerTintColor = UIColor.systemGray2
                    view?.glyphImage = UIImage(systemName: "bolt.fill")
                    view?.glyphTintColor = UIColor.white
                    view?.clusteringIdentifier = "planCharger"
                    view?.displayPriority = .defaultLow
                }
                return view
            }
            if let pin = annotation as? CarPin {
                let view = mapView.dequeueReusableAnnotationView(withIdentifier: "car", for: annotation) as? CarTopView
                view?.point(pin.heading, mapHeading: mapView.camera.heading)
                view?.displayPriority = .required
                view?.clusteringIdentifier = nil
                view?.zPriority = .max
                return view
            }
            return nil
        }

        func mapView(_ mapView: MKMapView, rendererFor overlay: MKOverlay) -> MKOverlayRenderer {
            guard let line = overlay as? MKPolyline else { return MKOverlayRenderer(overlay: overlay) }
            let r = MKPolylineRenderer(polyline: line)
            r.strokeColor = UIColor(red: 0.20, green: 0.47, blue: 0.96, alpha: 0.95)
            r.lineWidth = 5
            r.lineJoin = .round
            r.lineCap = .round
            return r
        }

        /** The map was turned: turn the car with it, so it keeps pointing the right way. */
        func mapView(_ mapView: MKMapView, regionDidChangeAnimated animated: Bool) {
            for case let pin as CarPin in mapView.annotations {
                (mapView.view(for: pin) as? CarTopView)?.point(pin.heading, mapHeading: mapView.camera.heading)
            }
            // Chargers follow the map: wherever it is moved to (zoomed in about as far as zoom 10 on Android), its chargers are loaded.
            let r = mapView.region
            let width = Double(mapView.bounds.width)
            if parent.route == nil, width > 0, r.span.longitudeDelta > 0, r.span.longitudeDelta <= 360 * width / (512 * 1024) {
                parent.onRegion(r.center.latitude - r.span.latitudeDelta / 2, r.center.longitude - r.span.longitudeDelta / 2,
                                r.center.latitude + r.span.latitudeDelta / 2, r.center.longitude + r.span.longitudeDelta / 2)
            }
        }

        func mapView(_ mapView: MKMapView, annotationView view: MKAnnotationView, didChange newState: MKAnnotationView.DragState, fromOldState oldState: MKAnnotationView.DragState) {
            guard let pin = view.annotation as? PlanPin, pin.data.kind == .via else { return }
            if newState == .ending || newState == .canceling {
                view.dragState = .none
                if newState == .ending { parent.onDragVia(pin.data.number, pin.coordinate.latitude, pin.coordinate.longitude) }
            }
        }

        func mapView(_ mapView: MKMapView, didSelect view: MKAnnotationView) {
            if let pin = view.annotation as? ChargerPin {
                parent.onSelect(pin.charger)
            } else if let pin = view.annotation as? PlanPin {
                if let id = pin.data.chargerId { parent.onSelectPlan(id) }
            } else if let cluster = view.annotation as? MKClusterAnnotation {
                // A bunch of chargers: go closer, so they come apart.
                mapView.showAnnotations(cluster.memberAnnotations, animated: true)
            }
        }

        func mapView(_ mapView: MKMapView, didDeselect view: MKAnnotationView) {
            if view.annotation is ChargerPin { parent.onSelect(nil) }
        }
    }
}

/** A box with only its top corners rounded: the sheet that comes up from the bottom. */
private struct TopRounded: Shape {
    var radius: CGFloat = 24
    func path(in rect: CGRect) -> Path {
        Path(UIBezierPath(roundedRect: rect, byRoundingCorners: [.topLeft, .topRight], cornerRadii: CGSize(width: radius, height: radius)).cgPath)
    }
}

struct MapView: View {
    @EnvironmentObject private var model: AppModel
    var body: some View { MapScreen(p: model.planner) }
}

private struct MapScreen: View {
    @ObservedObject var p: Planner
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var platform: Platform
    @Environment(\.lf) private var c
    @State private var selected: Charger?
    /** The place a finger was held on (its name is empty while the address is found). */
    @State private var held: Place?
    @State private var filter = "all"
    @State private var focus: MapFocus?
    @State private var serial = 0
    @State private var cardHeight: CGFloat = 96
    /** A charger along the planned route that was tapped on the map. */
    @State private var selPlan: String?
    /** The list of saved trips, opened from its chip on the map. */
    @State private var showSaved = false
    /** Satellite pictures on the map (remembered). */
    @AppStorage("mapSatellite") private var satellite = false
    /** The plan's sheet on a phone: 0 = only what the trip comes to, 1 = half the screen, 2 = nearly all of it. */
    @State private var level = 1
    /** The battery numbers and stays of the trip, on a sheet of their own. */
    @State private var showOptions = false
    @State private var headHeight: CGFloat = 112

    private func go(_ lat: Double, _ lon: Double, _ span: Double) {
        serial += 1
        focus = MapFocus(serial: serial, lat: lat, lon: lon, span: span)
    }

    private func showMe() {
        model.loadLocationAndWeather()
        if let me = platform.lastKnownLocation() {
            go(me.lat, me.lon, 0.03)
        } else if platform.locationDenied {
            platform.openAppSettings()
        } else if !platform.locationAllowed {
            platform.requestLocation()
        } else if let st = model.ui.status, let lat = st.lat, let lon = st.lon {
            go(lat, lon, 0.03)
        }
    }

    private func start() {
        let ui = model.ui
        if model.mapFast {
            model.mapFast = false
            filter = "fast"
            if let lat = ui.status?.lat ?? ui.myLat, let lon = ui.status?.lon ?? ui.myLon {
                // Far enough out to have the nearest ones in view.
                go(lat, lon, 2 * model.fastHalfKm() / (111.3 * max(cos(lat * .pi / 180), 0.2)))
            }
        }
        if focus == nil {
            if let st = ui.status, let lat = st.lat, let lon = st.lon {
                go(lat, lon, 0.045)
            } else if let lat = ui.myLat, let lon = ui.myLon {
                go(lat, lon, 0.045)
            }
        }
        if !platform.locationAllowed && !platform.locationDenied { platform.requestLocation() }
        if ui.chargers.isEmpty { model.loadChargers() }
    }

    /** The map, zoomed out to show the whole trip, goes back to the car (or the phone). */
    private func tripClosed() {
        selPlan = nil
        showOptions = false
        let ui = model.ui
        if let lat = ui.status?.lat ?? ui.myLat, let lon = ui.status?.lon ?? ui.myLon { go(lat, lon, 0.045) }
    }

    private func openPlanner() {
        selected = nil
        held = nil
        showSaved = false
        p.begin()
        if model.ui.trips.isEmpty && !model.ui.tripsLoading { model.loadTrips() }
    }

    /** A finger was held on the map: the place shows at once, and its address when it is found. */
    private func hold(_ lat: Double, _ lon: Double) {
        held = Place(name: "", detail: "", lat: lat, lon: lon)
        selected = nil
        selPlan = nil
        showSaved = false
        Task {
            let place = await p.placeAt(lat, lon)
            if let now = held, now.lat == lat, now.lon == lon { held = place }
        }
    }

    /** With its coordinates as the name when the address isn't found yet. */
    private func named(_ place: Place) -> Place {
        var out = place
        if out.name.isEmpty { out.name = Planner.coordinates(place.lat, place.lon) }
        return out
    }

    private func planTrip(to place: Place) {
        held = nil
        selected = nil
        showSaved = false
        level = 1
        if model.ui.trips.isEmpty && !model.ui.tripsLoading { model.loadTrips() }
        p.driveTo(named(place))
    }

    private func openSaved(_ t: SavedTrip) {
        showSaved = false
        selected = nil
        held = nil
        level = 1
        p.open = true
        p.openTrip(t)
    }

    /** What the plan puts on the map: start, places on the way, destination, the numbered stops and the other chargers near the route. */
    private func planPins() -> [PlanPinData] {
        var out: [PlanPinData] = []
        if let f = p.planFrom { out.append(PlanPinData(kind: .start, lat: f.lat, lon: f.lon, title: placeName(f))) }
        for (i, v) in p.planVias.enumerated() {
            let dest = p.planRound && i == p.planVias.count - 1
            out.append(PlanPinData(kind: dest ? .end : .via, lat: v.lat, lon: v.lon, number: i, title: placeName(v)))
        }
        if !p.planRound, let t = p.planTo { out.append(PlanPinData(kind: .end, lat: t.lat, lon: t.lon, title: placeName(t))) }
        let stops = p.plan?.stops ?? []
        var stopIds = Set<String>()
        for (i, s) in stops.enumerated() {
            stopIds.insert(s.charger.id)
            out.append(PlanPinData(kind: .stop, lat: s.charger.lat, lon: s.charger.lon, number: i + 1, chargerId: s.charger.id, title: s.charger.name, other: s.other))
        }
        // The other fast chargers near the route: tap one to charge there instead. A long route has hundreds; show an even pick.
        let others = p.chargers.filter { !stopIds.contains($0.id) && p.wanted($0) }
        let step = max(1, others.count / 150)
        for (i, ch) in others.enumerated() where i % step == 0 {
            out.append(PlanPinData(kind: .charger, lat: ch.lat, lon: ch.lon, chargerId: ch.id, title: ch.name))
        }
        return out
    }

    var body: some View {
        GeometryReader { geo in screen(geo.size, geo.safeAreaInsets.top) }
            .onAppear(perform: start)
            .onChange(of: model.ui.status?.lat) { _ in if focus == nil { start() } }
            .onChange(of: p.open) { open in if !open { tripClosed() } }
            .sheet(isPresented: $showOptions) { TripOptionsSheet(p: p) { showOptions = false } }
            // While the map is on show: the car's position as often as it is worth asking while the car drives (every
            // 5 seconds), and the whole status every 30 seconds, which also tells when it starts or stops driving.
            .task {
                var n = 0
                while !Task.isCancelled {
                    if UIApplication.shared.applicationState == .active {
                        if n % 6 == 0 { model.refresh() } else if model.ui.status?.moving == true { await model.refreshPosition() }
                        n += 1
                    }
                    try? await Task.sleep(nanoseconds: 5_000_000_000)
                }
            }
    }

    /** How tall the plan's sheet is at each of its three steps. Half way it leaves room for the route under the addresses. */
    private func sheetHeight(_ level: Int, _ full: CGFloat) -> CGFloat {
        if level == 0 { return 152 }
        return level == 1 ? max(min(full * 0.5, full - headHeight - 200), 270) : full - 6   // all of it covers the addresses too
    }

    private func screen(_ size: CGSize, _ safeTop: CGFloat) -> some View {
        let ui = model.ui
        let st = ui.status
        // Big screens (iPad, landscape): the planner sits beside the map. Phones: the search fills the screen, and a trip
        // lies over the map: its addresses on top, the plan on a sheet at the bottom.
        let wide = size.width >= 700
        let searching = p.open && p.field >= 0
        let planning = p.open && p.route != nil
        let sheet: CGFloat = p.plan == nil ? 150 : sheetHeight(level, size.height)
        let chargers = planning ? [] : (filter == "fast" ? ui.chargers.filter { $0.maxKw >= 50 } : ui.chargers)
        var car: CLLocationCoordinate2D? = nil
        if let lat = st?.lat, let lon = st?.lon { car = CLLocationCoordinate2D(latitude: lat, longitude: lon) }
        // Room for the pins too: they stand on their point, about 45 high.
        let half = sheetHeight(1, size.height)
        let fit = UIEdgeInsets(top: wide ? 110 : safeTop + headHeight + 46, left: wide ? 440 : 36, bottom: wide ? 48 : half + 14, right: 66)
        // With a route on show the plan's sheet counts from the start, before the plan is worked out: the route doesn't move when it comes.
        let onPhone: CGFloat = planning && p.plan == nil ? half : min(sheet, half)
        let covered: CGFloat = p.open ? (wide ? 0 : onPhone) : cardHeight + 20
        return ZStack(alignment: .topLeading) {
            CarMap(car: car, carHeading: st?.heading, carName: model.prefs.carName, chargers: chargers, showsUser: platform.locationAllowed, dark: c.isDark, focus: focus,
                   covered: covered, coveredTop: wide && p.open ? 12 : headHeight,
                   route: planning ? p.route : nil, pins: planning ? planPins() : [], fit: fit, onSelectPlan: { selPlan = $0; selected = nil; held = nil }, onDragVia: { p.dragStop($0, $1, $2) },
                   onRegion: { model.loadChargersInView($0, $1, $2, $3) }, satellite: satellite,
                   held: held.map { CLLocationCoordinate2D(latitude: $0.lat, longitude: $0.lon) }, onHold: hold) { sel in
                selected = sel
                if sel != nil { held = nil }
            }
                .ignoresSafeArea(edges: .top)
            if !p.open {
                browse(st)
            } else if wide {
                sidePanel(searching)
                if !searching {
                    planCharger(416)
                    heldOnTrip(416)
                }
                HStack { Spacer(minLength: 0); controls }.padding(12)
            } else if searching {
                searchScreen
            } else {
                tripOverMap(size)
            }
        }
        .onPreferenceChange(HeadHeight.self) { h in
            if h > 0 && abs(h - headHeight) > 1 { headHeight = h }
        }
    }

    /** The type of map (streets or satellite) and where I am, on the right. */
    private var controls: some View {
        VStack(spacing: 10) {
            mapButton(satellite ? "map.fill" : "globe.europe.africa.fill", satellite ? "Map" : "Satellite", c.text) { satellite.toggle() }
            mapButton("location.fill", "Show my location", Color(hex: 0xFF3D7BE0), showMe)
        }
    }

    private func mapButton(_ icon: String, _ label: String, _ tint: Color, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            LfIcon(icon, tint, 20).frame(width: 48, height: 48)
                .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(c.card))
                .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).strokeBorder(c.line, lineWidth: 1))
                .softShadow(c, 6)
                .contentShape(Rectangle())
        }
        .buttonStyle(LfPress())
        .accessibilityLabel(Text(verbatim: tr(label)))
    }

    // ---------------- not planning: search, filters, saved trips, the car and the latest places ----------------

    private func browse(_ st: VehicleStatus?) -> some View {
        let electric = st?.energyType == "Electric"
        return VStack(alignment: .leading, spacing: 8) {
            VStack(alignment: .leading, spacing: 8) {
                // The trip planner is for fully electric cars.
                if electric { searchPill.padding(.horizontal, 12) }
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        FilterChip(text: "All", active: filter == "all") { filter = "all" }
                        FilterChip(text: "Fast 50 kW+", active: filter == "fast", icon: LfIcons.bolt) { filter = "fast" }
                        if electric && !p.savedTrips.isEmpty { savedChip }
                    }
                    .padding(.vertical, 4)
                    .padding(.horizontal, 12)
                }
            }
            .background(GeometryReader { g in Color.clear.preference(key: HeadHeight.self, value: g.size.height + 10) })
            HStack(alignment: .top, spacing: 8) {
                VStack(alignment: .leading, spacing: 8) {
                    // The saved trips, right on the map: tap one and its route and stops are shown.
                    if showSaved && electric { savedPanel }
                    if let error = model.ui.chargerError {
                        T(error).font(LfType.small).foregroundColor(c.text).lineLimit(2)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 9)
                            .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(c.card))
                            .tap { model.loadChargers() }
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                controls
            }
            .padding(.horizontal, 12)
            Spacer(minLength: 0)
            bottomCard(st)
                .background(GeometryReader { g in Color.clear.preference(key: CardHeight.self, value: g.size.height) })
                .padding(.horizontal, 12)
        }
        .padding(.vertical, 10)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .onPreferenceChange(CardHeight.self) { h in
            if abs(h - cardHeight) > 1 { cardHeight = h }
        }
    }

    private var savedPanel: some View {
        ScrollView {
            SavedTripsList(p: p, title: false, onOpen: openSaved).padding(8)
        }
        .frame(maxWidth: 420, maxHeight: min(CGFloat(p.savedTrips.count) * 52 + 24, 320))
        .background(RoundedRectangle(cornerRadius: 24, style: .continuous).fill(c.card))
        .overlay(RoundedRectangle(cornerRadius: 24, style: .continuous).strokeBorder(c.line, lineWidth: 1))
        .softShadow(c, 8)
    }

    private var searchPill: some View {
        HStack(spacing: 12) {
            LfIcon("magnifyingglass", c.text2, 19)
            T("Where to?").font(.system(size: 16)).foregroundColor(c.muted).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
            LfIcon(LfIcons.route, c.onAccent, 17).frame(width: 40, height: 40).background(Circle().fill(c.accent))
        }
        .padding(.leading, 18)
        .padding(.trailing, 7)
        .frame(maxWidth: 560, minHeight: 54)
        .background(Capsule().fill(c.card))
        .overlay(Capsule().strokeBorder(c.line, lineWidth: 1))
        .softShadow(c, 8)
        .tap(openPlanner)
        .accessibilityLabel(Text(verbatim: tr("Plan a trip: where to?")))
    }

    private var savedChip: some View {
        FilterChip(text: tr("Saved trips") + " · \(p.savedTrips.count)", active: showSaved, icon: LfIcons.route, plain: true) { showSaved.toggle(); selected = nil; held = nil }
    }

    // ---------------- planning ----------------

    /** Big screens: a panel beside the map with the search, or the addresses with the plan under them. */
    private func sidePanel(_ searching: Bool) -> some View {
        Group {
            if searching {
                PlanSearch(p: p, which: p.field).id(p.field)
            } else {
                ScrollView {
                    VStack(alignment: .leading, spacing: 12) {
                        TripStops(p: p) { p.close() }.padding(.horizontal, 12)
                        TripChoices(p: p) { showOptions = true }
                        VStack(alignment: .leading, spacing: 16) {
                            if p.plan == nil {
                                PlanWaiting(p: p)
                            } else {
                                PlanSummary(p: p)
                                PlanDetails(p: p, onOptions: { showOptions = true }) { la, lo in go(la, lo, 0.02) }
                            }
                        }
                        .padding(.horizontal, 16)
                    }
                    .padding(.vertical, 12)
                }
            }
        }
        .frame(width: 392)
        .frame(maxHeight: .infinity)
        .background(RoundedRectangle(cornerRadius: 26, style: .continuous).fill(c.bg))
        .clipShape(RoundedRectangle(cornerRadius: 26, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 26, style: .continuous).strokeBorder(c.line, lineWidth: 1))
        .softShadow(c)
        .padding(12)
    }

    /** Phones: the search fills the screen, so the keyboard has room. */
    private var searchScreen: some View {
        // On a screen between phone and tablet size it keeps a readable width, in the middle.
        PlanSearch(p: p, which: p.field).id(p.field)
            .frame(maxWidth: 600)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(c.bg.ignoresSafeArea())
    }

    /** Phones: the trip's addresses and choices on top of the map, and the plan (or what was tapped on the map) at the bottom. */
    private func tripOverMap(_ size: CGSize) -> some View {
        let picked = held != nil || selPlan != nil
        return ZStack(alignment: .bottom) {
            VStack(spacing: 8) {
                VStack(spacing: 6) {
                    TripStops(p: p) { p.close() }.padding(.horizontal, 12)
                    TripChoices(p: p) { showOptions = true }
                }
                .background(GeometryReader { g in Color.clear.preference(key: HeadHeight.self, value: g.size.height + 10) })
                HStack { Spacer(minLength: 0); controls }.padding(.horizontal, 12)
                Spacer(minLength: 0)
            }
            .padding(.top, 10)
            if picked {
                planCharger(12)
                heldOnTrip(12)
            } else if p.plan == nil {
                PlanWaiting(p: p)
                    .padding(18)
                    .background(RoundedRectangle(cornerRadius: 26, style: .continuous).fill(c.card))
                    .overlay(RoundedRectangle(cornerRadius: 26, style: .continuous).strokeBorder(c.line, lineWidth: 1))
                    .softShadow(c, 12)
                    .padding(12)
            } else {
                planSheet(size.height)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    /** The plan as a sheet over the map: drag its top up or down, or tap it, to see more of the plan or more of the map. */
    private func planSheet(_ full: CGFloat) -> some View {
        VStack(spacing: 0) {
            VStack(spacing: 0) {
                Capsule().fill(c.bar).frame(width: 40, height: 4).padding(.top, 10).padding(.bottom, 8)
                PlanSummary(p: p).padding(.horizontal, 20).padding(.bottom, 14).frame(maxWidth: 600)
            }
            .frame(maxWidth: .infinity)
            .contentShape(Rectangle())
            .onTapGesture { withAnimation(.easeOut(duration: 0.22)) { level = level == 1 ? 0 : 1 } }
            .gesture(DragGesture(minimumDistance: 8, coordinateSpace: .global).onEnded { g in
                let by = abs(g.translation.height) > full * 0.45 ? 2 : abs(g.translation.height) > 24 ? 1 : 0
                withAnimation(.easeOut(duration: 0.22)) { level = min(max(level + (g.translation.height < 0 ? by : -by), 0), 2) }
            })
            ScrollView {
                PlanDetails(p: p, onOptions: { showOptions = true }) { la, lo in
                    withAnimation(.easeOut(duration: 0.22)) { level = 0 }
                    go(la, lo, 0.02)
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 24)
                .frame(maxWidth: 600)
                .frame(maxWidth: .infinity)
            }
        }
        .frame(maxWidth: .infinity)
        .frame(height: sheetHeight(level, full))
        .background(TopRounded(radius: 28).fill(c.card))
        .clipShape(TopRounded(radius: 28))
        .softShadow(c, 16)
    }

    /** A card at the bottom of the map, `left` from its edge (on big screens the planner's panel is there). */
    private func atBottom<Content: View>(_ card: Content, _ left: CGFloat) -> some View {
        VStack { Spacer(minLength: 0); card.frame(maxWidth: 520) }
            .padding(.leading, left).padding(.trailing, 12).padding(.bottom, 12)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    /** A charger along the route that was tapped on the map: charge there, or take the stop out. */
    @ViewBuilder private func planCharger(_ left: CGFloat) -> some View {
        if held == nil, let id = selPlan, let ch = p.chargers.first(where: { $0.id == id }) {
            let isStop = p.plan?.stops.contains { $0.charger.id == id } == true
            atBottom(PlanChargerCard(ch: ch, isStop: isStop, onAdd: { p.addStop(id); selPlan = nil }, onRemove: { p.removeStop(id); selPlan = nil }, onClose: { selPlan = nil }), left)
        }
    }

    /** A place held on the map while a trip is on show: make it a stop on the way. */
    @ViewBuilder private func heldOnTrip(_ left: CGFloat) -> some View {
        if let h = held {
            let add: (() -> Void)? = p.route != nil && p.canAddStop ? { held = nil; p.addVia(named(h)) } : nil
            atBottom(PlaceCard(p: p, place: h, onPlan: nil, onAddStop: add, onClose: { held = nil })
                .padding(16)
                .background(RoundedRectangle(cornerRadius: 26, style: .continuous).fill(c.card))
                .overlay(RoundedRectangle(cornerRadius: 26, style: .continuous).strokeBorder(c.line, lineWidth: 1))
                .softShadow(c, 12), left)
        }
    }

    /** The place held on the map, the tapped charger, or the car. */
    private func bottomCard(_ st: VehicleStatus?) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            if let h = held {
                // The trip planner is for fully electric cars.
                PlaceCard(p: p, place: h, onPlan: st?.energyType == "Electric" ? { planTrip(to: h) } : nil, onAddStop: nil, onClose: { held = nil })
            } else if let sel = selected {
                chargerCard(sel)
            } else {
                carAndLatest(st)
            }
            T(model.ui.chargers.isEmpty ? "Map: Apple Maps" : model.ui.chargers.contains { $0.id.hasPrefix("irve-") } ? "Map: Apple Maps · Chargers: IRVE (data.gouv.fr)" : "Map: Apple Maps · Chargers: OpenStreetMap").font(.system(size: 10)).foregroundColor(c.muted)
                .tap { platform.openUrl("https://www.openstreetmap.org/copyright") }
        }
        .padding(16)
        .frame(maxWidth: 520, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 26, style: .continuous).fill(c.card))
        .overlay(RoundedRectangle(cornerRadius: 26, style: .continuous).strokeBorder(c.line, lineWidth: 1))
        .softShadow(c)
        .frame(maxWidth: .infinity)
    }

    /** Where the car is, and the latest places from the search: tap one and the trip there is planned. */
    @ViewBuilder private func carAndLatest(_ st: VehicleStatus?) -> some View {
        carLine(st)
        let latest = st?.energyType == "Electric" ? p.latest : []
        if latest.isEmpty {
            T("Tap a charger, or hold the map to choose a place").font(LfType.small).foregroundColor(c.muted).ownHeight()
        } else {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(Array(latest.enumerated()), id: \.offset) { _, place in latestPill(place) }
                }
                .padding(.horizontal, 16)
            }
            .padding(.horizontal, -16)
        }
    }

    private func latestPill(_ place: Place) -> some View {
        HStack(spacing: 7) {
            LfIcon(LfIcons.clock, c.muted, 14)
            Plain(placeName(place)).font(.system(size: 13, weight: .semibold)).foregroundColor(c.text).lineLimit(1).frame(maxWidth: 170)
        }
        .fixedSize(horizontal: true, vertical: false)
        .padding(.horizontal, 14)
        .frame(minHeight: 40)
        .background(Capsule().fill(c.raised))
        .tap { planTrip(to: place) }
    }

    private func carLine(_ st: VehicleStatus?) -> some View {
        HStack(spacing: 12) {
            LfIcon(LfIcons.car, c.accentInk, 20).frame(width: 42, height: 42).background(Circle().fill(c.raised))
            VStack(alignment: .leading, spacing: 0) {
                T("Your car").font(LfType.label).foregroundColor(c.text)
                T(st?.lat == nil ? "Position not available yet" : st?.moving == true ? "Driving" : "Parked").font(LfType.small).foregroundColor(c.muted)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if let lat = st?.lat, let lon = st?.lon { IconSpot(icon: LfIcons.pin, label: "Show on map", tint: c.accentInk, size: 17) { go(lat, lon, 0.012) } }
        }
    }

    @ViewBuilder private func chargerCard(_ sel: Charger) -> some View {
        let place = "\(Fmt.fixed(sel.lat, 6)),\(Fmt.fixed(sel.lon, 6))"
        HStack(alignment: .center, spacing: 12) {
            LfIcon(LfIcons.bolt, c.onAccent, 19).frame(width: 42, height: 42).background(Circle().fill(c.accent))
            VStack(alignment: .leading, spacing: 3) {
                Plain(sel.name).font(.system(size: 17, weight: .semibold)).foregroundColor(c.text)
                T(details(sel)).font(LfType.small).foregroundColor(c.muted)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Button(action: { selected = nil }) { LfIcon(LfIcons.close, c.muted, 20).frame(width: 36, height: 36).contentShape(Rectangle()) }
                .buttonStyle(LfPress())
                .accessibilityLabel(Text(verbatim: tr("Close")))
        }
        HStack(spacing: 10) {
            PrimaryButton("Navigate", icon: "location.fill") { platform.openUrl("https://maps.apple.com/?daddr=\(place)&dirflg=d") }
            // Google Maps opens in its app when it is installed, else in the browser.
            SecondaryButton("Google Maps") { platform.openUrl("https://www.google.com/maps/dir/?api=1&destination=\(place)&travelmode=driving") }
        }
        if model.ui.status?.energyType == "Electric" {
            SecondaryButton("Plan trip") { planTrip(to: Place(name: sel.name, detail: sel.address, lat: sel.lat, lon: sel.lon)) }
        }
    }

    private func details(_ sel: Charger) -> String {
        var bits: [String] = []
        if !sel.address.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { bits.append(sel.address) }
        if sel.maxKw > 0 { bits.append("\(JSONValue.javaInt(sel.maxKw)) kW") }
        bits.append("\(sel.points) points")
        return bits.joined(separator: " · ")
    }
}

private struct FilterChip: View {
    @Environment(\.lf) private var c
    let text: String
    let active: Bool
    var icon: String? = nil
    /** The text is already in the app's language. */
    var plain = false
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 6) {
                if let i = icon { LfIcon(i, active ? c.card : c.accentInk, 14) }
                Plain(plain ? text : tr(text)).font(.system(size: 13, weight: .semibold)).foregroundColor(active ? c.card : c.text).lineLimit(1)
            }
            .padding(.horizontal, 15)
            .frame(minHeight: 40)
            .background(Capsule().fill(active ? c.text : c.card))
            .overlay(Capsule().strokeBorder(active ? c.text : c.line, lineWidth: 1))
            .softShadow(c, 4)
            .contentShape(Capsule())
        }
        .buttonStyle(LfPress())
        .accessibilityAddTraits(active ? [.isSelected] : [])
    }
}
