import Combine
import RealityKit
import Shared
import SwiftUI
import UIKit

/// One place in the finale, best first: the winner, then the rest of the ranking.
struct FinaleEntry {
    let name: String
    let color: Color
    let me: Bool
}

/// The finale's clock, shared by the camera push-in on the screen (`finalePush`) and the
/// overlay (`WinFinaleGate`). -1 while no finale plays. Keep it in `@State` so only the views
/// that observe it redraw each frame.
@MainActor
final class FinaleClock: ObservableObject {
    @Published var time: Float = -1
}

private typealias F = WinFinale.Companion

private func pushScale(_ t: Float) -> CGFloat {
    let c = WinFinale.companion
    guard t >= c.FLASH_END else { return 1 }
    let u = min(max((t - c.FLASH_END) / (c.PUSH_END - c.FLASH_END), 0), 1)
    var s = 1 + 0.14 * (1 - (1 - u) * (1 - u))
    let since = t - c.PUSH_END
    if since >= 0, since <= 0.25 {
        // A short shake when the gong lands.
        s += sin(since * 70) * 0.012 * (1 - since / 0.25)
    }
    return CGFloat(s)
}

private struct FinalePush: ViewModifier {
    @ObservedObject var clock: FinaleClock
    func body(content: Content) -> some View {
        content.scaleEffect(pushScale(clock.time))
    }
}

extension View {
    /// The camera push-in: put on the game screen's content, around the board.
    func finalePush(_ clock: FinaleClock) -> some View {
        modifier(FinalePush(clock: clock))
    }
}

/// Put where the result card shows once a game is over: plays the finale for `entries`, then
/// shows `card`. No entries (a draw) goes straight to the card. Leaving the view (Play again)
/// resets it for the next game. `banner` defaults to "You win!" / "Ayu wins!".
struct WinFinaleGate<Card: View>: View {
    let clock: FinaleClock
    let entries: [FinaleEntry]
    var banner: String? = nil
    /// True when the gate sits inside the view that has `finalePush`, so it undoes the zoom.
    var insidePush = true
    @ViewBuilder let card: () -> Card
    @State private var done = false

    var body: some View {
        if done || entries.isEmpty {
            card()
        } else {
            WinFinaleOverlay(clock: clock, banner: text, entries: entries, insidePush: insidePush) {
                done = true
                clock.time = -1
            }
        }
    }

    private var text: String {
        if let banner { return banner }
        let first = entries[0]
        return first.me
            ? String(localized: "You win!", bundle: .app)
            : String(format: String(localized: "%@ wins!", bundle: .app), first.name)
    }
}

/// Display-link target. The link retains its target, so this stays weak to the driver.
private final class FinalePump: NSObject {
    weak var driver: FinaleDriver?
    @objc func tick(_ link: CADisplayLink) {
        let stamp = link.timestamp
        MainActor.assumeIsolated { driver?.tick(stamp) }
    }
}

/// Runs one finale: the shared model, the cube scene and the cues. Main thread only.
/// The clock is a display link, not the cube view's scene updates: a player leaving rebuilds
/// the board, and those updates then stop, which left the trophy on screen with no way on.
@MainActor
private final class FinaleDriver: ObservableObject {
    let finale: WinFinale
    let scene: FinaleScene
    @Published private(set) var time: Float = 0
    private var pump: FinalePump?
    private var link: CADisplayLink?
    private var onDone: (() -> Void)?
    private var clock: FinaleClock?
    private var mine = false
    private var lastStamp: CFTimeInterval = 0
    private var cues = [false, false, false]
    private var finished = false

    init(entries: [FinaleEntry]) {
        finale = WinFinale(places: Int32(entries.count))
        scene = FinaleScene(finale: finale, players: entries.map { UIColor($0.color) })
    }

