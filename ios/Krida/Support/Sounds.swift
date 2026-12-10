import AVFoundation
import Shared
import SwiftUI

/// Krida's sounds: effects and voice lines in Indonesian
/// and English (`Audio/*.m4a`, made with ElevenLabs in
/// project-pamerstudio-node/krida), and looping background music. The ambient session mixes
/// with other apps' audio and follows the silent switch. Sound and music are toggled apart.
@MainActor
final class Sounds: ObservableObject {
    static let shared = Sounds()

    enum Effect: String, CaseIterable {
        case sow = "sfx_sow", store = "sfx_store", capture = "sfx_capture", turn = "sfx_turn"
        case win = "sfx_win", lose = "sfx_lose", tap = "sfx_tap"
        case die = "sfx_die", step = "sfx_step"
        case miss = "sfx_miss", hit = "sfx_hit", sunk = "sfx_sunk"
        case night = "sfx_night", dawn = "sfx_dawn"
    }

    enum Line: String, CaseIterable {
        case yourTurn = "vo_your_turn", theirTurn = "vo_their_turn", shoot = "vo_shoot"
        case win = "vo_win", lose = "vo_lose", draw = "vo_draw"
        case pick = "vo_pick", rollAgain = "vo_roll_again", captured = "vo_captured", home = "vo_home"
        case ladder = "vo_ladder", snake = "vo_snake", pass = "vo_pass"
        case diceOff = "vo_dice_off", placeShips = "vo_place_ships"
        case die1 = "vo_die_1", die2 = "vo_die_2", die3 = "vo_die_3"
        case die4 = "vo_die_4", die5 = "vo_die_5", die6 = "vo_die_6"
        case miss = "vo_miss", hit = "vo_hit", sunk = "vo_sunk"
        case night = "vo_night", dawn = "vo_dawn", peaceful = "vo_peaceful", day = "vo_day"
        case vote = "vo_vote", election = "vo_election"
        case townWin = "vo_town_win", wolvesWin = "vo_wolves_win", youDied = "vo_you_died"
        case intro = "vo_intro", wolvesWake = "vo_wolves_wake", seerWake = "vo_seer_wake"
        case doctorWake = "vo_doctor_wake", witchWake = "vo_witch_wake"
        case lynched = "vo_lynched", noLynch = "vo_no_lynch", newHead = "vo_new_head"
        case hunterShot = "vo_hunter_shot", successor = "vo_successor"
        case domino = "vo_domino", gapleBlock = "vo_gaple_block"
        case lineClear = "vo_line_clear", combo = "vo_combo", noRoom = "vo_no_room"
    }

    @AppStorage("soundOn") var soundOn = true {
        willSet { objectWillChange.send() }
    }
    @AppStorage("musicOn") var musicOn = true {
        willSet { objectWillChange.send() }
        didSet { updateMusic() }
    }

    /// A few players per effect so quick seed drops can overlap.
    private var effects: [Effect: [AVAudioPlayer]] = [:]
    /// Each line in Indonesian and in English (`<name>_en`), spoken in the app language.
    private var lines: [Line: AVAudioPlayer] = [:]
    private var linesEn: [Line: AVAudioPlayer] = [:]
    private var music: AVAudioPlayer?
    private var active = false

    private init() {
        try? AVAudioSession.sharedInstance().setCategory(.ambient)
        for effect in Effect.allCases {
            effects[effect] = (0..<(effect == .sow || effect == .step || effect == .die ? 4 : 2)).compactMap { _ in Self.player(effect.rawValue) }
        }
        for line in Line.allCases {
            lines[line] = Self.player(line.rawValue)
            linesEn[line] = Self.player(line.rawValue + "_en")
        }
        music = Self.player("bgm")
        music?.numberOfLoops = -1
        music?.volume = 0.35
    }

    private static func player(_ name: String) -> AVAudioPlayer? {
        guard let url = Bundle.main.url(forResource: name, withExtension: "m4a") else { return nil }
        let player = try? AVAudioPlayer(contentsOf: url)
        player?.prepareToPlay()
        return player
    }

