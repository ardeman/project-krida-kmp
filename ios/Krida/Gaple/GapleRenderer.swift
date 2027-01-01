import Combine
import RealityKit
import Shared
import UIKit

/// Draws the shared voxel gaple table (`GapleScene` in shared/) with RealityKit: the line of
/// play on the felt, every hand as voxels on the rim (yours face up; others face down, face
/// up at a round end), and dashed gold rings on the open ends and under your playable tiles.
/// Port of Android's `GapleRenderer`.
///
/// The view is as large as the screen and is offset so the table sits in the middle of the
/// space the HUD leaves free (`viewFrame`); the field of view is chosen so the table fills it.
@MainActor
final class GapleRenderer {
    let view: ARView
    private(set) var viewFrame: CGRect = .zero

    /// How long a played tile takes to fly in.
    static let flightSeconds: Double = 0.35

    private let anchor = AnchorEntity(world: .zero)
    private let camera = PerspectiveCamera()
    private let scene = GapleScene.shared
    private let set = GapleGame.shared.SET
    private var tiles: [ModelEntity] = []
    private var backs: [ModelEntity] = []
    private var rings: [ModelEntity] = []
    private var handRings: [ModelEntity] = []
    /// Ring centres on the felt, for taps; nil when an end has no ring.
    private var ringAt: [SIMD3<Float>?] = [nil, nil]
    /// Ends whose rings are shown and pulsing while the player picks; empty when idle.
    private var activeEnds: Set<Int> = []
    private var pulseTime: Float = 0
    /// Your hand tiles on the near rim: tile + world centre, for taps.
    /// Your hand tiles and the matrix that draws each one, for taps on the face.
    private var handAt: [(GapleTile, simd_float4x4)] = []
    /// Public line tiles, in line order, for pointing at a placed tile.
    private var lineAt: [simd_float4x4?] = []
    private var playableHand: [GapleTile] = []
    private var pickingHand: GapleTile?
    private var handViewer = 0
    private var handState: GapleState?

    /// A tile flying from its player's side to its place in the line.
    private struct Flight {
        let entity: ModelEntity
        let from: SIMD3<Float>
        let to: simd_float4x4
        var t: Float = 0
    }
    private var flight: Flight?

    /// Points to frame instead of the whole table (the menu card zooms on a few tiles).
    var focus: [SIMD3<Float>]?

    /// Gameplay zoom onto the open ends while a tile is picked; nil = whole table.
    private var watchPoints: [SIMD3<Float>]?
    private var camSettled = true
    private var targetFov: Float = 0
    private var targetLook: SIMD3<Float> = .zero
    private var currentLook: SIMD3<Float> = .zero
    private var baseFov: Float = 0

    private var updates: Cancellable?
    private var frameWatch: Cancellable?
    private var screen: CGSize = .zero
    private var free: CGRect = .zero
    /// Tangent of half the vertical field of view in use.
    private var tanHalf: Float
    private static let cameraTau: Float = 0.35
    private static let maxCameraDt: Float = 1 / 30
    private static let minFov: Float = 18
    private static let frameFill: Float = 0.7
    private static let watchPad: Float = 2.2

    /// Face-down tiles: up to three other hands of seven.
    private static let backCount = 3 * Int(GapleGame.shared.HAND)
    private static let handRingCount = Int(GapleGame.shared.HAND)

