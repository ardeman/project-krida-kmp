import Combine
import RealityKit
import Shared
import SwiftUI
import UIKit

enum WerewolfBeat {
    case night, dawn, lynch, winTown, winWolves
}

/// RealityKit village ring for werewolf. Fixed wide camera; short phase beats on the same
/// cast. Port of Android's `WerewolfRenderer`.
@MainActor
final class WerewolfScene {
    let view: ARView

    private let village = WerewolfVillage.shared
    private let anchor = AnchorEntity(world: .zero)
    private let camera = PerspectiveCamera()
    private var updates: Cancellable?

    private let moon: ModelEntity
    private let highlight: ModelEntity
    private var alive: [ModelEntity] = []
    private var dead: [ModelEntity] = []
    private var badges: [ModelEntity] = []

    private var seatCount = 5
    private var aliveFlags = Array(repeating: true, count: Int(WerewolfVillage.shared.MAX_SEATS))
    private var sheriff: Int?
    private var mySeat = 0
    private var highlightSeat: Int?

    private var beat: WerewolfBeat?
    private var beatElapsed: Float = 0
    private var beatSinks: Set<Int> = []
    private var time: Float = 0
    private var huddle: Float = 1
    private var targetHuddle: Float = 1
    private var moonY: Float = -4
    private var targetMoonY: Float = -4

    var beating: Bool { beat != nil }
    var onBeatEnded: (() -> Void)?

    init() {
        view = ARView(frame: .zero, cameraMode: .nonAR, automaticallyConfigureSession: false)
        view.renderOptions = [.disableHDR, .disableMotionBlur, .disableDepthOfField, .disableGroundingShadows, .disableCameraGrain]
        view.environment.background = .color(.clear)
        view.backgroundColor = .clear
        view.isOpaque = false
        view.isUserInteractionEnabled = false

        let max = Int(village.MAX_SEATS)
        let palette = Palette()
        palette.add(village.groundMesh())
        palette.add(village.moonMesh())
        palette.add(village.highlightRingMesh())
        palette.add(village.villagerMesh(seat: 0, dead: true))
        palette.add(village.badgeMesh())
        for seat in 0..<max {
            palette.add(village.villagerMesh(seat: Int32(seat), dead: false))
        }
        let (descriptors, material) = palette.finish()
        let resources = descriptors.map { try! MeshResource.generate(from: [$0]) }

        let ground = ModelEntity(mesh: resources[0], materials: [material])
        moon = ModelEntity(mesh: resources[1], materials: [material])
        highlight = ModelEntity(mesh: resources[2], materials: [material])
        let deadMesh = resources[3]
        let badgeMesh = resources[4]
        moon.isEnabled = false
        highlight.isEnabled = false
        anchor.addChild(ground)
        anchor.addChild(moon)
        anchor.addChild(highlight)

        for seat in 0..<max {
            let living = ModelEntity(mesh: resources[5 + seat], materials: [material])
            let sunk = ModelEntity(mesh: deadMesh, materials: [material])
            let badge = ModelEntity(mesh: badgeMesh, materials: [material])
            living.isEnabled = false
            sunk.isEnabled = false
            badge.isEnabled = false
            alive.append(living)
            dead.append(sunk)
            badges.append(badge)
            anchor.addChild(living)
            anchor.addChild(sunk)
            anchor.addChild(badge)
        }

        camera.camera.fieldOfViewInDegrees = village.CAMERA_VERTICAL_FOV_DEGREES
        applyCamera()
        anchor.addChild(camera)
        view.scene.addAnchor(anchor)

        updates = view.scene.subscribe(to: SceneEvents.Update.self) { [weak self] event in
            self?.step(Float(event.deltaTime))
        }
    }

    func destroy() {
        updates = nil
        onBeatEnded = nil
    }

    /// Syncs the ring to the public board.
    func applyBoard(
        players: Int,
        aliveList: [Bool],
        sheriffSeat: Int?,
        me: Int,
        isNight: Bool,
        focusSeat: Int?
    ) {
        seatCount = min(max(players, 2), Int(village.MAX_SEATS))
        for i in 0..<Int(village.MAX_SEATS) {
            if beat != nil, beatSinks.contains(i) {
                aliveFlags[i] = true
            } else {
                aliveFlags[i] = i < aliveList.count ? aliveList[i] : false
            }
        }
        sheriff = sheriffSeat
        mySeat = me
        highlightSeat = focusSeat
        if beat == nil {
            targetHuddle = isNight ? village.HUDDLE : 1
            targetMoonY = isNight ? 7.2 : -4
            huddle = targetHuddle
            moonY = targetMoonY
        }
        layout(beatProgress: 1)
    }

    func playBeat(_ kind: WerewolfBeat, sinkSeats: [Int] = []) {
        guard beat == nil else { return }
        beat = kind
        beatElapsed = 0
        beatSinks = Set(sinkSeats)
        for seat in beatSinks where seat >= 0 && seat < aliveFlags.count {
            aliveFlags[seat] = true
        }
        switch kind {
        case .night:
            targetHuddle = village.HUDDLE
            targetMoonY = 7.2
        case .dawn:
            targetHuddle = 1
            targetMoonY = -4
        case .lynch:
            break
        case .winTown, .winWolves:
            targetHuddle = 1
            targetMoonY = -4
        }
        layout(beatProgress: 0)
    }

