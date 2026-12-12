import Combine
import RealityKit
import Shared
import UIKit

/// The wood board looked at straight down, so an 8×8 overlay lines up with the cells.
/// Same geometry as Android's `BalokRenderer`. Meshes are built once per process.
/// Line clears drive `BalokShatter` onto shard entities.
@MainActor
final class BalokScene {
    let view: ARView
    private let anchor = AnchorEntity(world: .zero)
    private let camera = PerspectiveCamera()
    /// One white block per cell. The seat colour is a tint, so the board is 64 blocks, not 256.
    private var blocks: [ModelEntity] = []
    private var shards: [ModelEntity] = []
    private var shown: [Int] = []
    /// Pawn colour per session seat. Empty means the seat index is the colour.
    var colors: [Int] = []
    /// Balok pieces cosmetic per session seat (`balok_classic` / `balok_candy`).
    var piecesBySeat: [String] = []
    private let material: UnlitMaterial
    private let shatter = BalokShatter()
    private var frameWatch: Cancellable?
    private var shatterWatch: Cancellable?

    /// Built on the first board and kept, so opening the game after the menu card skips the mesh work.
    private static let assets: (board: MeshResource, block: MeshResource, material: UnlitMaterial) = {
        let board = BalokBoard.shared
        let palette = Palette()
        palette.add(board.boardMesh())
        palette.add(board.blockMesh())
        let (descriptors, material) = palette.finish()
        let resources = descriptors.map { try! MeshResource.generate(from: [$0]) }
        return (resources[0], resources[1], material)
    }()

    init() {
        view = ARView(frame: .zero, cameraMode: .nonAR, automaticallyConfigureSession: false)
        view.renderOptions = [.disableHDR, .disableMotionBlur, .disableDepthOfField, .disableGroundingShadows, .disableCameraGrain]
        view.environment.background = .color(.clear)
        view.backgroundColor = .clear
        view.isOpaque = false
        view.isUserInteractionEnabled = false

        let board = BalokBoard.shared
        let assets = Self.assets
        material = assets.material
        anchor.addChild(ModelEntity(mesh: assets.board, materials: [material]))

        let cells = Int(BalokGame.shared.CELLS)
        let size = Int(BalokGame.shared.SIZE)
        blocks.reserveCapacity(cells)
        for cell in 0..<cells {
            let entity = ModelEntity(mesh: assets.block, materials: [material])
            let c = BoardScene.floats(board.cellCenter(row: Int32(cell / size), col: Int32(cell % size)))
            entity.position = SIMD3(c[0], board.TOP, c[2])
            entity.isEnabled = false
            blocks.append(entity)
            anchor.addChild(entity)
        }
        // Shards are built on the first clear so opening the board stays light.

        let distance: Float = 24
        let half = board.fitHalf()
        camera.camera.fieldOfViewInDegrees = 2 * atan(half / distance) * 180 / .pi
        camera.look(at: .zero, from: SIMD3(0, distance, 0), upVector: SIMD3(0, 0, -1), relativeTo: nil)
        anchor.addChild(camera)
        view.scene.addAnchor(anchor)
    }

    func destroy() {
        frameWatch = nil
        shatterWatch = nil
        shatter.stop()
        view.scene.anchors.removeAll()
    }

    /// Calls `done` once the scene has updated `frames` times, i.e. the board is on screen.
    func whenDrawn(frames: Int = 3, _ done: @escaping () -> Void) {
        var left = frames
        frameWatch = view.scene.subscribe(to: SceneEvents.Update.self) { [weak self] _ in
            left -= 1
            guard left == 0 else { return }
            self?.frameWatch = nil
            done()
        }
    }

    /// Menu card: frame [cells] so they fill the view, the way the other boards zoom a corner.
    /// The game itself keeps the whole board, so the overlay stays lined up.
    func focus(cells: [Int], size: CGSize) {
        guard size.width > 1, size.height > 1, !cells.isEmpty else { return }
        let board = BalokBoard.shared
        let sizeN = Int(BalokGame.shared.SIZE)
        var minX = Float.greatestFiniteMagnitude
        var maxX = -Float.greatestFiniteMagnitude
        var minZ = Float.greatestFiniteMagnitude
        var maxZ = -Float.greatestFiniteMagnitude
        for cell in cells {
            let c = BoardScene.floats(board.cellCenter(row: Int32(cell / sizeN), col: Int32(cell % sizeN)))
            minX = min(minX, c[0]); maxX = max(maxX, c[0])
            minZ = min(minZ, c[2]); maxZ = max(maxZ, c[2])
        }
        let pad: Float = 0.9
        minX -= pad; maxX += pad; minZ -= pad; maxZ += pad
        let fit = board.fitHalf()
        let aspect = Float(size.width / size.height)
        var hx = (maxX - minX) / 2
        var hz = (maxZ - minZ) / 2
        if hx / hz < aspect { hx = hz * aspect } else { hz = hx / aspect }
        if hx > fit || hz > fit {
            let scale = min(fit / hx, fit / hz)
            hx *= scale
            hz *= scale
        }
        var cx = (minX + maxX) / 2
        var cz = (minZ + maxZ) / 2
        cx = min(max(cx, -fit + hx), fit - hx)
        cz = min(max(cz, -fit + hz), fit - hz)
        let distance: Float = 24
        camera.camera.fieldOfViewInDegrees = 2 * atan(hz / distance) * 180 / .pi
        camera.look(at: SIMD3(cx, 0, cz), from: SIMD3(cx, distance, cz), upVector: SIMD3(0, 0, -1), relativeTo: nil)
    }

