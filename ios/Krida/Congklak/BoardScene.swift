import Combine
import RealityKit
import Shared
import SwiftUI
import UIKit

/// Draws the shared voxel congklak board (`CongklakBoard` in shared/) with RealityKit.
///
/// The shared meshes carry baked per-vertex colors. RealityKit's built-in materials don't read
/// vertex colors on iOS 17, so every distinct color becomes one texel of a small palette
/// texture and each vertex points at its texel. One unlit material draws everything.
@MainActor
final class BoardScene {
    let view: ARView
    /// Pit anchors projected to view points; refreshed by `layout()`.
    private(set) var pitPoints: [CGPoint] = []

    private let anchor = AnchorEntity(world: .zero)
    private let camera = PerspectiveCamera()
    private var seeds: [ModelEntity] = []
    private var frameWatch: Cancellable?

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

    /// Gold rings marking playable holes, keyed by pit.
    private var rings: [Int: ModelEntity] = [:]
    private var placed = false
    private var updates: Cancellable?
    private var viewSize: CGSize = .zero
    /// The view's bounds and safe-area insets when `layout` last ran.
    private var laidOutBounds: CGSize = .zero
    private var laidOutInsets: UIEdgeInsets = .zero
    private var baseFov: Float = 0
    private var cameraEye = SIMD3<Float>.zero
    private var lookAt = SIMD3<Float>.zero
    /// Notified when pit projections change after a layout.
    var onPitsProjected: (([CGPoint]) -> Void)?

    init() {
        view = ARView(frame: .zero, cameraMode: .nonAR, automaticallyConfigureSession: false)
        view.renderOptions = [.disableHDR, .disableMotionBlur, .disableDepthOfField, .disableGroundingShadows, .disableCameraGrain]
        // Transparent: the screen's backdrop gradient (SwiftUI) shows around the board.
        view.environment.background = .color(.clear)
        view.backgroundColor = .clear
        view.isOpaque = false

        let boardId = CosmeticsStore.shared.equipped(.congklakBoard)
        let seedsId = CosmeticsStore.shared.equipped(.congklakSeeds)
        let woodPair = Cosmetics.shared.congklakWood(boardId: boardId)
        let wood = woodPair.first as! KotlinFloatArray
        let woodDark = woodPair.second as! KotlinFloatArray
        // Kotlin Array<FloatArray> arrives as KotlinArray, not an NSArray.
        let seedArray = Cosmetics.shared.congklakSeeds(seedsId: seedsId)
        let seedColors = (0..<seedArray.size).map { seedArray.get(index: $0)! }
        let palette = Palette()
        palette.add(CongklakBoard.shared.boardMesh(wood: wood, woodDark: woodDark))
        palette.add(CongklakBoard.shared.ringMesh())
        for v in 0..<Int(CongklakBoard.shared.SEED_VARIANTS) {
            palette.add(CongklakBoard.shared.seedMesh(variant: Int32(v), color: seedColors[v]))
        }
        let (descriptors, material) = palette.finish()
        let resources = descriptors.map { try! MeshResource.generate(from: [$0]) }

        anchor.addChild(ModelEntity(mesh: resources[0], materials: [material]))
        for pit in 0..<Int(CongklakGame.shared.PITS) where !CongklakGame.shared.isStore(pit: Int32(pit)) {
            let ring = ModelEntity(mesh: resources[1], materials: [material])
            let o = Self.floats(CongklakBoard.shared.ringOrigin(pit: Int32(pit)))
            ring.position = SIMD3(o[0], o[1], o[2])
            ring.isEnabled = false
            rings[pit] = ring
            anchor.addChild(ring)
        }
        let seedResources = Array(resources.dropFirst(2))
        for i in 0..<Int(CongklakBoard.shared.SEED_COUNT) {
            let variant = Int(CongklakBoard.shared.seedVariant(seed: Int32(i)))
            let seed = ModelEntity(mesh: seedResources[variant], materials: [material])
            seeds.append(seed)
            anchor.addChild(seed)
        }

        anchor.addChild(camera)
        aimCamera()
        view.scene.addAnchor(anchor)
        updates = view.scene.subscribe(to: SceneEvents.Update.self) { [weak self] event in
            guard let self else { return }
            // SwiftUI can lay out before the view has its size on screen or its safe-area
            // insets: then every pit projected to (0, 0), stacking the counts in a corner
            // and leaving no hole to tap. Redo the layout as soon as the view's own size or
            // insets differ from what it used.
            if viewSize.width > 0, view.bounds.width > 0,
               view.bounds.size != laidOutBounds || view.safeAreaInsets != laidOutInsets {
                layout(size: view.bounds.size)
            }
        }
    }