    func start(clock: FinaleClock, reduceMotion: Bool, mine: Bool, onDone: @escaping () -> Void) {
        guard link == nil, !finished else { return }
        self.clock = clock
        self.mine = mine
        self.onDone = onDone
        if reduceMotion {
            finale.seek(t: F.shared.BUILD_END)
            time = F.shared.BUILD_END
            clock.time = time
            scene.sync()
            Sounds.shared.play(.flourish)
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.8) { [weak self] in
                MainActor.assumeIsolated { self?.finish() }
            }
            return
        }
        clock.time = 0
        haptic(strong: mine)
        let pump = FinalePump()
        pump.driver = self
        self.pump = pump
        let link = CADisplayLink(target: pump, selector: #selector(FinalePump.tick(_:)))
        link.add(to: .main, forMode: .common)
        self.link = link
        // Frames can pause while a seat drops. Still reach the result card.
        DispatchQueue.main.asyncAfter(deadline: .now() + .milliseconds(Int((F.shared.DURATION + 0.5) * 1000))) { [weak self] in
            MainActor.assumeIsolated {
                #if DEBUG
                if FinaleDemo.hold != nil { return }
                #endif
                self?.finish()
            }
        }
    }

    func tick(_ stamp: CFTimeInterval) {
        guard !finished else { return }
        let dt = lastStamp == 0 ? Float(1.0 / 60) : Float(min(max(stamp - lastStamp, 0), 0.05))
        lastStamp = stamp
        var t = min(time + dt, F.shared.DURATION)
        #if DEBUG
        if let hold = FinaleDemo.hold { t = hold }
        #endif
        time = t
        clock?.time = t
        finale.seek(t: t)
        scene.sync()
        cue(0, at: F.shared.PUSH_END) { Sounds.shared.play(.gong); self.haptic(strong: true) }
        cue(1, at: F.shared.SLAM_END) { Sounds.shared.play(.kendang); Sounds.shared.play(.shatter) }
        cue(2, at: F.shared.BUILD_END - 0.15) { Sounds.shared.play(.flourish); self.haptic(strong: self.mine) }
        if t >= F.shared.DURATION { finish() }
    }

    private func cue(_ i: Int, at: Float, _ play: () -> Void) {
        if !cues[i], time >= at { cues[i] = true; play() }
    }

    func finish() {
        guard !finished else { return }
        finished = true
        let done = onDone
        stop()
        done?()
    }

    func stop() {
        link?.invalidate()
        link = nil
        pump = nil
        scene.destroy()
    }

    deinit {
        link?.invalidate()
    }

    private func haptic(strong: Bool) {
        if strong { Haptics.medium() } else { Haptics.light() }
    }
}

