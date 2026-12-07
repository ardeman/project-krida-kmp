import RealityKit
import Shared
import SwiftUI

/// The real village, for the menu card (same baked-picture path as the other games).
struct WerewolfPreview: View {
    var onReady: () -> Void = {}
    @State private var image: UIImage?
    @State private var scene: WerewolfScene?
    @State private var shots = PreviewShotGate()
    @MainActor private static var cached: (size: CGSize, image: UIImage)?

    var body: some View {
        GeometryReader { geo in
            ZStack {
                if let image {
                    Image(uiImage: image).resizable().scaledToFill()
                } else if let scene {
                    RealityBoardHost(view: scene.view)
                }
            }
            .frame(width: geo.size.width, height: geo.size.height)
            .clipped()
            .onAppear { draw(geo.size) }
            .onChange(of: geo.size) { _, size in draw(size) }
        }
        .background(Theme.backdropGradient)
        .accessibilityHidden(true)
    }

    private func draw(_ size: CGSize) {
        guard size.width > 1, size.height > 1 else { return }
        if let saved = PreviewStore.picture("werewolf", size) {
            image = saved.0
            onReady()
            return
        }
        if let cached = Self.cached, cached.size == size, !PreviewShots.isBlank(cached.image) {
            image = cached.image
            onReady()
            return
        }
        let village = WerewolfVillage.shared
        let board = scene ?? WerewolfScene()
        board.applyBoard(state: village.previewState(), me: -1, focusSeat: Int(village.PREVIEW_FOCUS))
        board.view.frame = CGRect(origin: .zero, size: size)
        scene = board
        let token = shots.bump()
        PreviewShots.capture(board.view, tries: 8, still: { shots.matches(token) }) { shot in
            PreviewStore.keep("werewolf", size, shot, frame: CGRect(origin: .zero, size: size))
            Self.cached = (size, shot)
            image = shot
            onReady()
            scene?.destroy()
        }
    }
}
