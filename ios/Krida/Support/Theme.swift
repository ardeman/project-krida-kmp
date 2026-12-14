import SwiftUI

/// Colors and type from the agreed UI mockup (terracotta backdrop, wood, cream cards); same values as
/// Android's Theme.kt. The screen colors follow the system's light or dark appearance. Wood, pit,
/// seed and gold are the boards' own colors and stay the same in both.
enum Theme {
    /// The backdrop's glow, top-left: a light terracotta, or a warm brown in dark appearance.
    static let backdropGlow = Color(light: 0xF7D7B5, dark: 0x3A2A1E)
    /// The backdrop's edges and its solid stand-in (fades): the `Backdrop` color set.
    /// The launch screen uses `LaunchBackdrop`. That screen takes the catalog color's sRGB
    /// bytes and shows them as Display P3, so the set stores the P3 encoding of this
    /// terracotta (and of the dark backdrop) tagged as sRGB. It is not used in the app.
    static let backdrop = Color("Backdrop")
    /// Screen backdrop behind menus and boards: a radial glow from the top-left, so the cream die
    /// and the logo stand out. Same gradient as Android and the website.
    static var backdropGradient: some View {
        GeometryReader { geo in
            RadialGradient(
                colors: [backdropGlow, backdrop], center: UnitPoint(x: 0.35, y: 0.25),
                startRadius: 0, endRadius: max(geo.size.width, geo.size.height) * 0.9
            )
        }
    }
    /// Cards, buttons and dialogs on the backdrop: cream, so the clay's white highlight shows.
    static let surface = Color(light: 0xFFF7EC, dark: 0x2A221C)
    /// A softer card: the menu's game list, rows in a result list.
    static let surfaceSoft = Color(light: 0xFFFBF5, dark: 0x241D17)
    /// The highlighted row in a result list.
    static let highlight = Color(light: 0xFBEFE3, dark: 0x3A2C20)
    /// The chosen segment of a toggle, raised above `track`.
    static let raised = Color(light: 0xFFFFFF, dark: 0x4A3C30)
    static let ink = Color(light: 0x2B1D14, dark: 0xF6EADC)
    /// Text on the boards' fixed light colors (tan, gold, seed), the same in both appearances.
    static let inkOnLight = Color(hex: 0x2B1D14)
    static let muted = Color(light: 0x5A4537, dark: 0xB7A593)
    static let accent = Color(light: 0xA65A26, dark: 0xC9783A)
    static let line = Color(light: 0xE2CFB7, dark: 0x3A3027)
    static let chip = Color(light: 0xF6E6D3, dark: 0x3A2C20)
    static let track = Color(light: 0xE8D7C1, dark: 0x2F2720)
    static let border = Color(light: 0xD9C6AF, dark: 0x4A3D31)
    static let error = Color(light: 0xB3261E, dark: 0xF2B8B5)
    static let wood = Color(hex: 0x8A5A2E)
    /// The loading screen's seeds: wood, lighter in dark appearance so they show on Malam.
    static let loadingSeed = Color(light: 0x8A5A2E, dark: 0xB8743F)
    static let woodShadow = Color(hex: 0x6B4320)
    static let woodDark = Color(hex: 0x6E4422)
    static let pit = Color(hex: 0x3F2611)
    static let seed = Color(hex: 0xF3E3C8)
    static let tan = Color(hex: 0xF1D9B8)
    static let gold = Color(hex: 0xF2B84B)

    static func font(_ size: CGFloat, _ weight: Font.Weight = .heavy) -> Font {
        .system(size: size, weight: weight, design: .rounded)
    }
}

/// How much bigger than the phone design the UI is drawn: 1 on phones, up to 1.5 on iPads.
/// Set by `LandscapeStage`; fonts and metrics multiply by it.
private struct UIScaleKey: EnvironmentKey {
    static let defaultValue: CGFloat = 1
}

extension EnvironmentValues {
    var uiScale: CGFloat {
        get { self[UIScaleKey.self] }
        set { self[UIScaleKey.self] = newValue }
    }
}

/// A camera hole in one corner of a foldable's cover display. iOS reserves a whole strip
/// on that side, but the hole itself is only in the corner: in landscape top-leading when
/// the strip is on the leading side, bottom-trailing when it is on the trailing side. Upright
/// (iPhone Duo cover in portrait) the strip is on the trailing side and the hole, with the
/// time and signal under it, is top-trailing. Clear **only that corner** — never pad the
/// whole side (the rest of the strip is usable). iPhone's Dynamic Island uses both-side
/// insets instead; see `LandscapeStage`.
struct PunchHole: Equatable {
    enum Corner: Equatable {
        case topLeading
        case topTrailing
        case bottomTrailing
    }

