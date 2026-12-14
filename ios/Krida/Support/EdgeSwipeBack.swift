import SwiftUI
import UIKit

// The app switches screens with state, not a NavigationStack, so iOS's own swipe-from-the-left-
// edge back gesture never fires. This puts it back, interactive like UIKit's: a drag from the
// left edge slides the whole screen with the finger and shows the screen back leads to under it.
//
// That screen is no longer rendered, so `BackPeek` keeps a render-server snapshot of every screen
// as it is left (ContentView reports each change), and shows the one back leads to. Letting go
// past the threshold slides the screen out and runs the back action; the live screen then replaces
// the snapshot in the same frame. Otherwise the screen springs back.

/// The slide offset of the whole app and the snapshot under it.
@MainActor
final class BackPeek: ObservableObject {
    static let shared = BackPeek()

    /// How far the app is slid right, in points.
    @Published var offset: CGFloat = 0
    /// The snapshot of the screen back leads to, shown while sliding.
    @Published private(set) var under: UIView?
    private var cache: [String: UIView] = [:]
    private var finishing = false

    var width: CGFloat { keyWindow?.bounds.width ?? 400 }

    private var keyWindow: UIWindow? {
        UIApplication.shared.connectedScenes
            .compactMap { ($0 as? UIWindowScene)?.keyWindow }
            .first
    }

    /// The screen `left` is being replaced by `entered`, whose back leads to `back`. Called from
    /// onChange, before the new screen is on screen, so the window still shows the old one.
    func screenChanged(left: String, back: String?) {
        if let snap = keyWindow?.snapshotView(afterScreenUpdates: false) {
            cache[left] = snap
        }
        under = back.flatMap { cache[$0] }
    }

    func drag(to x: CGFloat) {
        guard !finishing else { return }
        offset = max(0, x)
    }

    /// Slides the screen out, then runs `action` and puts the app back in place in one frame.
    func finish(_ action: @escaping () -> Void) {
        finishing = true
        withAnimation(.easeOut(duration: 0.18), completionCriteria: .logicallyComplete) {
            offset = width
        } completion: {
            var t = Transaction()
            t.disablesAnimations = true
            withTransaction(t) {
                action()
                self.offset = 0
            }
            self.finishing = false
        }
    }

    /// Springs back after a drag that didn't go far enough or was cancelled.
    func cancel() {
        guard !finishing, offset > 0 else { return }
        withAnimation(.spring(duration: 0.3)) { offset = 0 }
    }
}

/// Wraps the whole app: slides it by `BackPeek.offset` with the snapshot, dimmed and in
/// parallax, under it. Observes only the peek, so dragging doesn't rebuild the screens.
struct BackPeekHost<Content: View>: View {
    @ObservedObject private var peek = BackPeek.shared
    @ViewBuilder let content: Content

    var body: some View {
        content
            .offset(x: peek.offset)
            .background { underlay.ignoresSafeArea() }
    }

    @ViewBuilder
    private var underlay: some View {
        if peek.offset > 0 {
            let w = peek.width
            let progress = min(1, peek.offset / max(w, 1))
            ZStack(alignment: .topLeading) {
                Theme.backdropGradient
                if let under = peek.under {
                    SnapshotView(view: under)
                        .offset(x: -w * 0.3 * (1 - progress))
                }
                Color.black.opacity(0.2 * (1 - progress))
                // The edge shadow of the screen on top.
                LinearGradient(colors: [.clear, .black.opacity(0.18)], startPoint: .leading, endPoint: .trailing)
                    .frame(width: 14)
                    .frame(maxHeight: .infinity)
                    .offset(x: peek.offset - 14)
            }
            .allowsHitTesting(false)
        }
    }
}

private struct SnapshotView: UIViewRepresentable {
    let view: UIView

    func makeUIView(context: Context) -> UIView {
        let box = UIView()
        box.isUserInteractionEnabled = false
        return box
    }

    func updateUIView(_ box: UIView, context: Context) {
        guard view.superview !== box else { return }
        box.subviews.forEach { $0.removeFromSuperview() }
        view.frame = CGRect(origin: .zero, size: view.bounds.size)
        box.addSubview(view)
    }
}

extension View {
    /// Swipe from the left edge to go back. Interactive (the screen follows the finger, with the
    /// previous screen under it) unless `interactive` is false, for a back that asks first.
    func edgeSwipeBack(interactive: Bool = true, _ action: @escaping () -> Void) -> some View {
        modifier(EdgeSwipeBack(interactive: interactive, action: action))
    }
}

private struct EdgeSwipeBack: ViewModifier {
    let interactive: Bool
    let action: () -> Void
    @State private var tracking = false
    @GestureState private var dragging = false

    /// How far from the edge a drag may start.
    private let edge: CGFloat = 28

    func body(content: Content) -> some View {
        content
            .contentShape(Rectangle())
            // Simultaneous, so taps, scrolling and the cards' own drags keep working. Global
            // coordinates, since the screen itself moves with the finger.
            .simultaneousGesture(
                DragGesture(minimumDistance: 8, coordinateSpace: .global)
                    .updating($dragging) { _, state, _ in state = true }
                    .onChanged { value in
                        let dx = value.translation.width
                        if !tracking {
                            guard value.startLocation.x <= edge, dx > 0, abs(value.translation.height) < dx else { return }
                            tracking = true
                        }
                        if interactive { BackPeek.shared.drag(to: dx) }
                    }
                    .onEnded { value in
                        guard tracking else { return }
                        tracking = false
                        let w = BackPeek.shared.width
                        let far = value.translation.width > w * 0.35
                            || value.predictedEndTranslation.width > w * 0.6
                        if !interactive {
                            if value.translation.width > 70 { action() }
                        } else if far {
                            BackPeek.shared.finish(action)
                        } else {
                            BackPeek.shared.cancel()
                        }
                    }
            )
            // A cancelled drag (no onEnded) or a screen that goes away mid-drag.
            .onChange(of: dragging) { _, now in
                guard !now else { return }
                DispatchQueue.main.async {
                    tracking = false
                    BackPeek.shared.cancel()
                }
            }
            .onDisappear {
                if tracking { tracking = false; BackPeek.shared.cancel() }
            }
    }
}