    func skipBeat() {
        guard beat != nil else { return }
        finishBeat()
    }

    private func finishBeat() {
        beat = nil
        beatElapsed = 0
        huddle = targetHuddle
        moonY = targetMoonY
        for seat in beatSinks where seat >= 0 && seat < aliveFlags.count {
            aliveFlags[seat] = false
        }
        beatSinks = []
        layout(beatProgress: 1)
        onBeatEnded?()
    }

    private func step(_ dt: Float) {
        time += dt
        let clamped = min(dt, 0.05)

        let dh = targetHuddle - huddle
        if abs(dh) > 0.001 {
            huddle += dh * (1 - exp(-clamped * 4))
        } else {
            huddle = targetHuddle
        }
        let dm = targetMoonY - moonY
        if abs(dm) > 0.01 {
            moonY += dm * (1 - exp(-clamped * 3))
        } else {
            moonY = targetMoonY
        }
        placeMoon()

        if beat != nil {
            beatElapsed += clamped
            if beatElapsed >= village.BEAT_SECONDS {
                finishBeat()
            } else {
                layout(beatProgress: min(max(beatElapsed / village.BEAT_SECONDS, 0), 1))
            }
        } else {
            layout(beatProgress: 1)
        }
    }

    private func layout(beatProgress t: Float) {
        let maxSeats = Int(village.MAX_SEATS)
        for seat in 0..<maxSeats {
            guard seat < seatCount else {
                alive[seat].isEnabled = false
                dead[seat].isEnabled = false
                badges[seat].isEnabled = false
                continue
            }
            let pos = Self.vec(village.seatPos(seat: Int32(seat), count: Int32(seatCount), radiusScale: huddle))
            let living = aliveFlags[seat]
            let sinking = beatSinks.contains(seat)
            let sink: Float
            if sinking {
                sink = t * t
            } else if !living {
                sink = 1
            } else {
                sink = 0
            }
            let sway: Float = (living && sink < 0.5 && beat == nil)
                ? sin(time * 2.2 + Float(seat) * 1.7) * 0.04
                : 0
            let winLift: Float
            switch beat {
            case .winTown, .winWolves:
                winLift = living ? sin(t * .pi) * 0.55 : 0
            default:
                winLift = 0
            }
            let y = -1.05 * sink + sway + winLift
            let scaleY = 1 - 0.55 * sink
            let scaleXZExtra: Float
            switch beat {
            case .lynch:
                scaleXZExtra = sinking ? 0.15 * (1 - t) : -0.05 * sin(t * .pi)
            case .winTown, .winWolves:
                scaleXZExtra = living ? 0.12 * sin(t * .pi) : 0
            default:
                scaleXZExtra = 0
            }
            let selfBump: Float = (seat == mySeat && living) ? 1.06 : 1
            let sx = (1 + scaleXZExtra) * selfBump
            let sy = scaleY * selfBump
            let sz = (1 + scaleXZExtra) * selfBump
            let transform = Transform(
                scale: SIMD3(sx, sy, sz),
                rotation: simd_quatf(ix: 0, iy: 0, iz: 0, r: 1),
                translation: SIMD3(pos.x, y, pos.z)
            )
            let showDead = sink > 0.55
            alive[seat].isEnabled = !showDead
            dead[seat].isEnabled = showDead
            (showDead ? dead[seat] : alive[seat]).transform = transform
            let showBadge = sheriff == seat && living && sink < 0.55
            badges[seat].isEnabled = showBadge
            if showBadge { badges[seat].transform = transform }
        }

        if let focus = highlightSeat,
           focus < seatCount,
           focus < aliveFlags.count,
           aliveFlags[focus] {
            let p = Self.vec(village.seatPos(seat: Int32(focus), count: Int32(seatCount), radiusScale: huddle))
            highlight.transform = Transform(translation: SIMD3(p.x, 0.03, p.z))
            highlight.isEnabled = true
        } else {
            highlight.isEnabled = false
        }
    }

    private func placeMoon() {
        let visible = moonY > 0
        moon.isEnabled = visible
        if visible {
            moon.transform = Transform(translation: SIMD3(3.8, moonY, -2.2))
        }
    }

    private func applyCamera() {
        camera.look(
            at: Self.vec(village.cameraTarget),
            from: Self.vec(village.cameraEye),
            relativeTo: nil
        )
    }

    private static func vec(_ a: KotlinFloatArray) -> SIMD3<Float> {
        SIMD3(a.get(index: 0), a.get(index: 1), a.get(index: 2))
    }
}

struct WerewolfVillageContainer: UIViewRepresentable {
    let view: ARView
    func makeUIView(context: Context) -> ARView { view }
    func updateUIView(_ uiView: ARView, context: Context) {}
}