private struct WinFinaleOverlay: View {
    let clock: FinaleClock
    let banner: String
    let entries: [FinaleEntry]
    let insidePush: Bool
    let onDone: () -> Void
    @StateObject private var driver: FinaleDriver
    @ObservedObject private var observed: FinaleClock
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.uiScale) private var s

    init(clock: FinaleClock, banner: String, entries: [FinaleEntry], insidePush: Bool, onDone: @escaping () -> Void) {
        self.clock = clock
        self.banner = banner
        self.entries = entries
        self.insidePush = insidePush
        self.onDone = onDone
        _driver = StateObject(wrappedValue: FinaleDriver(entries: entries))
        _observed = ObservedObject(wrappedValue: clock)
    }

    var body: some View {
        let t = max(driver.time, 0)
        let c = F.shared
        GeometryReader { geo in
            let w = geo.size.width
            let h = geo.size.height
            ZStack {
                let cover = reduceMotion ? 1 : min(max((t - c.SLAM_END) / 0.3, 0), 1)
                if cover > 0 {
                    Theme.backdropGradient.opacity(Double(cover))
                }
                let rays = reduceMotion ? 1 : min(max((t - c.BREAK_END + 0.2) / 0.5, 0), 1)
                if rays > 0 { Rays(t: t, alpha: rays) }
                FinaleStage(view: driver.scene.view)
                    .allowsHitTesting(false)
                if !reduceMotion {
                    flash(t)
                    shockwave(t, size: geo.size)
                    letterbox(t, height: h)
                }
                bannerView(t, width: w, height: h)
                labels(t, width: w, height: h)
            }
            .frame(width: w, height: h)
        }
        .ignoresSafeArea()
        .scaleEffect(insidePush ? 1 / pushScale(observed.time) : 1)
        .contentShape(Rectangle())
        .onTapGesture { driver.finish() }
        .onAppear {
            driver.start(clock: clock, reduceMotion: reduceMotion, mine: entries[0].me, onDone: onDone)
        }
    }

    @ViewBuilder
    private func flash(_ t: Float) -> some View {
        let c = F.shared
        let first = t < c.FLASH_END ? 0.6 * (1 - t / c.FLASH_END) : 0
        let since = t - c.PUSH_END
        let gong: Float = since >= 0 && since <= 0.18 ? 0.3 * (1 - since / 0.18) : 0
        let a = max(first, gong)
        if a > 0 { Color.white.opacity(Double(a)) }
    }

    @ViewBuilder
    private func shockwave(_ t: Float, size: CGSize) -> some View {
        let age = t - F.shared.PUSH_END
        if age >= 0, age <= 0.8 {
            Canvas { ctx, sz in
                let center = CGPoint(x: sz.width / 2, y: sz.height / 2)
                let fade = Double(min(max(1 - age / 0.8, 0), 1))
                for i in 0..<3 {
                    let a = age - Float(i) * 0.09
                    guard a > 0 else { continue }
                    let r = 60 * s + CGFloat(a) * max(sz.width, sz.height) * 0.9
                    let rect = CGRect(x: center.x - r, y: center.y - r, width: 2 * r, height: 2 * r)
                    ctx.stroke(Path(ellipseIn: rect), with: .color(Theme.gold.opacity(0.75 * fade)), lineWidth: CGFloat(5 - i) * s)
                }
            }
            .allowsHitTesting(false)
        }
    }

    @ViewBuilder
    private func letterbox(_ t: Float, height: CGFloat) -> some View {
        let c = F.shared
        let inU = min(max(t / c.FLASH_END, 0), 1)
        let outU = min(max((t - c.BUILD_END) / 0.3, 0), 1)
        let k = CGFloat(inU * (1 - outU))
        if k > 0 {
            let bar = height * 0.1 * k
            VStack(spacing: 0) {
                Color.black.opacity(0.92).frame(height: bar)
                Theme.gold.opacity(0.8).frame(height: 2 * s)
                Spacer()
                Theme.gold.opacity(0.8).frame(height: 2 * s)
                Color.black.opacity(0.92).frame(height: bar)
            }
        }
    }

    @ViewBuilder
    private func bannerView(_ t: Float, width: CGFloat, height: CGFloat) -> some View {
        let c = F.shared
        if reduceMotion || t >= c.PUSH_END {
            let pop: Float = reduceMotion ? 1 : easeOutBack(min(max((t - c.PUSH_END) / 0.35, 0), 1))
            let riseU: Float = reduceMotion ? 1 : min(max((t - c.BREAK_END) / (c.BUILD_END - c.BREAK_END), 0), 1)
            let rise: Float = 1 - (1 - riseU) * (1 - riseU)
            // Typed steps: Xcode 26 can't type-check this as one expression.
            let grow: Float = 0.4 + 0.6 * pop
            let shrink: Float = 1 - 0.25 * rise
            let scale = CGFloat(grow * shrink)
            Text(banner)
                .font(Theme.font(30 * s, .black))
                .foregroundStyle(Theme.ink)
                .padding(.horizontal, 34 * s)
                .padding(.vertical, 12 * s)
                .clay(Capsule(), border: Theme.gold, borderWidth: 2 * s)
                .padding(6 * s)
                .background(Capsule().fill(Theme.gold.opacity(0.45)))
                .fixedSize()
                .scaleEffect(scale)
                .position(x: width / 2, y: height * CGFloat(0.5 - 0.37 * rise))
        }
    }

    @ViewBuilder
    private func labels(_ t: Float, width: CGFloat, height: CGFloat) -> some View {
        let a = reduceMotion ? 1 : min(max((t - F.shared.BUILD_END + 0.2) / 0.3, 0), 1)
        if a > 0 {
            let finale = driver.finale
            let count = finale.podium ? entries.count : 1
            ForEach(0..<count, id: \.self) { place in
                if let p = driver.scene.anchor(place: place), p.x >= 0, p.x <= width, p.y >= 0, p.y <= height {
                    label(place: place, podium: finale.podium)
                        .fixedSize()
                        .position(x: p.x, y: p.y)
                        .opacity(Double(a))
                }
            }
        }
    }

    private func label(place: Int, podium: Bool) -> some View {
        let entry = entries[place]
        let text: String
        if !podium {
            text = entries[0].me
                ? String(localized: "You · Champion", bundle: .app)
                : String(format: String(localized: "%@ · Champion", bundle: .app), entries[0].name)
        } else {
            text = entry.me ? String(localized: "You", bundle: .app) : entry.name
        }
        return HStack(spacing: 8 * s) {
            Circle().fill(entry.color).frame(width: 14 * s, height: 14 * s)
            Text(text)
                .font(Theme.font((place == 0 ? 16 : 14) * s, .black))
                .foregroundStyle(Theme.ink)
                .lineLimit(1)
        }
        .padding(.horizontal, 14 * s)
        .padding(.vertical, 8 * s)
        .clay(Capsule(), size: .control, border: place == 0 ? Theme.gold : nil, borderWidth: 2 * s)
        // Podium names sit above the pawn; the champion plate sits under the trophy.
        .offset(y: podium ? -20 * s : 20 * s)
    }
}

