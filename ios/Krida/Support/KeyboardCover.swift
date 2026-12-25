import UIKit

/// The stage ignores the keyboard safe area, so screens with a text field ask here how much of
/// the window the keys cover.
@MainActor
enum KeyboardCover {
    /// Height of `note`'s keyboard that overlaps the key window. Zero when it is hidden or floating clear of the bottom.
    static func height(_ note: Notification) -> CGFloat {
        guard let raw = (note.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? NSValue)?.cgRectValue else { return 0 }
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let window = scenes.flatMap(\.windows).first(where: \.isKeyWindow) ?? scenes.first?.windows.first
        guard let window else { return 0 }
        let frame = window.convert(raw, from: nil)
        return max(0, window.bounds.maxY - frame.minY)
    }
}