    var edge: HorizontalEdge
    /// Width of the strip iOS reserves; keep controls in the hole's corner this far in.
    var inset: CGFloat
    /// The window is taller than wide (the stacked portrait layout).
    var tall = false

    var corner: Corner {
        if edge == .leading { return .topLeading }
        return tall ? .topTrailing : .bottomTrailing
    }

    /// Upright, how far down the camera, time and signal reach from the screen's top.
    /// iOS reports only the strip's width; on the iPhone Duo cover the stack is about
    /// 1.85 times as tall (84pt strip, ~155pt deep). Zero for any other corner.
    var topDepth: CGFloat { corner == .topTrailing ? inset * 1.85 : 0 }

    /// In landscape, how far the camera reaches in from its corner's top or bottom edge
    /// (iPhone Duo cover: an 84pt strip, the camera ends about 66pt in). Zero upright.
    var cornerDepth: CGFloat { corner == .topTrailing ? 0 : inset * 0.86 }

    /// Extra padding on top of `already` (the screen's usual edge padding) for a control
    /// that sits in this hole's corner. Zero when the control is in the other corner.
    func extra(for corner: Corner, already: CGFloat = 0) -> CGFloat {
        self.corner == corner ? max(inset - already, 0) : 0
    }
}

extension View {
    /// Pads this control only when it sits in the punch-hole corner. Other corners and the
    /// rest of that side stay flush — so a Duo cover display keeps using the strip.
    @ViewBuilder
    func clearPunchHole(_ hole: PunchHole?, _ corner: PunchHole.Corner, already: CGFloat = 0) -> some View {
        let pad = hole?.extra(for: corner, already: already) ?? 0
        switch corner {
        case .topLeading: padding(.leading, pad)
        case .topTrailing, .bottomTrailing: padding(.trailing, pad)
        }
    }

    /// For a full-width top row of an upright game (header, seats): clears a top-trailing
    /// camera (Duo cover) on its side only, so the row keeps the width left of it. The board
    /// below keeps the full width. No padding on any other screen.
    func clearTopCamera(_ hole: PunchHole?, already: CGFloat = 0) -> some View {
        padding(.trailing, hole?.extra(for: .topTrailing, already: already) ?? 0)
    }

    /// For a full-width view below an upright game's top rows (werewolf's scene panel): if it
    /// starts beside the camera, time and signal (Duo cover), pushes its content down past
    /// them so its top corner does not run under them. Keeps the full width. No padding on
    /// any other screen.
    func dropBelowTopCamera(_ hole: PunchHole?) -> some View {
        modifier(DropBelowTopCamera(depth: hole?.topDepth ?? 0))
    }

    /// For a narrow column in the landscape bottom-trailing corner (die and turn hint): lifts
    /// it above the camera instead of narrowing it, so its text keeps the column's width.
    func liftAbovePunchHole(_ hole: PunchHole?, already: CGFloat = 0) -> some View {
        let depth = hole?.corner == .bottomTrailing ? hole?.cornerDepth ?? 0 : 0
        return padding(.bottom, max(depth - already, 0))
    }

    /// For a rail too narrow to step aside (werewolf's left rail): starts it below a
    /// top-leading camera instead of pushing its controls sideways.
    func dropBelowPunchHole(_ hole: PunchHole?, already: CGFloat = 0) -> some View {
        let depth = hole?.corner == .topLeading ? hole?.cornerDepth ?? 0 : 0
        return padding(.top, max(depth - already, 0))
    }
}

/// Measures where the view starts on screen (outside the padding, so the padding cannot move
/// it) and pads its top by whatever of `depth` it still overlaps.
private struct DropBelowTopCamera: ViewModifier {
    let depth: CGFloat
    @State private var top: CGFloat = 0

    func body(content: Content) -> some View {
        if depth > 0 {
            content
                .padding(.top, max(depth - top, 0))
                .background(GeometryReader { proxy in
                    Color.clear
                        .onAppear { top = proxy.frame(in: .global).minY }
                        .onChange(of: proxy.frame(in: .global).minY) { _, y in top = y }
                })
        } else {
            content
        }
    }
}

private struct PunchHoleKey: EnvironmentKey {
    static let defaultValue: PunchHole? = nil
}

private struct TallWindowKey: EnvironmentKey {
    static let defaultValue = false
}

