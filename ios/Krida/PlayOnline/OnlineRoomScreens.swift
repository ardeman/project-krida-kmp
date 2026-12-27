import Shared
import SwiftUI

// Online "Create room" and "Join a room" from the public-rooms mockup
// (`docs/mockups/public-rooms.md`). Same as Android's `OnlineRoomScreens.kt`.

/// Room setup (players and rules) on the left, Private / Public and Create on the right.
struct CreateOnlineRoomView<Options: View>: View {
    let game: String
    let onBack: () -> Void
    let onCreate: (_ publicRoom: Bool, _ seats: Int, _ ranked: Bool) -> Void
    @ViewBuilder let options: Options

    @State private var publicRoom = false
    @State private var ranked = false
    @State private var seats: Int
    @Environment(\.uiScale) private var s

    init(game: String, onBack: @escaping () -> Void,
         onCreate: @escaping (_ publicRoom: Bool, _ seats: Int, _ ranked: Bool) -> Void,
         @ViewBuilder options: () -> Options) {
        self.game = game
        self.onBack = onBack
        self.onCreate = onCreate
        self.options = options()
        _seats = State(initialValue: defaultSeats(game))
    }

    var body: some View {
        NearbyFrame(title: gameTitle(game), subtitle: placeLine(true), online: true, backLabel: "Back", onBack: onBack) {
            ScrollView {
                VStack(alignment: .leading, spacing: 10 * s) {
                    RoomHeading(text: "Room setup")
                    RoomPlayerCount(game: game, seats: $seats)
                    options
                }
                .padding(18 * s)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .nearbyCard(s)
            VStack(alignment: .leading, spacing: 12 * s) {
                RoomHeading(text: "Create room")
                RoomDetail(text: "Who can join?")
                Segmented(options: [(false, "Private", nil), (true, "Public", nil)],
                          selection: $publicRoom, label: "Who can join?")
                RoomDetail(text: publicRoom
                    ? "Matchmaking can find your room."
                    : "Only players with your code or QR can join.")
                RoomDetail(text: "Friends can still use its code or QR.")
                if Account.shared.user != nil {
                    Segmented(options: [(false, "Casual", nil), (true, "Ranked", nil)],
                              selection: $ranked, label: "Ranked")
                    RoomDetail(text: ranked
                        ? "People only. Your rating changes after the game."
                        : "No rating. A computer can fill an empty seat.")
                } else {
                    RoomDetail(text: "Sign in to play ranked")
                }
                Spacer(minLength: 0)
                Button { onCreate(publicRoom, seats, ranked && Account.shared.user != nil) } label: {
                    Text("Create room").frame(maxWidth: .infinity)
                }
                .buttonStyle(PrimaryButtonStyle())
            }
            .padding(18 * s)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .nearbyCard(s)
        }
    }
}

/// Searching (public rooms, then matchmaking) on the left, a code or QR on the right.
struct JoinOnlineRoomView: View {
    let game: String
    @Binding var code: String
    let error: LocalizedStringKey?
    let onScan: () -> Void
    let onJoin: () -> Void
    let onSearch: (_ ranked: Bool) -> Void
    let onBack: () -> Void

    @State private var ranked = false
    @Environment(\.uiScale) private var s

    init(game: String, code: Binding<String>, error: LocalizedStringKey?, onScan: @escaping () -> Void,
         onJoin: @escaping () -> Void, onSearch: @escaping (_ ranked: Bool) -> Void, onBack: @escaping () -> Void) {
        self.game = game
        _code = code
        self.error = error
        self.onScan = onScan
        self.onJoin = onJoin
        self.onSearch = onSearch
        self.onBack = onBack
    }

    private var valid: Bool { RoomCode.shared.isValidOnline(code: code) }

