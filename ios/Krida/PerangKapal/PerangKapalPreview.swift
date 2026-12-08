import RealityKit
import Shared
import SwiftUI

/// The real perang kapal ocean as a still picture, for the menu's game card: the middle of the
/// grid, zoomed in on three ships of a fleet of five. Drawn once with RealityKit, snapshotted and shown as an image, like
/// `LudoPreview`. Same picture as Android's `PerangKapalPreview`.
struct PerangKapalPreview: View {
    var onReady: () -> Void = {}
    @State private var image: UIImage?
    @State private var scene: PerangKapalScene?
    @State private var frame: CGRect = .zero
    @State private var shots = PreviewShotGate()
    @MainActor private static var cached: (size: CGSize, frame: CGRect, image: UIImage)?

    /// A fixed fleet (bow cell, across), one ship per kind, same as Android: the carrier,
    /// battleship and a cruiser sit near the centre, where the preview zooms in.
    private static let fleet: [(bow: Int, horizontal: Bool)] = [
        (33, true), (54, true), (42, false), (7, false), (90, true),
    ]

    var body: some View {
        GeometryReader { geo in
            ZStack(alignment: .topLeading) {
                if let image {
                    Image(uiImage: image).resizable()
                        .frame(width: frame.width, height: frame.height)
                        .offset(x: frame.minX, y: frame.minY)
                } else if let scene {
                    RealityBoardHost(view: scene.view)
                        .frame(width: frame.width, height: frame.height)
                        .offset(x: frame.minX, y: frame.minY)
                }
            }
            .frame(width: geo.size.width, height: geo.size.height, alignment: .topLeading)
            .clipped()
            .onAppear { draw(geo.size) }
            .onChange(of: geo.size) { _, size in draw(size) }
        }
        .background(Theme.backdropGradient)
        .accessibilityHidden(true)
    }

    private func draw(_ size: CGSize) {
        guard size.width > 1, size.height > 1 else { return }
        if let saved = PreviewStore.picture("perang", size) {
            frame = saved.1
            image = saved.0
            onReady()
            return
        }
        if let cached = Self.cached, cached.size == size, !PreviewShots.isBlank(cached.image) {
            frame = cached.frame
            image = cached.image
            onReady()
            return
        }
        let board = scene ?? PerangKapalScene()
        let game = PerangKapalGame.shared
        let ships = Self.fleet.enumerated().compactMap { kind, spot -> PerangKapalShip? in
            let length = game.FLEET.get(index: Int32(kind))
            guard let cells = game.cellsFor(bow: Int32(spot.bow), length: length, horizontal: spot.horizontal) else { return nil }
            return PerangKapalShip(kind: Int32(kind), cells: cells)
        }
        let state = PerangKapalState(
            placing: true, turn: 0, fleets: [ships, []],
            ready: [KotlinBoolean(bool: false), KotlinBoolean(bool: false)],
            shots: [[], []], finished: false, winner: nil,
            lastSeat: nil, lastCell: nil, lastHit: nil, lastSunk: nil,
            opening: false, openingRolls: [], order: [], hitPlaysAgain: false
        )
        board.apply(state, mySeat: 0)
        // Zoomed in on the middle of the grid: rows 3–6, columns 2–7.
        let cell = PerangKapalBoard.shared.CELL
        let x = 3 * cell, z = 2 * cell
        board.focus = [PerangKapalBoard.shared.TOP, PerangKapalBoard.shared.TOP + PerangKapalBoard.shared.SHIP_H].flatMap { y in
            [SIMD3(-x, 0, -z), SIMD3(x, 0, -z), SIMD3(-x, 0, z), SIMD3(x, 0, z)].map { $0 + SIMD3(0, y, 0) }
        }
        frame = board.layout(size: size, room: CGRect(origin: .zero, size: size))
        board.view.frame = CGRect(origin: .zero, size: frame.size)
        scene = board
        let token = shots.bump()
        let framed = frame
        PreviewShots.capture(board.view, tries: 8, still: { shots.matches(token) }) { shot in
            PreviewStore.keep("perang", size, shot, frame: framed)
            Self.cached = (size, framed, shot)
            image = shot
            onReady()
            scene = nil
        }
    }
}

