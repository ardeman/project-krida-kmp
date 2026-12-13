import SwiftUI

/// Claymorphism, the same recipe as the website (`web/src/styles/global.css`) and Android's
/// `Clay.kt`: a cream slab with a warm rim, a light glow above-left, a soft shade below-right,
/// and an inner highlight and shade so it reads as a puffy lump. `.card` is the web's size;
/// small controls use less. SwiftUI's shadow radius is about half a CSS blur.
enum Clay {
    /// Cards, dialogs, panels.
    case card
    /// Buttons, pills, seats, chips.
    case control
    /// A small seat tile on a busy board.
    case tile

    var drop: CGFloat { switch self { case .card: 1; case .control: 0.45; case .tile: 0.3 } }
    var glow: CGFloat { switch self { case .card: 1; case .control: 0.5; case .tile: 0.35 } }
    var blur: CGFloat { switch self { case .card: 1; case .control: 0.55; case .tile: 0.4 } }

    /// Room a scroll view needs around clay content so it doesn't clip the shadows
    /// (unscaled points): a card's shade reaches about 19 below, a chip's about 8.
    static let cardRoom: CGFloat = 20
    static let chipRoom: CGFloat = 10

    static let soft = Color(light: 0xFFF7EC, 0.85, dark: 0x5A4030, 0.55)
    static let drop = Color(light: 0x5A3012, 0.22, dark: 0x000000, 0.55)
    static let insetHi = Color(light: 0xFFFFFF, 0.75, dark: 0xFFD6AA, 0.08)
    static let insetLo = Color(light: 0x8F552A, 0.18, dark: 0x000000, 0.45)
    /// The rim: light at the top-left, warm brown at the bottom-right.
    static let rim = LinearGradient(
        colors: [Color(light: 0xFFFCF6, 0.95, dark: 0xFFD6AA, 0.2), Color(light: 0x8F552A, 0.38, dark: 0x000000, 0.55)],
        startPoint: .topLeading, endPoint: .bottomTrailing
    )
    static let accentRim = LinearGradient(
        colors: [.white.opacity(0.25), .black.opacity(0.2)], startPoint: .topLeading, endPoint: .bottomTrailing
    )
}

private struct ClayModifier<S: InsettableShape>: ViewModifier {
    let shape: S
    let fill: Color
    let size: Clay
    let border: Color?
    let borderWidth: CGFloat
    @Environment(\.uiScale) private var s

    func body(content: Content) -> some View {
        let strong = fill == Theme.accent
        let hi = strong ? Color.white.opacity(0.35) : Clay.insetHi
        let lo = strong ? Color.black.opacity(0.25) : Clay.insetLo
        content
            .background {
                ZStack {
                    shape.fill(fill)
                        .shadow(color: Clay.drop, radius: 9 * size.blur * s, x: 7 * size.drop * s, y: 10 * size.drop * s)
                    shape.fill(fill)
                        .shadow(color: Clay.soft, radius: 7 * size.blur * s, x: -5 * size.glow * s, y: -5 * size.glow * s)
                    shape.fill(
                        fill
                            .shadow(.inner(color: hi, radius: 1.5 * s, x: 2 * s, y: 2 * s))
                            .shadow(.inner(color: lo, radius: max(4 * size.blur, 2) * s, x: -3 * s, y: -4 * s))
                    )
                }
            }
            .overlay {
                if let border {
                    shape.strokeBorder(border, lineWidth: borderWidth)
                } else {
                    shape.strokeBorder(strong ? Clay.accentRim : Clay.rim, lineWidth: 1.5)
                }
            }
    }
}

private struct ClayInsetModifier<S: InsettableShape>: ViewModifier {
    let shape: S
    let fill: Color
    let deep: Bool
    @Environment(\.uiScale) private var s

    func body(content: Content) -> some View {
        content.background(
            shape.fill(
                fill
                    .shadow(.inner(color: Clay.insetLo, radius: (deep ? 3 : 2.5) * s, x: (deep ? 3 : 2) * s, y: (deep ? 3 : 2) * s))
                    .shadow(.inner(color: Clay.insetHi, radius: 1.5 * s, x: -1 * s, y: -1 * s))
            )
        )
    }
}

extension View {
    /// A raised clay slab behind this view. `border` replaces the rim (a live seat in its
    /// colour, a chosen option in accent).
    func clay<S: InsettableShape>(_ shape: S, fill: Color = Theme.surface, size: Clay = .card, border: Color? = nil, borderWidth: CGFloat = 1.5) -> some View {
        modifier(ClayModifier(shape: shape, fill: fill, size: size, border: border, borderWidth: borderWidth))
    }

    /// Pressed into the clay: a track behind a segmented picker, a pressed button, an input well.
    func clayInset<S: InsettableShape>(_ shape: S, fill: Color = Theme.track, deep: Bool = false) -> some View {
        modifier(ClayInsetModifier(shape: shape, fill: fill, deep: deep))
    }

    /// A button face: raised clay, pressed in while held.
    @ViewBuilder
    func pressableClay<S: InsettableShape>(_ shape: S, fill: Color, pressed: Bool, border: Color? = nil) -> some View {
        if pressed {
            clayInset(shape, fill: fill, deep: true)
                .overlay { if let border { shape.strokeBorder(border, lineWidth: 1.5) } }
        } else {
            clay(shape, fill: fill, size: .control, border: border)
        }
    }

    /// A toggle chip: raised when off, pressed in with an accent edge when `on`.
    @ViewBuilder
    func clayChip<S: InsettableShape>(_ shape: S, on: Bool) -> some View {
        if on {
            clayInset(shape, fill: Theme.chip).overlay(shape.strokeBorder(Theme.accent, lineWidth: 1.5))
        } else {
            clay(shape, size: .tile)
        }
    }
}

extension Color {
    /// A see-through color that follows the system's light or dark appearance.
    init(light: UInt32, _ lightAlpha: CGFloat, dark: UInt32, _ darkAlpha: CGFloat) {
        func ui(_ hex: UInt32, _ alpha: CGFloat) -> UIColor {
            UIColor(red: CGFloat((hex >> 16) & 0xFF) / 255, green: CGFloat((hex >> 8) & 0xFF) / 255,
                    blue: CGFloat(hex & 0xFF) / 255, alpha: alpha)
        }
        self.init(UIColor { $0.userInterfaceStyle == .dark ? ui(dark, darkAlpha) : ui(light, lightAlpha) })
    }
}
