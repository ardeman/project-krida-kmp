import SwiftUI

extension View {
    /// Game cleanup for when the screen goes away. A full-screen ad (Play again, a hint) also
    /// fires `onDisappear` on the board underneath; stopping then leaves a dead table behind
    /// the ad, so that disappearance is skipped. Leaving the game still runs its `exit()`.
    func onGameRemoval(perform action: @escaping () -> Void) -> some View {
        onDisappear {
            if Ads.shared.covering { return }
            action()
        }
    }

    /// Plays `track` while the board is up and goes back to the menu loop when it leaves.
    func gameMusic(_ track: Sounds.Music) -> some View {
        onAppear { Sounds.shared.setMusic(track) }
            .onChange(of: track) { _, next in Sounds.shared.setMusic(next) }
            .onGameRemoval { Sounds.shared.setMusic(.menu) }
    }
}
