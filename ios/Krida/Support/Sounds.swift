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
        case vote = "sfx_vote", fire = "sfx_fire", fall = "sfx_fall", shot = "sfx_shot"
        case bell = "sfx_bell", peek = "sfx_peek"
        case place = "sfx_place", shatter = "sfx_shatter", out = "sfx_out"
        case domino = "sfx_domino", shuffle = "sfx_shuffle"
        case gong = "sfx_gong", kendang = "sfx_kendang", flourish = "sfx_flourish"
        case card = "sfx_card", unmask = "sfx_unmask", escape = "sfx_escape"
        case link = "sfx_link", life = "sfx_life"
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
        case look = "vo_look", clue = "vo_clue", who = "vo_who", revote = "vo_revote"
        case caught = "vo_caught", escaped = "vo_escaped", guess = "vo_guess"
        case kataLife = "vo_kata_life", kataOut = "vo_kata_out"
        case kataFood = "vo_kata_food", kataAnimals = "vo_kata_animals", kataPlants = "vo_kata_plants"
        case kataPlaces = "vo_kata_places", kataThings = "vo_kata_things", kataJobs = "vo_kata_jobs"
        case kataSports = "vo_kata_sports", kataNature = "vo_kata_nature"
        case urutWrong = "vo_urut_wrong", urutTime = "vo_urut_time", urutHint = "vo_urut_hint"
    }

    /// Background loops: the menu's, one per game, and werewolf's moods.
    enum Music: String {
        case menu = "bgm_menu", congklak = "bgm_congklak", gaple = "bgm_gaple", ludo = "bgm_ludo"
        case ularTangga = "bgm_ular_tangga", perangKapal = "bgm_perang_kapal", balok = "bgm_balok"
        case werewolfNight = "bgm_werewolf_night", werewolfDay = "bgm_werewolf_day"
        case werewolfVote = "bgm_werewolf_vote", penyusup = "bgm_penyusup"
        case kataBerantai = "bgm_kata_berantai", urutAngka = "bgm_urut_angka"
    }

    private static let musicVolume: Float = 0.35
    /// Music level under a voice line, as a share of `musicVolume`.
    private static let duck: Float = 0.35
    private static let fadeSeconds = 1.2
    private static let duckSeconds = 0.25

    @AppStorage("soundOn") var soundOn = true {
        willSet { objectWillChange.send() }
    }
    @AppStorage("musicOn") var musicOn = true {
        willSet { objectWillChange.send() }
        didSet { updateMusic() }
    }
    /// In-play and finale vibration (Getar). Independent of sound.
    @AppStorage("vibrationOn") var vibrationOn = true {
        willSet { objectWillChange.send() }
    }

    /// A few players per effect so quick seed drops can overlap.
    private var effects: [Effect: [AVAudioPlayer]] = [:]
    /// Effects played at another pitch, by name and rate.
    private var pitched: [String: AVAudioPlayer] = [:]
    /// The voice line being spoken. Loaded when it is said: well over a hundred files, one at a time.
    private var voice: AVAudioPlayer?
    private var music: AVAudioPlayer?
    private var musicTrack: Music?
    private var track = Music.menu
    private var ducked = false
    private var unduck: DispatchWorkItem?
    private var active = false

    private init() {
        try? AVAudioSession.sharedInstance().setCategory(.ambient)
        for effect in Effect.allCases { effects[effect] = Self.pool(effect) }
        // iOS restarted its audio service: every player made before this is dead, music included.
        NotificationCenter.default.addObserver(
            forName: AVAudioSession.mediaServicesWereResetNotification, object: nil, queue: .main
        ) { _ in
            Task { @MainActor in Sounds.shared.rebuild() }
        }
    }

    private static func pool(_ effect: Effect) -> [AVAudioPlayer] {
        let size = switch effect {
        case .sow, .step, .die, .domino, .vote: 4
        default: 2
        }
        return (0..<size).compactMap { _ in player(effect.rawValue) }
    }

    /// Effects are kept ready for the whole run, unlike music and voice, so they go silent when
    /// something outside (a full-screen ad, a call, the camera) takes the audio away. The next
    /// play of each one makes its players again.
    func renewEffects() {
        effects = [:]
        pitched = [:]
    }

    private func rebuild() {
        try? AVAudioSession.sharedInstance().setCategory(.ambient)
        renewEffects()
        voice = nil
        music = nil
        musicTrack = nil
        setActive(active)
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
        .vote: 0.6, .fire: 0.8, .fall: 0.8, .shot: 0.85, .bell: 0.8, .peek: 0.7,
        .place: 0.5, .shatter: 0.9, .out: 0.8, .domino: 0.6, .shuffle: 0.7,
        .gong: 1, .kendang: 0.9, .flourish: 0.9,
        .card: 0.7, .unmask: 0.9, .escape: 0.9,
        .link: 0.8, .life: 0.8,
    ]

    func play(_ effect: Effect) {
        guard soundOn else { return }
        if start(effect) { return }
        effects[effect] = nil
        start(effect)
    }

    @discardableResult private func start(_ effect: Effect) -> Bool {
        let pool = effects[effect] ?? Self.pool(effect)
        effects[effect] = pool
        guard let player = pool.first(where: { !$0.isPlaying }) ?? pool.first else { return false }
        player.volume = Self.volume[effect] ?? 1
        player.currentTime = 0
        return player.play()
    }

    /// `effect` at another pitch: `rate` 0.5…2 speeds the sound up or down with it.
    func play(_ effect: Effect, rate: Float) {
        guard soundOn else { return }
        let key = "\(effect.rawValue)-\(Int(rate * 1000))"
        guard let player = pitched[key] ?? Self.pitchedPlayer(effect.rawValue, rate: rate) else { return play(effect) }
        pitched[key] = player
        player.volume = Self.volume[effect] ?? 1
        player.currentTime = 0
        player.play()
    }

    /// `AVAudioPlayer.rate` keeps the pitch, so the samples are wrapped as a WAV whose sample rate
    /// is `rate` times the real one.
    private static func pitchedPlayer(_ name: String, rate: Float) -> AVAudioPlayer? {
        guard let url = Bundle.main.url(forResource: name, withExtension: "m4a"),
              let file = try? AVAudioFile(forReading: url, commonFormat: .pcmFormatInt16, interleaved: true),
              let buffer = AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: AVAudioFrameCount(file.length)),
              (try? file.read(into: buffer)) != nil,
              let samples = buffer.int16ChannelData
        else { return nil }
        let channels = Int(file.processingFormat.channelCount)
        let bytes = Int(buffer.frameLength) * channels * 2
        let sampleRate = Int(file.processingFormat.sampleRate * Double(rate))
        var wav = Data()
        func text(_ s: String) { wav.append(contentsOf: s.utf8) }
        func u32(_ v: Int) { withUnsafeBytes(of: UInt32(v).littleEndian) { wav.append(contentsOf: $0) } }
        func u16(_ v: Int) { withUnsafeBytes(of: UInt16(v).littleEndian) { wav.append(contentsOf: $0) } }
        text("RIFF"); u32(36 + bytes); text("WAVEfmt "); u32(16); u16(1); u16(channels)
        u32(sampleRate); u32(sampleRate * channels * 2); u16(channels * 2); u16(16)
        text("data"); u32(bytes)
        wav.append(UnsafeBufferPointer(start: samples[0], count: bytes / 2))
        let player = try? AVAudioPlayer(data: wav)
        player?.prepareToPlay()
        return player
    }

    /// Leaving a board stops its effects and voice without interrupting menu music or taps.
    func stopGameAudio() {
        for (effect, pool) in effects where effect != .tap {
            for player in pool { player.stop() }
        }
        for player in pitched.values { player.stop() }
        voice?.stop()
        setDucked(false)
    }

    /// A voice line cuts off the one before it, so two never talk over each other.
    func say(_ line: Line) {
        let name = Language.shared.code == .en ? line.rawValue + "_en" : line.rawValue
        guard soundOn, let player = Self.player(name) else { return }
        voice?.stop()
        voice = player
        player.play()
        // The music steps back while the narrator talks.
        setDucked(true)
        unduck?.cancel()
        let restore = DispatchWorkItem { [weak self] in self?.setDucked(false) }
        unduck = restore
        DispatchQueue.main.asyncAfter(deadline: .now() + player.duration, execute: restore)
    }

    /// Picks the loop for the screen or moment; the old one fades out as the new one fades in.
    func setMusic(_ next: Music) {
        guard next != track else { return }
        track = next
        updateMusic()
    }

    private var musicLevel: Float { Self.musicVolume * (ducked ? Self.duck : 1) }

    private func setDucked(_ value: Bool) {
        guard ducked != value else { return }
        ducked = value
        if musicTrack != nil { music?.setVolume(musicLevel, fadeDuration: Self.duckSeconds) }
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
        // Back from the background, a call or the lock screen.
        if value && !active { renewEffects() }
        active = value
        if value { try? AVAudioSession.sharedInstance().setActive(true) }
        updateMusic()
    }

    private func updateMusic() {
        guard active && musicOn else {
            music?.pause()
            return
        }
        if musicTrack != track {
            let previous = music
            let fresh = Self.player(track.rawValue)
            fresh?.numberOfLoops = -1
            music = fresh
            musicTrack = track
            if let previous, previous.isPlaying {
                // Crossfade: the old loop keeps playing down while the new one comes up.
                fresh?.volume = 0
                fresh?.play()
                fresh?.setVolume(musicLevel, fadeDuration: Self.fadeSeconds)
                previous.setVolume(0, fadeDuration: Self.fadeSeconds)
                DispatchQueue.main.asyncAfter(deadline: .now() + Self.fadeSeconds + 0.1) { previous.stop() }
                return
            }
            previous?.stop()
            fresh?.volume = musicLevel
        }
        if let music, !music.isPlaying { music.play() }
    }
}

