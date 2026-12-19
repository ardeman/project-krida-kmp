import SwiftUI

/// One player's seat, shared by Ludo, ular tangga, Gaple, Battleship and Balok.
/// The avatar stays fully visible; a mark (score, square, or ships) sits in the
/// tile's corner above it. The live seat is outlined in its own colour.
/// Same as Android's `PlayerSeat`.
struct PlayerSeat: View {
    let name: String
    let color: Color
    var avatar: String? = nil
    var bot: Bool = false
    var live: Bool = false
    var mark: String? = nil
    var detail: String? = nil
    var linkBars: Int? = nil
    var dimmed: Bool = false
    var frameId: String? = nil
    @Environment(\.uiScale) private var s

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 12 * s)
        VStack(spacing: 3 * s) {
            if let mark {
                HStack {
                    Spacer(minLength: 0)
                    markBadge(mark)
                }
            }
            SeatAvatar(avatar: avatar, color: color, size: 36, bot: bot, frameId: frameId)
            Text(name)
                .font(Theme.font(11 * s, .bold))
                .foregroundStyle(Theme.ink)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
            if let linkBars {
                LinkDots(bars: linkBars, s: s)
            }
            if let detail {
                Text(verbatim: detail)
                    .font(Theme.font(10 * s, .semibold))
                    .foregroundStyle(Theme.muted)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
            }
        }
        .padding(.horizontal, 4 * s)
        .padding(.vertical, 5 * s)
        .frame(maxWidth: .infinity)
        .clay(shape, fill: live ? Theme.chip : Theme.surface, size: .tile, border: live ? color : nil, borderWidth: 2)
        .opacity(dimmed ? 0.45 : 1)
        .animation(.easeOut(duration: 0.2), value: live)
        .accessibilityElement(children: .combine)
    }

    private func markBadge(_ mark: String) -> some View {
        Text(verbatim: mark)
            .font(Theme.font(10 * s, .black))
            .foregroundStyle(light ? Theme.inkOnLight : .white)
            .lineLimit(1)
            .minimumScaleFactor(0.7)
            .padding(.horizontal, 3 * s)
            .frame(minWidth: 16 * s, minHeight: 16 * s)
            .background(color, in: Capsule())
            .padding(1.5 * s)
            .background(.white, in: Capsule())
    }

    /// Yellow needs dark digits; the other pawn colours take white.
    private var light: Bool {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        UIColor(color).getRed(&r, green: &g, blue: &b, alpha: &a)
        return 0.3 * r + 0.59 * g + 0.11 * b > 0.6
    }
}