private struct Rays: View {
    let t: Float
    let alpha: Float

    var body: some View {
        Canvas { ctx, size in
            let c = CGPoint(x: size.width / 2, y: size.height * 0.45)
            let r = max(size.width, size.height)
            let spin = Double(t) * 0.25
            for i in 0..<12 {
                let a = 2 * Double.pi / 12 * Double(i) + spin
                var path = Path()
                path.move(to: c)
                path.addLine(to: CGPoint(x: c.x + cos(a) * r, y: c.y + sin(a) * r))
                path.addLine(to: CGPoint(x: c.x + cos(a + 0.13) * r, y: c.y + sin(a + 0.13) * r))
                path.closeSubpath()
                ctx.fill(path, with: .color(Theme.gold.opacity(0.14 * Double(alpha))))
            }
        }
        .allowsHitTesting(false)
    }
}

private func easeOutBack(_ x: Float) -> Float {
    let c1: Float = 1.70158
    let c3 = c1 + 1
    let u = x - 1
    return 1 + c3 * u * u * u + c1 * u * u
}

/// Draws `WinFinale`'s cubes: one white cube per slot, tinted with its paint. Same as
/// Android's `FinaleRenderer`. Main thread only.
@MainActor
final class FinaleScene {
    let view: ARView
    private let finale: WinFinale
    private let anchor = AnchorEntity(world: .zero)
    private let camera = PerspectiveCamera()
    private var cubes: [ModelEntity] = []
    private var painted: [Int] = []
    private var paints: [UnlitMaterial] = []
    private let matrix = KotlinFloatArray(size: 16)
    private var aspect: Float = 0

    private static let assets: (mesh: MeshResource, material: UnlitMaterial) = {
        let palette = Palette()
        palette.add(WinFinale.companion.cubeMesh())
        let (descriptors, material) = palette.finish()
        return (try! MeshResource.generate(from: descriptors), material)
    }()

    init(finale: WinFinale, players: [UIColor]) {
        self.finale = finale
        view = ARView(frame: .zero, cameraMode: .nonAR, automaticallyConfigureSession: false)
        view.renderOptions = [.disableHDR, .disableMotionBlur, .disableDepthOfField, .disableGroundingShadows, .disableCameraGrain]
        view.environment.background = .color(.clear)
        view.backgroundColor = .clear
        view.isOpaque = false
        view.isUserInteractionEnabled = false

        let assets = Self.assets
        var tints: [UIColor] = WinFinale.companion.PAINT_RGB.map { a in
            let c = BoardScene.floats(a)
            return UIColor(red: CGFloat(c[0]), green: CGFloat(c[1]), blue: CGFloat(c[2]), alpha: 1)
        }
        for i in 0..<4 { tints.append(players.indices.contains(i) ? players[i] : (players.last ?? UIColor(Theme.gold))) }
        paints = tints.map { tint in
            var m = assets.material
            m.color.tint = tint
            return m
        }
        let count = Int(finale.slotCount)
        cubes.reserveCapacity(count)
        for _ in 0..<count {
            let e = ModelEntity(mesh: assets.mesh, materials: [assets.material])
            e.isEnabled = false
            cubes.append(e)
            anchor.addChild(e)
        }
        painted = Array(repeating: -1, count: count)
        anchor.addChild(camera)
        view.scene.addAnchor(anchor)
        placeCamera()
    }

    func destroy() {
        view.scene.anchors.removeAll()
    }