    /// The seat on the near side of the board (0 or 1). Call `layout()` after changing it.
    var viewSeat: Int32 = 0 {
        didSet { aimCamera(); if viewSize.width > 0 { layout(size: viewSize) } }
    }

    private func aimCamera() {
        // Seat 1 looks from the other long side: turn the camera 180 degrees around the y axis.
        let flip: Float = viewSeat == 1 ? -1 : 1
        let eye = Self.floats(CongklakBoard.shared.cameraEye)
        let target = Self.floats(CongklakBoard.shared.cameraTarget)
        cameraEye = SIMD3(eye[0] * flip, eye[1], eye[2] * flip)
        lookAt = SIMD3(target[0] * flip, target[1], target[2] * flip)
        camera.look(at: lookAt, from: cameraEye, relativeTo: nil)
    }

    /// Call when the view size changes: keeps the board's width in frame and re-projects pits.
    func layout(size: CGSize) {
        guard size.width > 0, size.height > 0 else { return }
        viewSize = size
        laidOutBounds = view.bounds.size
        laidOutInsets = view.safeAreaInsets
        // RealityKit's field of view is vertical; the shared camera is defined horizontally.
        // Widen it so the board fits between the safe-area insets (Dynamic Island, corners).
        // An inset on one side only is a corner punch hole (see `PunchHole`): the board's
        // ends sit at mid-height, clear of it, so the board keeps the full width.
        let insets = view.safeAreaInsets
        let side = insets.left > 0 && insets.right > 0 ? max(insets.left, insets.right) : 0
        let safeWidth = max(size.width - 2 * side, size.width * 0.5)
        let half = Float(CongklakBoard.shared.CAMERA_HORIZONTAL_FOV_DEGREES) * .pi / 360
        let tanHalf = tan(half) * Float(size.width / safeWidth)
        let aspect = Float(size.width / size.height)
        baseFov = 2 * atan(tanHalf / aspect) * 180 / .pi
        camera.camera.fieldOfViewInDegrees = baseFov
        camera.look(at: lookAt, from: cameraEye, relativeTo: nil)
        projectPits()
    }

    /// From the middle of the left store on, seen from higher up so both rows of holes fill the
    /// height: for a menu card too tall for the usual view.
    func layoutLeftEnd(size: CGSize) {
        guard size.width > 0, size.height > 0 else { return }
        viewSize = size
        laidOutBounds = view.bounds.size
        laidOutInsets = view.safeAreaInsets
        baseFov = 28.6
        let depth: Float = 9.4, start: Float = -12.5
        let middle = start + depth * Float(size.width / size.height) / 2
        lookAt = SIMD3(middle, 0.6, 0.3)
        cameraEye = SIMD3(middle, 16.6, 5.6)
        camera.camera.fieldOfViewInDegrees = baseFov
        camera.look(at: lookAt, from: cameraEye, relativeTo: nil)
    }

    private func projectPits() {
        pitPoints = (0..<Int(CongklakGame.shared.PITS)).map { pit in
            let p = Self.floats(CongklakBoard.shared.pitAnchor(pit: Int32(pit)))
            return view.project(SIMD3(p[0], p[1], p[2])) ?? .zero
        }
        onPitsProjected?(pitPoints)
    }

    /// Shows gold rings around exactly these holes.
    func showRings(_ pits: Set<Int>) {
        for (pit, ring) in rings { ring.isEnabled = pits.contains(pit) }
    }