    /// Seed clicks repeat many times a move, so they sit under the voice and the music.
    private static let volume: [Effect: Float] = [
        .sow: 0.45, .store: 0.6, .tap: 0.4, .die: 0.6, .step: 0.45,
        .miss: 0.7, .hit: 0.85, .sunk: 1,
        .night: 0.75, .dawn: 0.7,
    ]

    func play(_ effect: Effect) {
        guard soundOn, let pool = effects[effect], let player = pool.first(where: { !$0.isPlaying }) ?? pool.first else { return }
        player.volume = Self.volume[effect] ?? 1
        player.currentTime = 0
        player.play()
    }

    /// Leaving a board stops its effects and voice without interrupting menu music or taps.
    func stopGameAudio() {
        for (effect, pool) in effects where effect != .tap {
            for player in pool { player.stop() }
        }
        for player in Array(lines.values) + Array(linesEn.values) { player.stop() }
    }

    /// A voice line cuts off the one before it, so two never talk over each other.
    func say(_ line: Line) {
        let english = Language.shared.code == .en
        guard soundOn, let player = english ? linesEn[line] : lines[line] else { return }
        (Array(lines.values) + Array(linesEn.values)).filter(\.isPlaying).forEach { $0.stop() }
        player.currentTime = 0
        player.play()
    }

    /// Speak the face that just landed (1…6) on ular tangga / ludo.
    func sayDie(_ value: Int) {
        let line: Line
        switch value {
        case 1: line = .die1
        case 2: line = .die2
        case 3: line = .die3
        case 4: line = .die4
        case 5: line = .die5
        case 6: line = .die6
        default: return
        }
        say(line)
    }

    /// Music plays only while the app is in the foreground.
    func setActive(_ value: Bool) {
        active = value
        if value { try? AVAudioSession.sharedInstance().setActive(true) }
        updateMusic()
    }

    private func updateMusic() {
        guard let music else { return }
        if active && musicOn {
            if !music.isPlaying { music.play() }
        } else if music.isPlaying {
            music.pause()
        }
    }
}

/// One cog that opens sound, music, and rotate in a dropdown (when the system lock holds the
/// phone still). Only the cog takes layout space; the menu floats so nearby HUD buttons stay put.
/// `opensUp` hangs the menu above the cog (home footer, leading side). Game HUDs keep the
/// default: opens down and toward the leading edge so a trailing cog is not clipped.
/// The menu is an overlay, so the row that holds this cog needs `.zIndex(1)` above whatever
/// is laid out under it. Later siblings otherwise paint over the menu.
/// `lobby` adds privacy, update, and restore rows. In-game cogs stay short.
struct SoundToggles: View {
    var opensUp = false
    var lobby = false

    @ObservedObject private var sounds = Sounds.shared
    @ObservedObject private var orientation = OrientationGate.shared
    @ObservedObject private var ads = Ads.shared
    @ObservedObject private var language = Language.shared
    @ObservedObject private var appUpdate = AppUpdate.shared
    @Environment(\.uiScale) private var s
    @Environment(\.tallWindow) private var tall
    @Environment(\.openURL) private var openURL
    @State private var open = false

    var body: some View {
        CircleIconButton(
            systemImage: open ? "xmark" : "gearshape.fill",
            label: open ? "Close settings" : "Settings",
        ) { open.toggle() }
        .overlay(alignment: opensUp ? .bottomLeading : .topTrailing) {
            if open {
                settingsMenu
                    .fixedSize()
                    .padding(opensUp ? .bottom : .top, 44 * s + 8 * s)
                    .transition(.opacity)
            }
        }
        .zIndex(1)
        .animation(.easeOut(duration: 0.15), value: open)
    }

    private var updateLabel: LocalizedStringKey {
        switch appUpdate.status {
        case .checking: "Checking…"
        case .upToDate: "You're up to date"
        case .available: "Update available"
        case .notListed: "Not on the App Store yet"
        case .failed: "Couldn't check"
        case .idle: "Check for update"
        }
    }

