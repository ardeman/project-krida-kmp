import SwiftUI

/// Faint DEBUG label on the menu die of a debug build. It does not take layout
/// space, does not take taps, and sits on the die rather than on a control.
struct DebugMark: View {
    @Environment(\.uiScale) private var s

    var body: some View {
        #if DEBUG
        Text("DEBUG")
            .font(Theme.font(8 * s, .black))
            .foregroundStyle(Color.white.opacity(0.92))
            .padding(.horizontal, 3 * s)
            .padding(.vertical, 1 * s)
            .background(Theme.ink.opacity(0.42), in: RoundedRectangle(cornerRadius: 3 * s, style: .continuous))
            .allowsHitTesting(false)
            .accessibilityLabel(Text("Debug build"))
        #endif
    }
}
