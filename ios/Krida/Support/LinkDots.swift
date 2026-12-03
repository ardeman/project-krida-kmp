import SwiftUI

/// Quiet 4-dot link cue under a seat tile in Nearby / Online games. `bars` is how many light
/// up (0…4); the rest stay dim. Hidden from accessibility — the seat name already names the player.
struct LinkDots: View {
    var bars: Int
    var on: Bool = false
    var s: CGFloat

    private let count = 4

    var body: some View {
        let lit = max(0, min(count, bars))
        let fill = on ? Color(hex: 0xFBE7D3) : Theme.accent
        let empty = on ? Color(hex: 0xFBE7D3).opacity(0.28) : Theme.muted.opacity(0.35)
        HStack(spacing: 2 * s) {
            ForEach(0..<count, id: \.self) { i in
                Circle()
                    .fill(i < lit ? fill : empty)
                    .frame(width: 4 * s, height: 4 * s)
            }
        }
        .accessibilityHidden(true)
    }
}