    func sync() {
        placeCamera()
        for i in 0..<cubes.count {
            let slot = Int32(i)
            let on = finale.visible(slot: slot)
            if cubes[i].isEnabled != on { cubes[i].isEnabled = on }
            guard on else { continue }
            let p = Int(finale.paint(slot: slot))
            if p != painted[i], paints.indices.contains(p) {
                painted[i] = p
                cubes[i].model?.materials = [paints[p]]
            }
            finale.matrix(slot: slot, out: matrix)
            func col(_ c: Int32) -> SIMD4<Float> {
                SIMD4(matrix.get(index: c * 4), matrix.get(index: c * 4 + 1), matrix.get(index: c * 4 + 2), matrix.get(index: c * 4 + 3))
            }
            cubes[i].transform = Transform(matrix: float4x4(col(0), col(1), col(2), col(3)))
        }
    }

    /// Screen point for `place`'s label, in the view's coordinates.
    func anchor(place: Int) -> CGPoint? {
        guard let w = finale.labelAnchor(place: Int32(place)), view.bounds.width > 1 else { return nil }
        let p = BoardScene.floats(w)
        return view.project(SIMD3(p[0], p[1], p[2]))
    }

    private func placeCamera() {
        let size = view.bounds.size
        guard size.width > 1, size.height > 1 else { return }
        let a = Float(size.width / size.height)
        guard a != aspect else { return }
        aspect = a
        let e = BoardScene.floats(WinFinale.companion.EYE)
        let c = BoardScene.floats(WinFinale.companion.TARGET)
        let eye = SIMD3(e[0], e[1], e[2])
        let target = SIMD3(c[0], c[1], c[2])
        let d = simd_length(eye - target)
        let half = max(WinFinale.companion.FIT_HALF_HEIGHT, WinFinale.companion.FIT_HALF_WIDTH / a)
        camera.camera.fieldOfViewInDegrees = 2 * atan(half / d) * 180 / .pi
        camera.look(at: target, from: eye, upVector: SIMD3(0, 1, 0), relativeTo: nil)
    }
}

/// Screenshot demo for debug builds: `-demoWinFinale <places>` plays the finale over a sample
/// board, `-finaleHold <seconds>` freezes it at that time.
struct FinaleDemo: View {
    static var places: Int? {
        #if DEBUG
        argument("-demoWinFinale").flatMap(Int.init)
        #else
        nil
        #endif
    }
    static var hold: Float? { argument("-finaleHold").flatMap(Float.init) }

    private static func argument(_ name: String) -> String? {
        let args = ProcessInfo.processInfo.arguments
        guard let i = args.firstIndex(of: name), args.indices.contains(i + 1) else { return nil }
        return args[i + 1]
    }

    let places: Int
    @State private var finale = FinaleClock()
    @State private var run = 0

    private var entries: [FinaleEntry] {
        let names = ["Ayu", "Budi", "Citra", "Dewi"]
        return (0..<max(1, min(places, 4))).map { i in
            FinaleEntry(name: names[i], color: pawnColor(i), me: i == 0)
        }
    }

    var body: some View {
        ZStack {
            Theme.backdropGradient.ignoresSafeArea()
            ZStack {
                RoundedRectangle(cornerRadius: 28).fill(Color(hex: 0x9A6235))
                RoundedRectangle(cornerRadius: 22).fill(Color(hex: 0xC28A55)).padding(12)
                HStack(spacing: 14) {
                    ForEach(0..<7, id: \.self) { _ in
                        VStack(spacing: 14) {
                            Circle().fill(Color(hex: 0x7A4A26)).frame(width: 34, height: 34)
                            Circle().fill(Color(hex: 0x7A4A26)).frame(width: 34, height: 34)
                        }
                    }
                }
            }
            .frame(width: 400, height: 150)
            .finalePush(finale)
            WinFinaleGate(clock: finale, entries: entries, insidePush: false) {
                Button("Play again") { run += 1 }
                    .buttonStyle(.borderedProminent)
            }
            .id(run)
        }
    }
}

/// Hosts the finale's ARView, sized to the SwiftUI frame on every layout pass.
private struct FinaleStage: UIViewRepresentable {
    let view: ARView
    func makeUIView(context: Context) -> UIView {
        let host = UIView()
        host.isUserInteractionEnabled = false
        host.backgroundColor = .clear
        view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        host.addSubview(view)
        return host
    }
    func updateUIView(_ uiView: UIView, context: Context) {
        view.frame = uiView.bounds
    }
}