    init() {
        view = ARView(frame: .zero, cameraMode: .nonAR, automaticallyConfigureSession: false)
        view.renderOptions = [.disableHDR, .disableMotionBlur, .disableDepthOfField, .disableGroundingShadows, .disableCameraGrain]
        view.environment.background = .color(.clear)
        view.backgroundColor = .clear
        view.isOpaque = false
        view.isUserInteractionEnabled = false

        let tilesId = CosmeticsStore.shared.equipped(.gapleTiles)
        let palette = Palette()
        palette.add(scene.tableMesh())
        for t in set { palette.add(scene.tileMesh(a: t.a, b: t.b, tilesId: tilesId)) }
        palette.add(scene.backMesh())
        palette.add(scene.ringMesh())
        let (descriptors, material) = palette.finish()
        let resources = descriptors.map { try! MeshResource.generate(from: [$0]) }
        tanHalf = tan(scene.CAMERA_VERTICAL_FOV_DEGREES * .pi / 360)

        anchor.addChild(ModelEntity(mesh: resources[0], materials: [material]))
        for i in set.indices {
            let e = ModelEntity(mesh: resources[1 + i], materials: [material])
            e.isEnabled = false
            anchor.addChild(e)
            tiles.append(e)
        }
        let backMesh = resources[1 + set.count]
        for _ in 0..<Self.backCount {
            let e = ModelEntity(mesh: backMesh, materials: [material])
            e.isEnabled = false
            anchor.addChild(e)
            backs.append(e)
        }
        let ringMesh = resources[2 + set.count]
        for _ in 0..<2 {
            let e = ModelEntity(mesh: ringMesh, materials: [material])
            e.isEnabled = false
            anchor.addChild(e)
            rings.append(e)
        }
        for _ in 0..<Self.handRingCount {
            let e = ModelEntity(mesh: ringMesh, materials: [material])
            e.isEnabled = false
            anchor.addChild(e)
            handRings.append(e)
        }
        anchor.addChild(camera)
        view.scene.addAnchor(anchor)
        let look = Self.vec(scene.cameraTarget)
        currentLook = look
        targetLook = look
        applyCamera()
        updates = view.scene.subscribe(to: SceneEvents.Update.self) { [weak self] event in
            self?.step(Float(event.deltaTime))
        }
    }

    /// Stops the per-frame work; the scene draws nothing more after this.
    func stop() {
        updates = nil
        frameWatch = nil
        flight = nil
        activeEnds = []
        watchPoints = nil
        camSettled = true
    }

    /**
     * Ease the camera onto `points` (the open ends while a tile is picked), or back to the
     * whole table when nil. Unpicking or placing calls this with nil.
     */
    func watch(_ points: [SIMD3<Float>]?) {
        guard screen.width > 0, baseFov > 0 else { return }
        if points == nil, watchPoints == nil, camSettled { return }
        if let points, !points.isEmpty {
            let pad = Self.watchPad
            let x0 = points.map(\.x).min()! - pad, x1 = points.map(\.x).max()! + pad
            let z0 = points.map(\.z).min()! - pad, z1 = points.map(\.z).max()! + pad
            let y = points.map(\.y).reduce(0, +) / Float(points.count)
            watchPoints = [
                SIMD3(x0, y, z0), SIMD3(x1, y, z0),
                SIMD3(x0, y, z1), SIMD3(x1, y, z1),
            ]
            targetLook = SIMD3((x0 + x1) / 2, y, (z0 + z1) / 2)
            targetFov = max(baseFov * Self.frameFill, Self.minFov)
        } else {
            watchPoints = nil
            targetLook = Self.vec(scene.cameraTarget)
            targetFov = baseFov
        }
        camSettled = false
    }

    /// Zoom onto the highlighted end rings, or ease back out when none.
    func watchPicking(_ on: Bool) {
        let points: [SIMD3<Float>] = on
            ? activeEnds.compactMap { end in (0..<ringAt.count).contains(end) ? ringAt[end] : nil }
            : []
        watch(points.isEmpty ? nil : points)
    }

    /// Calls `done` once the scene has updated `frames` times, i.e. the table is on screen.
    func whenDrawn(frames: Int = 3, _ done: @escaping () -> Void) {
        var left = frames
        frameWatch = view.scene.subscribe(to: SceneEvents.Update.self) { [weak self] _ in
            left -= 1
            guard left == 0 else { return }
            self?.frameWatch = nil
            done()
        }
    }

    // MARK: State

