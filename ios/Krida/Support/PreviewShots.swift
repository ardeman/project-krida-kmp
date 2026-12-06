import RealityKit
import UIKit

/// Lives in `@State` so a later size change can drop a snapshot that was already scheduled.
/// A `View` is a struct, so an `Int` captured by the snapshot closure would not see the bump.
@MainActor
final class PreviewShotGate {
    private var token = 0
    func bump() -> Int {
        token += 1
        return token
    }
    func matches(_ token: Int) -> Bool { self.token == token }
}

/// Shared snapshot check for the menu cards. A rotate used to cache the first frame RealityKit
/// handed back, which is often clear, so the card stayed blank at that size.
enum PreviewShots {
    /// True when the shot has no board: clear, or one flat colour.
    static func isBlank(_ image: UIImage) -> Bool {
        let w = 8
        let h = 6
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let small = UIGraphicsImageRenderer(size: CGSize(width: w, height: h), format: format).image { _ in
            image.draw(in: CGRect(x: 0, y: 0, width: CGFloat(w), height: CGFloat(h)))
        }
        guard let cg = small.cgImage,
              let data = cg.dataProvider?.data,
              let ptr = CFDataGetBytePtr(data) else { return false }
        let bpp = cg.bitsPerPixel / 8
        guard bpp >= 4 else { return false }
        let row = cg.bytesPerRow
        var opaque = 0
        var first: (Int, Int, Int)?
        var varied = false
        for y in 0..<h {
            for x in 0..<w {
                let o = y * row + x * bpp
                let b = Int(ptr[o]), g = Int(ptr[o + 1]), r = Int(ptr[o + 2]), a = Int(ptr[o + 3])
                if a < 16 { continue }
                opaque += 1
                if let f = first {
                    if abs(f.0 - r) + abs(f.1 - g) + abs(f.2 - b) > 24 { varied = true }
                } else {
                    first = (r, g, b)
                }
            }
        }
        return opaque < 4 || !varied
    }

    /// Waits for a frame that actually contains the board, then calls `accept` on the main actor.
    /// `still` drops the shot when a newer size has already taken over.
    @MainActor
    static func capture(_ view: ARView, tries: Int, still: @escaping () -> Bool, accept: @escaping (UIImage) -> Void) {
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.45) {
            guard still() else { return }
            view.snapshot(saveToHDR: false) { shot in
                DispatchQueue.main.async {
                    guard still() else { return }
                    if let shot, !isBlank(shot) {
                        accept(shot)
                    } else if tries > 1 {
                        capture(view, tries: tries - 1, still: still, accept: accept)
                    }
                }
            }
        }
    }
}
