import UIKit

/// In-play vibration. Honours [Sounds.vibrationOn] (Getar). Finale cues also go through here.
@MainActor
enum Haptics {
    static func light() {
        guard Sounds.shared.vibrationOn else { return }
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
    }

    static func medium() {
        guard Sounds.shared.vibrationOn else { return }
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
    }

    /// Soft double tap — e.g. one of your tokens was captured.
    static func softDouble() {
        guard Sounds.shared.vibrationOn else { return }
        light()
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.055) { light() }
    }
}