    var body: some View {
        NearbyFrame(title: gameTitle(game), subtitle: placeLine(true), online: true, backLabel: "Back", onBack: onBack) {
            VStack(alignment: .leading, spacing: 12 * s) {
                RoomHeading(text: "Find a room")
                RoomDetail(text: "Join a public room of any size (its host's rules) or find other players (standard rules).")
                RoomDetail(text: "After 20 seconds, agree to play with the players found or add computers.")
                if Account.shared.user != nil {
                    Segmented(options: [(false, "Casual", nil), (true, "Ranked", nil)],
                              selection: $ranked, label: "Ranked")
                    RoomDetail(text: ranked
                        ? "People only. Your rating changes after the game."
                        : "No rating. A computer can fill an empty seat.")
                } else {
                    RoomDetail(text: "Sign in to play ranked")
                }
                Spacer(minLength: 0)
                Button { onSearch(ranked && Account.shared.user != nil) } label: {
                    Text("Find a match").frame(maxWidth: .infinity)
                }
                .buttonStyle(PrimaryButtonStyle())
            }
            .padding(18 * s)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .nearbyCard(s)
            VStack(alignment: .leading, spacing: 8 * s) {
                RoomHeading(text: "Have a room code?")
                RoomDetail(text: "Join a public or private room directly.")
                CodeBoxes(code: $code, length: Int(Krida.shared.ONLINE_ROOM_CODE_LENGTH),
                          valid: valid, onSubmit: onJoin, compact: true)
                    .frame(maxWidth: .infinity)
                if let error {
                    Text(error).font(Theme.font(12 * s, .bold)).foregroundStyle(Theme.error).lineLimit(2)
                }
                Spacer(minLength: 0)
                Button(action: onScan) {
                    Label("Scan the QR", systemImage: "qrcode.viewfinder").frame(maxWidth: .infinity)
                }
                .buttonStyle(SecondaryButtonStyle(tint: Theme.muted))
                Button(action: onJoin) {
                    Text("Join a room").frame(maxWidth: .infinity)
                }
                .buttonStyle(PrimaryButtonStyle())
                .opacity(valid ? 1 : 0.5)
                .disabled(!valid)
            }
            .padding(18 * s)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .nearbyCard(s)
            .id(codeCardId)
        }
    }
}

/// Total seats: 2–4 for ular tangga and ludo, always two for congklak.
private struct RoomPlayerCount: View {
    let game: String
    @Binding var seats: Int
    @Environment(\.uiScale) private var s

    var body: some View {
        if let big = bigTable(game) {
            RoomDetail(text: "Players")
            Segmented(
                options: big.map { ($0, LocalizedStringKey("\($0)"), nil) },
                selection: $seats,
                label: "Players"
            )
        } else if fourSeatGame(game) {
            RoomDetail(text: "Players")
            Segmented(options: (2...4).map { ($0, LocalizedStringKey("\($0)"), nil) },
                      selection: $seats, label: "Players")
        } else {
            RoomDetail(text: "2 players · you and an opponent")
        }
    }
}

func werewolfGame(_ game: String) -> Bool {
    game == WerewolfGame.shared.id
}

/// Seat counts of the games that go past four players, or nil for the others.
func bigTable(_ game: String) -> ClosedRange<Int>? {
    if werewolfGame(game) { return WerewolfSettings.minPlayers...WerewolfSettings.maxPlayers }
    if game == PenyusupSettings.gameId { return PenyusupSettings.minPlayers...PenyusupSettings.maxPlayers }
    if game == KataSettings.gameId { return KataSettings.minPlayers...KataSettings.maxPlayers }
    if game == UrutSettings.gameId { return UrutSettings.minPlayers...UrutSettings.maxPlayers }
    return nil
}

private func defaultSeats(_ game: String) -> Int {
    if werewolfGame(game) { return WerewolfSettings.target }
    if game == PenyusupSettings.gameId { return PenyusupSettings.defaultPlayers }
    if game == KataSettings.gameId { return KataSettings.defaultPlayers }
    if game == UrutSettings.gameId { return UrutSettings.defaultPlayers }
    return fourSeatGame(game) ? 4 : 2
}

/// Seats a search waits for; the relay's `USUAL_SEATS`. It also joins public rooms of any size.
func usualSeats(_ game: String) -> Int {
    werewolfGame(game) ? WerewolfSettings.maxPlayers : defaultSeats(game)
}

/// Fewest humans allowed to start without filling empty seats with computers.
func minHumansOnly(_ game: String) -> Int {
    bigTable(game)?.lowerBound ?? 2
}

private struct RoomHeading: View {
    let text: LocalizedStringKey
    @Environment(\.uiScale) private var s
    var body: some View { Text(text).font(Theme.font(20 * s, .black)) }
}

private struct RoomDetail: View {
    let text: LocalizedStringKey
    @Environment(\.uiScale) private var s
    var body: some View {
        Text(text).font(Theme.font(14 * s, .bold)).foregroundStyle(Theme.muted)
            .fixedSize(horizontal: false, vertical: true)
    }
}

/// Games a room can seat 2–4 players in; the rest are two-player unless `bigTable`. Same as Android.
func fourSeatGame(_ game: String) -> Bool {
    game == UlarTanggaGame.shared.id || game == LudoGame.shared.id || game == GapleGame.shared.id || game == BalokGame.shared.id
}
