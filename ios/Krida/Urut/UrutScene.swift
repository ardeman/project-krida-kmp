import Combine
import RealityKit
import Shared
import UIKit

/// The wood table and its cards, seen straight from above so the tap areas laid over the view line
/// up with each card. `UrutFlips` turns the cards. Same geometry as Android's `UrutRenderer`.
@MainActor
final class UrutScene {
    let view: ARView
    let grid: UrutGrid
    private let anchor = AnchorEntity(world: .zero)
    private let camera = PerspectiveCamera()
    private let flips: UrutFlips
    private let count: Int
    private var cards: [ModelEntity] = []
    private var backs: [ModelEntity] = []
    private var unders: [ModelEntity] = []
    /// By number, from 1.
    private var digits: [ModelEntity] = []
    private let gold: ModelEntity
    private let red: ModelEntity
    private let cross: ModelEntity
    /// The number drawn on each place's card now; -1 before the first pass.
    private var drawn: [Int]
    private var marked: Int?
    private var wrong = false
    private var frameWatch: Cancellable?
    private var flipWatch: Cancellable?

    init(grid: UrutGrid) {
        self.grid = grid
        flips = UrutFlips(grid: grid)
        count = Int(grid.cols * grid.rows)
        drawn = Array(repeating: -1, count: count)

        view = ARView(frame: .zero, cameraMode: .nonAR, automaticallyConfigureSession: false)
        view.renderOptions = [.disableHDR, .disableMotionBlur, .disableDepthOfField, .disableGroundingShadows, .disableCameraGrain]
        view.environment.background = .color(.clear)
        view.backgroundColor = .clear
        view.isOpaque = false
        view.isUserInteractionEnabled = false

        let board = UrutBoard.shared
        let palette = Palette()
        palette.add(board.tableMesh(grid: grid))
        palette.add(board.cardMesh())
        palette.add(board.backMesh(underside: false))
        palette.add(board.backMesh(underside: true))
        palette.add(board.haloMesh(wrong: false))
        palette.add(board.haloMesh(wrong: true))
        palette.add(board.crossMesh())
        for n in 1...count { palette.add(board.digitsMesh(number: Int32(n))) }
        let (descriptors, material) = palette.finish()
        let meshes = descriptors.map { try! MeshResource.generate(from: [$0]) }
        func entity(_ i: Int) -> ModelEntity { ModelEntity(mesh: meshes[i], materials: [material]) }

        gold = entity(4)
        red = entity(5)
        cross = entity(6)
        anchor.addChild(entity(0))
        for i in 0..<count {
            cards.append(entity(1))
            backs.append(entity(2))
            unders.append(entity(3))
            digits.append(entity(7 + i))
        }
        for hidden in unders + digits + [gold, red, cross] { hidden.isEnabled = false }
        for child in cards + backs + unders + digits + [gold, red, cross] { anchor.addChild(child) }
        look(halfDepth: grid.depth / 2, z: 0)
        anchor.addChild(camera)
        view.scene.addAnchor(anchor)
        place()
    }

    /// `halfDepth` is measured at the cards' upper side, where the taps land.
    private func look(halfDepth: Float, z: Float) {
        let distance: Float = 40
        camera.camera.fieldOfViewInDegrees = 2 * atan(halfDepth / distance) * 180 / .pi
        camera.look(at: SIMD3(0, 0, z), from: SIMD3(0, distance + UrutBoard.shared.TOP, z), upVector: SIMD3(0, 0, -1), relativeTo: nil)
    }

    /// Menu card: the table fills `size` and is cropped. The card's button covers the bottom, so
    /// the first row shows on top.
    func cover(size: CGSize) {
        guard size.width > 1, size.height > 1 else { return }
        let aspect = Float(size.width / size.height)
        let half = min(grid.depth / 2, grid.width / 2 / aspect)
        look(halfDepth: half, z: half - grid.depth / 2)
    }

    /// `faces` is the number per place, 0 face down. `marked` gets the gold rim, or red with a
    /// cross when `wrong`.
    func show(_ faces: [Int], marked: Int?, wrong: Bool, snap: Bool) {
        flips.show(faces: faces.map { KotlinInt(int: Int32($0)) }, snap: snap)
        self.marked = marked
        self.wrong = wrong
        place()
        guard !snap, flipWatch == nil else { return }
        flipWatch = view.scene.subscribe(to: SceneEvents.Update.self) { [weak self] event in
            guard let self else { return }
            if self.flips.step(dt: Float(event.deltaTime)) {
                self.place()
            } else {
                self.flipWatch = nil
            }
        }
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

    func destroy() {
        frameWatch = nil
        flipWatch = nil
        view.scene.anchors.removeAll()
    }

    private func place() {
        for i in 0..<count {
            let number = Int(flips.number(place: Int32(i)))
            if number != drawn[i] {
                if drawn[i] > 0 { digits[drawn[i] - 1].isEnabled = false }
                backs[i].isEnabled = number == 0
                unders[i].isEnabled = number > 0
                if number > 0 { digits[number - 1].isEnabled = true }
                drawn[i] = number
            }
            let at = Self.transform(flips.matrix(place: Int32(i)))
            cards[i].transform = at
            (number == 0 ? backs[i] : unders[i]).transform = at
            if number > 0 { digits[number - 1].transform = at }
        }
        let at = marked.flatMap { flips.settled(place: Int32($0)) ? $0 : nil }
        gold.isEnabled = at != nil && !wrong
        red.isEnabled = at != nil && wrong
        cross.isEnabled = at != nil && wrong
        if let at {
            let flat = Self.transform(flips.flat(place: Int32(at)))
            for mark in [gold, red, cross] { mark.transform = flat }
        }
    }

    private static func transform(_ m: KotlinFloatArray) -> Transform {
        func col(_ c: Int32) -> SIMD4<Float> {
            SIMD4(m.get(index: c * 4), m.get(index: c * 4 + 1), m.get(index: c * 4 + 2), m.get(index: c * 4 + 3))
        }
        return Transform(matrix: float4x4(col(0), col(1), col(2), col(3)))
    }
}
