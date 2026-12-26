import Shared
import SwiftUI

/// Icons shipped with the app, by the icon file name in the list. Others are downloaded.
private let bundledIcons = [
    "coba-lagi.png": "AppCobaLagi",
    "bedug.png": "AppBedug",
    "bilah-aksara.png": "AppBilahAksara",
    "catat-saja.png": "AppCatatSaja",
]

/// The shared app list: the last good copy on disk, else the bundled one; refreshed once a day.
@MainActor
private final class MoreAppsStore: ObservableObject {
    static let shared = MoreAppsStore()

    private static let listKey = "moreAppsList"
    private static let timeKey = "moreAppsFetchedAt"
    private static let maxListBytes = 100_000

    @Published private(set) var raw = UserDefaults.standard.string(forKey: listKey) ?? MoreApps.shared.BUNDLED
    private var tried = false

    func list(indonesian: Bool) -> MoreAppsList {
        MoreApps.shared.parse(raw: raw, android: false, indonesian: indonesian)
    }

    /// Nil hides the row: an app whose icon could not be downloaded waits for the next refresh.
    func icon(_ app: OtherApp) -> Image? {
        if let name = bundledIcons[app.iconFile] { return Image(name) }
        guard let file = Self.iconURL(app), let image = UIImage(contentsOfFile: file.path) else { return nil }
        return Image(uiImage: image)
    }

    /// At most one try per launch. A failure keeps the current list.
    func refresh() async {
        guard !tried else { return }
        let defaults = UserDefaults.standard
        let now = Date().timeIntervalSince1970
        let age = now - defaults.double(forKey: Self.timeKey)
        guard age < 0 || age >= Double(MoreApps.shared.REFRESH_MS) / 1000 else { return }
        tried = true
        guard let data = await Self.get(MoreApps.shared.URL, max: Self.maxListBytes),
              let text = String(data: data, encoding: .utf8) else { return }
        let apps = MoreApps.shared.parse(raw: text, android: false, indonesian: false).apps
        guard !apps.isEmpty else { return }
        for app in apps where bundledIcons[app.iconFile] == nil {
            guard let file = Self.iconURL(app), !FileManager.default.fileExists(atPath: file.path),
                  let icon = await Self.get(app.icon, max: Int(MoreApps.shared.MAX_ICON_BYTES)),
                  UIImage(data: icon) != nil else { continue }
            try? FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
            try? icon.write(to: file, options: .atomic)
        }
        defaults.set(text, forKey: Self.listKey)
        defaults.set(now, forKey: Self.timeKey)
        raw = text
    }

    private static func iconURL(_ app: OtherApp) -> URL? {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first?
            .appendingPathComponent("more-apps").appendingPathComponent(app.iconFile)
    }

    private static func get(_ address: String, max: Int) async -> Data? {
        guard let url = URL(string: address) else { return nil }
        let request = URLRequest(url: url, timeoutInterval: 15)
        guard let (data, response) = try? await URLSession.shared.data(for: request),
              (response as? HTTPURLResponse)?.statusCode == 200, data.count <= max else { return nil }
        return data
    }
}

/// The owner's other apps, last in the menu's play column. Each row opens its store page or website. Same as Android.
struct MoreAppsCard: View {
    @Environment(\.uiScale) private var s
    @Environment(\.openURL) private var openURL
    @ObservedObject private var store = MoreAppsStore.shared
    @ObservedObject private var language = Language.shared

    @State private var picked: String?

    var body: some View {
        let list = store.list(indonesian: language.code == .id)
        // The picked category can be gone after a refresh.
        let category = list.categories.contains { $0.id == picked } ? picked : nil
        VStack(alignment: .leading, spacing: 4 * s) {
            Text("More apps from Ardeman")
                .font(Theme.font(13 * s, .medium)).foregroundStyle(Theme.muted)
                .padding(.horizontal, 18 * s)
            if !list.categories.isEmpty { filter(list.categories, category) }
            if list.apps.count > Int(MoreApps.shared.SCROLL_AFTER) {
                // A fixed height keeps the card still while filtering; the half row shows there is more.
                ScrollView { rows(list.apps, category) }
                    .frame(height: 208 * s)
                    .id(category)
            } else {
                rows(list.apps, category)
            }
        }
        .padding(.vertical, 12 * s)
        .frame(maxWidth: .infinity, alignment: .leading)
        .clay(RoundedRectangle(cornerRadius: 20 * s))
        // Not tied to the card: leaving the menu must not cut a refresh short.
        .onAppear { Task { await store.refresh() } }
    }

    private func rows(_ apps: [OtherApp], _ category: String?) -> some View {
        VStack(alignment: .leading, spacing: 4 * s) {
            ForEach(apps.filter { category == nil || $0.category == category }, id: \.id) { app in
                if let icon = store.icon(app) {
                    Button {
                        if let url = URL(string: app.link) { openURL(url) }
                    } label: { row(app, icon) }
                        .buttonStyle(MoreAppsRowStyle())
                }
            }
        }
    }

    /// Same chips as the shop's filter.
    private func filter(_ categories: [AppCategory], _ current: String?) -> some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6 * s) {
                chip(Text("All"), nil, current)
                ForEach(categories, id: \.id) { chip(Text(verbatim: $0.name), $0.id, current) }
            }
            .padding(.horizontal, 18 * s)
            .padding(.vertical, 4 * s)
        }
    }

    private func chip(_ label: Text, _ id: String?, _ current: String?) -> some View {
        Button { picked = id } label: {
            label
                .font(Theme.font(12 * s, .heavy))
                .foregroundStyle(current == id ? Theme.ink : Theme.muted)
                .padding(.horizontal, 10 * s)
                .padding(.vertical, 6 * s)
                .clayChip(RoundedRectangle(cornerRadius: 16 * s), on: current == id)
        }
        .buttonStyle(MoreAppsRowStyle())
        .accessibilityAddTraits(current == id ? .isSelected : [])
    }

    /// Where the app stands on this platform: released, in a closed test, on the web…
    private func statusTag(_ text: String) -> some View {
        Text(verbatim: text)
            .font(Theme.font(11 * s, .medium)).foregroundStyle(Theme.muted)
            .lineLimit(1)
            .padding(.horizontal, 7 * s).padding(.vertical, 2 * s)
            .background(Theme.chip, in: RoundedRectangle(cornerRadius: 8 * s))
    }

    private func row(_ app: OtherApp, _ icon: Image) -> some View {
        HStack(spacing: 12 * s) {
            icon
                .resizable()
                .frame(width: 44 * s, height: 44 * s)
                .clipShape(RoundedRectangle(cornerRadius: 10 * s, style: .continuous))
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2 * s) {
                HStack(spacing: 8 * s) {
                    Text(verbatim: app.name).font(Theme.font(16 * s, .bold)).foregroundStyle(Theme.ink)
                    if !app.status.isEmpty { statusTag(app.status) }
                }
                Text(verbatim: app.detail).font(Theme.font(13 * s, .regular)).foregroundStyle(Theme.muted)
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