private struct IslandEdgeKey: EnvironmentKey {
    static let defaultValue: HorizontalEdge? = nil
}

extension EnvironmentValues {
    /// Set by `LandscapeStage` when the screen has a corner punch hole; nil otherwise.
    var punchHole: PunchHole? {
        get { self[PunchHoleKey.self] }
        set { self[PunchHoleKey.self] = newValue }
    }

    /// True when the window is taller than wide and the stage is not faking landscape.
    var tallWindow: Bool {
        get { self[TallWindowKey.self] }
        set { self[TallWindowKey.self] = newValue }
    }

    /// Side the Dynamic Island is on in landscape. Nil in portrait and on a corner punch hole.
    /// iOS reports the same inset on both sides; only this side actually covers the screen.
    var islandEdge: HorizontalEdge? {
        get { self[IslandEdgeKey.self] }
        set { self[IslandEdgeKey.self] = newValue }
    }
}

/// Extra padding for a full-bleed game HUD. The stage ignores the safe area (so the board
/// can fill the screen) and a GeometryReader then reports 0, so this reads the window.
/// Portrait keeps the header under the status / island band. Landscape clears only the
/// Dynamic Island's side. `horizontal` and `vertical` are the HUD's own padding, already
/// applied by the caller — only the part those don't cover is added.
private struct GameHudSafePadding: ViewModifier {
    var tall: Bool
    var scale: CGFloat
    var geometry: EdgeInsets
    var horizontal: CGFloat
    var vertical: CGFloat
    @Environment(\.islandEdge) private var island

    func body(content: Content) -> some View {
        let pad = Self.extra(tall: tall, scale: scale, geometry: geometry, island: island)
        content
            .padding(.leading, max(pad.leading - horizontal, 0))
            .padding(.trailing, max(pad.trailing - horizontal, 0))
            .padding(.top, max(pad.top - vertical, 0))
            .padding(.bottom, max(pad.bottom - vertical, 0))
    }

    /// Not a ViewBuilder: the assignments would otherwise be read as empty views.
    private static func extra(tall: Bool, scale: CGFloat, geometry: EdgeInsets, island: HorizontalEdge?) -> EdgeInsets {
        let leading = max(geometry.leading, WindowSafe.leading)
        let trailing = max(geometry.trailing, WindowSafe.trailing)
        if tall {
            return EdgeInsets(
                top: PortraitEars.band(geometryTop: max(geometry.top, WindowSafe.insets.top), scale: scale),
                leading: 0,
                bottom: max(geometry.bottom, PortraitEars.windowSafeBottom),
                trailing: 0
            )
        }
        // Status bar is hidden. Don't pull in the home-indicator inset; only the island side.
        let inset = max(leading, trailing)
        let lead: CGFloat
        let trail: CGFloat
        switch island {
        case .leading: lead = inset; trail = 0
        case .trailing: lead = 0; trail = inset
        case nil: lead = 0; trail = 0
        }
        return EdgeInsets(top: geometry.top, leading: lead, bottom: geometry.bottom, trailing: trail)
    }
}

extension View {
    func gameHudSafePadding(tall: Bool, scale: CGFloat, horizontal: CGFloat, vertical: CGFloat, geometry: EdgeInsets = EdgeInsets()) -> some View {
        modifier(GameHudSafePadding(tall: tall, scale: scale, geometry: geometry, horizontal: horizontal, vertical: vertical))
    }
}

/// Portrait home / NearbyFrame: brand row sits on peach **below** the status / island band
/// so time and signal stay free; landscape boards keep the status bar hidden.
enum PortraitEars {
    static let iconSize: CGFloat = 44
    static let dieHeight: CGFloat = 36
    /// Optical match for the game-card title (`Congklak` is 20pt black; wordmark letters
    /// only fill ~72% of the SVG viewBox, so the crop is taller).
    static let lettersHeight: CGFloat = 32
    /// Small gap between the status / island band and the brand row.
    static let rowGap: CGFloat = 4
    /// Floor for the ear band when GeometryReader insets are 0 (stage already ignores safe area).
    static let bandFloor: CGFloat = 59

    /// Window safe-area top (Dynamic Island / notch). GeometryReader insets are often 0 once
    /// `LandscapeStage` has laid content out ignoring the safe area.
    static var windowSafeTop: CGFloat { WindowSafe.insets.top }

    static var windowSafeBottom: CGFloat { WindowSafe.insets.bottom }