    /// `targets` holds x, y, z per seed (`CongklakSeeds.targets()`). The first call places
    /// seeds directly; later calls glide them.
    func setSeedTargets(_ targets: KotlinFloatArray) {
        for (i, seed) in seeds.enumerated() {
            let pos = SIMD3(targets.get(index: Int32(i * 3)), targets.get(index: Int32(i * 3 + 1)), targets.get(index: Int32(i * 3 + 2)))
            let yaw = CongklakBoard.shared.yaw(seed: Int32(i))
            let transform = Transform(scale: .one, rotation: simd_quatf(angle: yaw, axis: [0, 1, 0]), translation: pos)
            if !placed {
                seed.transform = transform
            } else if seed.transform.translation != pos {
                seed.move(to: transform, relativeTo: anchor, duration: 0.16, timingFunction: .easeOut)
            }
        }
        placed = true
    }

    static func floats(_ a: KotlinFloatArray) -> [Float] {
        (0..<Int(a.size)).map { a.get(index: Int32($0)) }
    }
}

/// Collects the distinct vertex colors of several meshes into a 1-pixel-high texture.
/// Shared by every voxel scene. Box meshes use row 0 of the texture, one texel per distinct
/// colour, with every corner of a face on the same texel. Smooth meshes (`rampBase` set) vary
/// colour inside each triangle, so each base colour gets its own gradient tile below row 0:
/// light across, glint down. Corners then interpolate inside the tile like vertex colours.
@MainActor
final class Palette {
    private enum Coords {
        case texels([Int])
        /// Per vertex: the gradient tile of its base colour, then (light, glint) pairs.
        case ramp(tiles: [Int], values: [Float])
    }

    private static let tileWidth = 64
    private static let tileHeight = 8

    private var index: [UInt32: Int] = [:]
    private var colors: [UInt32] = []
    private var tileIndex: [UInt32: Int] = [:]
    private var tiles: [SIMD3<Float>] = []
    private var pending: [(descriptor: MeshDescriptor, coords: Coords)] = []

    private static func byte(_ c: Float) -> UInt32 { UInt32(max(0, min(255, (c * 255).rounded()))) }

    /// Converts a shared mesh. Texture coordinates are set in `finish()`, once the palette
    /// size is known.
    func add(_ mesh: VoxelMesh) {
        let pos = BoardScene.floats(mesh.positionArray())
        let idx = mesh.indexArray()
        let count = Int(mesh.vertexCount)

        var positions = [SIMD3<Float>]()
        positions.reserveCapacity(count)
        for v in 0..<count {
            positions.append(SIMD3(pos[v * 3], pos[v * 3 + 1], pos[v * 3 + 2]))
        }

        let coords: Coords
        if mesh.rampBase != nil {
            // Each vertex picks the tile of its own base colour; a mesh may join several.
            let bases = BoardScene.floats(mesh.rampBaseArray())
            var vertexTiles = [Int]()
            vertexTiles.reserveCapacity(count)
            for v in 0..<count {
                let key = Palette.byte(bases[v * 3]) << 16 | Palette.byte(bases[v * 3 + 1]) << 8 | Palette.byte(bases[v * 3 + 2])
                if let t = tileIndex[key] {
                    vertexTiles.append(t)
                } else {
                    tileIndex[key] = tiles.count
                    vertexTiles.append(tiles.count)
                    tiles.append(SIMD3(bases[v * 3], bases[v * 3 + 1], bases[v * 3 + 2]))
                }
            }
            coords = .ramp(tiles: vertexTiles, values: BoardScene.floats(mesh.rampArray()))
        } else {
            let rgb = BoardScene.floats(mesh.colorArray())
            var texel = [Int]()
            texel.reserveCapacity(count)
            for v in 0..<count {
                let key = Palette.byte(rgb[v * 3]) << 16 | Palette.byte(rgb[v * 3 + 1]) << 8 | Palette.byte(rgb[v * 3 + 2])
                if let i = index[key] {
                    texel.append(i)
                } else {
                    index[key] = colors.count
                    texel.append(colors.count)
                    colors.append(key)
                }
            }
            coords = .texels(texel)
        }

        // One winding only. Duplicating the reverse face (to fake double-sided unlit) put two
        // coplanar triangles in the same spot; RealityKit then z-fights and the clear backdrop
        // flashes through — worst on the curved congklak store ends. Shared VoxelMesh quads are
        // already counter-clockwise from the outside.
        var triangles = [UInt32]()
        triangles.reserveCapacity(Int(idx.size))
        for t in stride(from: 0, to: Int(idx.size), by: 3) {
            let a = UInt32(idx.get(index: Int32(t))), b = UInt32(idx.get(index: Int32(t + 1))), c = UInt32(idx.get(index: Int32(t + 2)))
            triangles += [a, b, c]
        }

        var d = MeshDescriptor()
        d.positions = MeshBuffers.Positions(positions)
        d.primitives = .triangles(triangles)
        pending.append((d, coords))
    }

