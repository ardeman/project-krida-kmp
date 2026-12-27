import Shared
import SwiftUI

private enum AvatarTab: CaseIterable {
    case emoji, background

    var title: LocalizedStringKey {
        switch self {
        case .emoji: "Emoji"
        case .background: "Background"
        }
    }
}

/// Edit profile: name field on the left, emoji and background picker on the right
/// (docs/mockups/profile.md). Same as Android (`account/AccountEdit.kt`).
struct AccountEdit: View {
    let user: Account.User
    let onDone: () -> Void
    let onOpenPlus: () -> Void
    @ObservedObject private var account = Account.shared
    @ObservedObject private var plus = PlusStore.shared
    @Environment(\.uiScale) private var s
    @Environment(\.tallWindow) private var tall

    @State private var name: String
    @State private var emoji: Avatar.Emoji
    @State private var useGoogle: Bool
    @State private var tab: AvatarTab = .emoji
    @State private var theme: Avatar.Theme
    private let initial: Avatar.Emoji

    init(user: Account.User, onDone: @escaping () -> Void, onOpenPlus: @escaping () -> Void) {
        self.user = user
        self.onDone = onDone
        self.onOpenPlus = onOpenPlus
        let shown = Avatar.shared.resolve(avatar: user.avatar, accountId: user.id, picture: user.picture)
        initial = (shown as? Avatar.ResolvedPicture)?.emoji ?? Avatar.shared.defaultMix(accountId: user.id).emoji
        _name = State(initialValue: user.name)
        _emoji = State(initialValue: initial)
        _theme = State(initialValue: Avatar.ThemeCompanion.shared.of(emoji: initial.emoji))
        _useGoogle = State(initialValue: Avatar.shared.isGooglePictureUrl(value: user.avatar))
    }

    private var hadGoogle: Bool { Avatar.shared.isGooglePictureUrl(value: user.avatar) }

    /// Only a new pick is sent, so a shape from an older app stays one until then.
    private var newAvatar: String? {
        if useGoogle && google { return hadGoogle ? nil : Avatar.shared.GOOGLE }
        return hadGoogle || emoji.emoji != initial.emoji || emoji.background != initial.background ? emoji.encode() : nil
    }

    private func pick(_ choice: Avatar.Emoji) {
        emoji = choice
        useGoogle = false
        account.profileError = nil
    }

    private var google: Bool {
        user.provider == "google" && Avatar.shared.isGooglePictureUrl(value: user.picture)
    }

    private var canSave: Bool { !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && !account.savingProfile }

    var body: some View {
        // Portrait stacks the cards: name on top, the avatar picker taking the rest.
        let layout = tall ? AnyLayout(VStackLayout(spacing: 14 * s)) : AnyLayout(HStackLayout(spacing: 14 * s))
        layout {
            editCard
            pickerCard
        }
        // Keep both cards inside the stage when the island narrows the width.
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .clipped()
    }

    private var editCard: some View {
        VStack(spacing: 8 * s) {
            if useGoogle, let picture = user.picture, google {
                AvatarBadge(avatar: picture, accountId: user.id, picture: picture, size: 64)
            } else {
                AvatarBadge(avatar: shown(emoji.emoji).encode(), accountId: user.id, size: 64)
            }
            nameField
            Text("Friends and players in your rooms see this.")
                .font(Theme.font(13 * s, .bold))
                .foregroundStyle(Theme.muted)
                .multilineTextAlignment(.center)
            if let message = profileErrorText {
                Text(message).font(Theme.font(13 * s, .bold)).foregroundStyle(Theme.error)
                    .multilineTextAlignment(.center)
            }
            HStack(spacing: 10 * s) {
                Button(action: onDone) { Text("Cancel").frame(minWidth: 130 * s) }
                    .buttonStyle(SecondaryButtonStyle(tint: Theme.muted))
                    .disabled(account.savingProfile)
                Button {
                    Task {
                        if await account.saveProfile(name: name.trimmingCharacters(in: .whitespacesAndNewlines), avatar: newAvatar) {
                            onDone()
                        }
                    }
                } label: {
                    Text("Save").frame(minWidth: 130 * s)
                }
                .buttonStyle(PrimaryButtonStyle())
                .disabled(!canSave)
            }
            .padding(.top, 4 * s)
        }
        .padding(.horizontal, 20 * s)
        .padding(.vertical, 16 * s)
        .frame(maxWidth: .infinity, maxHeight: tall ? nil : .infinity)
        .nearbyCard(s)
    }