    /// Status / island band height: GeometryReader inset, window inset, or the 59pt floor.
    static func band(geometryTop: CGFloat, scale: CGFloat) -> CGFloat {
        max(geometryTop, windowSafeTop, bandFloor * scale)
    }

    /// Top of the brand row: just under the status / island band (not level with the clock).
    static func topPadding(band: CGFloat, scale: CGFloat) -> CGFloat {
        band + rowGap * scale
    }

    /// Height of the ear row: die + Krida letters + crown, all on one line.
    static func rowHeight(scale: CGFloat) -> CGFloat {
        max(iconSize, dieHeight, lettersHeight) * scale
    }

    /// Bottom of the inline die / Krida / crown row (peach), so the brown card clears it.
    static func brandBlockBottom(band: CGFloat, scale: CGFloat) -> CGFloat {
        topPadding(band: band, scale: scale) + rowHeight(scale: scale)
    }
}

/// Key-window safe-area insets. Prefer these when a GeometryReader sits under
/// `ignoresSafeArea()` and reports 0 for sides that still have a notch / island / home indicator.
enum WindowSafe {
    static var insets: UIEdgeInsets {
        for scene in UIApplication.shared.connectedScenes {
            guard let windowScene = scene as? UIWindowScene else { continue }
            let inset = windowScene.keyWindow?.safeAreaInsets
                ?? windowScene.windows.first?.safeAreaInsets
                ?? .zero
            if inset != .zero { return inset }
        }
        return .zero
    }

    static var leading: CGFloat { insets.left }
    static var trailing: CGFloat { insets.right }
}

/// Congklak / gaple lock landscape; menus and upright games follow the device, or a
/// manual portrait / landscape pick when the system rotation lock holds the phone still.
final class OrientationGate: ObservableObject {
    static let shared = OrientationGate()

    enum Preferred { case free, portrait, landscape }

    @Published var forceLandscape = false {
        didSet {
            guard oldValue != forceLandscape else { return }
            Self.requestUpdate()
        }
    }

    /// Last choice from the rotate button; `.free` follows the sensor again.
    @Published private(set) var preferred: Preferred = .free

    /// Mask for `AppDelegate.supportedInterfaceOrientationsFor`.
    var mask: UIInterfaceOrientationMask {
        if forceLandscape { return .landscape }
        switch preferred {
        case .free: return .allButUpsideDown
        case .portrait: return .portrait
        case .landscape: return .landscape
        }
    }

    /// Flip to the other orientation from the current window shape.
    func flip(tallWindow: Bool) {
        guard !forceLandscape else { return }
        preferred = tallWindow ? .landscape : .portrait
        Self.requestUpdate()
        guard let scene = UIApplication.shared.connectedScenes.first as? UIWindowScene else { return }
        let orient: UIInterfaceOrientationMask = tallWindow ? .landscape : .portrait
        scene.requestGeometryUpdate(.iOS(interfaceOrientations: orient)) { _ in }
    }

    static func requestUpdate() {
        guard let scene = UIApplication.shared.connectedScenes.first as? UIWindowScene else { return }
        for window in scene.windows {
            window.rootViewController?.setNeedsUpdateOfSupportedInterfaceOrientations()
        }
    }
}

/// Hosts every screen and scales the phone design to the window.
///
/// - Wide / square: landscape design (874×402), centered; taller than 4:3 gets backdrop bars.
/// - Tall and [forceLandscape] false: portrait design (402×874), no rotation — menus and
///   upright games use a stacked layout (`tallWindow`).
/// - Tall and [forceLandscape] true (congklak / gaple): turns the layout a quarter turn when
///   the OS still opens upright (large / foldable screens).
///
/// A safe-area inset on one side only means a corner punch hole: the stage then takes the
/// full width and screens keep just that corner clear (`punchHole`). Insets on both sides
/// mean an iPhone's Dynamic Island: iOS reserves the same strip on both sides, but the island
/// sits on one of them only, so the stage keeps the safe area on the island's side alone and
/// screens use the empty strip on the other side.
struct LandscapeStage<Content: View>: View {
    var forceLandscape = false
    @ViewBuilder let content: Content
    /// The side the Dynamic Island is on; follows the phone being turned around.
    @State private var islandEdge: Edge.Set = .leading

