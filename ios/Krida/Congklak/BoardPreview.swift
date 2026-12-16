import RealityKit
import Shared
import SwiftUI

/// The real voxel board as a still picture, for the menu's congklak card: the start position
/// from the near side. A phone-width card shows the left end (your store and the first holes);
/// a wider card scales that picture until the well is covered. Drawn once with RealityKit,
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
    /// Left-most fraction of that picture that must stay in frame. Tighter than this and a tall
    /// card shows only the store's wooden curve, with no holes.
    private static let minShown: CGFloat = 0.42
    @MainActor private static var cached: (size: CGSize, image: UIImage)?

    var body: some View {
        GeometryReader { geo in
            let render = CGSize(width: geo.size.height * Self.widthPerHeight, height: geo.size.height)
            let shownIfCover = geo.size.height > 1 ? (geo.size.width / geo.size.height) / Self.widthPerHeight : 1
            let imageWidth = shownIfCover >= Self.minShown ? geo.size.width : geo.size.width / Self.minShown
            let imageHeight = shownIfCover >= Self.minShown ? geo.size.height : imageWidth / Self.widthPerHeight
            ZStack(alignment: .topLeading) {
                if let image {
                    // Cover the well, but never zoom so far that the holes fall off the left.
                    // A wider card trims the top and bottom. A tall card keeps the store and
                    // the first holes, and leaves the backdrop under the picture.
                    Image(uiImage: image)
                        .resizable()
                        .scaledToFill()
                        .frame(width: imageWidth, height: imageHeight, alignment: .leading)
                } else if let scene {
                    RealityBoardHost(view: scene.view).frame(width: render.width, height: render.height)
                }
            }
            .frame(width: geo.size.width, height: geo.size.height, alignment: .topLeading)
            .clipped()
            .onAppear { draw(render) }
            .onChange(of: render) { _, size in draw(size) }
        }
        .background(Theme.backdropGradient)
        .accessibilityHidden(true)
    }

    private func draw(_ size: CGSize) {
        guard size.width > 1, size.height > 1 else { return }
        if let saved = PreviewStore.picture("congklak", size) {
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
        board.layout(size: size)
        scene = board
        let token = shots.bump()
        PreviewShots.capture(board.view, tries: 8, still: { shots.matches(token) }) { shot in
            PreviewStore.keep("congklak", size, shot, frame: CGRect(origin: .zero, size: size))
            Self.cached = (size, shot)
            image = shot
            onReady()
            scene = nil
        }
    }
}

