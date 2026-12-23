import Combine
import RealityKit
import Shared
import SwiftUI
import UIKit

/// Where a seat's name plate goes, in view points: over the head, or under the feet in front.
/// `side` is −1 or 1 for the outermost seats, whose plates can move outward.
struct PenyusupSpot: Equatable {
    let point: CGPoint
    let below: Bool
    let side: Int
}

/// RealityKit night market for Penyusup. Fixed camera; every pose comes from the shared
/// `PenyusupMarketAnimator`, this class copies matrices onto entities and dims the lights.
/// Port of Android's `PenyusupRenderer`.
@MainActor
final class PenyusupScene {
    let view: ARView

    private let market = PenyusupMarket.shared
    private let reduceMotion: Bool
    private var animator: PenyusupMarketAnimator
    private let anchor = AnchorEntity(world: .zero)
    private let camera = PerspectiveCamera()
    private var updates: Cancellable?

    /// [node kind][index]; single nodes use index 0.
    private var nodes: [[ModelEntity]] = []
    private let ground: ModelEntity
    private let paint: UnlitMaterial
    /// Whoever stands in the spotlight, and how dark the rest is.
    private var warmSeat = -1
    private var shade: Float = 0

    private var state: PenyusupState?
    private var me = -1

    /// True while the caught, escaped or win motion plays.
    var beating: Bool { animator.playing >= 0 }
    /// The last queued motion ended (or was skipped).
    var onBeatEnded: (() -> Void)?
    var onSpots: (([PenyusupSpot]) -> Void)?
    private var projectedSize: CGSize = .zero

    init(reduceMotion: Bool = UIAccessibility.isReduceMotionEnabled) {
        self.reduceMotion = reduceMotion
        animator = Self.newAnimator(reduceMotion)
        view = ARView(frame: .zero, cameraMode: .nonAR, automaticallyConfigureSession: false)
        view.renderOptions = [.disableHDR, .disableMotionBlur, .disableDepthOfField, .disableGroundingShadows, .disableCameraGrain]
        view.environment.background = .color(.clear)
        view.backgroundColor = .clear
        view.isOpaque = false
        view.isUserInteractionEnabled = false

        let c = PenyusupMarketAnimator.companion
        let seats = Int(market.MAX_SEATS), cabins = Int(market.CABINS), confetti = Int(market.CONFETTI)
        let palette = Palette()
        // Order: ground, the single nodes, the shared per-seat meshes, then the numbered ones.
        palette.add(market.groundMesh())
        let singles: [(Int32, VoxelMesh)] = [
            (c.NODE_WHEEL, market.wheelMesh()),
            (c.NODE_LAMPS_A, market.lampsMesh(odd: false)),
            (c.NODE_LAMPS_B, market.lampsMesh(odd: true)),
            (c.NODE_BOX, market.boxMesh()),
            (c.NODE_SPOT, market.spotMesh()),
            (c.NODE_HIGHLIGHT, market.highlightMesh()),
            (c.NODE_SMOKE, market.smokeMesh()),
        ]
        let perSeat: [(Int32, VoxelMesh)] = [
            (c.NODE_CARD, market.cardMesh()),
            (c.NODE_PAPER, market.paperMesh()),
            (c.NODE_MASK, market.maskMesh()),
            (c.NODE_STAR, market.starMesh()),
            (c.NODE_BUBBLE, WerewolfVillage.shared.bubbleMesh()),
        ]
        (singles + perSeat).forEach { palette.add($0.1) }
        for i in 0..<seats { palette.add(WerewolfVillage.shared.villagerMesh(seat: Int32(i), dead: false)) }
        for i in 0..<cabins { palette.add(market.cabinMesh(index: Int32(i))) }
        for i in 0..<confetti { palette.add(market.confettiMesh(index: Int32(i))) }
        let (descriptors, material) = palette.finish()
        paint = material
        let res = descriptors.map { try! MeshResource.generate(from: [$0]) }

        ground = ModelEntity(mesh: res[0], materials: [material])
        anchor.addChild(ground)
        func model(_ mesh: MeshResource) -> ModelEntity {
            let e = ModelEntity(mesh: mesh, materials: [material])
            e.isEnabled = false
            anchor.addChild(e)
            return e
        }
        nodes = Array(repeating: [], count: Int(c.NODE_KINDS))
        for (i, item) in singles.enumerated() { nodes[Int(item.0)] = [model(res[1 + i])] }
        for (i, item) in perSeat.enumerated() {
            nodes[Int(item.0)] = (0..<seats).map { _ in model(res[1 + singles.count + i]) }
        }
        let numbered = 1 + singles.count + perSeat.count
        nodes[Int(c.NODE_VILLAGER)] = (0..<seats).map { model(res[numbered + $0]) }
        nodes[Int(c.NODE_CABIN)] = (0..<cabins).map { model(res[numbered + seats + $0]) }
        nodes[Int(c.NODE_CONFETTI)] = (0..<confetti).map { model(res[numbered + seats + cabins + $0]) }

        camera.camera.fieldOfViewInDegrees = market.CAMERA_VERTICAL_FOV_DEGREES
        camera.look(at: Self.vec(market.cameraTarget), from: Self.vec(market.cameraEye), relativeTo: nil)
        anchor.addChild(camera)
        view.scene.addAnchor(anchor)
        place()

        updates = view.scene.subscribe(to: SceneEvents.Update.self) { [weak self] event in
            self?.step(Float(event.deltaTime))
        }
    }

