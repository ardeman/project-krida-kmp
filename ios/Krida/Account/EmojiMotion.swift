import CryptoKit
import Foundation
import Shared

/// The moving emoji pictures, kept in the caches folder. Each is downloaded from the site the
/// first time it shows, or comes from another phone in a nearby room (`AvatarFiles`). Same as
/// Android (`account/EmojiMotion.kt`).
@MainActor
final class EmojiMotion {
    static let shared = EmojiMotion()
    /// Posted when a picture is kept, so a badge that shows the still one looks again.
    static let kept = Notification.Name("EmojiMotionKept")
    private static let retrySeconds: TimeInterval = 15

    private var loading: [Int: Task<URL?, Never>] = [:]
    private var failedAt: [Int: Date] = [:]

    /// The kept picture, downloaded first when needed; nil without internet.
    func get(_ emoji: Int) async -> URL? {
        let file = Self.file(emoji)
        if FileManager.default.fileExists(atPath: file.path) { return file }
        if let task = loading[emoji] { return await task.value }
        if let failed = failedAt[emoji], Date.now.timeIntervalSince(failed) < Self.retrySeconds { return nil }
        let task = Task<URL?, Never> {
            guard let url = URL(string: "\(Avatar.shared.MOTION_URL)emoji-\(Avatar.shared.EMOJI[emoji])-anim.webp"),
                  let (data, reply) = try? await URLSession.shared.data(from: url),
                  (reply as? HTTPURLResponse)?.statusCode == 200,
                  Self.keep(emoji, data) else { return nil }
            return file
        }
        loading[emoji] = task
        let result = await task.value
        loading[emoji] = nil
        failedAt[emoji] = result == nil ? .now : nil
        return result
    }

    nonisolated static func file(_ emoji: Int) -> URL {
        URL.cachesDirectory.appending(path: "emoji/\(Avatar.shared.EMOJI[emoji]).webp")
    }

    /// Keeps `data` when it is the right picture.
    @discardableResult
    nonisolated static func keep(_ emoji: Int, _ data: Data) -> Bool {
        let digest = SHA256.hash(data: data).prefix(8).map { String(format: "%02x", $0) }.joined()
        guard digest == Avatar.shared.motionDigest(emoji: Int32(emoji)) else { return false }
        let file = file(emoji)
        do {
            try FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
            try data.write(to: file, options: .atomic)
        } catch { return false }
        NotificationCenter.default.post(name: kept, object: nil)
        return true
    }
}

/// What a nearby room's session passes on to the other phones and keeps from them.
final class SharedAvatarFiles: AvatarFiles {
    /// The file being passed on, so its slices don't each read and convert all of it.
    private var last: (emoji: Int32, bytes: KotlinByteArray)?

    func has(emoji: Int32) -> Bool { FileManager.default.fileExists(atPath: EmojiMotion.file(Int(emoji)).path) }

    func read(emoji: Int32) -> KotlinByteArray? {
        if let last, last.emoji == emoji { return last.bytes }
        guard let bytes = try? Data(contentsOf: EmojiMotion.file(Int(emoji))).toKotlin() else { return nil }
        last = (emoji, bytes)
        return bytes
    }

    func save(emoji: Int32, data: KotlinByteArray) { EmojiMotion.keep(Int(emoji), data.toData()) }
}
