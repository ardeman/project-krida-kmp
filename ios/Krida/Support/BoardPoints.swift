import Shared
import SwiftUI

/// At most this many board taps show at once; older ones drop first.
private let maxShownPoints = Int(Points.shared.MAX_SHOWN)

/// One board tap from `seat` at `spot`. `n` tells two taps apart on this device.
struct PointEvent: Equatable {
    let seat: Int
    let spot: Int
    let n: Int

    @MainActor private static var next = 1

    @MainActor init(seat: Int, spot: Int) {
        self.seat = seat
        self.spot = spot
        n = PointEvent.next
        PointEvent.next += 1
    }
}

extension Array where Element == PointEvent {
    /// Appends a tap to a table's recent list, keeping only the last few.
    @MainActor func plusPoint(seat: Int, spot: Int) -> [PointEvent] {
        Array((self + [PointEvent(seat: seat, spot: spot)]).suffix(maxShownPoints))
    }
}

/// Fading avatars on the board for recent taps. `at` returns the screen point of a spot,
/// or nil when that place is not on screen. The overlay never takes taps.
struct BoardPoints: View {
    let points: [PointEvent]
    let players: [PlayerInfo]
    let nameOf: (Int) -> String
    let colorOf: (Int) -> Color
    let at: (Int) -> CGPoint?
    var size: CGFloat = 28
    @State private var tick = 0

    var body: some View {
        ZStack {
            if tick >= 0 {
                ForEach(points, id: \.n) { point in
                    if let xy = at(point.spot) {
                        PointMark(
                            point: point,
                            avatar: players.avatar(of: point.seat),
                            color: colorOf(point.seat),
                            bot: players.isBot(point.seat),
                            frameId: players.frame(of: point.seat),
                            name: nameOf(point.seat),
                            size: size,
                        )
                        .position(xy)
                        .allowsHitTesting(false)
                    }
                }
            }
        }
        .allowsHitTesting(false)
        .task(id: points.map(\.n)) {
            guard !points.isEmpty else { return }
            while !Task.isCancelled {
                do {
                    try await Task.sleep(for: .milliseconds(33))
                } catch {
                    return
                }
                tick += 1
            }
        }
    }
}

private struct PointMark: View {
    let point: PointEvent
    let avatar: String?
    let color: Color
    let bot: Bool
    let frameId: String?
    let name: String
    let size: CGFloat
    @State private var visible = true

    var body: some View {
        Group {
            if visible {
                SeatAvatar(avatar: avatar, color: color, size: size, bot: bot, frameId: frameId)
                    .opacity(0.62)
                    .accessibilityLabel(Text(String(format: String(localized: "%@ menunjuk di sini", bundle: .app), name)))
            }
        }
        .task(id: point.n) {
            do {
                try await Task.sleep(for: .milliseconds(Int(Points.shared.SHOW_MS)))
            } catch {
                return
            }
            visible = false
        }
    }
}