    private var nameField: some View {
        let clipped = String(name.prefix(24))
        return HStack {
            TextField("", text: Binding(
                get: { clipped },
                set: { name = String($0.prefix(24)); account.profileError = nil }
            ))
            .font(Theme.font(16 * s, .bold))
            .tint(Theme.accent)
            Text("\(clipped.count)/24")
                .font(Theme.font(13 * s, .bold))
                .foregroundStyle(Theme.muted)
        }
        .padding(.horizontal, 14 * s)
        .frame(height: 44 * s)
        .background(Theme.chip, in: RoundedRectangle(cornerRadius: 12 * s))
        .overlay(RoundedRectangle(cornerRadius: 12 * s).stroke(Theme.accent, lineWidth: 2))
    }

    private var profileErrorText: LocalizedStringKey? {
        switch account.profileError {
        case .badName: "Enter a name of at most 24 characters."
        case .badAvatar: "That avatar couldn't be saved. Try another."
        case .failed: "That didn't work. Check your connection and try again."
        case nil: nil
        }
    }

    private var pickerCard: some View {
        VStack(alignment: .leading, spacing: 10 * s) {
            Text("Avatar").font(Theme.font(20 * s, .black))
            HStack(spacing: 8 * s) {
                ForEach(AvatarTab.allCases, id: \.self) { t in
                    let on = t == tab
                    Button {
                        Sounds.shared.play(.tap)
                        tab = t
                    } label: {
                        Text(t.title)
                            .font(Theme.font(15 * s, .bold))
                            .foregroundStyle(on ? Color.white : Theme.muted)
                            .frame(maxWidth: .infinity)
                            .frame(height: 40 * s)
                            .background(on ? Theme.accent : Theme.chip, in: Capsule())
                            .overlay(Capsule().stroke(on ? Theme.accent : Theme.line, lineWidth: 1.5))
                    }
                    .buttonStyle(.plain)
                }
            }
            ScrollView {
                switch tab {
                case .emoji: emojiChoices
                case .background:
                    colourGrid(selected: Int(emoji.background)) { i in
                        pick(Avatar.Emoji(emoji: emoji.emoji, background: Int32(i), animated: emoji.animated))
                    }
                }
            }
            .frame(maxHeight: .infinity)
            if google, let picture = user.picture {
                Button {
                    Sounds.shared.play(.tap)
                    useGoogle = true
                    account.profileError = nil
                } label: {
                    HStack(spacing: 10 * s) {
                        AvatarBadge(avatar: picture, size: 28)
                        Text("Use my Google picture")
                            .font(Theme.font(15 * s, .bold))
                            .foregroundStyle(Theme.muted)
                            .lineLimit(1)
                        Spacer(minLength: 0)
                    }
                    .padding(.horizontal, 12 * s)
                    .frame(height: 44 * s)
                    .background(Theme.surface, in: RoundedRectangle(cornerRadius: 14 * s))
                    .overlay(RoundedRectangle(cornerRadius: 14 * s).stroke(useGoogle ? Theme.accent : Theme.line, lineWidth: 1.5))
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 20 * s)
        .padding(.vertical, 16 * s)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .nearbyCard(s)
    }

    /// `index` on the picked background, moving as this account's avatar does.
    private func shown(_ index: Int32) -> Avatar.Emoji {
        Avatar.Emoji(emoji: index, background: emoji.background, animated: plus.benefits)
    }

    private var emojiChoices: some View {
        VStack(alignment: .leading, spacing: 10 * s) {
            if !plus.benefits {
                // Every avatar moves with Plus; a tap opens the Plus card.
                Button {
                    Sounds.shared.play(.tap)
                    onOpenPlus()
                } label: {
                    Text("Your avatar moves with Krida Plus. See Plus")
                        .font(Theme.font(13 * s, .bold))
                        .foregroundStyle(Theme.accent)
                        .multilineTextAlignment(.leading)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.vertical, 8 * s)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
            themeRow
            emojiGrid
        }
    }

    /// The emoji themes; one shows at a time.
    private var themeRow: some View {
        ScrollViewReader { proxy in
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6 * s) {
                    ForEach(Avatar.Theme.entries, id: \.name) { t in
                        let on = t == theme
                        Button {
                            Sounds.shared.play(.tap)
                            theme = t
                        } label: {
                            Text(title(t))
                                .font(Theme.font(13 * s, .heavy))
                                .foregroundStyle(on ? Theme.ink : Theme.muted)
                                .padding(.horizontal, 12 * s)
                                .padding(.vertical, 8 * s)
                                .clayChip(Capsule(), on: on)
                        }
                        .buttonStyle(.plain)
                        .accessibilityAddTraits(on ? .isSelected : [])
                        .id(t.name)
                    }
                }
                .padding(.vertical, Clay.chipRoom * s)
            }
            .clipped()
            .padding(.vertical, -Clay.chipRoom * s)
            .onAppear { proxy.scrollTo(theme.name) }
            .onChange(of: theme.name) { _, name in withAnimation { proxy.scrollTo(name) } }
        }
    }

    private func title(_ theme: Avatar.Theme) -> LocalizedStringKey {
        switch theme {
        case .faces: "Faces"
        case .gestures: "Gestures"
        case .animals: "Animals"
        case .nature: "Nature"
        case .food: "Food"
        case .play: "Activities"
        case .travel: "Travel"
        case .things: "Things"
        default: "Symbols"
        }
    }

    /// Six across so a half-width card on a narrow landscape phone does not clip.
    /// Badge sizes are unscaled; `AvatarBadge` applies `uiScale`.
    private var emojiGrid: some View {
        avatarChoiceGrid(count: theme.emoji.count, columns: 6) { place in
            let choice = shown(theme.emoji[place].int32Value)
            let selected = !useGoogle && choice.emoji == emoji.emoji
            Button {
                Sounds.shared.play(.tap)
                pick(choice)
            } label: {
                AvatarBadge(avatar: choice.encode(), size: selected ? 34 : 40, ring: selected)
                    .frame(maxWidth: .infinity)
                    .frame(height: 44 * s)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text(verbatim: character(choice)))
            .accessibilityAddTraits(selected ? .isSelected : [])
        }
    }

    private func character(_ choice: Avatar.Emoji) -> String {
        UInt32(Avatar.shared.EMOJI[Int(choice.emoji)], radix: 16).flatMap(Unicode.Scalar.init).map { String(Character($0)) } ?? ""
    }

    private func colourGrid(selected: Int, onPick: @escaping (Int) -> Void) -> some View {
        avatarChoiceGrid(count: Int(Avatar.shared.COLOUR_COUNT), columns: 7) { i in
            let on = i == selected
            let argb = Avatar.shared.COLOURS.get(index: Int32(i))
            let side = (on ? 34 : 40) * s
            Button {
                Sounds.shared.play(.tap)
                onPick(i)
            } label: {
                Circle()
                    .fill(avatarColor(argb))
                    .frame(width: side, height: side)
                    .overlay(Circle().stroke(Theme.line, lineWidth: 1.5))
                    .overlay { if on { Circle().stroke(Theme.accent, lineWidth: 3 * s) } }
                    .frame(maxWidth: .infinity)
                    .frame(height: 44 * s)
            }
            .buttonStyle(.plain)
        }
    }

    private func avatarChoiceGrid<Cell: View>(
        count: Int,
        columns: Int,
        @ViewBuilder cell: @escaping (_ index: Int) -> Cell
    ) -> some View {
        let rows = stride(from: 0, to: count, by: columns).map { Array($0..<min($0 + columns, count)) }
        return VStack(spacing: 8 * s) {
            ForEach(rows, id: \.first!) { row in
                HStack(spacing: 0) {
                    ForEach(row, id: \.self) { index in
                        cell(index)
                    }
                    ForEach(0..<(columns - row.count), id: \.self) { _ in
                        Color.clear.frame(maxWidth: .infinity).frame(height: 44 * s)
                    }
                }
            }
        }
        .frame(maxWidth: .infinity)
    }
}
