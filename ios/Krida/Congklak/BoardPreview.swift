import RealityKit
import Shared
import SwiftUI

/// The real voxel board as a still picture, for the menu's congklak card: the start position
/// from the near side. A phone-width card shows the left end (your store and the first holes);
/// a wider card scales that picture until the well is covered, and a tall card (iPad) has its own
/// picture from higher up, with the board's whole depth. Drawn once with RealityKit,
/// snapshotted, and then shown as an image, so the menu doesn't keep a second renderer running.
/// The snapshot is kept for the next visit at the same size. `onReady` is called once the
/// snapshot is shown.
struct BoardPreview: View {
    var onReady: () -> Void = {}
    @State private var image: UIImage?
    @State private var scene: BoardScene?
    @State private var shots = PreviewShotGate()

    /// How wide the rendered game view is, in card heights. Display scales it to cover the well.
    private static let widthPerHeight: CGFloat = 4.4
    /// Left-most fraction of that picture that must stay in frame. Tighter than this and a card
    /// shows only the store's wooden curve, with no holes, so it takes the tall picture.
    private static let minShown: CGFloat = 0.42
    /// Width of the tall card's picture, in card heights: enough for the widest card that uses it.
    private static let tallWidthPerHeight: CGFloat = 2
    @MainActor private static var cached: (size: CGSize, image: UIImage)?

    var body: some View {
        GeometryReader { geo in
            let tall = geo.size.width < geo.size.height * Self.widthPerHeight * Self.minShown
            let render = CGSize(width: geo.size.height * (tall ? Self.tallWidthPerHeight : Self.widthPerHeight), height: geo.size.height)
            ZStack(alignment: .topLeading) {
                if let image {
                    // Cover the well from the left. A wider card trims the top and bottom.
                    Image(uiImage: image)
                        .resizable()
                        .scaledToFill()
                        .frame(width: geo.size.width, height: geo.size.height, alignment: .leading)
                } else if let scene {
                    RealityBoardHost(view: scene.view).frame(width: render.width, height: render.height)
                }
            }
            .frame(width: geo.size.width, height: geo.size.height, alignment: .topLeading)
            .clipped()
            .onAppear { draw(render, tall: tall) }
            .onChange(of: render) { _, size in draw(size, tall: tall) }
        }
        .background(Theme.backdropGradient)
        .accessibilityHidden(true)
    }

    private func draw(_ size: CGSize, tall: Bool) {
        guard size.width > 1, size.height > 1 else { return }
        let name = tall ? "congklak-tall" : "congklak"
        if let saved = PreviewStore.picture(name, size) {
            image = saved.0
            onReady()
            return
        }
        if let cached = Self.cached, cached.size == size, !PreviewShots.isBlank(cached.image) {
            image = cached.image
            onReady()
            return
        }
        // Keep the previous picture up. Clearing it here is what left the card peach after a rotate.
        let board = scene ?? BoardScene()
        let start = CongklakGame.shared.initialState(players: 2, random: KotlinRandom.companion)
        board.setSeedTargets(CongklakSeeds(pits: start.pits).targets())
        board.view.frame = CGRect(origin: .zero, size: size)
        if tall { board.layoutLeftEnd(size: size) } else { board.layout(size: size) }
        scene = board
        let token = shots.bump()
        PreviewShots.capture(board.view, tries: 8, still: { shots.matches(token) }) { shot in
            PreviewStore.keep(name, size, shot, frame: CGRect(origin: .zero, size: size))
            Self.cached = (size, shot)
            image = shot
            onReady()
            scene = nil
        }
    }
}

