import SwiftUI

/// Where a seat's name plate goes, in view points: over the head, or under the feet in front.
/// `side` is −1 or 1 for the outermost seats, whose plates can move outward.
struct SeatSpot: Equatable {
    let point: CGPoint
    let below: Bool
    let side: Int
}

struct PlateSpot: LayoutValueKey {
    static let defaultValue: SeatSpot? = nil
}

struct PlateWidth: LayoutValueKey {
    static let defaultValue: CGFloat = 104
}

/// Centres each plate over (or under) its seat, kept inside the scene.
struct PlateLayout: Layout {
    let edge: CGFloat
    /// Seven or eight plates only fit when the outer ones step aside.
    let aside: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        proposal.replacingUnspecifiedDimensions()
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for view in subviews {
            guard let spot = view[PlateSpot.self] else { continue }
            let offer = ProposedViewSize(width: view[PlateWidth.self], height: nil)
            let size = view.sizeThatFits(offer)
            let x = spot.point.x - size.width / 2 + CGFloat(spot.side) * aside
            let y = spot.below ? spot.point.y + edge : spot.point.y - size.height
            view.place(
                at: CGPoint(
                    x: bounds.minX + min(max(x, edge), max(edge, bounds.width - size.width - edge)),
                    y: bounds.minY + min(max(y, edge), max(edge, bounds.height - size.height - edge))
                ),
                proposal: offer
            )
        }
    }
}