    /// The phone design's landscape size (iPhone 17), in points.
    static var designSize: CGSize { CGSize(width: 874, height: 402) }
    /// Portrait phone design size (swap of landscape).
    static var portraitDesignSize: CGSize { CGSize(width: 402, height: 874) }
    /// Frame side inset: tighter in portrait so home / lobby cards use the stage width.
    static func frameSide(tall: Bool) -> CGFloat { tall ? 16 : 24 }
    /// The tallest landscape stage allowed, as height / width.
    private static var maxHeightRatio: CGFloat { 3.0 / 4.0 }

    var body: some View {
        GeometryReader { outer in
            // Stage is edge-to-edge for portrait under the island; GeometryReader side insets
            // are often 0 then — fall back to the key window so landscape still clears the island.
            let leading = max(outer.safeAreaInsets.leading, WindowSafe.leading)
            let trailing = max(outer.safeAreaInsets.trailing, WindowSafe.trailing)
            let hole: PunchHole? = switch (leading > 0, trailing > 0) {
            case (true, false): PunchHole(edge: .leading, inset: leading)
            case (false, true): PunchHole(edge: .trailing, inset: trailing)
            default: nil
            }
            let island = leading > 0 && trailing > 0
            GeometryReader { geo in
                let tall = geo.size.height > geo.size.width
                let turn = tall && forceLandscape
                let stage: (width: CGFloat, height: CGFloat, scale: CGFloat, tallLayout: Bool) = {
                    if turn {
                        let width = geo.size.height
                        let height = min(geo.size.width, width * Self.maxHeightRatio)
                        let fit = min(width / Self.designSize.width, height / Self.designSize.height)
                        return (width, height, min(max(fit, 0.85), 1.5), false)
                    }
                    if tall {
                        let fit = min(geo.size.width / Self.portraitDesignSize.width,
                                      geo.size.height / Self.portraitDesignSize.height)
                        return (geo.size.width, geo.size.height, min(max(fit, 0.85), 1.5), true)
                    }
                    let width = geo.size.width
                    let height = min(geo.size.height, width * Self.maxHeightRatio)
                    let fit = min(width / Self.designSize.width, height / Self.designSize.height)
                    return (width, height, min(max(fit, 0.85), 1.5), false)
                }()
                // Turned from portrait, the island stays on the physical top. A clockwise
                // quarter-turn puts that edge on the content's leading side, and the HUD's
                // own side inset never sees it (the window still reports a top inset).
                let turnedBand = PortraitEars.band(
                    geometryTop: max(outer.safeAreaInsets.top, WindowSafe.insets.top),
                    scale: stage.scale
                )
                content
                    .padding(.leading, turn ? turnedBand : 0)
                    .frame(width: stage.width, height: stage.height)
                    .environment(\.uiScale, stage.scale)
                    .environment(\.tallWindow, stage.tallLayout)
                    .environment(\.punchHole, turn ? nil : hole.map {
                        PunchHole(edge: $0.edge, inset: $0.inset, tall: stage.tallLayout)
                    })
                    .environment(\.islandEdge, island ? (islandEdge == .leading ? .leading : .trailing) : nil)
                    // Portrait menus / upright games: show time + signal in the ear band.
                    // Landscape and turned boards stay immersive.
                    .statusBarHidden(!stage.tallLayout)
                    .rotationEffect(.degrees(turn ? 90 : 0))
                    .frame(width: geo.size.width, height: geo.size.height)
            }
            // Island: keep that side clear. Punch-hole covers clear only the corner via
            // `clearPunchHole`. Portrait home draws under the top inset; other tall screens
            // add `.safeAreaPadding` themselves (see NearbyFrame).
            .safeAreaPadding(island ? islandEdge : [], island ? max(leading, trailing) : 0)
        }
        // Edge-to-edge so portrait home can fill under the Dynamic Island; without this the
        // outer GeometryReader stays in the safe area and child ignoresSafeArea cannot grow.
        .background(Theme.backdropGradient.ignoresSafeArea())
        .ignoresSafeArea()
        .onAppear(perform: scheduleIsland)
        .onChange(of: forceLandscape) { _, _ in scheduleIsland() }
        .onReceive(NotificationCenter.default.publisher(for: UIDevice.orientationDidChangeNotification)) { _ in
            scheduleIsland()
        }
    }

    /// The interface can flip to landscape because the game locked it, while the phone
    /// stays upright. The device-orientation notification does not fire then, so the
    /// island side would stay on the default edge and the tiles sit under the island.
    private func scheduleIsland() {
        updateIsland()
        for delay in [0.15, 0.5, 1.0] {
            DispatchQueue.main.asyncAfter(deadline: .now() + delay, execute: updateIsland)
        }
    }