    private var width: Int { max(colors.count, tiles.isEmpty ? 1 : Palette.tileWidth) }
    private var height: Int { 1 + tiles.count * Palette.tileHeight }

    /// The meshes in the order they were added, and the one material that draws them all.
    func finish() -> ([MeshDescriptor], UnlitMaterial) {
        // Texture v runs bottom-up in RealityKit, so row r sits at v = 1 - (r + 0.5) / height.
        let w = Float(width), h = Float(height)
        let maxLight = VoxelMesh.companion.RAMP_MAX_LIGHT, maxGlint = VoxelMesh.companion.RAMP_MAX_GLINT
        let tw = Float(Palette.tileWidth - 1), th = Float(Palette.tileHeight - 1)
        let descriptors = pending.map { item in
            var d = item.descriptor
            switch item.coords {
            case .texels(let texel):
                d.textureCoordinates = MeshBuffers.TextureCoordinates(texel.map { SIMD2((Float($0) + 0.5) / w, 1 - 0.5 / h) })
            case .ramp(let vertexTiles, let values):
                var uv = [SIMD2<Float>]()
                uv.reserveCapacity(values.count / 2)
                for v in stride(from: 0, to: values.count, by: 2) {
                    let top = Float(1 + vertexTiles[v / 2] * Palette.tileHeight)
                    let u = (0.5 + values[v] / maxLight * tw) / w
                    let t = (top + 0.5 + values[v + 1] / maxGlint * th) / h
                    uv.append(SIMD2(u, 1 - t))
                }
                d.textureCoordinates = MeshBuffers.TextureCoordinates(uv)
            }
            return d
        }
        var material = UnlitMaterial()
        if let texture = makeTexture() {
            material.color = .init(tint: .white, texture: .init(texture))
        }
        return (descriptors, material)
    }

    private func makeTexture() -> TextureResource? {
        let width = self.width, height = self.height
        var pixels = [UInt8](repeating: 255, count: width * height * 4)
        for (i, c) in colors.enumerated() {
            pixels[i * 4] = UInt8(c >> 16 & 0xff)
            pixels[i * 4 + 1] = UInt8(c >> 8 & 0xff)
            pixels[i * 4 + 2] = UInt8(c & 0xff)
        }
        // Same formula as the shared mesh's vertex colours: min(1, base × light + glint).
        let maxLight = VoxelMesh.companion.RAMP_MAX_LIGHT, maxGlint = VoxelMesh.companion.RAMP_MAX_GLINT
        for (t, base) in tiles.enumerated() {
            for row in 0..<Palette.tileHeight {
                let glint = Float(row) / Float(Palette.tileHeight - 1) * maxGlint
                for col in 0..<Palette.tileWidth {
                    let light = Float(col) / Float(Palette.tileWidth - 1) * maxLight
                    let p = ((1 + t * Palette.tileHeight + row) * width + col) * 4
                    pixels[p] = UInt8(Palette.byte(base.x * light + glint))
                    pixels[p + 1] = UInt8(Palette.byte(base.y * light + glint))
                    pixels[p + 2] = UInt8(Palette.byte(base.z * light + glint))
                }
            }
        }
        guard let provider = CGDataProvider(data: Data(pixels) as CFData),
              let image = CGImage(
                  width: width, height: height, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: width * 4,
                  space: CGColorSpace(name: CGColorSpace.sRGB)!,
                  bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.noneSkipLast.rawValue),
                  provider: provider, decode: nil, shouldInterpolate: false, intent: .defaultIntent
              )
        else { return nil }
        return try? TextureResource.generate(from: image, options: .init(semantic: .color, mipmapsMode: .none))
    }
}
