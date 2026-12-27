import ImageIO
import Shared
import SwiftUI
import UIKit

/// A Noto emoji. `moving` plays its animation while it is on screen, the app is in front and the
/// phone allows motion; otherwise, and until `EmojiMotion` has the moving picture, the still one
/// from the bundle shows. Same as Android (`account/EmojiPicture.kt`).
struct EmojiPicture: View {
    let emoji: Avatar.Emoji
    /// Already scaled by `uiScale`.
    let size: CGFloat
    let moving: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.scenePhase) private var scenePhase
    @State private var frames: EmojiFrames?
    @State private var visible = true
    /// Goes up when a picture is kept while this one is still missing, to look again.
    @State private var arrived = 0

    var body: some View {
        let plays = moving && !reduceMotion
        Group {
            if plays, let frames {
                TimelineView(.animation(minimumInterval: 1.0 / 10, paused: !visible || scenePhase != .active)) { time in
                    Image(uiImage: frames.image(at: time.date.timeIntervalSinceReferenceDate)).resizable().scaledToFit()
                }
            } else if let still = EmojiFrames.still(emoji.stillFile) {
                Image(uiImage: still).resizable().scaledToFit()
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
        .onGeometryChange(for: Bool.self) { proxy in
            // Outside a scroll view there is no such rectangle, and the picture counts as seen.
            guard let shown = proxy.bounds(of: .scrollView) else { return true }
            return shown.intersects(CGRect(origin: .zero, size: proxy.size))
        } action: { visible = $0 }
        .onAppear { visible = true }
        .onDisappear { visible = false }
        // Off screen the frames go too; the cache keeps the recent ones.
        .task(id: plays && visible && scenePhase == .active ? "\(emoji.emoji) \(arrived)" : "") {
            guard plays && visible else { return frames = nil }
            guard scenePhase == .active else { return }
            let loaded = await EmojiFrames.load(Int(emoji.emoji))
            if !Task.isCancelled { frames = loaded }
        }
        .onReceive(NotificationCenter.default.publisher(for: EmojiMotion.kept).receive(on: DispatchQueue.main)) { _ in
            if plays, frames == nil { arrived += 1 }
        }
    }
}

/// The decoded frames of one animated emoji, and the caches of both kinds of picture.
final class EmojiFrames: @unchecked Sendable {
    private let images: [UIImage]
    /// When each frame ends, in seconds from the start of the loop.
    private let ends: [Double]

    private static let moving = {
        let cache = NSCache<NSNumber, EmojiFrames>()
        cache.totalCostLimit = 24 << 20 // bytes; one emoji is 0.5 to 2.5 MB decoded
        return cache
    }()
    private static let stills = NSCache<NSString, UIImage>()

    private init?(url: URL) {
        guard let source = CGImageSourceCreateWithURL(url as CFURL, nil) else { return nil }
        var images: [UIImage] = []
        var ends: [Double] = []
        for i in 0..<CGImageSourceGetCount(source) {
            guard let image = CGImageSourceCreateImageAtIndex(source, i, nil) else { continue }
            let all = CGImageSourceCopyPropertiesAtIndex(source, i, nil) as? [CFString: Any]
            let webp = all?[kCGImagePropertyWebPDictionary] as? [CFString: Any]
            let seconds = (webp?[kCGImagePropertyWebPUnclampedDelayTime] as? Double) ?? (webp?[kCGImagePropertyWebPDelayTime] as? Double) ?? 0
            images.append(UIImage(cgImage: image).preparingForDisplay() ?? UIImage(cgImage: image))
            ends.append((ends.last ?? 0) + (seconds > 0 ? seconds : 1.0 / 10))
        }
        guard !images.isEmpty else { return nil }
        self.images = images
        self.ends = ends
    }

    func image(at time: Double) -> UIImage {
        let position = time.truncatingRemainder(dividingBy: ends[ends.count - 1])
        return images[ends.firstIndex { position < $0 } ?? 0]
    }

    static func load(_ emoji: Int) async -> EmojiFrames? {
        if let hit = moving.object(forKey: emoji as NSNumber) { return hit }
        guard let url = await EmojiMotion.shared.get(emoji) else { return nil }
        return await Task.detached(priority: .userInitiated) {
            guard let frames = EmojiFrames(url: url) else { return nil }
            moving.setObject(frames, forKey: emoji as NSNumber, cost: frames.images.count * 112 * 112 * 4)
            return frames
        }.value
    }

    static func still(_ file: String) -> UIImage? {
        if let hit = stills.object(forKey: file as NSString) { return hit }
        guard let url = Bundle.main.url(forResource: file, withExtension: "webp"),
              let image = UIImage(contentsOfFile: url.path) else { return nil }
        stills.setObject(image, forKey: file as NSString)
        return image
    }
}
