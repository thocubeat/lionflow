import SwiftUI
import UIKit

// The drum to roll up and down that the favourites and the saved trips lie on: the row in the middle lies in the
// light, the others bend away into the shadow. The same as in the Android app (ui/Reel.kt).

struct ReelItem: Identifiable {
    let id: String
    let icon: String
    let tint: Color
    let name: String
    let detail: String
    /** The symbol at the end of the row in the middle, what it is called and what it does. */
    let end: String
    let endLabel: String
    let endTint: Color
    let onEnd: () -> Void
    let onOpen: () -> Void
}

struct Reel: View {
    @Environment(\.lf) private var c
    let rows: [ReelItem]
    /** Which row is in the middle; between two rows while it rolls. */
    @State private var at: CGFloat

    private static let row: CGFloat = 54
    /** The drum's radius, in rows. */
    private static let round: CGFloat = 1.42

    init(rows: [ReelItem]) {
        self.rows = rows
        // With three or more, the drum starts on the second, so there is something above it too.
        _at = State(initialValue: rows.count >= 3 ? 1 : 0)
    }

    private var single: Bool { rows.count == 1 }
    private var high: CGFloat { single ? Reel.row + 14 : Reel.row * 2 * Reel.round }
    private var middle: Int { min(max(Int(at.rounded()), 0), max(rows.count - 1, 0)) }

    var body: some View {
        let drum = RoundedRectangle(cornerRadius: 24, style: .continuous)
        ZStack {
            drum.fill(LinearGradient(colors: single ? [c.card, c.card] : [c.slot, c.card, c.slot], startPoint: .top, endPoint: .bottom))
            lens
            ForEach(Array(rows.enumerated()), id: \.element.id) { i, item in
                let off = CGFloat(i) - at
                if abs(off) < 2.2 { bent(line(item, i == middle), off) }
            }
            if !single { shade }
        }
        .frame(maxWidth: .infinity)
        .frame(height: high)
        .clipShape(drum)
        .overlay(drum.strokeBorder(LinearGradient(colors: [c.line2, c.line], startPoint: .top, endPoint: .bottom), lineWidth: 1))
        .shadow(color: Color.black.opacity(c.isDark ? 0.5 : 0.14), radius: 9, x: 0, y: 5)
        .overlay(ReelTouch(count: rows.count, row: Reel.row, at: $at, onTap: tapped))
        // Read aloud as an ordinary list.
        .accessibilityRepresentation {
            VStack {
                ForEach(rows) { item in
                    Button(action: item.onOpen) { Text(verbatim: item.detail.isEmpty ? item.name : item.name + ", " + item.detail) }
                        .accessibilityAction(named: Text(verbatim: tr(item.endLabel)), item.onEnd)
                }
            }
        }
    }

    /** The light on the row in the middle. */
    private var lens: some View {
        let shape = RoundedRectangle(cornerRadius: 17, style: .continuous)
        let fill = c.isDark ? [Color(hex: 0xFF30343B), Color(hex: 0xFF1F2227)] : [Color.white, c.raised]
        let rim = [c.isDark ? Color.white.opacity(0.16) : Color.white, c.accentInk.opacity(0.28), c.accentInk.opacity(0.10)]
        return shape.fill(LinearGradient(colors: fill, startPoint: .top, endPoint: .bottom))
            .overlay(shape.strokeBorder(LinearGradient(colors: rim, startPoint: .top, endPoint: .bottom), lineWidth: 1))
            .shadow(color: Color.black.opacity(c.isDark ? 0.45 : 0.12), radius: 6, x: 0, y: 3)
            .frame(height: Reel.row)
            .padding(.horizontal, 7)
    }

    /** The drum turns away from the light at the top and the bottom. */
    private var shade: some View {
        let dark = c.isDark ? 0.55 : 0.15
        return LinearGradient(stops: [
            .init(color: Color.black.opacity(dark), location: 0), .init(color: Color.black.opacity(dark * 0.45), location: 0.17),
            .init(color: Color.black.opacity(0), location: 0.33), .init(color: Color.black.opacity(0), location: 0.67),
            .init(color: Color.black.opacity(dark * 0.45), location: 0.83), .init(color: Color.black.opacity(dark), location: 1),
        ], startPoint: .top, endPoint: .bottom)
    }

    private func bent<V: View>(_ view: V, _ off: CGFloat) -> some View {
        let turn = min(max(off / Reel.round, -1.55), 1.55)
        return view
            .scaleEffect(1 - 0.10 * min(1, abs(turn)))
            .rotation3DEffect(.radians(Double(-turn)), axis: (x: 1, y: 0, z: 0), perspective: 0.25)
            .opacity(pow(max(Double(cos(turn)), 0), 0.8))
            .offset(y: Reel.row * Reel.round * sin(turn))
    }