    /// Turned with the top to the left (`landscapeRight`), the island is on the leading side.
    private func updateIsland() {
        guard let scene = UIApplication.shared.connectedScenes.first(where: { $0 is UIWindowScene }) as? UIWindowScene else { return }
        let orientation: UIInterfaceOrientation
        if #available(iOS 26, *) {
            orientation = scene.effectiveGeometry.interfaceOrientation
        } else {
            orientation = scene.interfaceOrientation
        }
        switch orientation {
        case .landscapeRight: islandEdge = .leading
        case .landscapeLeft: islandEdge = .trailing
        default: break
        }
    }
}

extension Color {
    init(hex: UInt32) {
        self.init(red: Double(hex >> 16 & 0xff) / 255, green: Double(hex >> 8 & 0xff) / 255, blue: Double(hex & 0xff) / 255)
    }
}

/// Filled terracotta button (Mulai, Buat room, Main lagi).
struct PrimaryButtonStyle: ButtonStyle {
    var height: CGFloat = 44
    func makeBody(configuration: Configuration) -> some View {
        Styled(configuration: configuration, height: height)
    }

    private struct Styled: View {
        let configuration: Configuration
        let height: CGFloat
        @Environment(\.uiScale) private var s

        var body: some View {
            configuration.label
                .font(Theme.font(16 * s))
                .lineLimit(1)
                .minimumScaleFactor(0.75)
                .foregroundStyle(.white)
                .padding(.horizontal, 18 * s)
                .frame(height: height * s)
                .pressableClay(RoundedRectangle(cornerRadius: 14 * s), fill: Theme.accent, pressed: configuration.isPressed)
                .tapSound(configuration.isPressed)
        }
    }
}

/// Outlined button (Gabung, Ke menu).
struct SecondaryButtonStyle: ButtonStyle {
    var height: CGFloat = 44
    var tint: Color = Theme.accent
    /// Menu footer labels wrap; everywhere else stays one line.
    var lines: Int = 1
    func makeBody(configuration: Configuration) -> some View {
        Styled(configuration: configuration, height: height, tint: tint, lines: lines)
    }

    private struct Styled: View {
        let configuration: Configuration
        let height: CGFloat
        let tint: Color
        let lines: Int
        @Environment(\.uiScale) private var s

        var body: some View {
            configuration.label
                .font(Theme.font(16 * s))
                .lineLimit(lines)
                .multilineTextAlignment(.center)
                .minimumScaleFactor(0.75)
                .foregroundStyle(tint)
                .padding(.horizontal, (lines > 1 ? 10 : 18) * s)
                .frame(height: height * s)
                .pressableClay(
                    RoundedRectangle(cornerRadius: 14 * s), fill: Theme.surface, pressed: configuration.isPressed,
                    border: tint == Theme.accent ? Theme.accent : nil
                )
                .tapSound(configuration.isPressed)
        }
    }
}

extension View {
    /// The wooden tap as a button goes down.
    func tapSound(_ pressed: Bool) -> some View {
        onChange(of: pressed) { _, down in if down { Sounds.shared.play(.tap) } }
    }
}

/// Round 44 pt (times `uiScale`) icon button with a light border (back, help).
struct CircleIconButton: View {
    let systemImage: String
    let label: LocalizedStringKey
    /// Draws a slash over the icon (a setting that is off).
    var struck = false
    let action: () -> Void
    @Environment(\.uiScale) private var s

    var body: some View {
        Button {
            Sounds.shared.play(.tap)
            action()
        } label: {
            Image(systemName: systemImage)
                .font(.system(size: 18 * s, weight: .bold))
                .foregroundStyle(struck ? Theme.muted : Theme.ink)
                .overlay {
                    if struck {
                        Capsule().fill(Theme.muted).frame(width: 2.5 * s, height: 26 * s).rotationEffect(.degrees(-45))
                    }
                }
                .frame(width: 44 * s, height: 44 * s)
                .clay(Circle(), size: .control)
        }
        .accessibilityLabel(Text(label))
    }
}

extension Color {
    /// A color that follows the system's light or dark appearance.
    init(light: UInt32, dark: UInt32) {
        func ui(_ hex: UInt32) -> UIColor {
            UIColor(red: CGFloat((hex >> 16) & 0xFF) / 255, green: CGFloat((hex >> 8) & 0xFF) / 255,
                    blue: CGFloat(hex & 0xFF) / 255, alpha: 1)
        }
        self.init(UIColor { $0.userInterfaceStyle == .dark ? ui(dark) : ui(light) })
    }
}