    /// `board` is 64 cells, `-1` empty, otherwise the seat colour.
    func show(_ board: [Int]) {
        if shown.count != blocks.count { shown = Array(repeating: -2, count: blocks.count) }
        let cells = min(board.count, blocks.count)
        for cell in 0..<cells {
            let seat = board[cell]
            if shown[cell] == seat { continue }
            shown[cell] = seat
            let entity = blocks[cell]
            guard seat >= 0 else {
                entity.isEnabled = false
                continue
            }
            var tinted = material
            tinted.color.tint = Self.tint(paint(seat), piecesId: piecesId(of: seat))
            entity.model?.materials = [tinted]
            entity.isEnabled = true
        }
    }

    /// Starts the 3D line blast. Board cells for those lines should already be empty.
    func playShatter(
        rows: [Int],
        cols: [Int],
        seatColor: Int,
        piecesId: String = "balok_classic"
    ) {
        ensureShards()
        var tinted = material
        // seatColor is already a pawn colour index (caller used colorOf).
        tinted.color.tint = Self.tint(seatColor, piecesId: piecesId)
        for entity in shards {
            entity.model?.materials = [tinted]
        }
        shatter.play(rows: rows.map { KotlinInt(int: Int32($0)) }, cols: cols.map { KotlinInt(int: Int32($0)) })
        placeShards()
        shatterWatch?.cancel()
        shatterWatch = view.scene.subscribe(to: SceneEvents.Update.self) { [weak self] event in
            self?.stepShatter(Float(event.deltaTime))
        }
    }

    private func ensureShards() {
        let need = Int(BalokShatter.companion.MAX_SHARDS)
        guard shards.count < need else { return }
        let mesh = Self.assets.block
        shards.reserveCapacity(need)
        while shards.count < need {
            let entity = ModelEntity(mesh: mesh, materials: [material])
            entity.isEnabled = false
            shards.append(entity)
            anchor.addChild(entity)
        }
    }

    func stopShatter() {
        shatterWatch = nil
        if shatter.active {
            shatter.stop()
            placeShards()
        } else {
            for entity in shards where entity.isEnabled { entity.isEnabled = false }
        }
    }

    var shattering: Bool { shatter.active }

    private func stepShatter(_ dt: Float) {
        guard shatter.active else {
            shatterWatch = nil
            return
        }
        if shatter.step(dt: dt) {
            shatterWatch = nil
            placeShards()
            return
        }
        placeShards()
    }

    private func placeShards() {
        for i in 0..<shards.count {
            let on = shatter.visible(shard: Int32(i))
            shards[i].isEnabled = on
            guard on else { continue }
            let m = shatter.matrix(shard: Int32(i))
            func col(_ c: Int32) -> SIMD4<Float> {
                SIMD4(m.get(index: c * 4), m.get(index: c * 4 + 1), m.get(index: c * 4 + 2), m.get(index: c * 4 + 3))
            }
            shards[i].transform = Transform(matrix: float4x4(col(0), col(1), col(2), col(3)))
        }
    }

    private func paint(_ seat: Int) -> Int {
        guard seat >= 0, colors.indices.contains(seat), colors[seat] >= 0 else { return seat }
        return colors[seat]
    }

    private func piecesId(of seat: Int) -> String {
        guard piecesBySeat.indices.contains(seat) else { return "balok_classic" }
        return piecesBySeat[seat]
    }

    private static func tint(_ color: Int, piecesId: String) -> UIColor {
        let colors = BalokBoard.shared.SEAT_RGB
        let base = colors[color % colors.count] as! KotlinFloatArray
        let tinted = Cosmetics.shared.balokSeatTint(seatRgb: base, piecesId: piecesId)
        let rgb = BoardScene.floats(tinted)
        return UIColor(red: CGFloat(rgb[0]), green: CGFloat(rgb[1]), blue: CGFloat(rgb[2]), alpha: 1)
    }
}
