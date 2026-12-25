import SwiftUI

private struct OtherApp: Identifiable {
    let name: String
    let icon: String
    let detail: LocalizedStringKey
    let url: String
    var id: String { name }
}

/// An app not on the App Store yet opens its website: swap in the store link when its listing is live.
private let otherApps = [
    OtherApp(name: "Coba Lagi", icon: "AppCobaLagi", detail: "Learn to code through play", url: "https://apps.apple.com/app/id6823508005"),
    OtherApp(name: "Bedug", icon: "AppBedug", detail: "Prayer times, Quran and dhikr", url: "https://apps.apple.com/app/id6824662589"),
    OtherApp(name: "Bilah Aksara", icon: "AppBilahAksara", detail: "Open-world action adventure", url: "https://bilahaksara.ardeman.com/"),
]

/// The owner's other apps, last in the menu's play column. Each row opens its store page or website. Same as Android.
struct MoreAppsCard: View {
    @Environment(\.uiScale) private var s
    @Environment(\.openURL) private var openURL

    var body: some View {
        VStack(alignment: .leading, spacing: 4 * s) {
            Text("More apps from Ardeman")
                .font(Theme.font(13 * s, .medium)).foregroundStyle(Theme.muted)
                .padding(.horizontal, 18 * s)
            ForEach(otherApps) { app in
                Button {
                    if let url = URL(string: app.url) { openURL(url) }
                } label: { row(app) }
                    .buttonStyle(MoreAppsRowStyle())
            }
        }
        .padding(.vertical, 12 * s)
        .frame(maxWidth: .infinity, alignment: .leading)
        .clay(RoundedRectangle(cornerRadius: 20 * s))
    }

    private func row(_ app: OtherApp) -> some View {
        HStack(spacing: 12 * s) {
            Image(app.icon)
                .resizable()
                .frame(width: 44 * s, height: 44 * s)
                .clipShape(RoundedRectangle(cornerRadius: 10 * s, style: .continuous))
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2 * s) {
                Text(verbatim: app.name).font(Theme.font(16 * s, .bold)).foregroundStyle(Theme.ink)
                Text(app.detail).font(Theme.font(13 * s, .regular)).foregroundStyle(Theme.muted)
            }
            Spacer(minLength: 0)
            Image(systemName: "chevron.right")
                .font(.system(size: 13 * s, weight: .bold))
                .foregroundStyle(Theme.accent)
                .accessibilityHidden(true)
        }
        .padding(.horizontal, 18 * s)
        .padding(.vertical, 6 * s)
        .contentShape(Rectangle())
    }
}

private struct MoreAppsRowStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .opacity(configuration.isPressed ? 0.6 : 1)
            .tapSound(configuration.isPressed)
    }
}