    private var updateSymbol: String {
        switch appUpdate.status {
        case .checking: "hourglass"
        case .upToDate: "checkmark.circle.fill"
        case .available: "arrow.down.circle"
        case .notListed: "questionmark.circle"
        case .failed: "exclamationmark.circle"
        case .idle: "arrow.triangle.2.circlepath"
        }
    }

    private var settingsMenu: some View {
        VStack(alignment: .leading, spacing: 2 * s) {
            SettingsMenuRow(
                systemImage: sounds.soundOn ? "speaker.wave.2.fill" : "speaker.slash.fill",
                label: sounds.soundOn ? "Turn sound off" : "Turn sound on",
                muted: !sounds.soundOn,
            ) { sounds.soundOn.toggle() }
            // SF Symbols has no slashed note; draw the bar when music is off.
            SettingsMenuRow(
                systemImage: "music.note",
                label: sounds.musicOn ? "Turn music off" : "Turn music on",
                muted: !sounds.musicOn,
                slashed: !sounds.musicOn,
            ) { sounds.musicOn.toggle() }
            // Wide boards already lock landscape; skip the flip there.
            if !orientation.forceLandscape {
                SettingsMenuRow(
                    systemImage: tall ? "rotate.right" : "rotate.left",
                    label: tall ? "Rotate to landscape" : "Rotate to portrait",
                ) {
                    open = false
                    orientation.flip(tallWindow: tall)
                }
            }
            if lobby { lobbyRows }
        }
        .padding(8 * s)
        .frame(minWidth: 200 * s, alignment: .leading)
        .background(Theme.surface, in: RoundedRectangle(cornerRadius: 16 * s, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 16 * s, style: .continuous).stroke(Theme.line, lineWidth: 1.5))
    }

    @ViewBuilder
    private var lobbyRows: some View {
        Rectangle().fill(Theme.line).frame(height: 1).padding(.vertical, 4 * s)
        SettingsMenuRow(systemImage: "hand.raised.fill", label: "Privacy policy") {
            open = false
            let url = language.code == .id ? Krida.shared.PRIVACY_URL_ID : Krida.shared.PRIVACY_URL_EN
            if let link = URL(string: url) { openURL(link) }
        }
        SettingsMenuRow(systemImage: updateSymbol, label: updateLabel) {
            switch appUpdate.status {
            case .available:
                appUpdate.openStore()
                open = false
            case .checking:
                break
            default:
                appUpdate.check()
            }
        }
        if !ads.removed {
            SettingsMenuRow(systemImage: "arrow.clockwise", label: "Restore purchases") {
                open = false
                ads.restorePurchases()
            }
        }
        if ads.privacyOptionsRequired {
            SettingsMenuRow(systemImage: "checkmark.shield", label: "Ad privacy") {
                open = false
                ads.showPrivacyOptions()
            }
        }
    }
}

private struct SettingsMenuRow: View {
    let systemImage: String
    let label: LocalizedStringKey
    var muted = false
    /// Diagonal bar over the symbol. Music off needs this; there is no slashed note.
    var slashed = false
    let action: () -> Void
    @Environment(\.uiScale) private var s

    var body: some View {
        Button {
            Sounds.shared.play(.tap)
            action()
        } label: {
            HStack(spacing: 12 * s) {
                Image(systemName: systemImage)
                    .font(.system(size: 18 * s, weight: .bold))
                    .foregroundStyle(muted ? Theme.muted : Theme.ink)
                    .frame(width: 22 * s, height: 22 * s)
                    .overlay {
                        if slashed {
                            Rectangle()
                                .fill(muted ? Theme.muted : Theme.ink)
                                .frame(width: 2 * s, height: 20 * s)
                                .rotationEffect(.degrees(-45))
                        }
                    }
                Text(label)
                    .font(Theme.font(14 * s, .bold))
                    .foregroundStyle(muted ? Theme.muted : Theme.ink)
                    .lineLimit(1)
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 12 * s)
            .frame(height: 44 * s)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text(label))
    }
}