    /// Shows `state` as `viewer` sees it. With `animate`, the last played tile flies in from
    /// its player's side.
    func apply(_ state: GapleState, viewer: Int, animate: Bool) {
        flight = nil
        var shown = [Bool](repeating: false, count: tiles.count)
        let line = state.line
        let layout: GapleLayout? = line.isEmpty ? nil
            : GapleBoard.shared.layout(line: line, origin: state.origin, halfWidth: GapleBoard.shared.HALF_WIDTH)
        let players = Int(state.players)
        var mats: [simd_float4x4?] = Array(repeating: nil, count: line.count)
        if let layout {
            let last = lastIndex(state)
            for (i, placed) in line.enumerated() {
                let tile = GapleTile(a: min(placed.left, placed.right), b: max(placed.left, placed.right))
                guard let index = set.firstIndex(of: tile) else { continue }
                let m = Self.matrix(scene.tileMatrix(tile: tile, placed: placed, pose: layout.tiles[i], lift: 0))
                mats[i] = m
                tiles[index].transform = Transform(matrix: m)
                shown[index] = true
                if animate, i == last, let seat = state.lastSeat?.intValue {
                    let side = scene.side(seat: Int32(seat), viewer: Int32(viewer), players: Int32(players))
                    let from = Self.vec(scene.handCenter(side: side))
                    flight = Flight(entity: tiles[index], from: from, to: m)
                    tiles[index].transform = Transform(matrix: Self.moved(m, SIMD3(from.x, 1.5, from.z)))
                }
            }
        }
        lineAt = mats
        // Hands on the rim: yours face up; others face down (face up at a round end).
        var b = 0
        let mine = state.hands.indices.contains(viewer) ? state.hands[viewer] : []
        let mySide = scene.side(seat: Int32(viewer), viewer: Int32(viewer), players: Int32(players))
        var centers: [(GapleTile, simd_float4x4)] = []
        for (i, tile) in mine.enumerated() {
            guard let index = set.firstIndex(of: tile), !shown[index] else { continue }
            let lift: Float
            if pickingHand == tile {
                lift = scene.HAND_LIFT_PICKING
            } else if playableHand.contains(where: { $0 == tile }) {
                lift = scene.HAND_LIFT_PLAYABLE
            } else {
                lift = 0
            }
            let m = Self.matrix(scene.handMatrix(side: mySide, index: Int32(i), count: Int32(mine.count), lift: lift, scale: scene.HAND_SCALE))
            tiles[index].transform = Transform(matrix: m)
            shown[index] = true
            centers.append((tile, m))
        }
        handAt = centers
        handViewer = viewer
        handState = state
        for seat in 0..<players where seat != viewer {
            let side = scene.side(seat: Int32(seat), viewer: Int32(viewer), players: Int32(players))
            let hand = state.hands.indices.contains(seat) ? state.hands[seat] : []
            if state.roundOver && !hand.isEmpty {
                for (i, tile) in hand.enumerated() {
                    guard let index = set.firstIndex(of: tile), !shown[index] else { continue }
                    tiles[index].transform = Transform(matrix: Self.matrix(scene.handMatrix(side: side, index: Int32(i), count: Int32(hand.count))))
                    shown[index] = true
                }
            } else {
                let count = state.handCounts.indices.contains(seat) ? state.handCounts[seat].intValue : 0
                for i in 0..<count where b < backs.count {
                    backs[b].transform = Transform(matrix: Self.matrix(scene.handMatrix(side: side, index: Int32(i), count: Int32(count))))
                    backs[b].isEnabled = true
                    b += 1
                }
            }
        }
        for i in b..<backs.count { backs[i].isEnabled = false }
        for (i, e) in tiles.enumerated() { e.isEnabled = shown[i] }
        placeHandRings()

        let ends: [GapleEndPose?] = state.roundOver || layout == nil ? [nil, nil] : [layout?.left, layout?.right]
        for (end, pose) in ends.enumerated() {
            ringAt[end] = pose.map { Self.vec(scene.ringCenter(end: $0)) }
        }
        refreshRings()
    }