    private func line(_ item: ReelItem, _ inMiddle: Bool) -> some View {
        HStack(spacing: 12) {
            LfIcon(item.icon, item.tint, 15).frame(width: 34, height: 34).background(Circle().fill(item.tint.opacity(inMiddle ? 0.16 : 0.08)))
            VStack(alignment: .leading, spacing: 1) {
                Plain(item.name).font(.system(size: 15, weight: inMiddle ? .semibold : .medium)).foregroundColor(inMiddle ? c.text : c.text2).lineLimit(1)
                if !item.detail.isEmpty { Plain(item.detail).font(LfType.tiny).foregroundColor(c.muted).lineLimit(1) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            // What takes it away shows only on the one in the middle, so it isn't touched while rolling.
            LfIcon(item.end, item.endTint, 15).frame(width: 40, height: 40).opacity(inMiddle ? 1 : 0)
        }
        .padding(.leading, 10)
        .padding(.trailing, 4)
        .frame(height: Reel.row)
        .padding(.horizontal, 7)
    }

    /** A tap `y` below the middle of the drum, `fromEnd` from its right edge. */
    private func tapped(_ y: CGFloat, _ fromEnd: CGFloat) {
        let share = min(max(y / (Reel.row * Reel.round), -1), 1)
        let i = single ? 0 : Int((at + asin(share) * Reel.round).rounded())
        guard rows.indices.contains(i) else { return }
        if i == middle && fromEnd < 54 { rows[i].onEnd() } else { rows[i].onOpen() }
    }
}

/// The touches on the drum: an empty scroll view on top of it, so it rolls, slows down and hands over to the page at its
/// ends the way everything else on the phone does. It always stops with a row in the middle.
private struct ReelTouch: UIViewRepresentable {
    let count: Int
    let row: CGFloat
    @Binding var at: CGFloat
    let onTap: (CGFloat, CGFloat) -> Void

    func makeCoordinator() -> Roller { Roller(self) }

    func makeUIView(context: Context) -> RollView {
        let v = RollView()
        v.count = count
        v.row = row
        v.start = at
        v.backgroundColor = .clear
        v.showsVerticalScrollIndicator = false
        v.showsHorizontalScrollIndicator = false
        v.scrollsToTop = false
        // Without a bounce, a pull past the end moves the page instead.
        v.bounces = false
        v.contentInsetAdjustmentBehavior = .never
        v.decelerationRate = UIScrollView.DecelerationRate(rawValue: 0.994)
        v.delegate = context.coordinator
        let tap = UITapGestureRecognizer(target: context.coordinator, action: #selector(Roller.tapped(_:)))
        tap.delegate = context.coordinator
        v.addGestureRecognizer(tap)
        return v
    }

    func updateUIView(_ v: RollView, context: Context) {
        context.coordinator.parent = self
        if v.count != count { v.count = count; v.setNeedsLayout() }
    }
}

private final class RollView: UIScrollView {
    var count = 0
    var row: CGFloat = 54
    /** The row to start on, until the size is known. */
    var start: CGFloat?

    override func layoutSubviews() {
        super.layoutSubviews()
        guard bounds.height > 0 else { return }
        let last = CGFloat(max(count - 1, 0)) * row
        let size = CGSize(width: bounds.width, height: bounds.height + last)
        if contentSize != size { contentSize = size }
        if let s = start {
            start = nil
            contentOffset.y = min(s * row, last)
        } else if contentOffset.y > last {
            contentOffset.y = last
        }
    }
}

private final class Roller: NSObject, UIScrollViewDelegate, UIGestureRecognizerDelegate {
    var parent: ReelTouch
    private let tick = UISelectionFeedbackGenerator()
    private var passed: Int?

    init(_ parent: ReelTouch) { self.parent = parent }

    func scrollViewDidScroll(_ v: UIScrollView) {
        let at = v.contentOffset.y / parent.row
        let now = Int(at.rounded())
        if let before = passed, before != now, v.isTracking || v.isDecelerating { tick.selectionChanged() }
        passed = now
        if v.isTracking || v.isDragging || v.isDecelerating { parent.at = at }
        // Moved while the page is being laid out: told afterwards.
        else { DispatchQueue.main.async { [weak self] in self?.parent.at = at } }
    }

    func scrollViewWillEndDragging(_ v: UIScrollView, withVelocity velocity: CGPoint, targetContentOffset target: UnsafeMutablePointer<CGPoint>) {
        let last = CGFloat(max(parent.count - 1, 0))
        target.pointee.y = min(max((target.pointee.y / parent.row).rounded(), 0), last) * parent.row
    }

    func scrollViewDidEndDragging(_ v: UIScrollView, willDecelerate: Bool) { if !willDecelerate { settle(v) } }
    func scrollViewDidEndDecelerating(_ v: UIScrollView) { settle(v) }

    /** Stopped by a finger between two rows: on to the nearest one when the finger is gone. */
    private func settle(_ v: UIScrollView) {
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.12) { [weak self, weak v] in
            guard let self = self, let v = v, !v.isDragging, !v.isDecelerating else { return }
            if v.isTracking { self.settle(v); return }
            let y = (v.contentOffset.y / self.parent.row).rounded() * self.parent.row
            if abs(y - v.contentOffset.y) > 0.5 { v.setContentOffset(CGPoint(x: 0, y: y), animated: true) }
        }
    }

    /** A finger that stops the drum is not a tap on what lies there. */
    func gestureRecognizer(_ g: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
        !((g.view as? UIScrollView)?.isDecelerating ?? false)
    }

    @objc func tapped(_ g: UITapGestureRecognizer) {
        guard let v = g.view as? UIScrollView else { return }
        let p = g.location(in: v)
        parent.onTap(p.y - v.contentOffset.y - v.bounds.height / 2, v.bounds.width - p.x)
    }
}
