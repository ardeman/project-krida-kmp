import Combine
import RealityKit
import Shared
import UIKit

/// The wood board looked at straight down, so an 8×8 overlay lines up with the cells.
/// Same geometry as Android's `BalokRenderer`. Meshes are built once per process.
@MainActor
final class BalokScene {
    let view: ARView
    private let anchor = AnchorEntity(world: .zero)
    private let camera = PerspectiveCamera()
    /// One white block per cell. The seat colour is a tint, so the board is 64 blocks, not 256.
    private var blocks: [ModelEntity] = []
    private var shown: [Int] = []
    /// Pawn colour per session seat. Empty means the seat index is the colour.
    var colors: [Int] = []
    private let material: UnlitMaterial
    private var frameWatch: Cancellable?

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

        let distance: Float = 24
        let half = board.fitHalf()
        camera.camera.fieldOfViewInDegrees = 2 * atan(half / distance) * 180 / .pi
        camera.look(at: .zero, from: SIMD3(0, distance, 0), upVector: SIMD3(0, 0, -1), relativeTo: nil)
        anchor.addChild(camera)
        view.scene.addAnchor(anchor)
    }

    func destroy() {
        frameWatch = nil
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
            tinted.color.tint = Self.tint(paint(seat))
            entity.model?.materials = [tinted]
            entity.isEnabled = true
        }
    }

    private func paint(_ seat: Int) -> Int {
        guard seat >= 0, colors.indices.contains(seat), colors[seat] >= 0 else { return seat }
        return colors[seat]
    }

    private static func tint(_ seat: Int) -> UIColor {
        let colors = BalokBoard.shared.SEAT_RGB
        let rgb = BoardScene.floats(colors[seat % colors.count])
        return UIColor(red: CGFloat(rgb[0]), green: CGFloat(rgb[1]), blue: CGFloat(rgb[2]), alpha: 1)
    }
}