    /// Raises playable tiles and puts gold rings under them; `picking` gets the higher lift.
    func highlightHand(playable: [GapleTile], picking: GapleTile?) {
        guard playableHand != playable || pickingHand != picking else { return }
        playableHand = playable
        pickingHand = picking
        guard let state = handState else { return }
        apply(state, viewer: handViewer, animate: false)
    }

    private func placeHandRings() {
        var r = 0
        for (tile, m) in handAt {
            let on = tile == pickingHand || playableHand.contains(where: { $0 == tile })
            guard on, r < handRings.count else { continue }
            let s = scene.HAND_SCALE * (tile == pickingHand ? 1.15 : 1)
            let c = m.columns.3
            handRings[r].transform = Self.ring(SIMD3(c.x, 0, c.z), scale: s)
            handRings[r].isEnabled = true
            r += 1
        }
        for i in r..<handRings.count { handRings[i].isEnabled = false }
    }

    /// Nearest hand tile under `point`. A tap on the face hits; `reach` pt still catches a near miss.
    func handTileAt(_ point: CGPoint, reach: CGFloat) -> GapleTile? {
        guard screen.width > 0, !handAt.isEmpty else { return nil }
        var best: GapleTile?
        var bestD = reach
        let h = scene.TILE_H
        let local: [SIMD3<Float>] = [
            SIMD3(-1, h, -0.5), SIMD3(1, h, -0.5), SIMD3(1, h, 0.5), SIMD3(-1, h, 0.5),
        ]
        for (tile, m) in handAt {
            let pts = local.map { v -> CGPoint in
                let w = m * SIMD4<Float>(v, 1)
                let p = project(SIMD3(w.x, w.y, w.z), tanV: tanHalf)
                return CGPoint(x: p.x + viewFrame.minX, y: p.y + viewFrame.minY)
            }
            let d: CGFloat
            if Self.pointInQuad(point, pts) {
                d = 0
            } else {
                let c = CGPoint(x: pts.map(\.x).reduce(0, +) / 4, y: pts.map(\.y).reduce(0, +) / 4)
                d = hypot(c.x - point.x, c.y - point.y)
            }
            if d < bestD {
                bestD = d
                best = tile
            }
        }
        return best
    }

    private static func pointInQuad(_ point: CGPoint, _ p: [CGPoint]) -> Bool {
        var inside = false
        var j = 3
        for i in 0..<4 {
            let yi = p[i].y, yj = p[j].y
            if (yi > point.y) != (yj > point.y) {
                let xi = p[i].x, xj = p[j].x
                if point.x < (xj - xi) * (point.y - yi) / (yj - yi) + xi { inside.toggle() }
            }
            j = i
        }
        return inside
    }

    /// Shows and pulses only the given end rings (0 left, 1 right) so a picked tile's legal
    /// spots are clear. Pass an empty list to hide them (idle / not picking).
    func highlightEnds(_ ends: [Int]) {
        activeEnds = Set(ends)
        pulseTime = 0
        refreshRings()
    }

    private func refreshRings() {
        for end in 0..<rings.count {
            if let c = ringAt[end], activeEnds.contains(end) {
                rings[end].transform = Self.ring(c, scale: 1)
                rings[end].isEnabled = true
            } else {
                rings[end].isEnabled = false
            }
        }
    }

    /// Screen centre of public line tile `index`, or nil when that tile is not on the table.
    func lineTileOnScreen(_ index: Int) -> CGPoint? {
        guard screen.width > 0, lineAt.indices.contains(index), let m = lineAt[index] else { return nil }
        let c = m.columns.3
        let p = project(SIMD3(c.x, c.y + scene.TILE_H, c.z), tanV: tanHalf)
        return CGPoint(x: p.x + viewFrame.minX, y: p.y + viewFrame.minY)
    }