/// One cog that opens sound, music, and rotate in a dropdown (when the system lock holds the
/// phone still). Only the cog takes layout space; the menu floats so nearby HUD buttons stay put.
/// `opensUp` hangs the menu above the cog (home footer, leading side). Game HUDs keep the
/// default: opens down and toward the leading edge so a trailing cog is not clipped.
/// The menu is an overlay, so the row that holds this cog needs `.zIndex(1)` above whatever
/// is laid out under it. Later siblings otherwise paint over the menu.
/// A touch outside the menu closes it and does nothing else, like Android's popup.
/// `lobby` adds privacy, update, and restore rows. In-game cogs stay short.
struct SoundToggles: View {
    var opensUp = false
    var lobby = false

    @ObservedObject private var sounds = Sounds.shared
    @ObservedObject private var orientation = OrientationGate.shared
    @ObservedObject private var ads = Ads.shared
    @ObservedObject private var installReport = InstallReport.shared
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
                    .background(OutsideTouch { open = false })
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
            SettingsMenuRow(
                systemImage: "iphone.radiowaves.left.and.right",
                label: sounds.vibrationOn ? "Turn vibration off" : "Turn vibration on",
                muted: !sounds.vibrationOn,
            ) { sounds.vibrationOn.toggle() }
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
        .clay(RoundedRectangle(cornerRadius: 16 * s, style: .continuous), size: .control)
    }

    @ViewBuilder
    private var lobbyRows: some View {
        Rectangle().fill(Theme.line).frame(height: 1).padding(.vertical, 4 * s)
        SettingsMenuRow(systemImage: "hand.raised.fill", label: "Privacy policy") {
            open = false
            openURL(Krida.privacyPolicy)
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
        if installReport.canChange {
            SettingsMenuRow(systemImage: "chart.bar.fill", label: "Usage data") {
                open = false
                installReport.reopen()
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

extension Krida {
    /// The policy page in the app's language.
    @MainActor static var privacyPolicy: URL {
        URL(string: Language.shared.code == .id ? shared.PRIVACY_URL_ID : shared.PRIVACY_URL_EN)!
    }
}

/// Put behind a floating menu: a touch anywhere else in the window runs `action` and is
/// swallowed, so it doesn't also press a button or play a move. A clear view over the whole
/// window takes those touches, because an overlay can't catch them over siblings drawn later
/// than its own row, and SwiftUI's own gestures win over a recognizer on the window.
struct OutsideTouch: UIViewRepresentable {
    let action: () -> Void

    func makeUIView(context: Context) -> Area { Area() }
    func updateUIView(_ view: Area, context: Context) { view.shield.action = action }

    /// Marks where the menu is, and keeps the shield up while the menu is on screen.
    final class Area: UIView {
        let shield = Shield()

        override func didMoveToWindow() {
            super.didMoveToWindow()
            shield.removeFromSuperview()
            guard let window else { return }
            shield.menu = self
            shield.frame = window.bounds
            shield.autoresizingMask = [.flexibleWidth, .flexibleHeight]
            window.addSubview(shield)
        }
    }

    final class Shield: UIView {
        weak var menu: UIView?
        var action: () -> Void = {}

        override func point(inside point: CGPoint, with event: UIEvent?) -> Bool {
            guard let menu, menu.window != nil else { return false }
            return !menu.bounds.contains(menu.convert(point, from: self))
        }

        override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) { action() }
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
