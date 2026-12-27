import Shared
import SwiftUI
import UIKit

/// Circular avatar: an emoji on a colour, a Google picture (only from the allowed host), or
/// the neutral person icon. An animated emoji moves only at 24 pt and up. Same as Android
/// (`account/AvatarBadge.kt`).
struct AvatarBadge: View {
    let avatar: String?
    var accountId: String? = nil
    var picture: String? = nil
    let size: CGFloat
    var ring: Bool = false
    @Environment(\.uiScale) private var s

    var body: some View {
        let side = size * s
        Group {
            let shown = Avatar.shared.resolve(avatar: avatar, accountId: accountId, picture: picture)
            if let google = shown as? Avatar.ResolvedGoogle {
                GoogleAvatar(url: google.url, size: side)
            } else if let picture = shown as? Avatar.ResolvedPicture {
                EmojiPicture(emoji: picture.emoji, size: side * 0.68, moving: picture.emoji.animated && size >= 24)
                    .frame(width: side, height: side)
                    .background(avatarColor(picture.emoji.backgroundArgb), in: Circle())
                    .clipShape(Circle())
            } else {
                Image(systemName: "person.fill")
                    .font(.system(size: side * 0.44, weight: .bold))
                    .foregroundStyle(Theme.muted)
                    .frame(width: side, height: side)
                    .background(Theme.chip, in: Circle())
            }
        }
        .overlay {
            if ring {
                Circle().stroke(Theme.accent, lineWidth: 3 * s)
            }
        }
    }
}

extension Array where Element == PlayerInfo {
    /// Wire avatar for `seat`, including computers ([Avatar.botMix] when seated).
    func frame(of seat: Int) -> String? {
        first(where: { Int($0.seat) == seat })?.cosmetics?.frame
            .flatMap { $0 == "frame_default" ? nil : $0 }
    }

    func avatar(of seat: Int) -> String? {
        first(where: { Int($0.seat) == seat })?.avatar
    }

    func isBot(_ seat: Int) -> Bool {
        first(where: { Int($0.seat) == seat })?.bot == true
    }

    /// Resolved cosmetics for `seat`. Bots stay default. Wire cosmetics win when present;
    /// otherwise a human seat on this phone uses the local CosmeticsStore.
    @MainActor
    func loadout(of seat: Int) -> CosmeticsLoadout {
        guard let player = first(where: { Int($0.seat) == seat }) else {
            return CosmeticsEngine.shared.resolvePeer(wire: nil)
        }
        if player.bot { return CosmeticsEngine.shared.resolvePeer(wire: nil) }
        if let wire = player.cosmetics {
            return CosmeticsEngine.shared.resolvePeer(wire: wire)
        }
        return CosmeticsStore.shared.resolved()
    }

    @MainActor
    func ludoPawns(of seat: Int) -> String { loadout(of: seat).ludoPawns }

    @MainActor
    func balokPieces(of seat: Int) -> String { loadout(of: seat).balokPieces }

    /// Pieces id per seat index 0..<n (at least 4 for a full Balok table).
    @MainActor
    func balokPiecesList(n: Int? = nil) -> [String] {
        let highest = map { Int($0.seat) }.max() ?? -1
        let count = n ?? Swift.max(4, highest + 1)
        return (0..<count).map { balokPieces(of: $0) }
    }
}

/// In-game seat marker: the player's avatar inside a ring of the seat `color`, or the plain
/// colour dot when the seat has no avatar (signed out, pass-and-play). Computers use [BotFace].
struct SeatAvatar: View {
    let avatar: String?
    let color: Color
    let size: CGFloat
    var bot: Bool = false
    /// Cosmetics frame id; nil / default = seat colour ring only.
    var frameId: String? = nil
    @Environment(\.uiScale) private var s

    var body: some View {
        let ringColor: Color = {
            if let frameId,
               let rgb = Cosmetics.shared.frameRgb(frameId: frameId),
               rgb.size >= 3 {
                return Color(
                    red: Double(rgb.get(index: 0)),
                    green: Double(rgb.get(index: 1)),
                    blue: Double(rgb.get(index: 2))
                )
            }
            return color
        }()
        if bot {
            let ring: CGFloat = size < 24 ? 2 : 3
            BotFace(avatar: avatar, size: size - ring * 2)
                .padding(ring * s)
                .background(ringColor, in: Circle())
        } else if let avatar {
            let ring: CGFloat = size < 24 ? 2 : 3
            AvatarBadge(avatar: avatar, size: size - ring * 2)
                .padding(ring * s)
                .background(ringColor, in: Circle())
        } else {
            Circle().fill(ringColor).frame(width: size * s, height: size * s)
        }
    }
}

/// Computer face: auto botMix colours with the desktop icon (not a human shape).
struct BotFace: View {
    let avatar: String?
    let size: CGFloat
    @Environment(\.uiScale) private var s

    var body: some View {
        let mix = Avatar.shared.parseMix(value: avatar) ?? Avatar.shared.botMix(seat: 0)
        let side = size * s
        Image(systemName: "desktopcomputer")
            .font(.system(size: side * 0.42, weight: .bold))
            .foregroundStyle(avatarColor(mix.symbolArgb))
            .frame(width: side, height: side)
            .background(avatarColor(mix.backgroundArgb), in: Circle())
    }
}

/// ARGB int from shared `Avatar.COLOURS` → SwiftUI colour.
func avatarColor(_ argb: Int32) -> Color {
    let u = UInt32(bitPattern: argb)
    return Color(
        .sRGB,
        red: Double((u >> 16) & 0xff) / 255,
        green: Double((u >> 8) & 0xff) / 255,
        blue: Double(u & 0xff) / 255,
        opacity: Double((u >> 24) & 0xff) / 255
    )
}

private struct GoogleAvatar: View {
    let url: String
    let size: CGFloat
    @State private var image: UIImage?

    var body: some View {
        Group {
            if let image {
                Image(uiImage: image).resizable().scaledToFill()
            } else {
                Image(systemName: "person.fill")
                    .font(.system(size: size * 0.44, weight: .bold))
                    .foregroundStyle(Theme.muted)
            }
        }
        .frame(width: size, height: size)
        .background(Theme.chip, in: Circle())
        .clipShape(Circle())
        .task(id: url) { image = await GooglePictures.load(url) }
    }
}

/// Small in-memory cache of Google profile pictures; loads only allowed URLs.
private enum GooglePictures {
    private static let cache = NSCache<NSString, UIImage>()

    static func load(_ url: String) async -> UIImage? {
        guard Avatar.shared.isGooglePictureUrl(value: url), let address = URL(string: url) else { return nil }
        if let hit = cache.object(forKey: url as NSString) { return hit }
        guard let (data, response) = try? await URLSession.shared.data(from: address),
              (response as? HTTPURLResponse)?.statusCode == 200,
              let image = UIImage(data: data) else { return nil }
        cache.setObject(image, forKey: url as NSString)
        return image
    }
}