    /// Line index of the public tile under `point`, or nil. Hands are never picked here.
    func lineTileAt(_ point: CGPoint, reach: CGFloat) -> Int? {
        guard screen.width > 0, !lineAt.isEmpty else { return nil }
        var best: Int?
        var bestD = reach
        let h = scene.TILE_H
        let local: [SIMD3<Float>] = [
            SIMD3(-1, h, -0.5), SIMD3(1, h, -0.5), SIMD3(1, h, 0.5), SIMD3(-1, h, 0.5),
        ]
        for (i, m) in lineAt.enumerated() {
            guard let m else { continue }
            let pts = local.map { v -> CGPoint in
                let w = m * SIMD4<Float>(v, 1)
                let p = project(SIMD3(w.x, w.y, w.z), tanV: tanHalf)
                return CGPoint(x: p.x + viewFrame.minX, y: p.y + viewFrame.minY)
            }
            let d: CGFloat
            if Self.pointInQuad(point, pts) {
                d = 0
            } else {
                let c = CGPoint(x: pts.map(\.x).reduce(0, +) / 4, y: pts.map(\.y).reduce(0, +) / 4)
                d = hypot(c.x - point.x, c.y - point.y)
            }
            if d < bestD {
                bestD = d
                best = i
            }
        }
        return best
    }

    /// Screen point of `end`'s ring (0 left, 1 right), or nil when that end is not highlighted.
    func endOnScreen(_ end: Int) -> CGPoint? {
        guard activeEnds.contains(end), screen.width > 0, let c = ringAt[end] else { return nil }
        let p = project(c, tanV: tanHalf)
        return CGPoint(x: p.x + viewFrame.minX, y: p.y + viewFrame.minY)
    }

    private func step(_ dt: Float) {
        stepCamera(dt)
        if var f = flight {
            f.t = min(f.t + dt / Float(Self.flightSeconds), 1)
            let e = 1 - (1 - f.t) * (1 - f.t)
            let to = SIMD3(f.to.columns.3.x, f.to.columns.3.y, f.to.columns.3.z)
            let x = f.from.x + (to.x - f.from.x) * e
            let z = f.from.z + (to.z - f.from.z) * e
            let y = 1.5 * (1 - e) + sin(e * .pi) * 0.6
            if f.t >= 1 {
                f.entity.transform = Transform(matrix: f.to)
                flight = nil
            } else {
                f.entity.transform = Transform(matrix: Self.moved(f.to, SIMD3(x, y, z)))
                flight = f
            }
        }
        if !activeEnds.isEmpty {
            pulseTime += dt
            let s = 1 + 0.12 * sin(pulseTime * 6)
            for end in activeEnds {
                guard let c = ringAt[end] else { continue }
                rings[end].transform = Self.ring(c, scale: s)
            }
        }
    }

    private func stepCamera(_ dt: Float) {
        guard !camSettled else { return }
        let k = 1 - exp(-min(dt, Self.maxCameraDt) / Self.cameraTau)
        currentLook += (targetLook - currentLook) * k
        let fov = camera.camera.fieldOfViewInDegrees + (targetFov - camera.camera.fieldOfViewInDegrees) * k
        camera.camera.fieldOfViewInDegrees = fov
        tanHalf = tan(fov * .pi / 360)
        camera.look(at: currentLook, from: Self.vec(scene.cameraEye), relativeTo: nil)
        let done = abs(targetFov - fov) < 0.05 && length(targetLook - currentLook) < 0.01
        if done {
            currentLook = targetLook
            camera.camera.fieldOfViewInDegrees = targetFov
            tanHalf = tan(targetFov * .pi / 360)
            camera.look(at: currentLook, from: Self.vec(scene.cameraEye), relativeTo: nil)
            camSettled = true
        }
    }

    private func lastIndex(_ state: GapleState) -> Int {
        switch state.lastEnd?.intValue {
        case Int(GapleGame.shared.LEFT): 0
        case Int(GapleGame.shared.RIGHT): state.line.count - 1
        default: Int(state.origin)
        }
    }

    // MARK: Fitting the table

