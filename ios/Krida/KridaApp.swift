import SwiftUI
import Shared

@main
struct KridaApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    @State private var roomCode = ""
    @Environment(\.scenePhase) private var scenePhase
    @ObservedObject private var language = Language.shared
    @ObservedObject private var orientation = OrientationGate.shared

    init() {
        LudoSettings.migrateTowerDefault()
    }

    var body: some Scene {
        WindowGroup {
            // Every screen inside the stage: it sets `uiScale`, `tallWindow` and `punchHole`.
            // BackPeekHost slides everything for the swipe-from-the-left-edge back gesture.
            BackPeekHost {
                LandscapeStage(forceLandscape: orientation.forceLandscape) {
                    ContentView(roomCode: $roomCode)
                        .overlay { AdGateOverlay() }
                }
            }
                // The app language, switched in-app without a relaunch (see Language).
                .environment(\.locale, language.locale)
                // QR join links: krida://join?room=ABCD
                .onOpenURL { url in
                    // Friend links belong to ContentView.
                    guard Account.friendCode(in: url) == nil else { return }
                    if let code = RoomCode.shared.parse(text: url.absoluteString) ?? RoomCode.shared.parseOnline(text: url.absoluteString) {
                        AppUpdate.shared.skipOffer()
                        roomCode = code
                    }
                }
                .onAppear { Ads.shared.start() }
                .onChange(of: scenePhase, initial: true) { _, phase in
                    Sounds.shared.setActive(phase == .active)
                    if phase == .active {
                        Ads.shared.refresh()
                        Push.shared.clearDelivered()
                        StarSync.shared.resume()
                        PlusStore.shared.checkTrial()
                    }
                }
        }
    }
}