    func destroy() {
        updates = nil
        onBeatEnded = nil
        onSpots = nil
    }

    private static func newAnimator(_ reduceMotion: Bool) -> PenyusupMarketAnimator {
        let animator = PenyusupMarketAnimator()
        if reduceMotion { _ = animator.skipBeat() }
        return animator
    }

    /// Shows this player's view of the game; `focusSeat` gets a ground ring.
    func applyBoard(_ next: PenyusupState, mySeat: Int, focusSeat: Int?) {
        // A new match starts clean, so a skip only lasts for the match it was tapped in.
        let finished = PenyusupPhase.shared.FINISHED
        if state?.phase == finished, next.phase != finished { animator = Self.newAnimator(reduceMotion) }
        state = next
        me = mySeat
        animator.applyState(next: next, mySeat: Int32(mySeat), focusSeat: Int32(focusSeat ?? -1))
        place()
        projectSpots()
    }

    /// A quick-talk line: the speaker hops, everyone turns to look.
    func claim(seat: Int, target: Int?) {
        animator.claim(seat: Int32(seat), target: Int32(target ?? -1))
    }

    func skipBeat() {
        guard animator.skipBeat() else { return }
        place()
        onBeatEnded?()
    }

    func projectSpots() {
        guard let state, let onSpots, view.bounds.width > 0, view.bounds.height > 0 else { return }
        projectedSize = view.bounds.size
        let n = state.players
        let edge = market.RING_RADIUS * 0.8
        onSpots((0..<n).map { seat in
            let p = Self.vec(market.seatPos(seat: seat, count: n, mySeat: Int32(me)))
            // Plates over the front row would hide the faces behind it.
            let below = p.z > market.RING_RADIUS * 0.4
            let at = below ? p : Self.vec(market.seatLabelAnchor(seat: seat, count: n, mySeat: Int32(me)))
            return PenyusupSpot(
                point: view.project(at) ?? .zero, below: below,
                side: below ? 0 : p.x < -edge ? -1 : p.x > edge ? 1 : 0
            )
        })
    }

    private func step(_ dt: Float) {
        let ended = animator.step(dt: dt)
        place()
        if ended { onBeatEnded?() }
        updateFov()
    }

    private func place() {
        for (kind, list) in nodes.enumerated() {
            for (i, entity) in list.enumerated() {
                let on = animator.visible(node: Int32(kind), index: Int32(i))
                if entity.isEnabled != on { entity.isEnabled = on }
                if on { entity.transform = Transform(matrix: matrix(Int32(kind), Int32(i))) }
            }
        }
        light()
    }

    private func matrix(_ kind: Int32, _ index: Int32) -> float4x4 {
        let m = animator.matrix(node: kind, index: index)
        func col(_ c: Int32) -> SIMD4<Float> {
            SIMD4(m.get(index: c * 4), m.get(index: c * 4 + 1), m.get(index: c * 4 + 2), m.get(index: c * 4 + 3))
        }
        return float4x4(col(0), col(1), col(2), col(3))
    }

    /// Darkens what the market lamps light while the spotlight runs. Lamps and light pools keep
    /// their own colour, and whoever the light is on glows, whether or not it will stop there.
    private func light() {
        let c = PenyusupMarketAnimator.companion
        var seat = -1
        if let state, animator.visible(node: c.NODE_SPOT, index: 0) {
            let spot = matrix(c.NODE_SPOT, 0).columns.3
            seat = (0..<Int(state.players)).first {
                let p = Self.vec(market.seatPos(seat: Int32($0), count: state.players, mySeat: Int32(me)))
                return hypot(p.x - spot.x, p.z - spot.z) < 0.6
            } ?? -1
        }
        let gloom = animator.gloom
        guard gloom != shade || seat != warmSeat else { return }
        let k = 1 - 0.8 * gloom
        let lit = tinted(k, k, k), warm = tinted(1, 0.9, 0.74)
        shade = gloom
        warmSeat = seat
        ground.model?.materials = [lit]
        let own = [c.NODE_LAMPS_A, c.NODE_LAMPS_B, c.NODE_SPOT, c.NODE_HIGHLIGHT]
        let worn = [c.NODE_VILLAGER, c.NODE_MASK]
        for (kind, list) in nodes.enumerated() where !own.contains(Int32(kind)) {
            for (i, entity) in list.enumerated() {
                entity.model?.materials = [i == seat && worn.contains(Int32(kind)) ? warm : lit]
            }
        }
    }

    /// The shared material times a linear colour, as Filament's base colour factor.
    private func tinted(_ r: Float, _ g: Float, _ b: Float) -> UnlitMaterial {
        var material = paint
        let parts = [CGFloat(r), CGFloat(g), CGFloat(b), 1]
        if let space = CGColorSpace(name: CGColorSpace.linearSRGB), let color = CGColor(colorSpace: space, components: parts) {
            material.color.tint = UIColor(cgColor: color)
        }
        return material
    }

    /// Narrow panels keep the whole ring: widen the FOV so the ring's width fits.
    private func updateFov() {
        let size = view.bounds.size
        guard size.width > 0, size.height > 0 else { return }
        let aspect = Float(size.width / size.height)
        let base = market.CAMERA_VERTICAL_FOV_DEGREES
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
            projectSpots()
        } else if projectedSize != size {
            projectSpots()
        }
    }

    private static func vec(_ a: KotlinFloatArray) -> SIMD3<Float> {
        SIMD3(a.get(index: 0), a.get(index: 1), a.get(index: 2))
    }
}
