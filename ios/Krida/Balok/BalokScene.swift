import RealityKit
import Shared
import UIKit

/// The wood board looked at straight down, so an 8×8 overlay lines up with the cells.
/// Same geometry as Android's `BalokRenderer`.
@MainActor
final class BalokScene {
    let view: ARView
    private let anchor = AnchorEntity(world: .zero)
    private let camera = PerspectiveCamera()
    private var blocks: [[ModelEntity]] = []

    init() {
        view = ARView(frame: .zero, cameraMode: .nonAR, automaticallyConfigureSession: false)
        view.renderOptions = [.disableHDR, .disableMotionBlur, .disableDepthOfField, .disableGroundingShadows, .disableCameraGrain]
        view.environment.background = .color(.clear)
        view.backgroundColor = .clear
        view.isOpaque = false
        view.isUserInteractionEnabled = false

        let board = BalokBoard.shared
        let colors = board.SEAT_RGB.count
        let palette = Palette()
        palette.add(board.boardMesh())
        for seat in 0..<colors {
            palette.add(board.blockMesh(seat: Int32(seat)))
        }
        let (descriptors, material) = palette.finish()
        let resources = descriptors.map { try! MeshResource.generate(from: [$0]) }
        anchor.addChild(ModelEntity(mesh: resources[0], materials: [material]))

        let cells = Int(BalokGame.shared.CELLS)
        let size = Int(BalokGame.shared.SIZE)
        for seat in 0..<colors {
            var rowEntities: [ModelEntity] = []
            for cell in 0..<cells {
                let entity = ModelEntity(mesh: resources[1 + seat], materials: [material])
                let row = cell / size
                let col = cell % size
                let c = BoardScene.floats(board.cellCenter(row: Int32(row), col: Int32(col)))
                entity.position = SIMD3(c[0], board.TOP, c[2])
                entity.isEnabled = false
                rowEntities.append(entity)
                anchor.addChild(entity)
            }
            blocks.append(rowEntities)
        }

        let distance: Float = 24
        let half = board.fitHalf()
        camera.camera.fieldOfViewInDegrees = 2 * atan(half / distance) * 180 / .pi
        camera.look(at: .zero, from: SIMD3(0, distance, 0), upVector: SIMD3(0, 0, -1), relativeTo: nil)
        anchor.addChild(camera)
        view.scene.addAnchor(anchor)
    }

    func destroy() {
        view.scene.anchors.removeAll()
    }

    /// `board` is 64 cells, `-1` empty, otherwise the seat colour.
    func show(_ board: [Int]) {
        let cells = min(board.count, blocks.first?.count ?? 0)
        for cell in 0..<cells {
            let seat = board[cell]
            for color in blocks.indices {
                blocks[color][cell].isEnabled = color == seat
            }
        }
    }
}