    /// Fits the table into `free` (the screen without the HUD). Returns the frame the view must take.
    @discardableResult
    func layout(size: CGSize, free: CGRect) -> CGRect {
        guard size.width > 0, size.height > 0, free.width > 0, free.height > 0 else { return viewFrame }
        screen = size
        self.free = free
        let baseTan = tan(scene.CAMERA_VERTICAL_FOV_DEGREES * .pi / 360)
        // Felt only when not framing a preview focus: rim may tuck under the HUD.
        let points = focus ?? scene.fitBounds().map(Self.vec)
        let c = CGPoint(x: size.width / 2, y: size.height / 2)
        let shot = points.map { project($0, tanV: baseTan) }
        let halfW = max(shot.map { abs($0.x - c.x) }.max() ?? 1, 1)
        let halfH = max(shot.map { abs($0.y - c.y) }.max() ?? 1, 1)
        // Scaling the picture by k around the centre is the same as dividing the tangent by k.
        var k = min(free.width / 2 / halfW, free.height / 2 / halfH)
        if focus == nil {
            // Your enlarged hand sits past the felt on the near rim: on short, wide screens
            // zoom out until its front edge stays above the screen's bottom.
            let handLow = scene.nearHandBounds().map { project(Self.vec($0), tanV: baseTan).y }.max() ?? 0
            if handLow > c.y {
                k = min(k, (size.height * 0.98 - free.midY) / (handLow - c.y))
            }
        }
        k = max(k, 1e-3)
        baseFov = 2 * atan(baseTan / Float(k)) * 180 / .pi
        if focus != nil || camSettled {
            targetFov = baseFov
            camera.camera.fieldOfViewInDegrees = baseFov
            tanHalf = tan(baseFov * .pi / 360)
            currentLook = Self.vec(scene.cameraTarget)
            targetLook = currentLook
            applyCamera()
        } else if watchPoints == nil {
            targetFov = baseFov
            targetLook = Self.vec(scene.cameraTarget)
        }
        viewFrame = CGRect(x: free.midX - c.x, y: free.midY - c.y, width: size.width, height: size.height)
        return viewFrame
    }

    /// Screen point of `p` inside the view (which is as large as the screen).
    private func project(_ p: SIMD3<Float>, tanV: Float) -> CGPoint {
        let eye = Self.vec(scene.cameraEye)
        let fwd = simd_normalize(Self.vec(scene.cameraTarget) - eye)
        let right = simd_normalize(simd_cross(fwd, SIMD3(0, 1, 0)))
        let up = simd_cross(right, fwd)
        let d = p - eye
        let z = simd_dot(d, fwd)
        let aspect = Float(screen.width / screen.height)
        let x = simd_dot(d, right) / (z * tanV * aspect)
        let y = simd_dot(d, up) / (z * tanV)
        return CGPoint(x: screen.width / 2 * CGFloat(1 + x), y: screen.height / 2 * CGFloat(1 - y))
    }

    private func applyCamera() {
        camera.look(at: Self.vec(scene.cameraTarget), from: Self.vec(scene.cameraEye), relativeTo: nil)
    }

    // MARK: Matrices

    /// A shared column-major 4 × 4 matrix.
    static func matrix(_ a: KotlinFloatArray) -> simd_float4x4 {
        func col(_ i: Int32) -> SIMD4<Float> {
            SIMD4(a.get(index: i * 4), a.get(index: i * 4 + 1), a.get(index: i * 4 + 2), a.get(index: i * 4 + 3))
        }
        return simd_float4x4(columns: (col(0), col(1), col(2), col(3)))
    }

    private static func moved(_ m: simd_float4x4, _ p: SIMD3<Float>) -> simd_float4x4 {
        var out = m
        out.columns.3 = SIMD4(p.x, p.y, p.z, 1)
        return out
    }

    private static func ring(_ c: SIMD3<Float>, scale s: Float) -> Transform {
        Transform(scale: SIMD3(s, 1, s), rotation: simd_quatf(ix: 0, iy: 0, iz: 0, r: 1), translation: SIMD3(c.x, 0, c.z))
    }

    static func vec(_ a: KotlinFloatArray) -> SIMD3<Float> {
        SIMD3(a.get(index: 0), a.get(index: 1), a.get(index: 2))
    }
}
