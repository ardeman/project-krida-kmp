import RealityKit
import SwiftUI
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
        var colors = Array(repeating: (0, 0, 0), count: w * h)
        var seen = Array(repeating: false, count: w * h)
        for y in 0..<h {
            for x in 0..<w {
                let o = y * row + x * bpp
                let b = Int(ptr[o]), g = Int(ptr[o + 1]), r = Int(ptr[o + 2]), a = Int(ptr[o + 3])
                if a < 16 { continue }
                opaque += 1
                colors[y * w + x] = (r, g, b)
                seen[y * w + x] = true
            }
        }
        // A smooth backdrop gradient varies across the card but not between neighbours.
        // A board has hard edges, so a few neighbouring pixels differ sharply.
        var edges = 0
        func jump(_ a: (Int, Int, Int), _ b: (Int, Int, Int)) -> Bool {
            abs(a.0 - b.0) + abs(a.1 - b.1) + abs(a.2 - b.2) > 28
        }
        for y in 0..<h {
            for x in 0..<w where seen[y * w + x] {
                if x + 1 < w, seen[y * w + x + 1], jump(colors[y * w + x], colors[y * w + x + 1]) { edges += 1 }
                if y + 1 < h, seen[(y + 1) * w + x], jump(colors[y * w + x], colors[(y + 1) * w + x]) { edges += 1 }
            }
        }
        return opaque < 4 || edges < 3
    }

    /// Waits for a frame that actually contains the board, then calls `accept` on the main actor.
    /// `still` drops the shot when a newer size has already taken over.
    @MainActor
    static func capture(_ view: ARView, tries: Int, still: @escaping () -> Bool, accept: @escaping (UIImage) -> Void) {
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.45) {
            guard still() else { return }
            // Not on screen yet: the drawable is empty, and a shot of it is the peach backdrop.
            guard view.window != nil, view.bounds.width > 2, view.bounds.height > 2 else {
                if tries > 1 { capture(view, tries: tries - 1, still: still, accept: accept) }
                return
            }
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

/// The card pictures. The build ships one per game (`card-preview-<name>`); a missing
/// picture is still drawn once on first launch and kept in the cache.
enum PreviewStore {
    static let cardNames = ["congklak", "ular", "ludo", "perang", "gaple", "balok", "werewolf", "penyusup"]
    /// Bump to drop pictures already cached on devices (3: perang kapal ships were clipped).
    private static let revision = 3

    /// True when every board card was generated into this build.
    static var cardsReady: Bool {
        cardNames.allSatisfy { Bundle.main.url(forResource: "card-preview-\($0)", withExtension: "webp") != nil }
    }

    static func picture(_ name: String, _ size: CGSize) -> (UIImage, CGRect)? {
        if let built = bundled(name, size) { return built }
        guard let base = file(name, size),
              let data = try? Data(contentsOf: base.appendingPathExtension("png")),
              let image = UIImage(data: data),
              !PreviewShots.isBlank(image),
              let text = try? String(contentsOf: base.appendingPathExtension("frame"), encoding: .utf8)
        else { return nil }
        let n = text.split(whereSeparator: \.isWhitespace).compactMap { Double($0) }
        guard n.count == 4 else { return nil }
        return (image, CGRect(x: n[0], y: n[1], width: n[2], height: n[3]))
    }

    /// `card-preview-<name>.txt` is the crop as fractions of the card (x y w h).
    private static func bundled(_ name: String, _ size: CGSize) -> (UIImage, CGRect)? {
        guard size.width > 1, size.height > 1,
              let url = Bundle.main.url(forResource: "card-preview-\(name)", withExtension: "webp"),
              let data = try? Data(contentsOf: url),
              let image = UIImage(data: data),
              !PreviewShots.isBlank(image),
              // Baked on a phone; a card of another shape (Duo cover, iPad) would stretch it,
              // so that card draws its own picture instead.
              image.size.height > 0,
              abs((image.size.width / image.size.height) / (size.width / size.height) - 1) < 0.12
        else { return nil }
        let text = Bundle.main.url(forResource: "card-preview-\(name)", withExtension: "txt")
            .flatMap { try? String(contentsOf: $0, encoding: .utf8) } ?? "0 0 1 1"
        let n = text.split(whereSeparator: \.isWhitespace).compactMap { Double($0) }
        guard n.count == 4 else { return nil }
        return (image, CGRect(
            x: n[0] * size.width, y: n[1] * size.height,
            width: n[2] * size.width, height: n[3] * size.height
        ))
    }

    static func keep(_ name: String, _ size: CGSize, _ image: UIImage, frame: CGRect) {
        guard !PreviewShots.isBlank(image), let base = file(name, size), let data = image.pngData() else { return }
        let dir = base.deletingLastPathComponent()
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        try? data.write(to: base.appendingPathExtension("png"), options: .atomic)
        let line = "\(frame.minX) \(frame.minY) \(frame.width) \(frame.height)"
        try? line.write(to: base.appendingPathExtension("frame"), atomically: true, encoding: .utf8)
    }

    private static func file(_ name: String, _ size: CGSize) -> URL? {
        let w = Int(size.width.rounded())
        let h = Int(size.height.rounded())
        guard w > 1, h > 1,
              let dir = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask).first
        else { return nil }
        return dir.appendingPathComponent("card-previews-\(revision)/\(name)-\(w)x\(h)")
    }
}

/// Pins the RealityKit view to the size SwiftUI gave it. Returning the view itself leaves a
/// stale drawable, so the card or the board stays the empty backdrop.
struct RealityBoardHost: UIViewRepresentable {
    let view: ARView

    func makeUIView(context: Context) -> UIView {
        let host = FillingHost(content: view)
        host.isUserInteractionEnabled = false
        host.backgroundColor = .clear
        return host
    }

    func updateUIView(_ uiView: UIView, context: Context) {
        uiView.setNeedsLayout()
    }

    /// Sizes the scene in the layout pass. An autoresizing mask adds each change on top of a
    /// frame set too early, so turning the phone mid-game left the scene larger than its panel.
    /// When a layout change swaps hosts, the one on screen takes the scene back: SwiftUI can
    /// make the new host before the old one is gone, and the scene must not stay with the old.
    private final class FillingHost: UIView {
        private let content: UIView

        init(content: UIView) {
            self.content = content
            super.init(frame: .zero)
            addSubview(content)
        }

        @available(*, unavailable)
        required init?(coder: NSCoder) { fatalError() }

        override func didMoveToWindow() {
            super.didMoveToWindow()
            setNeedsLayout()
        }

        override func layoutSubviews() {
            super.layoutSubviews()
            guard window != nil else { return }
            if content.superview !== self { addSubview(content) }
            content.frame = bounds
        }
    }
}
