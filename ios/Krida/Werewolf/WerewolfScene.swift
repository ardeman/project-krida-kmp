import Combine
import RealityKit
import Shared
import SwiftUI
import UIKit

enum WerewolfBeat {
    case night, dawn, lynch, winTown, winWolves

    var id: Int32 {
        let c = WerewolfVillageAnimator.companion
        switch self {
        case .night: return c.BEAT_NIGHT
        case .dawn: return c.BEAT_DAWN
        case .lynch: return c.BEAT_LYNCH
        case .winTown: return c.BEAT_WIN_TOWN
        case .winWolves: return c.BEAT_WIN_WOLVES
        }
    }
}

/// RealityKit village for werewolf. Fixed camera; every pose comes from the shared
/// `WerewolfVillageAnimator`, this class only copies matrices onto entities. Port of
/// Android's `WerewolfRenderer`.
@MainActor
final class WerewolfScene {
    let view: ARView

    private let village = WerewolfVillage.shared
    private let animator = WerewolfVillageAnimator()
    private let anchor = AnchorEntity(world: .zero)
    private let camera = PerspectiveCamera()
    private var updates: Cancellable?

    /// [node kind][seat] for per-seat nodes; single nodes use seat 0.
    private var nodes: [[ModelEntity]] = []

    var beating: Bool { animator.beating }
    var onBeatEnded: (() -> Void)?
    /// Screen points for each seat's HUD nameplate (view coordinates).
    var onLabelsProjected: (([SeatSpot]) -> Void)?
    private(set) var labelPoints: [SeatSpot] = []
    private var projectedSize: CGSize = .zero
    private var labelSeatCount = 0

    init(colors: [Int] = []) {
        view = ARView(frame: .zero, cameraMode: .nonAR, automaticallyConfigureSession: false)
        view.renderOptions = [.disableHDR, .disableMotionBlur, .disableDepthOfField, .disableGroundingShadows, .disableCameraGrain]
        view.environment.background = .color(.clear)
        view.backgroundColor = .clear
        view.isOpaque = false
        view.isUserInteractionEnabled = false

        let c = WerewolfVillageAnimator.companion
        let seats = Int(village.MAX_SEATS)
        let ringId = CosmeticsStore.shared.equipped(.werewolfRing)
        let palette = Palette()
        // Order: ground, then one mesh per single node kind, then shared per-seat meshes, then villagers.
        palette.add(village.groundMesh())
        palette.add(village.flameMesh(ringId: ringId))
        palette.add(village.moonMesh(ringId: ringId))
        palette.add(village.starsMesh(ringId: ringId))
        palette.add(village.eyesMesh())
        palette.add(village.highlightRingMesh(ringId: ringId))
        palette.add(village.badgeMesh())
        palette.add(village.graveMesh())
        palette.add(village.zzzMesh())
        palette.add(village.bubbleMesh())
        for seat in 0..<seats {
            palette.add(village.villagerMesh(seat: Int32(colors.indices.contains(seat) ? colors[seat] : seat), dead: false))
        }
        let (descriptors, material) = palette.finish()
        let res = descriptors.map { try! MeshResource.generate(from: [$0]) }

        func model(_ mesh: MeshResource) -> ModelEntity {
            let e = ModelEntity(mesh: mesh, materials: [material])
            e.isEnabled = false
            anchor.addChild(e)
            return e
        }

        let ground = model(res[0])
        ground.isEnabled = true

        nodes = Array(repeating: [], count: Int(c.NODE_KINDS))
        nodes[Int(c.NODE_FLAME)] = [model(res[1])]
        nodes[Int(c.NODE_MOON)] = [model(res[2])]
        nodes[Int(c.NODE_STARS)] = [model(res[3])]
        nodes[Int(c.NODE_EYES)] = [model(res[4])]
        nodes[Int(c.NODE_HIGHLIGHT)] = [model(res[5])]
        nodes[Int(c.NODE_VILLAGER)] = (0..<seats).map { model(res[10 + $0]) }
        nodes[Int(c.NODE_BADGE)] = (0..<seats).map { _ in model(res[6]) }
        nodes[Int(c.NODE_GRAVE)] = (0..<seats).map { _ in model(res[7]) }
        nodes[Int(c.NODE_ZZZ)] = (0..<seats).map { _ in model(res[8]) }
        nodes[Int(c.NODE_BUBBLE)] = (0..<seats).map { _ in model(res[9]) }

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
        onLabelsProjected = nil
    }

    /// Syncs the village to the public board; `focusSeat` gets a ground ring.
    func applyBoard(state: WerewolfState, me: Int, focusSeat: Int?) {
        labelSeatCount = min(max(Int(state.players), 2), Int(village.MAX_SEATS))
        animator.applyState(state: state, mySeat: Int32(me), focusSeat: Int32(focusSeat ?? -1))
        place()
        projectLabels()
    }

    /// Static home head anchors → view points for SwiftUI nameplates.
    func projectLabels() {
        let n = labelSeatCount
        guard n >= 2, view.bounds.width > 0, view.bounds.height > 0 else {
            labelPoints = []
            onLabelsProjected?(labelPoints)
            return
        }
        projectedSize = view.bounds.size
        let edge = village.RING_RADIUS * 0.8
        labelPoints = (0..<n).map { seat in
            let p = Self.vec(village.seatPos(seat: Int32(seat), count: Int32(n), radiusScale: 1))
            // Plates over the front row would hide the villagers behind it.
            let below = p.z > village.RING_RADIUS * 0.4
            let at = below ? p : Self.vec(village.seatLabelAnchor(seat: Int32(seat), count: Int32(n)))
            return SeatSpot(
                point: view.project(at) ?? .zero, below: below,
                side: below ? 0 : p.x < -edge ? -1 : p.x > edge ? 1 : 0
            )
        }
        onLabelsProjected?(labelPoints)
    }

    /// A claim chip: the speaker hops with a bubble, everyone turns to look.
    func claim(seat: Int, target: Int?) {
        animator.claim(seat: Int32(seat), target: Int32(target ?? -1))
    }

    func playBeat(_ kind: WerewolfBeat, sinkSeats: [Int] = []) {
        animator.playBeat(kind: kind.id, sinkSeats: sinkSeats.map { KotlinInt(int: Int32($0)) })
        place()
    }

    func skipBeat() {
        if animator.skipBeat() {
            place()
            onBeatEnded?()
        }
    }

    private func step(_ dt: Float) {
        let ended = animator.step(dt: dt)
        place()
        if ended { onBeatEnded?() }
        updateFov()
    }

    private func place() {
        for (kind, list) in nodes.enumerated() {
            for (seat, entity) in list.enumerated() {
                let on = animator.visible(node: Int32(kind), seat: Int32(seat))
                entity.isEnabled = on
                guard on else { continue }
                let m = animator.matrix(node: Int32(kind), seat: Int32(seat))
                func col(_ c: Int32) -> SIMD4<Float> {
                    SIMD4(m.get(index: c * 4), m.get(index: c * 4 + 1), m.get(index: c * 4 + 2), m.get(index: c * 4 + 3))
                }
                entity.transform = Transform(matrix: float4x4(col(0), col(1), col(2), col(3)))
            }
        }
    }

    /// Narrow panels keep the whole ring: widen the vertical FOV so the ring's width fits.
    private func updateFov() {
        let size = view.bounds.size
        guard size.width > 0, size.height > 0 else { return }
        let aspect = Float(size.width / size.height)
        let base = village.CAMERA_VERTICAL_FOV_DEGREES
        // Width the ring needs: the base vertical FOV at a 1.25 aspect, as half-width tangent.
        let halfWidth = tan(base * .pi / 360) * 1.25
        let fov: Float
        if aspect < 1 {
            // RealityKit applies the FOV to the width in portrait views.
            fov = 2 * atan(halfWidth) * 180 / .pi
        } else if aspect < 1.25 {
            fov = 2 * atan(halfWidth / aspect) * 180 / .pi
        } else {
            fov = base
        }
        if abs(camera.camera.fieldOfViewInDegrees - fov) > 0.1 {
            camera.camera.fieldOfViewInDegrees = fov
            projectLabels()
        } else if labelPoints.count != labelSeatCount || projectedSize != size {
            projectLabels()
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
