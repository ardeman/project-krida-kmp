import SwiftUI
import Shared

/// Menu: congklak pass-and-play or vs computer on this device, or a nearby room over BLE (host or join),
/// iOS and Android alike. Then the lobby, then the board.
struct ContentView: View {
    @Binding var roomCode: String
    @State private var passAndPlay: CongklakTable?
    @State private var ularTable: UlarTanggaTable?
    @State private var ludoTable: LudoTable?
    @State private var perangKapalTable: PerangKapalTable?
    @State private var gapleTable: GapleTable?
    @State private var werewolfTable: WerewolfTable?
    @State private var penyusupTable: PenyusupTable?
    @State private var kataTable: KataTable?
    @State private var urutTable: UrutTable?
    @State private var balokTable: BalokTable?
    /// The game on the left card; the play card follows it.
    @State private var game: MenuGame = .congklak
    /// Ular tangga's seat tiles for a game on this phone, as `LocalSeats.encode` text.
    @AppStorage(UlarTanggaSettings.seatsKey) private var ularSeatsText = ""
    /// Ludo's seat tiles for a game on this phone, as `LocalSeats.encode` text.
    @AppStorage(LudoSettings.seatsKey) private var ludoSeatsText = ""
    /// Congklak's seats: the first is always a person, the second a person or the computer.
    @AppStorage(CongklakSettings.seatsKey) private var congklakSeatsText = ""
    /// Perang kapal's seats: the first is always a person, the second the computer or a person.
    @AppStorage(PerangKapalSettings.seatsKey) private var kapalSeatsText = ""
    /// Gaple's seat tiles on this phone (a person, then a person, computer or empty), as `LocalSeats.encode` text.
    @AppStorage(GapleSettings.seatsKey) private var gapleSeatsText = ""
    /// Balok's seat tiles on this phone, and the computer's level (0 easy, 1 medium, 2 hard).
    @AppStorage(BalokSettings.seatsKey) private var balokSeatsText = ""
    @AppStorage("balok.level") private var balokLevel = 1
    /// Penyusup: table size in a room.
    @AppStorage(PenyusupSettings.seatsKey) private var penyusupTarget = PenyusupSettings.defaultPlayers
    @AppStorage(UrutSettings.seatsKey) private var urutSeatsText = ""
    @AppStorage(UrutSettings.roomKey) private var urutTarget = UrutSettings.defaultPlayers
    @AppStorage(KataSettings.seatsKey) private var kataTarget = KataSettings.defaultPlayers
    /// Kata berantai's seat tiles on this phone.
    @AppStorage(KataSettings.tilesKey) private var kataSeatsText = ""
    @AppStorage(PenyusupSettings.tilesKey) private var penyusupSeatsText = ""
    @AppStorage(WerewolfSettings.tilesKey) private var werewolfSeatsText = ""
    @State private var room: NearbyRoom?
    /// `room` shows its board, not the lobby; told by `RoomView`, which observes it.
    @State private var roomPlaying = false
    /// Congklak's and perang kapal's computer level (0 easy, 1 medium, 2 hard).
    @AppStorage(CongklakSettings.levelKey) private var congklakLevel = 1
    @AppStorage(PerangKapalSettings.levelKey) private var kapalLevel = 1
    /// The join screen (scan the host's QR or type the code) is up.
    @State private var joining = false
    /// The join screen takes a 6-letter online code instead of a 4-letter nearby one.
    @State private var joinOnline = false
    /// Nearby join/host over Wi‑Fi instead of Bluetooth.
    @State private var joinLan = false
    @State private var nearbyLink: NearbyLink = .bluetooth
    @State private var creatingOnlineRoom = false
    @State private var showingAccount = false
    @State private var showingProgress = false
    @State private var showingRanks = false
    @State private var showingCups = false
    /// Cups opened from the home strip or a reminder: that cup, and whether to check in.
    @State private var cupsInitialId: String?
    @State private var cupsAutoCheckIn = false
    @State private var showingShop = false
    /// Home “What’s New” after a marketing-version bump; cleared on dismiss.
    @State private var showingWhatsNew = WhatsNew.shouldShow
    @ObservedObject private var installReport = InstallReport.shared
    @Environment(\.openURL) private var openURL
    @ObservedObject private var appUpdate = AppUpdate.shared
    @State private var playingQuickMatch = false
    @State private var quickMatchGame: String = CongklakGame.shared.id
    @State private var quickMatchRanked = false
    /// Under the join screen's code: the scanner can't open or read another QR.
    @State private var joinError: LocalizedStringKey?
    @State private var scanning = false
    @State private var place: Place = .phone
    /// The colour each seat on this phone plays in (see `PlayColors`).
    @AppStorage(PlayColors.pawnKey) private var pawnColorsText = ""
    @AppStorage(PlayColors.boardKey) private var boardColorsText = ""
    @AppStorage(PlayColors.partyKey) private var partyColorsText = ""
    /// The loading screen at app start, over the menu while its board snapshot renders.
    @State private var starting = true
    @State private var menuReady = false
    /// The menu column can still scroll, so the "more below" chevron stays up.
    @State private var menuMoreBelow = false
    /// How much of the 232 portrait game card to give the play column so Start clears the chevron.
    @State private var playClearance: CGFloat = 0
    @State private var menuViewport: CGFloat = 0
    @State private var startBottom: CGFloat = 0
    @State private var startMinDone = false
    @Environment(\.uiScale) private var s
    @Environment(\.punchHole) private var hole
    @Environment(\.tallWindow) private var tall
    @ObservedObject private var ads = Ads.shared
    @ObservedObject private var lastRoom = LastRoom.shared
    @ObservedObject private var push = Push.shared
    @ObservedObject private var account = Account.shared
    /// Start / Join / Create room clicks, drawn on the game card's board preview.
    @State private var playActions = PlayActionBar()

    /// Board or room (lobby / connecting): keep the screen awake between turns and while waiting.
    private var keepAwake: Bool { localTable || room != nil }

    /// A game on this phone alone is open.
    private var localTable: Bool {
        passAndPlay != nil || ularTable != nil || ludoTable != nil || perangKapalTable != nil || gapleTable != nil || werewolfTable != nil || penyusupTable != nil || kataTable != nil || urutTable != nil || balokTable != nil
    }

    /// Wide boards lock landscape while that game screen is open (same rule as Android).
    private var forceLandscape: Bool {
        passAndPlay != nil || gapleTable != nil || room?.congklak != nil || room?.gaple != nil
    }

    var body: some View {
        Group {
            if let places = FinaleDemo.places {
                FinaleDemo(places: places).onAppear { menuReady = true }
            } else if let table = passAndPlay {
                CongklakView(table: table) { passAndPlay = nil }
                    .id(ObjectIdentifier(table))
            } else if let table = ularTable {
                UlarTanggaView(table: table) { ularTable = nil }
                    .id(ObjectIdentifier(table))
            } else if let table = ludoTable {
                LudoView(table: table) { ludoTable = nil }
                    .id(ObjectIdentifier(table))
            } else if let table = perangKapalTable {
                PerangKapalView(table: table) { perangKapalTable = nil }
                    .id(ObjectIdentifier(table))
            } else if let table = gapleTable {
                GapleView(table: table) { gapleTable = nil }
                    .id(ObjectIdentifier(table))
            } else if let table = werewolfTable {
                WerewolfView(table: table) { werewolfTable = nil }
                    .id(ObjectIdentifier(table))
            } else if let table = penyusupTable {
                PenyusupView(table: table) { penyusupTable = nil }
                    .id(ObjectIdentifier(table))
            } else if let table = kataTable {
                KataView(table: table) { kataTable = nil }
                    .id(ObjectIdentifier(table))
            } else if let table = urutTable {
                UrutView(table: table) { urutTable = nil }
                    .id(ObjectIdentifier(table))
            } else if let table = balokTable {
                BalokView(table: table) { balokTable = nil }
                    .id(ObjectIdentifier(table))
            } else if let room {
                RoomView(
                    room: room,
                    onExit: { self.room = nil; joining = false },
                    onLeave: { leaveRoom(room) },
                    onRetry: { self.room = room.retry() },
                    playing: $roomPlaying
                )
                .id(ObjectIdentifier(room))
            } else if creatingOnlineRoom {
                CreateOnlineRoomView(
                    game: quickMatchGame,
                    onBack: { creatingOnlineRoom = false },
                    onCreate: { publicRoom, seats, ranked in
                        room = NearbyRoom.host(game: roomGame(quickMatchGame),
                                               online: true, publicRoom: publicRoom, ranked: ranked, seats: seats)
                        creatingOnlineRoom = false
                    }
                ) {
                    GameRoomOptions(rules: rules(for: quickMatchGame))
                }
            } else if playingQuickMatch {
                PlayOnlineView(
                    game: quickMatchGame,
                    ranked: quickMatchRanked,
                    onCancel: { playingQuickMatch = false },
                    createHost: { code, humans, bots, onReady in
                        let host = NearbyRoom.host(
                            game: roomGame(quickMatchGame),
                            online: true, code: code, onOnlineReady: onReady,
                            ranked: quickMatchRanked, standardRules: true
                        )
                        host.configureQuickMatch(humans: humans, bots: bots)
                        return host
                    },
                    onHost: { matchedRoom in
                        room = matchedRoom
                        playingQuickMatch = false
                    },
                    onJoin: { code, reservation in
                        room = NearbyRoom.join(code: code, online: true, reservation: reservation)
                        playingQuickMatch = false
                    },
                    onComputer: { count in
                        let you = String(localized: "You", bundle: .app)
                        let bots = ComputerNames.pick(count - 1, avoiding: [you])
                        if quickMatchGame == UlarTanggaGame.shared.id || quickMatchGame == LudoGame.shared.id {
                            let players = (0..<count).map { seat -> LocalPlayer in
                                LocalPlayer(
                                    name: seat == 0 ? you : bots[seat - 1],
                                    computer: seat != 0,
                                    color: seat
                                )
                            }
                            if quickMatchGame == LudoGame.shared.id {
                                ludoTable = LudoHostTable.local(players: players)
                            } else {
                                ularTable = UlarTanggaHostTable.local(players: players)
                            }
                        } else if quickMatchGame == PerangKapalGame.shared.id {
                            startPerangKapal(computer: true)
                        } else if quickMatchGame == GapleGame.shared.id {
                            gapleTable = GapleHostTable.vsComputer(you: you, computers: count - 1) { n in
                                bots[n - 1]
                            }
                        } else if quickMatchGame == WerewolfGame.shared.id {
                            werewolfTable = WerewolfHostTable.vsComputer(you: you, players: count) { n in
                                bots[n - 1]
                            }
                        } else if quickMatchGame == PenyusupSettings.gameId {
                            startPenyusup(quickMatch: count)
                        } else if quickMatchGame == KataSettings.gameId {
                            startKata(quickMatch: count)
                        } else if quickMatchGame == UrutSettings.gameId {
                            urutTable = UrutHostTable.vsComputer(you: you, players: count, rules: StandardRules.shared.urutAngka) { n in
                                bots[n - 1]
                            }
                        } else {
                            startVsComputer(.normal)
                        }
                        playingQuickMatch = false
                    }
                )
            } else if joining && joinOnline {
                JoinOnlineRoomView(
                    game: quickMatchGame, code: $roomCode, error: joinError,
                    onScan: scanRoomQr, onJoin: joinRoom,
                    onSearch: { ranked in quickMatchRanked = ranked; playingQuickMatch = true },
                    onBack: { joining = false; joinError = nil }
                )
            } else if joining {
                JoinScreen(code: $roomCode, online: joinOnline, lan: joinLan, error: joinError, onScan: scanRoomQr, onJoin: joinRoom, onBack: { joining = false; joinError = nil })
            } else if showingAccount {
                AccountScreen(onBack: { showingAccount = false }, onOpenPlus: { showingAccount = false; showingShop = true })
            } else if showingRanks {
                RanksScreen(game: quickMatchGame, onBack: { showingRanks = false; showingProgress = true })
            } else if showingCups {
                CupsScreen(
                    onBack: {
                        showingCups = false
                        if cupsInitialId == nil { showingProgress = true }
                        cupsInitialId = nil
                        cupsAutoCheckIn = false
                    },
                    onOpenMatch: { match in
                        showingCups = false
                        showingProgress = false
                        cupsInitialId = nil
                        cupsAutoCheckIn = false
                        CupMatchRoom.shared.arm(matchId: match.matchId, gameId: match.gameId)
                        let game = roomGame(match.gameId)
                        if match.role == "host" {
                            room = NearbyRoom.host(
                                game: game, online: true, code: match.code,
                                publicRoom: false, seats: match.seats, standardRules: true
                            )
                        } else {
                            room = NearbyRoom.join(code: match.code, online: true)
                        }
                    },
                    initialCupId: cupsInitialId,
                    autoCheckIn: cupsAutoCheckIn
                )
            } else if showingProgress {
                ProgressScreen(
                    onBack: { showingProgress = false },
                    onOpenShop: { showingProgress = false; showingShop = true },
                    onOpenRanks: { showingProgress = false; showingRanks = true },
                    onOpenCups: { showingProgress = false; showingCups = true }
                )
            } else if showingShop {
                CosmeticsScreen(
                    onBack: { showingShop = false },
                    onSignIn: { showingAccount = true },
                    onOpenCups: { showingShop = false; showingCups = true }
                )
            } else {
                menu
            }
        }
        .onAppear {
            UIApplication.shared.isIdleTimerDisabled = keepAwake
            OrientationGate.shared.forceLandscape = forceLandscape
        }
        .onChange(of: keepAwake) { _, on in UIApplication.shared.isIdleTimerDisabled = on }
        .onChange(of: forceLandscape) { _, on in OrientationGate.shared.forceLandscape = on }
        .onDisappear {
            UIApplication.shared.isIdleTimerDisabled = false
            OrientationGate.shared.forceLandscape = false
        }
        .onChange(of: screenKey) { left, _ in
            BackPeek.shared.screenChanged(left: left, back: backKey)
        }
        .onAppear { AppUpdate.shared.checkOnLaunch() }
        // Launch args for simulator screenshots, UI tests and promo recording (pass after `--` to simctl).
        // They open their screen once: coming back to the menu stays on the menu.
        .onAppear { if LaunchArgs.current.contains("-openCongklak") { startPassAndPlay() } }
        .onAppear { if LaunchArgs.current.contains("-openCongklakComputer") { startVsComputer(.normal) } }
        .onAppear { if LaunchArgs.current.contains("-openUlarTangga") { game = .ularTangga; startUlarTangga() } }
        .onAppear { if LaunchArgs.current.contains("-openLudo") { game = .ludo; startLudo() } }
        .onAppear {
            let args = LaunchArgs.current
            if args.contains("-openPerangKapal") { game = .perangKapal; startPerangKapal(computer: true) }
            if args.contains("-openWerewolf") {
                game = .werewolf
                startWerewolf()
            }
        }
        .onAppear {
            let args = LaunchArgs.current
            if args.contains("-openPenyusup") {
                game = .penyusup
                startPenyusup()
            }
        }
        .onAppear {
            let args = LaunchArgs.current
            let pass = args.contains("-openKataPass")
            if pass || args.contains("-openKata") {
                game = .kata
                startKata(LocalSeats.shared.firstSeats(
                    filled: Int32(KataSettings.target), size: Int32(KataSettings.maxPlayers), others: pass ? .person : .computer))
            }
        }
        .onAppear { if LaunchArgs.current.contains("-openUrut") { game = .urut; startUrut() } }
        .onAppear { if LaunchArgs.current.contains("-openGaple") { game = .gaple; startGaple() } }
        .onAppear { if LaunchArgs.current.contains("-openBalok") { game = .balok; startBalok() } }
        .onAppear {
            if LaunchArgs.current.contains("-openNearby") {
                place = .nearby
                room = NearbyRoom.host(game: roomGame(gameId(game)), lan: false)
            }
        }
        .onAppear {
            if LaunchArgs.current.contains("-openAccount")
                || LaunchArgs.current.contains("-openProfileEdit") {
                if LaunchArgs.current.contains("-openProfileEdit") {
                    Account.shared.installScreenshotDemo()
                }
                showingAccount = true
            }
        }
        .onAppear {
            if LaunchArgs.current.contains("-openNearbyJoin") {
                place = .nearby
                joining = true
            }
        }
        // Direct entry for quick-match screenshots and native flow checks.
        .onAppear {
            let args = LaunchArgs.current
            if let index = args.firstIndex(of: "-openQuickMatch"), args.indices.contains(index + 1) {
                let selected = args[index + 1]
                if [CongklakGame.shared.id, UlarTanggaGame.shared.id, LudoGame.shared.id, PerangKapalGame.shared.id, GapleGame.shared.id, WerewolfGame.shared.id, PenyusupSettings.gameId, KataSettings.gameId, UrutSettings.gameId].contains(selected) {
                    quickMatchGame = selected
                    playingQuickMatch = true
                }
            }
        }
        // A friend link (https://krida.ardeman.com/f/K7M2XQ4D or krida://friend?code=…) opens
        // the Account screen with the code filled in. A running game or lobby stays; the
        // link only applies from the menus.
        .onOpenURL { url in
            guard onMenus, Account.shared.handleFriendLink(url) else { return }
            appUpdate.skipOffer()
            joining = false
            joinError = nil
            showingAccount = true
        }
        // A room link opens the app ready to join: the code field on "Nearby" or "Online".
        .onAppear { if !roomCode.isEmpty { openJoin() } }
        .onChange(of: roomCode) { _, code in if !code.isEmpty && !joining { openJoin() } }
        .onChange(of: roomCode) { _, _ in joinError = nil }
        .fullScreenCover(isPresented: $scanning) {
            QrScannerView(
                onCode: { text in
                    scanning = false
                    // Either kind of room, whichever join screen is open.
                    let nearbyCode = RoomCode.shared.parse(text: text)
                    if let code = nearbyCode ?? RoomCode.shared.parseOnline(text: text) {
                        joinOnline = nearbyCode == nil
                        roomCode = code
                        joinRoom()
                    } else {
                        joinError = "That QR isn't a Krida room"
                    }
                },
                onClose: { scanning = false }
            )
        }
        // What’s New once per marketing version, then the update question, only on the idle
        // home menu and one card at a time.
        .overlay {
            if onMenus && !joining && !showingAccount && !showingProgress && !showingRanks && !showingCups && !showingShop {
                if showingWhatsNew {
                    WhatsNewCard(onDismiss: { showingWhatsNew = false })
                } else if installReport.asking {
                    UsageConsentCard(onAnswer: installReport.answer, onPolicy: { openURL(Krida.privacyPolicy) })
                } else if appUpdate.offer != nil {
                    UpdateOfferCard(onLater: appUpdate.postponeOffer, onUpdate: appUpdate.acceptOffer)
                }
            }
        }
        // Friend invites, over any menu screen.
        .overlay { InviteLayer(onMenus: !keepAwake && !playingQuickMatch, playing: localTable || (room != nil && roomPlaying), onJoin: { joinInvite($0.id, code: $0.code) }) }
        // A tapped invite notification joins its room, from the menus only (as links do).
        // `initial` covers a tap that launched the app.
        .onChange(of: push.opened, initial: true) { _, opened in
            guard let opened else { return }
            push.opened = nil
            guard onMenus, Account.shared.sessionToken != nil, RoomCode.shared.isValidOnline(code: opened.code) else { return }
            appUpdate.skipOffer()
            showingAccount = false
            joinInvite(opened.invite, code: opened.code)
        }
        // A tapped cup reminder opens that cup and checks in, from the menus only.
        .onChange(of: push.openedCup, initial: true) { _, cupId in
            guard let cupId else { return }
            push.openedCup = nil
            guard onMenus, Account.shared.sessionToken != nil else { return }
            openCup(cupId, checkIn: true)
        }
        // The app's question before the system one about notifications (after sign-in).
        .overlay { PushAskLayer() }
        .overlay { if starting { LoadingScreen().transition(.opacity) } }
        // Up for at least 0.7 s once it is actually on screen, so a slow first frame does not
        // spend that time behind the system launch screen. At most 3 s after that, in case the
        // snapshot never comes (a join link straight into a room, a slow GPU). Same as Android.
        .task {
            await LoadingScreen.waitUntilShown()
            try? await Task.sleep(for: .milliseconds(700))
            startMinDone = true
            if menuReady { endStartup() }
            // The first launch draws every card under this cover and keeps the pictures.
            // Later launches already have them, so this ends as soon as the menu is ready.
            for _ in 0..<40 {
                if menuReady { endStartup(); return }
                try? await Task.sleep(for: .milliseconds(200))
            }
            endStartup()
        }
        .onChange(of: menuReady) { _, ready in if ready && startMinDone { endStartup() } }
    }

    /// Landscape header in the narrow left column: wordmark, pill and account on one row;
    /// without room, the "Krida" letters go (die only); still without room, the pill moves
    /// to a second row under the full wordmark and fills it, the account staying beside the
    /// wordmark if it fits there (else it goes down with the pill).
    private var landscapeHeader: some View {
        let height = 40 * s
        let wordmark = Image("Wordmark").resizable()
            .frame(width: height * BrandWordmarkCrop.aspect, height: height)
            .overlay(alignment: .leading) { DebugMark() }
            .accessibilityLabel("Krida")
            .clearPunchHole(hole, .topLeading, already: 24 * s)
        // Beside the wordmark the controls hug their content; on their own row they fill it.
        func controls(stretch: Bool = false) -> some View {
            HStack(spacing: 8 * s) {
                ProgressPill(onClick: { showingProgress = true }, onShop: { showingShop = true }, stretch: stretch)
                accountMenuButton
            }
        }
        return ViewThatFits(in: .horizontal) {
            HStack(spacing: 8 * s) { wordmark; Spacer(minLength: 8 * s); controls() }
            HStack(spacing: 8 * s) {
                BrandDieMark(height: height).clearPunchHole(hole, .topLeading, already: 24 * s)
                Spacer(minLength: 8 * s)
                controls()
            }
            VStack(alignment: .leading, spacing: 10 * s) {
                HStack(spacing: 8 * s) { wordmark; Spacer(minLength: 8 * s); accountMenuButton }
                ProgressPill(onClick: { showingProgress = true }, onShop: { showingShop = true }, stretch: true)
            }
            VStack(alignment: .leading, spacing: 10 * s) {
                wordmark
                controls(stretch: true)
            }
        }
    }

    /// Cups straight on one cup (home strip, reminder); back returns to the menu.
    private func openCup(_ cupId: String, checkIn: Bool) {
        showingAccount = false
        showingProgress = false
        showingShop = false
        showingRanks = false
        cupsInitialId = cupId
        cupsAutoCheckIn = checkIn
        showingCups = true
    }

    private var cupsStrip: some View {
        CupsStrip(onOpen: { openCup($0, checkIn: $1) }, onSignIn: { showingAccount = true })
    }

    /// The screens `body` could show, top first, in the same order as its if-chain.
    private var activeScreens: [String] {
        var keys: [String] = []
        if FinaleDemo.places != nil || passAndPlay != nil || ularTable != nil || ludoTable != nil
            || perangKapalTable != nil || gapleTable != nil || werewolfTable != nil || penyusupTable != nil || kataTable != nil || urutTable != nil || balokTable != nil {
            keys.append("game")
        }
        if room != nil { keys.append("room") }
        if creatingOnlineRoom { keys.append("createOnline") }
        if playingQuickMatch { keys.append("quickMatch") }
        if joining { keys.append(joinOnline ? "joinOnline" : "join") }
        if showingAccount { keys.append("account") }
        if showingRanks { keys.append("ranks") }
        if showingCups { keys.append("cups") }
        if showingProgress { keys.append("progress") }
        if showingShop { keys.append("shop") }
        keys.append("menu")
        return keys
    }

    /// The screen on show, for the swipe-back snapshot (see BackPeek).
    private var screenKey: String { activeScreens[0] }

    /// The screen the current one's back leads to, mirroring the onBack closures in `body`.
    private var backKey: String? {
        let keys = activeScreens
        switch keys[0] {
        case "menu", "game": return nil
        case "ranks": return "progress"
        case "cups" where cupsInitialId == nil: return "progress"
        case "room":
            // leaveRoom: a guest in the lobby (or any host) ends on the menu side, without join.
            let inRoom = room.map { $0.isHost || $0.stage == .lobby } ?? true
            let rest = keys.dropFirst().filter { !inRoom || ($0 != "join" && $0 != "joinOnline") }
            return rest.first
        default: return keys.dropFirst().first
        }
    }

    /// No game, lobby or search is up; links and notifications only apply here.
    private var onMenus: Bool {
        passAndPlay == nil && ularTable == nil && ludoTable == nil && perangKapalTable == nil && gapleTable == nil && werewolfTable == nil && penyusupTable == nil && kataTable == nil && urutTable == nil && balokTable == nil && room == nil
            && !creatingOnlineRoom && !playingQuickMatch
    }

    private func openJoin() {
        joinOnline = RoomCode.shared.isValidOnline(code: roomCode)
        place = joinOnline ? .online : .nearby
        joining = true
    }

    /// Joins the room `roomCode` names, online, Wi‑Fi nearby, or Bluetooth nearby.
    private func joinRoom() {
        let valid = joinOnline ? RoomCode.shared.isValidOnline(code: roomCode) : RoomCode.shared.isValid(code: roomCode)
        guard valid else { return }
        joinError = nil
        let args = ProcessInfo.processInfo.arguments
        let e2eHost = args.firstIndex(of: "-e2eLanHost").flatMap { i in args.indices.contains(i + 1) ? args[i + 1] : nil }
        let e2ePort = args.firstIndex(of: "-e2eLanPort").flatMap { i in args.indices.contains(i + 1) ? UInt16(args[i + 1]) : nil }
        room = NearbyRoom.join(code: roomCode, online: joinOnline, lan: joinLan, lanHost: e2eHost, lanPort: e2ePort)
    }

    /// VisionKit's scanner, after asking for the camera if needed.
    /// Join on a friend's invite: straight into the room, as a room link would after Join.
    private func joinInvite(_ id: String, code: String) {
        Invites.shared.dismiss(id)
        joining = false
        creatingOnlineRoom = false
        joinError = nil
        room = NearbyRoom.join(code: code, online: true, invite: id)
    }

    private func scanRoomQr() {
        joinError = nil
        Task {
            if await QrScannerView.available() { scanning = true } else { joinError = "Couldn't open the QR scanner" }
        }
    }

    /// Leaving a room the guest got into, or the host's own, goes back to the menu; backing
    /// out of a search or a failure goes back to the join screen. Same as Android.
    private func leaveRoom(_ r: NearbyRoom) {
        let inRoom = r.isHost || r.stage == .lobby
        r.leave()
        room = nil
        if inRoom { joining = false }
    }

    private func endStartup() {
        withAnimation(.easeOut(duration: 0.3)) { starting = false }
    }

    /// Menu account control: the player's avatar when signed in, otherwise the person icon.
    private var accountMenuButton: some View {
        Button {
            Sounds.shared.play(.tap)
            showingAccount = true
        } label: {
            Group {
                if let user = account.user {
                    AvatarBadge(avatar: user.avatar, accountId: user.id, picture: user.picture, size: 44)
                } else {
                    Image(systemName: "person.fill")
                        .font(.system(size: 18 * s, weight: .bold))
                        .foregroundStyle(Theme.ink)
                        .frame(width: 44 * s, height: 44 * s)
                }
            }
            .clay(Circle(), size: .control)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text("Account"))
    }

    /// Wide: two columns. Tall: stacked game card over play card (portrait mockup).
    /// Portrait: die + Krida + crown on one peach ear row; landscape keeps the wordmark row.
    /// A corner punch hole sits beside the top-leading mark or the banner (bottom-trailing).
    private var menu: some View {
        Group {
            if tall {
                GeometryReader { outer in
                    let side = LandscapeStage<EmptyView>.frameSide(tall: true) * s
                    // Stage ignores top in portrait, so this inset is the island / notch band.
                    let top = PortraitEars.band(geometryTop: outer.safeAreaInsets.top, scale: s)
                    let bottom = max(outer.safeAreaInsets.bottom, PortraitEars.windowSafeBottom, 14 * s)
                    let earTop = PortraitEars.topPadding(band: top, scale: s)
                    // Card clears the inline die / Krida / crown row on peach.
                    let cardTop = max(top, PortraitEars.brandBlockBottom(band: top, scale: s) + 8 * s)
                    ZStack(alignment: .top) {
                        VStack(spacing: 12 * s) {
                            cupsStrip
                                .padding(.horizontal, side)
                                .clearPunchHole(hole, .topTrailing, already: side)
                            GameCard(game: $game, actions: playActions, joinKey: playJoinKey, startKey: playStartKey) { menuReady = true }
                                // Short enough that the rules hint sits above the more-below band.
                                // Gives up height, down to 140, when Start would sit under the chevron.
                                .frame(maxHeight: max(140 * s, 232 * s - playClearance))
                                .padding(.horizontal, side)
                                .onChange(of: game) { _, g in
                                    if g == .werewolf { nearbyLink = .wifi }
                                }
                            menuScroll
                                .frame(maxHeight: .infinity)
                                .padding(.horizontal, side)
                            HStack { SoundToggles(opensUp: true, lobby: true); Spacer(minLength: 8 * s); LanguagePicker() }
                                .padding(.horizontal, side)
                            if !ads.removed && ads.started {
                                HStack(spacing: 8 * s) {
                                    AdBanner()
                                    RemoveAdsButton(lines: 2)
                                }
                                .padding(.horizontal, side)
                                .clearPunchHole(hole, .bottomTrailing, already: side)
                            }
                        }
                        .padding(.top, cardTop)
                        .padding(.bottom, bottom)
                        .frame(width: outer.size.width, height: outer.size.height, alignment: .top)

                        // Die + Krida + crown on one line (peach), level with each other.
                        HStack(alignment: .center, spacing: 8 * s) {
                            BrandDieMark(height: PortraitEars.dieHeight * s)
                                .clearPunchHole(hole, .topLeading, already: side)
                            BrandLettersMark(height: PortraitEars.lettersHeight * s)
                            Spacer(minLength: 8 * s)
                            ProgressPill(onClick: { showingProgress = true }, onShop: { showingShop = true })
                            accountMenuButton
                        }
                        // Bound the row to the screen, camera gap included: a wider header
                        // grows the ZStack and the whole menu shifts, clipping both sides.
                        .padding(.horizontal, side)
                        .clearPunchHole(hole, .topTrailing, already: side)
                        .frame(width: outer.size.width, height: PortraitEars.rowHeight(scale: s), alignment: .center)
                        .padding(.top, earTop)
                    }
                }
            } else {
                HStack(alignment: .top, spacing: 24 * s) {
                    VStack(alignment: .leading, spacing: 14 * s) {
                        landscapeHeader
                        GameCard(game: $game, actions: playActions, joinKey: playJoinKey, startKey: playStartKey) { menuReady = true }
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                            .onChange(of: game) { _, g in
                                if g == .werewolf { nearbyLink = .wifi }
                            }
                        HStack { SoundToggles(opensUp: true, lobby: true); Spacer(minLength: 8 * s); LanguagePicker() }
                    }
                    .containerRelativeFrame(.horizontal) { width, _ in min(236 * s, width * 0.3) }
                    .frame(maxHeight: .infinity, alignment: .top)
                    VStack(spacing: 10 * s) {
                        cupsStrip
                        menuScroll.frame(maxWidth: .infinity, maxHeight: .infinity)
                        if !ads.removed && ads.started {
                            // A narrow window (Duo cover) can't fit the 320pt banner, the
                            // button and the camera gap on one line. The hole sits in the
                            // band below the menu, so drop the side gap before stacking.
                            ViewThatFits(in: .horizontal) {
                                HStack(spacing: 8 * s) {
                                    AdBanner()
                                    RemoveAdsButton()
                                }
                                .clearPunchHole(hole, .bottomTrailing, already: 24 * s)
                                HStack(spacing: 8 * s) {
                                    AdBanner()
                                    RemoveAdsButton(lines: 2)
                                }
                                .clearPunchHole(hole, .bottomTrailing, already: 24 * s)
                                HStack(spacing: 8 * s) {
                                    AdBanner()
                                    RemoveAdsButton(lines: 2)
                                }
                            }
                        }
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
                }
                .padding(.horizontal, 24 * s)
                .padding(.top, 20 * s)
                .padding(.bottom, max(14 * s, PortraitEars.windowSafeBottom))
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        // Full height like the board: down over the home indicator strip.
        .ignoresSafeArea(.container, edges: .bottom)
        .background(Theme.backdropGradient)
        .foregroundStyle(Theme.ink)
        // The Cups strip's catalogue and this phone's cup reminders.
        .task(id: account.sessionToken) { await CupsHome.shared.poll() }
    }

    /// How far the clay shadows reach past a card, so the scroll clip doesn't cut them square.
    private static let clayBleed: CGFloat = 12

    /// Play column under the game card (portrait) or beside it (landscape).
    private var menuScroll: some View {
        ScrollViewReader { proxy in
            ScrollView {
                VStack(spacing: 10 * s) {
                    if let saved = lastRoom.current { rejoinCard(saved) }
                    playCard
                    MoreAppsCard()
                }
                .frame(maxWidth: .infinity)
                // Room for the clay glow and shade; the negative padding below keeps the layout.
                .padding([.horizontal, .top], Self.clayBleed * s)
                .id("menuContent")
                .background { menuScrollProbe }
            }
            .scrollBounceBehavior(.basedOnSize)
            // The fade is the safe-area edge. The card must not paint past it into the home indicator.
            .clipped()
            .padding([.horizontal, .top], -Self.clayBleed * s)
            .modifier(MenuMoreBelowModifier(moreBelow: $menuMoreBelow))
            .coordinateSpace(name: "menuStart")
            .background {
                GeometryReader { geo in
                    Color.clear.preference(key: MenuScrollHeightKey.self, value: geo.size.height)
                }
            }
            // Drawn over the list, so the card fades out and the circle sits in the fade.
            // The solid end is this column's bottom edge, just above the sound row.
            .overlay(alignment: .bottom) { moreBelowBand(proxy) }
            .onPreferenceChange(MenuScrollHeightKey.self) { height in
                menuViewport = height
                liftStartIfCovered(bottom: startBottom, viewport: height)
            }
            .onPreferenceChange(MenuStartBottomKey.self) { bottom in
                startBottom = bottom
                liftStartIfCovered(bottom: bottom, viewport: menuViewport)
            }
            .onChange(of: game) { _, _ in playClearance = 0 }
            .onChange(of: tall) { _, _ in playClearance = 0 }
        }
    }

    /// iOS 17 has no scroll-geometry callback. The probe's max Y moves with the scroll offset.
    @ViewBuilder
    private var menuScrollProbe: some View {
        if #unavailable(iOS 18) {
            GeometryReader { geo in
                Color.clear.preference(
                    key: MenuContentMaxYKey.self,
                    value: geo.frame(in: .named("menuMore")).maxY
                )
            }
        }
    }

    /// Portrait home gives the play column this much of the game card when Start is under the chevron.
    private func liftStartIfCovered(bottom: CGFloat, viewport: CGFloat) {
        guard tall, viewport > 0, bottom > 0 else { return }
        let band = 64 * s
        let overflow = bottom - (viewport - band)
        guard overflow > 8 else { return }
        let next = min(playClearance + overflow, (232 - 140) * s)
        if next > playClearance + 1 { playClearance = next }
    }

    /// The cards can end exactly at the column's bottom edge, so nothing tells a first-time
    /// player there is more below. The fade is the bottom edge of this scroll column.
    private func moreBelowBand(_ proxy: ScrollViewProxy) -> some View {
        ZStack {
            LinearGradient(
                stops: [
                    .init(color: Theme.backdrop.opacity(0), location: 0),
                    .init(color: Theme.backdrop, location: 0.55),
                    .init(color: Theme.backdrop, location: 1),
                ],
                startPoint: .top, endPoint: .bottom
            )
            .allowsHitTesting(false)
            Button {
                withAnimation(.easeInOut(duration: 0.35)) { proxy.scrollTo("menuContent", anchor: .bottom) }
            } label: {
                Image(systemName: "chevron.down")
                    .font(.system(size: 15 * s, weight: .bold))
                    .foregroundStyle(Theme.accent)
                    .frame(width: 32 * s, height: 32 * s)
                    .clay(Circle(), size: .tile)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(Text("More options below"))
        }
        .frame(height: 64 * s)
        .frame(maxWidth: .infinity)
        // Gone once the list is at the end, so the last buttons are not left under an orange band.
        .opacity(menuMoreBelow ? 1 : 0)
        .allowsHitTesting(menuMoreBelow)
        .animation(.easeOut(duration: 0.2), value: menuMoreBelow)
    }

    /// One card for every way to play: on this phone (seat tiles for people and computers) or
    /// with friends nearby over Bluetooth or online; right below it what that means (or the computer's
    /// level) with Mulai, and Gabung for "Nearby"; then the game's rules.
    /// Same as Android.
    /// A running game this device left as a guest: go back to the same seat, or forget it.
    private func rejoinCard(_ saved: SavedRoom) -> some View {
        let name = switch saved.game {
        case UlarTanggaGame.shared.id: String(localized: "Snakes & ladders", bundle: .app)
        case LudoGame.shared.id: String(localized: "Ludo", bundle: .app)
        case PerangKapalGame.shared.id: String(localized: "Perang kapal", bundle: .app)
        case GapleGame.shared.id: String(localized: "Gaple", bundle: .app)
        case WerewolfGame.shared.id: String(localized: "Werewolf", bundle: .app)
        case PenyusupSettings.gameId: String(localized: "Impostor", bundle: .app)
        case KataSettings.gameId: kataText("title")
        case UrutSettings.gameId: urutText("title")
        default: String(localized: "Congklak", bundle: .app)
        }
        return HStack(spacing: 8 * s) {
            VStack(alignment: .leading, spacing: 2 * s) {
                Text("\(name) is still on").font(Theme.font(15 * s)).lineLimit(1)
                detail("Room \(saved.code) · your seat is waiting")
            }
            Spacer(minLength: 0)
            Button("Forget") { lastRoom.clear() }
                .buttonStyle(SecondaryButtonStyle(tint: Theme.muted))
            Button("Rejoin") {
                // Backing out of a failed rejoin lands on the join screen, as after a typed code.
                joining = true
                joinOnline = saved.online
                quickMatchGame = saved.game
                roomCode = saved.code
                joinRoom()
            }
                .buttonStyle(PrimaryButtonStyle())
        }
        .lineLimit(1)
        .padding(.leading, 18 * s)
        .padding(.trailing, 14 * s)
        .padding(.vertical, 12 * s)
        .frame(maxWidth: .infinity, alignment: .leading)
        .clay(RoundedRectangle(cornerRadius: 20 * s), border: Theme.accent)
    }

    private var playCard: some View {
        let ular = game == .ularTangga
        let ludo = game == .ludo
        // Two seats; on this phone against the computer, or two people passing the phone.
        let kapal = game == .perangKapal
        let gaple = game == .gaple
        let werewolf = game == .werewolf
        let penyusup = game == .penyusup
        let kata = game == .kata
        let urut = game == .urut
        let balok = game == .balok
        let multi = ular || ludo
        // A room with other phones, over Bluetooth, Wi‑Fi, or the internet.
        let nearby = place != .phone
        let online = nearby && place == .online
        let lan = nearby && !online && nearbyLink == .wifi
        let seats = kata || penyusup || werewolf || urut ? partySeats : balok ? balokSeats : gaple ? gapleSeats : kapal ? kapalSeats : ludo ? ludoSeats : ular ? ularSeats : congklakSeats
        let computers = seats.filter { $0 == .computer }.count
        let people = seats.filter { $0 == .person }.count
        // Every seat on this phone picks its colour: one of eight, except the four homes of a
        // Ludo board. The games without pawns have their own eight, worn by the figures.
        let party = werewolf || penyusup || kata || urut
        let colorOrder = party ? PlayColors.party(partyColorsText) : boardOrder
        let seatColors = PlayColors.seats(seats, colorOrder)
        let tileColors = seatColors.map { $0 < 0 ? Theme.border : party ? partyColor($0) : pawnColor($0) }
        playActions.onJoin = {
            if joinOnline != online || joinLan != lan { roomCode = "" }
            joinOnline = online
            joinLan = lan
            quickMatchGame = gameId(game)
            joining = true
        }
        playActions.onStart = start
        let places: [(Place, LocalizedStringKey, String?)] = [
            (.phone, "This phone", "person.2"), (.nearby, "Nearby", "antenna.radiowaves.left.and.right"),
            (.online, "Online", "globe"),
        ]
        let links: [(NearbyLink, LocalizedStringKey, String?)] = [
            (.bluetooth, "Bluetooth", nil), (.wifi, "Wi‑Fi", nil),
        ]
        return VStack(alignment: .leading, spacing: 10 * s) {
            SettingRow(label: "Play on") {
                Segmented(options: places, selection: $place, label: "Play on")
            }
            // Online too, so the rows below don't jump when the place changes.
            if kata { KataLangRow() }
            if nearby && !online && !werewolf {
                SettingRow(label: "Link") {
                    Segmented(options: links, selection: $nearbyLink, label: "Link")
                }
            }
            if werewolf && nearby {
                SettingRow(label: "Players") {
                    WerewolfSeatTargetPicker()
                }
            }
            if penyusup && nearby {
                SettingRow(label: "Players") {
                    Segmented(
                        options: (PenyusupSettings.minPlayers...penyusupMax).map { ($0, LocalizedStringKey("\($0)"), nil) },
                        selection: Binding(get: { penyusupSeats }, set: { penyusupTarget = $0 }),
                        label: "Players"
                    )
                }
            }
            if (kata || penyusup || werewolf) && !nearby {
                SettingRow(label: "Players") {
                    VStack(spacing: 8 * s) {
                        ForEach([0, 4], id: \.self) { from in
                            SeatTiles(
                                seats: Array(seats[from..<from + 4]),
                                colors: Array(tileColors[from..<from + 4]),
                                tappable: from == 0 ? [1, 2, 3] : [0, 1, 2, 3],
                                first: from
                            ) { i in
                                let few = penyusup ? PenyusupSettings.minPlayers : werewolf ? WerewolfSettings.minPlayers : KataSettings.minPlayers
                                let text = LocalSeats.shared.encode(seats: LocalSeats.shared.next(seats: seats, index: Int32(from + i), minFilled: Int32(few)))
                                if penyusup { penyusupSeatsText = text } else if werewolf { werewolfSeatsText = text } else { kataSeatsText = text }
                            }
                        }
                    }
                }
            }
            if kata && nearby {
                SettingRow(label: "Players") {
                    Segmented(
                        options: (KataSettings.minPlayers...kataMax).map { ($0, LocalizedStringKey("\($0)"), nil) },
                        selection: Binding(get: { kataSeats }, set: { kataTarget = $0 }),
                        label: "Players"
                    )
                }
            }
            // An online room asks for its seats on the next screen.
            if urut && nearby && !online {
                SettingRow(label: "Players") {
                    Segmented(
                        options: (UrutSettings.minPlayers...urutMax).map { ($0, LocalizedStringKey("\($0)"), nil) },
                        selection: Binding(get: { urutRoomSeats }, set: { urutTarget = $0 }),
                        label: "Players"
                    )
                }
            }
            if urut && !nearby {
                SettingRow(label: "Players") {
                    VStack(spacing: 8 * s) {
                        // Six tiles in one row are too narrow for their labels.
                        ForEach([0, 3], id: \.self) { from in
                            SeatTiles(
                                seats: Array(seats[from..<from + 3]),
                                colors: Array(tileColors[from..<from + 3]),
                                tappable: from == 0 ? [1, 2] : [0, 1, 2],
                                first: from
                            ) { i in
                                urutSeatsText = LocalSeats.shared.encode(seats: LocalSeats.shared.next(seats: seats, index: Int32(from + i), allowEmpty: true))
                            }
                        }
                    }
                }
            }
            // In a nearby room everyone who joins plays, up to 4.
            if balok && !nearby {
                SettingRow(label: "Players") {
                    SeatTiles(
                        seats: seats,
                        colors: tileColors,
                        tappable: [1, 2, 3]
                    ) { i in
                        balokSeatsText = LocalSeats.shared.encode(seats: LocalSeats.shared.next(seats: seats, index: Int32(i), allowEmpty: true))
                    }
                }
            } else if gaple && !nearby && !werewolf {
                SettingRow(label: "Players") {
                    // The first seat is always a person; the others are a person, a computer or empty.
                    SeatTiles(
                        seats: seats,
                        colors: tileColors,
                        tappable: [1, 2, 3]
                    ) { i in
                        gapleSeatsText = LocalSeats.shared.encode(seats: GapleSettings.tap(seats, index: i))
                    }
                }
            } else if !nearby && !werewolf && !penyusup && !kata && !balok && !urut {
                SettingRow(label: "Players") {
                    SeatTiles(
                        seats: seats,
                        colors: tileColors,
                        tappable: multi ? Set(seats.indices) : [1]
                    ) { i in
                        if ludo {
                            ludoSeatsText = LocalSeats.shared.encode(seats: LocalSeats.shared.next(seats: seats, index: Int32(i), allowEmpty: true))
                        } else if ular {
                            ularSeatsText = LocalSeats.shared.encode(seats: LocalSeats.shared.next(seats: seats, index: Int32(i), allowEmpty: true))
                        } else if kapal {
                            kapalSeatsText = LocalSeats.shared.encode(seats: LocalSeats.shared.next(seats: seats, index: Int32(i), allowEmpty: false))
                        } else {
                            congklakSeatsText = LocalSeats.shared.encode(seats: LocalSeats.shared.next(seats: seats, index: Int32(i), allowEmpty: false))
                        }
                    }
                }
            }
            if !nearby {
                SettingRow(label: "Player colors") {
                    SeatColorPicker(seatColors: seatColors, count: colorOrder.count, party: party) { seat, color in
                        let text = PlayColors.picking(colorOrder, seat: seat, color: color)
                        if party { partyColorsText = text } else if ludo { pawnColorsText = text } else { boardColorsText = text }
                    }
                    .id(game)
                }
            }
            // What this choice means. The buttons that start a game sit on the board preview.
            // Online rules move to the Create room screen.
            SettingRow(label: !multi && !gaple && !werewolf && !penyusup && !kata && !urut && !nearby && computers > 0 ? "Level" : nil) {
                VStack(alignment: .leading, spacing: 8 * s) {
                    if kata {
                        detail(online ? "kata.detail_online" : nearby ? "kata.detail_nearby"
                            : computers == 0 ? "kata.detail_pass" : people == 1 ? "kata.detail_computer" : "kata.detail_mixed")
                    } else if urut {
                        detail(online ? "urut.detail_online" : nearby ? "urut.detail_nearby"
                            : computers == 0 ? "urut.detail_phone" : people == 1 ? "urut.detail_computer" : "urut.detail_mixed")
                    } else if online {
                        detail(werewolf ? "Up to 8 phones over the internet, each role hidden on its phone"
                            : penyusup ? "3–8 players online; the word is only on each phone"
                            : gaple ? "Up to 4 phones over the internet, each hand on its own phone"
                            : balok ? "Up to 4 phones over the internet, one shared board"
                            : multi ? "Up to 4 phones over the internet, friends anywhere"
                            : kapal ? "2 phones over the internet, friends anywhere" : "Over the internet, friends anywhere")
                    } else if nearby && penyusup {
                        detail("3–8 phones over Wi‑Fi, 3–4 over Bluetooth")
                    } else if lan || (nearby && werewolf) {
                        detail("Wi‑Fi or hotspot, no internet")
                    } else if nearby {
                        detail(gaple ? "Up to 4 phones over Bluetooth, each hand on its own phone"
                            : balok ? "Up to 4 phones over Bluetooth, one shared board"
                            : multi ? "Up to 4 phones over Bluetooth, no internet"
                            : kapal ? "2 phones over Bluetooth, no internet" : "Bluetooth, no internet")
                    } else if werewolf {
                        detail(people == 1 ? "You against computers. Roles stay hidden on this phone."
                            : "Pass the phone each night; by day, talk face to face.")
                    } else if penyusup {
                        detail(computers == 0 ? "Pass the phone to peek at the word, then give clues out loud."
                            : people > 1 ? "Pass the phone between people; clues are ready-made."
                            : "You against computers, with ready-made clues.")
                    } else if balok && computers > 0 {
                        Segmented(options: [(0, "Easy", nil), (1, "Medium", nil), (2, "Hard", nil)], selection: $balokLevel, label: "Difficulty")
                    } else if balok {
                        detail(computers == 0 ? "People take turns on this phone." : "People and computers on this phone.")
                    } else if gaple {
                        detail(people == 1 ? "You against the computer. Hands stay hidden."
                            : computers == 0 ? "Pass the phone round; a cover hides each hand."
                            : "Pass the phone round; computers play on their own.")
                    } else if kapal && computers > 0 {
                        Segmented(options: [(0, "Easy", nil), (1, "Medium", nil), (2, "Hard", nil)], selection: $kapalLevel, label: "Difficulty")
                    } else if kapal {
                        detail("Two players, taking turns on one phone")
                    } else if !multi && computers > 0 {
                        Segmented(options: [(0, "Easy", nil), (1, "Medium", nil), (2, "Hard", nil)], selection: $congklakLevel, label: "Difficulty")
                    } else if !multi {
                        detail("Two players, taking turns on one phone")
                    } else if computers == 0 {
                        detail("Pass the phone round; everyone rolls on their turn.")
                    } else if people == 1 {
                        detail("You against the computer.")
                    } else {
                        detail("Pass the phone round; computers roll on their own.")
                    }
                }
            }
            if !online { GameRoomOptions(rules: rules(for: game), onPhone: !nearby, onCard: true) }
        }
        .padding(.leading, 18 * s)
        .padding(.trailing, 14 * s)
        .padding(.vertical, 14 * s)
        .frame(maxWidth: .infinity, alignment: .leading)
        .clay(RoundedRectangle(cornerRadius: 20 * s))
    }

    /// Words on the preview buttons. Passed into the game card in the same update as
    /// "Play on", so Nearby and Online change the buttons immediately.
    private var playJoinKey: String? {
        switch place {
        case .phone: nil
        case .online: "Join a room"
        case .nearby: "Join"
        }
    }

    private var playStartKey: String {
        place == .phone ? "Start" : "Create room"
    }

    private func detail(_ text: LocalizedStringKey) -> some View {
        Text(text).font(Theme.font(14 * s, .semibold)).foregroundStyle(Theme.muted).lineLimit(2)
            .fixedSize(horizontal: false, vertical: true)
    }

    /// Ular tangga's seat tiles; before the tiles the card stored a player count, which becomes
    /// that many people.
    private var ularSeats: [LocalSeat] {
        let people = UlarTanggaSettings.players
        let fallback = (0..<4).map { $0 < people ? LocalSeat.person : LocalSeat.empty }
        return LocalSeats.shared.decode(text: ularSeatsText.isEmpty ? nil : ularSeatsText, size: 4, fallback: fallback)
    }

    /// Bluetooth holds the host and three guests; larger tables need Wi‑Fi or online.
    private var penyusupMax: Int {
        place == .nearby && nearbyLink == .bluetooth ? PenyusupSettings.maxBluetoothPlayers : PenyusupSettings.maxPlayers
    }

    private var penyusupSeats: Int { min(PenyusupSettings.clamp(penyusupTarget), penyusupMax) }

    private var kataMax: Int {
        place == .nearby && nearbyLink == .bluetooth ? KataSettings.maxBluetoothPlayers : KataSettings.maxPlayers
    }

    private var kataSeats: Int { min(KataSettings.clamp(kataTarget), kataMax) }

    private var urutMax: Int {
        place == .nearby && nearbyLink == .bluetooth ? UrutSettings.maxBluetoothPlayers : UrutSettings.maxPlayers
    }

    private var urutRoomSeats: Int { min(UrutSettings.clamp(urutTarget), urutMax) }

    /// Who sits at this phone in the games without pawns.
    private var partySeats: [LocalSeat] {
        switch game {
        case .kata: KataSettings.seats(kataSeatsText)
        case .urut: urutSeats
        case .penyusup: PenyusupSettings.seats(penyusupSeatsText)
        default: WerewolfSettings.seats(werewolfSeatsText)
        }
    }

    /// The table has no empty seats, so its colours skip them too.
    private func tableColors(_ seats: [LocalSeat]) -> [Int] {
        PlayColors.seats(seats, PlayColors.party(partyColorsText)).filter { $0 >= 0 }
    }

    private var urutSeats: [LocalSeat] { UrutSettings.seats(urutSeatsText) }

    private var gapleSeats: [LocalSeat] { GapleSettings.seats(gapleSeatsText) }

    private var congklakSeats: [LocalSeat] { CongklakSettings.seats(congklakSeatsText) }

    private var kapalSeats: [LocalSeat] { PerangKapalSettings.seats(kapalSeatsText) }

    private var balokSeats: [LocalSeat] { BalokSettings.seats(balokSeatsText) }

    /// Ludo's seat tiles. The first two start as people; empty seats are skipped.
    private var ludoSeats: [LocalSeat] {
        let fallback = (0..<4).map { $0 < 2 ? LocalSeat.person : LocalSeat.empty }
        return LocalSeats.shared.decode(text: ludoSeatsText.isEmpty ? nil : ludoSeatsText, size: 4, fallback: fallback)
    }

    private func gameId(_ menu: MenuGame) -> String {
        switch menu {
        case .ludo: LudoGame.shared.id
        case .perangKapal: PerangKapalGame.shared.id
        case .gaple: GapleGame.shared.id
        case .werewolf: WerewolfGame.shared.id
        case .penyusup: PenyusupSettings.gameId
        case .kata: KataSettings.gameId
        case .urut: UrutSettings.gameId
        case .balok: BalokGame.shared.id
        case .ularTangga: UlarTanggaGame.shared.id
        case .congklak: CongklakGame.shared.id
        }
    }

    private func roomGame(_ id: String) -> NearbyRoom.Game {
        if id == LudoGame.shared.id { return .ludo }
        if id == PerangKapalGame.shared.id { return .perangKapal }
        if id == GapleGame.shared.id { return .gaple }
        if id == WerewolfGame.shared.id { return .werewolf }
        if id == PenyusupSettings.gameId { return .penyusup }
        if id == KataSettings.gameId { return .kata }
        if id == UrutSettings.gameId { return .urut }
        if id == BalokGame.shared.id { return .balok }
        if id == UlarTanggaGame.shared.id { return .ularTangga }
        return .congklak
    }

    private func rules(for id: String) -> RoomRules {
        if id == LudoGame.shared.id { return .ludo }
        if id == PerangKapalGame.shared.id { return .perangKapal }
        if id == GapleGame.shared.id { return .gaple }
        if id == WerewolfGame.shared.id { return .werewolf }
        if id == PenyusupSettings.gameId { return .penyusup }
        if id == KataSettings.gameId { return .kata }
        if id == UrutSettings.gameId { return .urut }
        if id == BalokGame.shared.id { return .balok }
        if id == UlarTanggaGame.shared.id { return .ularTangga }
        return .congklak
    }

    private func rules(for menu: MenuGame) -> RoomRules {
        switch menu {
        case .ludo: .ludo
        case .perangKapal: .perangKapal
        case .gaple: .gaple
        case .werewolf: .werewolf
        case .penyusup: .penyusup
        case .kata: .kata
        case .urut: .urut
        case .balok: .balok
        case .ularTangga: .ularTangga
        case .congklak: .congklak
        }
    }

    private func start() {
        if place == .online {
            quickMatchGame = gameId(game)
            creatingOnlineRoom = true
            return
        }
        if place == .phone && game == .werewolf { return startWerewolf() }
        if place == .phone && game == .penyusup { return startPenyusup() }
        if place == .phone && game == .kata {
            return startKata(KataSettings.seats(kataSeatsText))
        }
        if place == .nearby {
            let useLan = game == .werewolf || nearbyLink == .wifi
            room = NearbyRoom.host(game: roomGame(gameId(game)), lan: useLan, seats: game == .penyusup ? penyusupSeats : game == .kata ? kataSeats : game == .urut ? urutRoomSeats : nil)
            return
        }
        if game == .urut { return startUrut() }
        if game == .balok { return startBalok() }
        if game == .gaple { return startGaple() }
        if game == .ludo { return startLudo() }
        if game == .perangKapal { return startPerangKapal(computer: kapalSeats.contains(.computer), level: PerangKapalSettings.level(kapalLevel)) }
        if game == .ularTangga { return startUlarTangga() }
        if congklakSeats.contains(.computer) { startVsComputer(CongklakSettings.level(congklakLevel)) } else { startPassAndPlay() }
    }

    private func startPenyusup() {
        let seats = PenyusupSettings.seats(penyusupSeatsText)
        let people = seats.filter { $0 == .person }.count
        let you = String(localized: "You", bundle: .app)
        let bots = ComputerNames.pick(seats.filter { $0 == .computer }.count, avoiding: [you])
        penyusupTable = PenyusupHostTable.onPhone(
            seats: seats, colors: tableColors(seats),
            personName: { n in people == 1 ? you : String(localized: "Player \(n)", bundle: .app) },
            computerName: { n in bots[n - 1] }
        )
    }

    /// The computers that fill in for an online match.
    private func startPenyusup(quickMatch players: Int) {
        let you = String(localized: "You", bundle: .app)
        let bots = ComputerNames.pick(players - 1, avoiding: [you])
        penyusupTable = PenyusupHostTable.vsComputer(you: you, players: players) { n in bots[n - 1] }
    }

    private func startWerewolf() {
        let seats = WerewolfSettings.seats(werewolfSeatsText)
        let people = seats.filter { $0 == .person }.count
        let you = String(localized: "You", bundle: .app)
        let bots = ComputerNames.pick(seats.filter { $0 == .computer }.count, avoiding: [you])
        werewolfTable = WerewolfHostTable.onPhone(
            seats: seats, colors: tableColors(seats),
            personName: { n in people == 1 ? you : String(localized: "Player \(n)", bundle: .app) },
            computerName: { n in bots[n - 1] }
        )
    }

    private func startUrut() {
        let seats = urutSeats
        let people = seats.filter { $0 == .person }.count
        let you = String(localized: "You", bundle: .app)
        let bots = ComputerNames.pick(seats.filter { $0 == .computer }.count, avoiding: [you])
        urutTable = UrutHostTable.onPhone(
            seats: seats, rules: UrutSettings.rules, colors: tableColors(seats),
            personName: { n in people == 1 ? you : String(localized: "Player \(n)", bundle: .app) },
            computerName: { n in bots[n - 1] }
        )
    }

    private func startKata(_ seats: [LocalSeat]) {
        let people = seats.filter { $0 == .person }.count
        let you = String(localized: "You", bundle: .app)
        let bots = ComputerNames.pick(seats.filter { $0 == .computer }.count, avoiding: [you])
        kataTable = KataHostTable.onPhone(
            seats: seats, rules: KataSettings.rules, colors: tableColors(seats),
            personName: { n in people == 1 ? you : String(localized: "Player \(n)", bundle: .app) },
            computerName: { n in bots[n - 1] }
        )
    }

    /// The computers that fill in for an online match, with its rules.
    private func startKata(quickMatch players: Int) {
        let you = String(localized: "You", bundle: .app)
        let bots = ComputerNames.pick(players - 1, avoiding: [you])
        kataTable = KataHostTable.vsComputer(you: you, players: players, rules: StandardRules.shared.kataBerantai) { n in bots[n - 1] }
    }

    private func startVsComputer(_ level: CongklakBot.Level) {
        let name = switch level {
        case .easy: String(localized: "Easy", bundle: .app)
        case .hard: String(localized: "Hard", bundle: .app)
        default: String(localized: "Medium", bundle: .app)
        }
        let you = String(localized: "You", bundle: .app)
        passAndPlay = HostTable.vsComputer(
            you: you, computer: ComputerNames.next(avoiding: [you]),
            level: level, levelName: name, colors: phoneColors(congklakSeats)
        )
    }

    private func localPlayers(_ seats: [LocalSeat]) -> [LocalPlayer] {
        let computers = seats.filter { $0 == .computer }.count
        let people = seats.filter { $0 == .person }.count
        let you = String(localized: "You", bundle: .app)
        let colorNames = PlayColors.pawnNames
        let seatColors = phoneColors(seats)
        let botNames = ComputerNames.pick(computers, avoiding: [you] + colorNames)
        var nextComputer = 0
        var players: [LocalPlayer] = []
        for (i, kind) in seats.enumerated() {
            let color = seatColors[i]
            guard color >= 0 else { continue }
            switch kind {
            case .computer:
                players.append(LocalPlayer(name: botNames[nextComputer], computer: true, color: color))
                nextComputer += 1
            case .person:
                // A lone person is "You"; people passing the phone go by their pawn colour.
                let name = people == 1 ? you : colorNames[color]
                players.append(LocalPlayer(name: name, computer: false, color: color))
            default: break
            }
        }
        return players
    }

    private func startUlarTangga() {
        ularTable = UlarTanggaHostTable.local(players: localPlayers(ularSeats))
    }

    private func startLudo() {
        ludoTable = LudoHostTable.local(players: localPlayers(ludoSeats))
    }

    private func startPerangKapal(computer: Bool, level: PerangKapalBot.Level = .normal) {
        let name = switch level {
        case .easy: String(localized: "Easy", bundle: .app)
        case .hard: String(localized: "Hard", bundle: .app)
        default: String(localized: "Medium", bundle: .app)
        }
        let colors = phoneColors(kapalSeats)
        let you = String(localized: "You", bundle: .app)
        perangKapalTable = computer
            ? PerangKapalHostTable.vsComputer(
                you: you, computer: ComputerNames.next(avoiding: [you]),
                level: level, levelName: name, colors: colors)
            : PerangKapalHostTable.passAndPlay(
                names: [String(localized: "Player 1", bundle: .app), String(localized: "Player 2", bundle: .app)],
                colors: colors)
    }

    private func startBalok() {
        let seats = balokSeats
        let computers = seats.filter { $0 == .computer }.count
        let people = seats.filter { $0 == .person }.count
        let you = String(localized: "You", bundle: .app)
        let level: BalokBot.Level = switch balokLevel {
        case 0: .easy
        case 2: .hard
        default: .normal
        }
        let colors = phoneColors(seats)
        let bots = ComputerNames.pick(computers, avoiding: [you])
        balokTable = BalokHostTable.onPhone(
            seats: seats,
            personName: { n in people == 1 ? you : String(localized: "Player \(n)", bundle: .app) },
            computerName: { n in bots[n - 1] },
            level: level,
            colors: colors
        )
    }

    private func startGaple() {
        let seats = gapleSeats
        let computers = seats.filter { $0 == .computer }.count
        let people = seats.filter { $0 == .person }.count
        let you = String(localized: "You", bundle: .app)
        let bots = ComputerNames.pick(computers, avoiding: [you])
        gapleTable = GapleHostTable.onPhone(
            seats: seats,
            personName: { n in people == 1 ? you : String(localized: "Player \(n)", bundle: .app) },
            computerName: { n in bots[n - 1] },
            colors: phoneColors(seats)
        )
    }

    /// The colour order of the board game on the card.
    private var boardOrder: [Int] {
        game == .ludo ? PlayColors.pawns(pawnColorsText) : PlayColors.board(boardColorsText, pawnText: pawnColorsText)
    }

    /// Pawn colours for a this-phone game, one per seat (`-1` when the seat is empty).
    private func phoneColors(_ seats: [LocalSeat]) -> [Int] {
        PlayColors.seats(seats, boardOrder)
    }

    private func startPassAndPlay() {
        passAndPlay = HostTable.passAndPlay(names: [String(localized: "Player 1", bundle: .app), String(localized: "Player 2", bundle: .app)], colors: phoneColors(congklakSeats))
    }
}

/// Bottom of the menu column in the scroll view's coordinates. iOS 17 only; it moves as you scroll.
private struct MenuContentMaxYKey: PreferenceKey {
    static var defaultValue: CGFloat = 0
    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) {
        value = max(value, nextValue())
    }
}

/// Height of the menu scroll, in the same space as the more-below chevron.
private struct MenuScrollHeightKey: PreferenceKey {
    static var defaultValue: CGFloat = 0
    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) {
        value = max(value, nextValue())
    }
}

/// Bottom of Start in the menu scroll's coordinate space.
private struct MenuStartBottomKey: PreferenceKey {
    static var defaultValue: CGFloat = 0
    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) {
        value = max(value, nextValue())
    }
}

/// Height of that same scroll view. iOS 17 only.
private struct MenuViewportKey: PreferenceKey {
    static var defaultValue: CGFloat = 0
    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) {
        value = max(value, nextValue())
    }
}

/// Shows the menu chevron only while more than a few points of the column are still below the fold.
/// The old frame check did not follow the scroll offset, so the chevron stayed up at the bottom.
private struct MenuMoreBelowModifier: ViewModifier {
    @Binding var moreBelow: Bool
    @State private var viewport: CGFloat = 0
    @State private var contentMaxY: CGFloat = 0

    /// Leftover points that still count as the end. A hair of remainder used to keep the chevron up.
    static let slop: CGFloat = 8

    @ViewBuilder
    func body(content: Content) -> some View {
        if #available(iOS 18, *) {
            content.onScrollGeometryChange(for: Bool.self, of: Self.hasMore(_:)) { _, more in
                moreBelow = more
            }
        } else {
            content
                .coordinateSpace(name: "menuMore")
                .background {
                    GeometryReader { geo in
                        Color.clear.preference(key: MenuViewportKey.self, value: geo.size.height)
                    }
                }
                .onPreferenceChange(MenuViewportKey.self) { height in
                    viewport = height
                    publish()
                }
                .onPreferenceChange(MenuContentMaxYKey.self) { maxY in
                    contentMaxY = maxY
                    publish()
                }
        }
    }

    private func publish() {
        moreBelow = viewport > 0 && contentMaxY > viewport + Self.slop
    }

    @available(iOS 18, *)
    private static func hasMore(_ geo: ScrollGeometry) -> Bool {
        guard geo.containerSize.height > 0, geo.contentSize.height > 0 else { return false }
        // Still past the visible rect. At the end this is zero or negative.
        let uncovered = geo.contentSize.height - geo.visibleRect.maxY
        if uncovered <= slop { return false }
        // The offset agrees: once the column can't scroll further, hide the chevron
        // even if the rect stops a few points short of the content.
        let minOffset = -geo.contentInsets.top
        let maxOffset = geo.contentSize.height - geo.containerSize.height + geo.contentInsets.bottom
        return maxOffset - minOffset > slop && geo.contentOffset.y < maxOffset - slop
    }
}

/// "Remove ads" beside the banner where the ad is: the cards above keep the full height.
/// The price shows in the App Store sheet, not on the button. Shown whenever ads are on —
/// don't wait for a price string (closed testers / slow StoreKit). Same as Android.
/// Portrait passes [lines] 2 so the label wraps and the banner gets the leftover width.
private struct RemoveAdsButton: View {
    var lines: Int = 1
    @ObservedObject private var ads = Ads.shared
    @Environment(\.uiScale) private var s

    var body: some View {
        if !ads.removed && ads.started {
            Button(action: ads.buyRemoveAds) {
                Text("Remove ads").font(Theme.font(14 * s)).foregroundStyle(Theme.accent)
                .lineLimit(lines)
                .multilineTextAlignment(.center)
                .minimumScaleFactor(0.85)
                .padding(.horizontal, (lines > 1 ? 10 : 14) * s)
                .frame(width: lines > 1 ? 72 * s : nil)
                .frame(height: (lines > 1 ? 52 : 50) * s)
                .clay(RoundedRectangle(cornerRadius: 14 * s), size: .control, border: Theme.accent)
            }
            .buttonStyle(.plain)
        }
    }
}

/// Where the game is played; the play card's first choice.
private enum Place { case phone, nearby, online }

/// Nearby radio: Bluetooth (default) or Wi‑Fi/hotspot (docs/decisions.md).
private enum NearbyLink { case bluetooth, wifi }

/// A dot per filled seat on this phone in its colour. Tapping one opens the colours for that
/// seat; a colour another seat plays shows that seat's number, and picking it switches the two.
/// `seatColors` is `-1` at empty seats. Same as Android.
private struct SeatColorPicker: View {
    let seatColors: [Int]
    let count: Int
    let party: Bool
    let onPick: (Int, Int) -> Void
    @State private var chosen: Int?
    @Environment(\.uiScale) private var s

    private var names: [String] {
        let red = String(localized: "Red", bundle: .app), blue = String(localized: "Blue", bundle: .app)
        let green = String(localized: "Green", bundle: .app), yellow = String(localized: "Yellow", bundle: .app)
        return party
            ? [blue, red, green, String(localized: "Purple", bundle: .app), yellow, String(localized: "Teal", bundle: .app),
               String(localized: "Pink", bundle: .app), String(localized: "Gray", bundle: .app)]
            : PlayColors.pawnNames
    }

    var body: some View {
        let filled = seatColors.indices.filter { seatColors[$0] >= 0 }
        let open = chosen.flatMap { filled.contains($0) ? $0 : nil }
        VStack(spacing: 6 * s) {
            dots(filled.count) { i in
                let seat = filled[i]
                dot(seatColors[seat], text: "\(i + 1)", ring: seat == open,
                    label: "\(String(localized: "Seat \(i + 1)", bundle: .app)), \(names[seatColors[seat]])") {
                    chosen = seat == open ? nil : seat
                }
            }
            if let open {
                dots(count) { c in
                    let holder = filled.firstIndex { seatColors[$0] == c }
                    let mine = seatColors[open] == c
                    dot(c, text: mine ? "✓" : holder.map { "\($0 + 1)" } ?? "", ring: mine,
                        label: mine ? String(localized: "\(names[c]), chosen", bundle: .app)
                            : holder.map { String(localized: "\(names[c]), switch with seat \($0 + 1)", bundle: .app) } ?? names[c]) {
                        onPick(open, c)
                    }
                }
                .clay(RoundedRectangle(cornerRadius: 14 * s), fill: Theme.surfaceSoft, size: .tile)
            }
        }
    }

    /// Up to eight in one row, each in an equal share of eight so both rows line up.
    private func dots(_ n: Int, @ViewBuilder _ content: @escaping (Int) -> some View) -> some View {
        HStack(spacing: 0) {
            ForEach(0..<PlayColors.partyCount, id: \.self) { i in
                ZStack { if i < n { content(i) } }.frame(maxWidth: .infinity).frame(height: 44 * s)
            }
        }
    }

    private func dot(_ c: Int, text: String, ring: Bool, label: String, action: @escaping () -> Void) -> some View {
        let color = party ? partyColor(c) : pawnColor(c)
        return Button { Sounds.shared.play(.tap); action() } label: {
            ZStack {
                Circle().fill(color).padding(ring ? 4 * s : 0)
                if ring { Circle().strokeBorder(Theme.ink, lineWidth: 2) }
                Text(verbatim: text).font(Theme.font(13 * s, .black)).foregroundStyle(inkOn(color))
            }
            .frame(width: 34 * s, height: 34 * s)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
        .accessibilityAddTraits(ring ? .isSelected : [])
    }

    private func inkOn(_ color: Color) -> Color {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        UIColor(color).getRed(&r, green: &g, blue: &b, alpha: &a)
        return (0.3 * r + 0.59 * g + 0.11 * b) > 0.5 ? Theme.inkOnLight : .white
    }
}

/// One tile per seat of a game on this phone: a person, a computer, or empty (dashed). A tap on
/// a seat in `tappable` moves it on (see `LocalSeats.next`). Same as Android.
private struct SeatTiles: View {
    let seats: [LocalSeat]
    let colors: [Color]
    let tappable: Set<Int>
    /// Table index of the first tile, when a table takes several rows.
    var first = 0
    let onTap: (Int) -> Void
    @Environment(\.uiScale) private var s

    var body: some View {
        HStack(spacing: 8 * s) {
            ForEach(seats.indices, id: \.self) { i in tile(i) }
        }
    }

    private func tile(_ i: Int) -> some View {
        let kind = seats[i]
        let empty = kind == .empty
        let shape = RoundedRectangle(cornerRadius: 12 * s)
        let dash = StrokeStyle(lineWidth: 1.5, dash: [6 * s, 4 * s])
        let (label, icon): (LocalizedStringKey, String) = switch kind {
        case .person: ("Person", "person.2.fill")
        case .computer: ("Computer", "desktopcomputer")
        default: ("Empty", "plus")
        }
        return Button { Sounds.shared.play(.tap); onTap(i) } label: {
            VStack(spacing: 3 * s) {
                ZStack {
                    if empty {
                        Circle().stroke(Theme.border, style: dash)
                    } else {
                        Circle().fill(colors[i])
                    }
                    Image(systemName: icon).font(.system(size: 12 * s, weight: .bold))
                        .foregroundStyle(empty ? Theme.muted : light(colors[i]) ? Theme.inkOnLight : .white)
                }
                .frame(width: 28 * s, height: 28 * s)
                Text(label).font(Theme.font(12 * s, .bold)).foregroundStyle(empty ? Theme.muted : Theme.ink)
                    .lineLimit(1).minimumScaleFactor(0.8)
            }
            .padding(.horizontal, 4 * s)
            .frame(maxWidth: .infinity)
            .frame(height: 60 * s)
            .background {
                if empty { shape.stroke(Theme.line, style: dash) } else { Color.clear.clay(shape, fill: Theme.surfaceSoft, size: .tile) }
            }
            .contentShape(shape)
        }
        .buttonStyle(.plain)
        .disabled(!tappable.contains(i))
        .accessibilityLabel(Text("Seat \(first + i + 1)"))
        .accessibilityValue(Text(label))
        .accessibilityHint(tappable.contains(i) ? Text("Change") : Text(""))
    }

    /// Dark ink on a light circle (yellow pawn, seed), white on the rest.
    private func light(_ color: Color) -> Bool {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0
        UIColor(color).getRed(&r, green: &g, blue: &b, alpha: nil)
        return r * 0.3 + g * 0.59 + b * 0.11 > 0.6
    }
}

/// A small label above its control; no label keeps the rows' spacing. Same as Android.
/// Which game's rule controls the play card and the online create screen show.
enum RoomRules { case congklak, ularTangga, ludo, perangKapal, gaple, werewolf, penyusup, balok, kata, urut }

/// The game's rule options (ular tangga, ludo and congklak chips), saved as they change: on the
/// play card for this phone and nearby, on Create room online. Who goes first is a dice-off.
struct GameRoomOptions: View {
    let rules: RoomRules
    /// On this phone (not a room); gaple's partners then need four seats on the card.
    var onPhone = false
    /// On the play card, which shows Kata Berantai's word language under the place itself.
    var onCard = false
    @AppStorage(GapleSettings.seatsKey) private var gapleSeatsText = ""
    @AppStorage(GapleSettings.partnersKey) private var gaplePartners = false
    @AppStorage(GapleSettings.drawKey) private var gapleDraw = false
    @AppStorage(GapleSettings.matchKey) private var gapleMatch = true
    @AppStorage(PenyusupSettings.tilesKey) private var penyusupSeatsText = ""
    @AppStorage(PenyusupSettings.levelKey) private var penyusupLevel = 1
    @AppStorage(KataSettings.tilesKey) private var kataSeatsText = ""
    @AppStorage(KataSettings.levelKey) private var kataLevel = 1
    @AppStorage(UrutSettings.seatsKey) private var urutSeatsText = ""
    @AppStorage(UrutSettings.cardsKey) private var urutCards = UrutSettings.defaultCards
    @AppStorage(UrutSettings.levelKey) private var urutLevel = 1

    var body: some View {
        switch rules {
        case .gaple:
            Group {
                // Partners only make sense with four at the table; a room may fill to four.
                if !onPhone || !GapleSettings.seats(gapleSeatsText).contains(.empty) {
                    SettingRow(label: "Partners") {
                        Segmented(options: [(false, "Off", nil), (true, "Across 2 v 2", nil)], selection: $gaplePartners, label: "Partners")
                    }
                }
                // Drawing needs face-down tiles, so fewer than four at the table; a room may stay below four.
                if !onPhone || GapleSettings.seats(gapleSeatsText).contains(.empty) {
                    SettingRow(label: "Drawing") {
                        Segmented(options: [(false, "Off", nil), (true, "Until it fits", nil)], selection: $gapleDraw, label: "Drawing")
                    }
                }
                SettingRow(label: "Match to 250") {
                    Segmented(options: [(false, "Off", nil), (true, "On", nil)], selection: $gapleMatch, label: "Match to 250")
                }
                RuleHint(text: gapleMatch
                    ? "No tile fits? Pass. Scores add up; first to 250 wins."
                    : "No tile fits? Pass. One hand decides the winner.")
            }
        case .ularTangga:
            SettingRow(label: "Rules") { UlarTanggaOptionChips() }
        case .ludo:
            SettingRow(label: "Rules") { LudoOptionChips() }
        case .perangKapal:
            SettingRow(label: "Rules") { PerangKapalOptionChips() }
        case .werewolf:
            Group {
                SettingRow(label: "Level") {
                    WerewolfLevelPicker()
                }
                RuleHint(text: "No free-text chat — use claim chips and emotes, then vote.")
            }
        case .penyusup:
            // Nobody but people when the phone is passed around.
            if !onPhone || PenyusupSettings.seats(penyusupSeatsText).contains(.computer) {
                SettingRow(label: "Level") {
                    Segmented(options: [(0, "Easy", nil), (1, "Medium", nil), (2, "Hard", nil)], selection: $penyusupLevel, label: "Level")
                }
                RuleHint(text: "No typing — clues and quick talk are ready-made chips.")
            }
        case .kata:
            Group {
                if !onCard { KataLangRow() }
                if !onPhone || KataSettings.seats(kataSeatsText).contains(.computer) {
                    SettingRow(label: "Level") {
                        Segmented(options: [(0, "Easy", nil), (1, "Medium", nil), (2, "Hard", nil)], selection: $kataLevel, label: "Level")
                    }
                }
                RuleHint(text: "kata.hint")
            }
        case .urut:
            Group {
                let seats = UrutSettings.seats(urutSeatsText)
                let nine = !onPhone || UrutSettings.nineFits(seats)
                let cards: [(Int, LocalizedStringKey, String?)] = [(9, "urut.cards_9", nil), (12, "12", nil), (16, "urut.cards_16", nil)]
                SettingRow(label: "urut.cards") {
                    Segmented(
                        options: cards.filter { $0.0 != 9 || nine },
                        selection: Binding(get: { nine ? urutCards : max(urutCards, UrutSettings.defaultCards) }, set: { urutCards = $0 }),
                        label: "urut.cards"
                    )
                }
                if !onPhone || seats.contains(.computer) {
                    SettingRow(label: "Level") {
                        Segmented(options: [(0, "Easy", nil), (1, "Medium", nil), (2, "Hard", nil)], selection: $urutLevel, label: "Level")
                    }
                }
                RuleHint(text: "urut.hint")
            }
        case .balok:
            SettingRow(label: "Rules") { BalokOptionChips() }
        case .congklak:
            SettingRow(label: "Rules") { CongklakOptionChips() }
        }
    }
}

/// Words Kata Berantai accepts in games started here, apart from the app's language.
private struct KataLangRow: View {
    @AppStorage(KataSettings.langKey) private var lang = ""

    var body: some View {
        SettingRow(label: "kata.lang") {
            Segmented(
                options: [
                    (KataLang.shared.ID, "kata.lang_id", nil), (KataLang.shared.EN, "kata.lang_en", nil),
                    (KataLang.shared.BOTH, "kata.lang_both", nil),
                ],
                selection: Binding(get: { KataSettings.lang(lang) }, set: { lang = $0 }), label: "kata.lang"
            )
        }
    }
}

private struct SettingRow<Content: View>: View {
    let label: LocalizedStringKey?
    @ViewBuilder let content: Content
    @Environment(\.uiScale) private var s

    var body: some View {
        VStack(alignment: .leading, spacing: 4 * s) {
            Text(label ?? " ").font(Theme.font(13 * s, .bold)).foregroundStyle(Theme.muted).lineLimit(1)
                .accessibilityHidden(label == nil)
            content.frame(maxWidth: .infinity, minHeight: 44 * s, alignment: .leading)
        }
    }
}

/// Segmented picker on a track, the options sharing its full width: the chosen one is a
/// raised surface chip, with an optional SF Symbol before its text.
struct Segmented<T: Hashable>: View {
    let options: [(T, LocalizedStringKey, String?)]
    @Binding var selection: T
    let label: LocalizedStringKey
    @Environment(\.uiScale) private var s

    var body: some View {
        HStack(spacing: 2 * s) {
            ForEach(options.indices, id: \.self) { i in option(options[i]) }
        }
        .padding(3 * s)
        .clayInset(RoundedRectangle(cornerRadius: 12 * s))
        .accessibilityElement(children: .contain)
        .accessibilityLabel(Text(label))
    }

    private func option(_ o: (T, LocalizedStringKey, String?)) -> some View {
        let on = selection == o.0
        return Button { selection = o.0 } label: {
            HStack(spacing: 6 * s) {
                if let icon = o.2 {
                    Image(systemName: icon).font(.system(size: 13 * s, weight: .semibold))
                        .foregroundStyle(on ? Theme.accent : Theme.muted)
                }
                Text(o.1).font(Theme.font(14 * s)).foregroundStyle(on ? Theme.ink : Theme.muted)
            }
            .lineLimit(1)
            .minimumScaleFactor(0.75)
            .padding(.horizontal, 6 * s)
            .frame(maxWidth: .infinity)
            .frame(height: 38 * s)
            .background {
                if on { Color.clear.clay(RoundedRectangle(cornerRadius: 10 * s), fill: Theme.raised, size: .tile) }
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}

/// The games the left card switches between, until the game list exists. Same as Android.
enum MenuGame: CaseIterable {
    case congklak, ularTangga, ludo, perangKapal, gaple, werewolf, penyusup, balok, kata, urut

    var title: LocalizedStringKey {
        switch self {
        case .congklak: "Congklak"
        case .ularTangga: "Snakes & ladders"
        case .ludo: "Ludo"
        case .perangKapal: "Perang kapal"
        case .gaple: "Gaple"
        case .werewolf: "Werewolf"
        case .penyusup: "Impostor"
        case .kata: "kata.title"
        case .urut: "urut.title"
        case .balok: "Balok"
        }
    }
    /// The shared game id, as the relay knows it.
    var id: String {
        switch self {
        case .congklak: CongklakGame.shared.id
        case .ularTangga: UlarTanggaGame.shared.id
        case .ludo: LudoGame.shared.id
        case .perangKapal: PerangKapalGame.shared.id
        case .gaple: GapleGame.shared.id
        case .werewolf: WerewolfGame.shared.id
        case .penyusup: PenyusupSettings.gameId
        case .kata: KataSettings.gameId
        case .urut: UrutSettings.gameId
        case .balok: BalokGame.shared.id
        }
    }
    var players: LocalizedStringKey {
        switch self {
        case .congklak, .perangKapal: "2 players"
        case .werewolf: "5–8 players"
        case .penyusup: "3–8 players"
        case .kata: "kata.card_players"
        case .urut: "urut.card_players"
        default: "2–4 players"
        }
    }
    var tagline: LocalizedStringKey {
        switch self {
        case .congklak: "Gather the most seeds in your store."
        case .ularTangga: "Climb the ladders, dodge the snakes."
        case .ludo: "Race your four tokens home."
        case .perangKapal: "Sink the fleet."
        case .gaple: "Match the ends, empty your hand."
        case .werewolf: "Find the wolves before they outnumber the village."
        case .penyusup: "One player doesn't know the word. Find them."
        case .kata: "kata.card_tagline"
        case .urut: "urut.card_tagline"
        case .balok: "Clear a full line."
        }
    }
    var face: Color {
        switch self {
        case .congklak: Theme.wood
        case .ularTangga: Color(hex: 0x4F8A3B)
        case .ludo: Color(hex: 0x3D6EB5)
        case .perangKapal: Color(hex: 0x1B4F72)
        case .gaple: Color(hex: 0x7B2D3B)
        case .werewolf: Color(hex: 0x1A2332)
        case .penyusup: Color(hex: 0x3B2752)
        case .kata: Color(hex: 0x1F6B63)
        case .urut: Color(hex: 0x3A332D)
        case .balok: Theme.wood
        }
    }
    var edge: Color {
        switch self {
        case .congklak: Theme.woodShadow
        case .ularTangga: Color(hex: 0x3B6A2B)
        case .ludo: Color(hex: 0x2A5085)
        case .perangKapal: Color(hex: 0x123A54)
        case .gaple: Color(hex: 0x5A1F2B)
        case .werewolf: Color(hex: 0x121A26)
        case .penyusup: Color(hex: 0x2A1B3C)
        case .kata: Color(hex: 0x154B45)
        case .urut: Color(hex: 0x26211D)
        case .balok: Theme.woodShadow
        }
    }
}

/// Clicks for the preview buttons. The words themselves are passed into the card.
private struct ActionWidthKey: PreferenceKey {
    static var defaultValue: CGFloat = 800
    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) { value = nextValue() }
}

final class PlayActionBar {
    var onJoin: () -> Void = {}
    var onStart: () -> Void = {}
}

/// The game tile on the home screen, with a picture of the real board; the arrows (or a
/// swipe) switch to the other game, and the play card on the right follows. The buttons
/// that start a game sit on this card's preview and follow the play card's choice.
private struct GameCard: View {
    @Binding var game: MenuGame
    var actions: PlayActionBar
    var joinKey: String?
    var startKey: String
    /// Called once the first board snapshot is on screen.
    let onReady: () -> Void
    @Environment(\.uiScale) private var s
    /// While set, that game's card is drawn under the loading screen and its picture is saved.
    /// Nil once every game has a picture, which is immediate after the first launch.
    @State private var baking: MenuGame? = PreviewStore.cardsReady ? nil : MenuGame.allCases.first
    /// The card on screen, counted without wrapping: it only grows or shrinks by one per
    /// slide, so the carousel loops past the last game smoothly, same as Android's pager.
    @State private var pos = 0
    /// How far the finger has dragged the cards.
    @State private var drag: CGFloat = 0
    /// True while a drag is live; it also resets when the system cancels the drag, which
    /// skips `onEnded`, so the cards can be put back.
    @GestureState private var dragging = false

    private static let all = MenuGame.allCases
    private static func game(at p: Int) -> MenuGame { all[((p % all.count) + all.count) % all.count] }

    var body: some View {
        ZStack(alignment: .topTrailing) {
            GeometryReader { geo in
                let stride = geo.size.width + 14 * s
                // The current card and its neighbours. Each keeps its identity (its position)
                // while it slides, so a slide is a plain offset animation. `game` is passed on
                // only when the slide has finished: changing it rebuilds the play card beside
                // it, which must not happen in the middle of the animation.
                ZStack {
                    if let baking {
                        GameCardFace(game: baking, actions: nil, joinKey: nil, startKey: "Start", onReady: { baked(baking) })
                            .frame(width: geo.size.width, height: geo.size.height)
                    } else {
                        ForEach(pos - 1...pos + 1, id: \.self) { p in
                            let t = min(abs(CGFloat(p - pos) + drag / stride), 1)
                            GameCardFace(
                                game: Self.game(at: p),
                                actions: Self.game(at: p) == game ? actions : nil,
                                joinKey: Self.game(at: p) == game ? joinKey : nil,
                                startKey: startKey,
                                onReady: {}
                            )
                                .frame(width: geo.size.width, height: geo.size.height)
                                // Neighbours ease smaller and fade a little, as on Android.
                                .scaleEffect(1 - 0.06 * t)
                                .opacity(1 - 0.28 * t)
                                .offset(x: CGFloat(p - pos) * stride + drag)
                        }
                    }
                }
                .contentShape(Rectangle())
                .gesture(
                    DragGesture(minimumDistance: 10)
                        .updating($dragging) { _, live, _ in live = true }
                        .onChanged { drag = $0.translation.width }
                        .onEnded { value in
                            let flick = value.predictedEndTranslation.width
                            let d = flick < -stride / 2 ? 1 : flick > stride / 2 ? -1 : 0
                            slide(d)
                        }
                )
                .onChange(of: dragging) { _, live in if !live && drag != 0 { slide(0) } }
                .task(id: baking) {
                    guard let baking else { return }
                    // A card that never draws must not hold the others. Its picture is tried again later.
                    try? await Task.sleep(for: .seconds(2.5))
                    if self.baking == baking { baked(baking) }
                }
            }
            // The arrows stay put above the sliding cards.
            HStack(spacing: 6 * s) {
                arrow("chevron.left", label: "Previous game") { slide(-1) }
                arrow("chevron.right", label: "Next game") { slide(1) }
            }
            .padding(.top, 12 * s)
            .padding(.trailing, 10 * s)
        }
        .clipShape(RoundedRectangle(cornerRadius: 22 * s))
        .frame(maxHeight: .infinity)
        .onAppear {
            pos = Self.all.firstIndex(of: game)!
            if baking == nil { onReady() }
        }
        .task {
            while !Task.isCancelled {
                GamesPlayedSender.shared.send()
                InstallReport.shared.sync()
                await PlayersOnline.shared.refresh()
                guard (try? await Task.sleep(for: .seconds(60))) != nil else { return }
            }
        }
        // A change from outside: slide the short way to it.
        .onChange(of: game) { _, g in
            let here = Self.game(at: pos)
            guard g != here else { return }
            let n = Self.all.count
            var d = (Self.all.firstIndex(of: g)! - Self.all.firstIndex(of: here)! + n) % n
            if d > n / 2 { d -= n }
            withAnimation(.easeInOut(duration: 0.42)) { pos += d }
        }
    }

    /// Slides `d` cards (or back to rest for 0), then hands the new game to the menu.
    private func slide(_ d: Int) {
        let target = pos + d
        withAnimation(.easeInOut(duration: 0.42)) {
            pos = target
            drag = 0
        } completion: {
            // A later tap owns the update once it has started its own slide.
            guard pos == target else { return }
            let g = Self.game(at: target)
            if g != game { game = g }
        }
    }

    /// One game's picture is in. Draw the next, or open the menu once every game has one.
    private func baked(_ game: MenuGame) {
        let all = Self.all
        guard let i = all.firstIndex(of: game), baking == game else { return }
        if i + 1 < all.count {
            baking = all[i + 1]
        } else {
            baking = nil
            onReady()
        }
    }

    private func arrow(_ icon: String, label: LocalizedStringKey, action: @escaping () -> Void) -> some View {
        Button {
            Sounds.shared.play(.tap)
            action()
        } label: {
            Image(systemName: icon).font(.system(size: 15 * s, weight: .bold))
                .foregroundStyle(Color(hex: 0xFFF6E8))
                .frame(width: 34 * s, height: 34 * s)
                .background(Color.white.opacity(0.18), in: Circle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text(label))
    }
}

private struct GameCardFace: View {
    let game: MenuGame
    let actions: PlayActionBar?
    let joinKey: String?
    let startKey: String
    let onReady: () -> Void
    @Environment(\.uiScale) private var s
    @ObservedObject private var online = PlayersOnline.shared
    @ObservedObject private var language = Language.shared

    var body: some View {
        VStack(alignment: .leading, spacing: 10 * s) {
            // Room on the right for the arrows, which GameCard draws above the faces.
            VStack(alignment: .leading, spacing: 0) {
                Text(game.title).font(Theme.font(20 * s, .black)).foregroundStyle(Color(hex: 0xFFF6E8)).lineLimit(2)
                playersLine.font(Theme.font(13 * s, .bold)).foregroundStyle(Color(hex: 0xF3DDBE)).lineLimit(1)
            }
            .padding(.trailing, 80 * s)
            .frame(minHeight: 34 * s)
            Group {
                switch game {
                case .congklak: BoardPreview(onReady: onReady)
                case .ularTangga: UlarTanggaPreview(onReady: onReady)
                case .ludo: LudoPreview(onReady: onReady)
                case .perangKapal: PerangKapalPreview(onReady: onReady)
                case .gaple: GaplePreview(onReady: onReady)
                case .werewolf: WerewolfPreview(onReady: onReady)
                case .penyusup: PenyusupPreview(onReady: onReady)
                case .kata: KataPreview(onReady: onReady)
                case .urut: UrutPreview(onReady: onReady)
                case .balok: BalokPreview(onReady: onReady)
                }
            }
            .frame(maxWidth: .infinity, minHeight: 80 * s, maxHeight: .infinity)
            .clipShape(RoundedRectangle(cornerRadius: 14 * s))
            .overlay(alignment: .bottom) { previewActions }
            HStack(alignment: .lastTextBaseline, spacing: 10 * s) {
                Text(game.tagline)
                    .font(Theme.font(13 * s, .semibold))
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, alignment: .leading)
                if let played = online.played[game.id], played > 0 {
                    let count = GamesPlayed.shared.compact(count: played, indonesian: language.code == .id)
                    Text(played == 1 ? "\(count) play" : "\(count) plays").font(Theme.font(13 * s, .bold)).lineLimit(1).fixedSize()
                }
            }
            .foregroundStyle(Color(hex: 0xF3DDBE))
        }
        .padding(.leading, 16 * s)
        .padding(.trailing, 16 * s)
        .padding(.top, 12 * s)
        .padding(.bottom, 14 * s)
        .frame(maxHeight: .infinity)
        .background(
            RoundedRectangle(cornerRadius: 22 * s).fill(game.edge)
                .overlay(RoundedRectangle(cornerRadius: 22 * s).fill(game.face).padding(.bottom, 6 * s))
        )
    }

    /// Width of the button row; a narrow landscape card stacks Join above Create room.
    @State private var actionWidth: CGFloat = 800

    @ViewBuilder
    private var previewActions: some View {
        if let actions {
            // The landscape game card is about 236 pt wide, too narrow for Join and
            // Create room side by side. A wide portrait card keeps them on one row.
            let stack = joinKey != nil && actionWidth < 280 * s
            Group {
                if stack {
                    VStack(spacing: 8 * s) { previewActionButtons(actions) }
                } else {
                    HStack(spacing: 10 * s) { previewActionButtons(actions) }
                }
            }
            .frame(maxWidth: .infinity)
            .background {
                GeometryReader { geo in
                    Color.clear.preference(key: ActionWidthKey.self, value: geo.size.width)
                }
            }
            .onPreferenceChange(ActionWidthKey.self) { actionWidth = $0 }
            .padding(.horizontal, 8 * s)
            .padding(.bottom, 8 * s)
        }
    }

    @ViewBuilder
    private func previewActionButtons(_ actions: PlayActionBar) -> some View {
        if let join = joinKey {
            Button {
                actions.onJoin()
            } label: {
                Text(LocalizedStringKey(join)).frame(maxWidth: .infinity)
            }
            .buttonStyle(SecondaryButtonStyle(tint: Theme.muted))
        }
        Button {
            actions.onStart()
        } label: {
            Text(LocalizedStringKey(startKey)).frame(maxWidth: .infinity)
        }
        .buttonStyle(PrimaryButtonStyle())
    }

    private var playersLine: Text {
        let count = online.counts[game.id] ?? 0
        return count > 0 ? Text("\(Text(game.players)) · \(count) online") : Text(game.players)
    }
}

/// Perang kapal's rule option as a toggle chip, saved as it changes. Same as Android.
private struct PerangKapalOptionChips: View {
    @AppStorage(PerangKapalSettings.hitPlaysAgainKey) private var hitPlaysAgain = false
    /// Until the chip is tapped, the hint says how perang kapal is played.
    @State private var touched = false
    @Environment(\.uiScale) private var s

    var body: some View {
        VStack(alignment: .leading, spacing: 6 * s) {
            FlowRow(spacing: 6 * s) {
                Button { touched = true; hitPlaysAgain.toggle() } label: {
                    Text("Hit, go again").font(Theme.font(13 * s)).foregroundStyle(hitPlaysAgain ? Theme.accent : Theme.muted)
                        .lineLimit(1)
                        .padding(.horizontal, 12 * s)
                        .frame(height: 34 * s)
                        .clayChip(RoundedRectangle(cornerRadius: 10 * s), on: hitPlaysAgain)
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(hitPlaysAgain ? .isSelected : [])
            }
            RuleHint(text: hint)
        }
    }

    private var hint: LocalizedStringKey {
        if !touched { return "Classic · one shot each turn" }
        return hitPlaysAgain ? "A hit: you fire again." : "A hit: the next player goes."
    }
}

/// Balok's rule option as a toggle chip, saved as it changes. Same as Android.
private struct BalokOptionChips: View {
    @AppStorage(BalokSettings.clearPlaysAgainKey) private var clearPlaysAgain = false
    /// Until the chip is tapped, the hint says how balok is played.
    @State private var touched = false
    @Environment(\.uiScale) private var s

    var body: some View {
        VStack(alignment: .leading, spacing: 6 * s) {
            FlowRow(spacing: 6 * s) {
                Button { touched = true; clearPlaysAgain.toggle() } label: {
                    Text("Line, go again").font(Theme.font(13 * s)).foregroundStyle(clearPlaysAgain ? Theme.accent : Theme.muted)
                        .lineLimit(1)
                        .padding(.horizontal, 12 * s)
                        .frame(height: 34 * s)
                        .clayChip(RoundedRectangle(cornerRadius: 10 * s), on: clearPlaysAgain)
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(clearPlaysAgain ? .isSelected : [])
            }
            RuleHint(text: hint)
        }
    }

    private var hint: LocalizedStringKey {
        if !touched { return "Place a block. A full row or column clears. No piece fits, you are out." }
        return clearPlaysAgain ? "Clear a line: you play again." : "Clear a line: the next player goes."
    }
}

/// Congklak's rule options as toggle chips, saved as they change. Same shape as ular tangga.
private struct CongklakOptionChips: View {
    @AppStorage(CongklakSettings.tembakAfterStoreKey) private var tembakAfterStore = true
    @AppStorage(CongklakSettings.storeEndsTurnKey) private var storeEndsTurn = false
    /// The chip tapped last; its meaning shows under the chips. Same as Android.
    @State private var last: Int?
    @Environment(\.uiScale) private var s

    var body: some View {
        VStack(alignment: .leading, spacing: 6 * s) {
            FlowRow(spacing: 6 * s) {
                chip(0, "Past store", $tembakAfterStore)
                chip(1, "Next player", $storeEndsTurn)
            }
            RuleHint(text: hint)
        }
    }

    private var hint: LocalizedStringKey {
        switch last {
        case 0: tembakAfterStore
            ? "A capture (tembak) only counts once your seeds have passed your own store this turn."
            : "Capture anytime: your last seed in an empty hole on your side takes the seeds in the hole opposite."
        case 1: storeEndsTurn
            ? "Last seed in your store: the next player goes."
            : "Last seed in your store: you play again."
        default: "Tap a rule to turn it on or off; it is explained here."
        }
    }

    private func chip(_ index: Int, _ label: LocalizedStringKey, _ on: Binding<Bool>) -> some View {
        Button { last = index; on.wrappedValue.toggle() } label: {
            Text(label).font(Theme.font(13 * s)).foregroundStyle(on.wrappedValue ? Theme.accent : Theme.muted)
                .lineLimit(1)
                .padding(.horizontal, 12 * s)
                .frame(height: 34 * s)
                .clayChip(RoundedRectangle(cornerRadius: 10 * s), on: on.wrappedValue)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on.wrappedValue ? .isSelected : [])
    }
}

/// Ular tangga's rule options as toggle chips, saved as they change. Same as Android.
private struct UlarTanggaOptionChips: View {
    @AppStorage(UlarTanggaSettings.sixRollsAgainKey) private var sixRollsAgain = true
    @AppStorage(UlarTanggaSettings.sixToEnterKey) private var sixToEnter = false
    @AppStorage(UlarTanggaSettings.bounceBackKey) private var bounceBack = false
    @AppStorage(UlarTanggaSettings.firstFinishEndsKey) private var firstFinishEnds = false
    /// The chip tapped last; its meaning shows under the chips. Same as Android.
    @State private var last: Int?
    @Environment(\.uiScale) private var s

    var body: some View {
        VStack(alignment: .leading, spacing: 6 * s) {
            FlowRow(spacing: 6 * s) {
                chip(0, "6 rolls again", $sixRollsAgain)
                chip(1, "6 to start", $sixToEnter)
                chip(2, "Bounce off 100", $bounceBack)
                chip(3, "First to 100 ends", $firstFinishEnds)
            }
            RuleHint(text: hint)
        }
    }

    /// What the last tapped chip means now that it is on or off.
    private var hint: LocalizedStringKey {
        switch last {
        case 0: sixRollsAgain ? "6 rolls again: roll a 6 and you roll once more." : "6 rolls again off: a 6 ends your turn like any roll."
        case 1: sixToEnter ? "6 to start: a pawn enters the board on square 1 only with a 6." : "6 to start off: pawns move off the start with any roll."
        case 2: bounceBack ? "Bounce off 100: a roll past 100 walks back the extra squares." : "Bounce off 100 off: a roll past 100 leaves the pawn where it is."
        case 3: firstFinishEnds ? "First to 100 ends: the game ends when the first player reaches 100." : "First to 100 ends off: play goes on until one player is left."
        default: "Tap a rule to turn it on or off; it is explained here."
        }
    }

    private func chip(_ index: Int, _ label: LocalizedStringKey, _ on: Binding<Bool>) -> some View {
        Button { last = index; on.wrappedValue.toggle() } label: {
            Text(label).font(Theme.font(13 * s)).foregroundStyle(on.wrappedValue ? Theme.accent : Theme.muted)
                .lineLimit(1)
                .padding(.horizontal, 12 * s)
                .frame(height: 34 * s)
                .clayChip(RoundedRectangle(cornerRadius: 10 * s), on: on.wrappedValue)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on.wrappedValue ? .isSelected : [])
    }
}

/// Ludo's rule options as toggle chips, saved as they change. Same as Android.
private struct LudoOptionChips: View {
    @AppStorage(LudoSettings.sixToEnterKey) private var sixToEnter = true
    @AppStorage(LudoSettings.sixRollsAgainKey) private var sixRollsAgain = true
    @AppStorage(LudoSettings.captureRollsAgainKey) private var captureRollsAgain = true
    @AppStorage(LudoSettings.firstFinishEndsKey) private var firstFinishEnds = false
    @AppStorage(LudoSettings.blocksStopPassingKey) private var blocksStopPassing = true
    /// The chip tapped last; its meaning shows under the chips. Same as Android.
    @State private var last: Int?
    @Environment(\.uiScale) private var s

    var body: some View {
        VStack(alignment: .leading, spacing: 6 * s) {
            FlowRow(spacing: 6 * s) {
                chip(0, "6 to enter", $sixToEnter)
                chip(1, "6 again", $sixRollsAgain)
                chip(2, "Capture again", $captureRollsAgain)
                chip(3, "First wins", $firstFinishEnds)
                chip(4, "Tower blocks", $blocksStopPassing)
            }
            RuleHint(text: hint)
        }
    }

    private var hint: LocalizedStringKey {
        switch last {
        case 0: sixToEnter
            ? "6 to enter: a token leaves the yard only with a 6."
            : "6 to enter off: any roll can leave the yard and walk."
        case 1: sixRollsAgain
            ? "6 again: roll a 6 and you roll once more."
            : "6 again off: a 6 ends your turn like any roll."
        case 2: captureRollsAgain
            ? "Capture again: sending an opponent home grants another roll."
            : "Capture again off: a capture ends your turn."
        case 3: firstFinishEnds
            ? "First wins: the game ends when the first player gets all four home."
            : "First wins off: play goes on until one player is left."
        case 4: blocksStopPassing
            ? "Tower blocks: opponents cannot pass a tower of two or more tokens."
            : "Tower blocks off: opponents may jump over a tower."
        default: "Tap a rule to turn it on or off; it is explained here."
        }
    }

    private func chip(_ index: Int, _ label: LocalizedStringKey, _ on: Binding<Bool>) -> some View {
        Button { last = index; on.wrappedValue.toggle() } label: {
            Text(label).font(Theme.font(13 * s)).foregroundStyle(on.wrappedValue ? Theme.accent : Theme.muted)
                .lineLimit(1)
                .padding(.horizontal, 12 * s)
                .frame(height: 34 * s)
                .clayChip(RoundedRectangle(cornerRadius: 10 * s), on: on.wrappedValue)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on.wrappedValue ? .isSelected : [])
    }
}

/// A short explanation under a rule control. Same as Android.
private struct RuleHint: View {
    let text: LocalizedStringKey
    @Environment(\.uiScale) private var s

    var body: some View {
        Text(text).font(Theme.font(12 * s, .semibold)).foregroundStyle(Theme.muted)
            .lineLimit(2).fixedSize(horizontal: false, vertical: true)
    }
}

/// Lays its children out in rows, wrapping to a new row when one is full.
struct FlowRow: Layout {
    var spacing: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let rows = arrange(width: proposal.width ?? .infinity, subviews: subviews)
        let width = rows.map { $0.width }.max() ?? 0
        let height = rows.map(\.height).reduce(0, +) + spacing * CGFloat(max(rows.count - 1, 0))
        return CGSize(width: proposal.width ?? width, height: height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var y = bounds.minY
        for row in arrange(width: bounds.width, subviews: subviews) {
            var x = bounds.minX
            for i in row.items {
                let size = subviews[i].sizeThatFits(.unspecified)
                subviews[i].place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(size))
                x += size.width + spacing
            }
            y += row.height + spacing
        }
    }

    private func arrange(width: CGFloat, subviews: Subviews) -> [(items: [Int], width: CGFloat, height: CGFloat)] {
        var rows: [(items: [Int], width: CGFloat, height: CGFloat)] = []
        for i in subviews.indices {
            let size = subviews[i].sizeThatFits(.unspecified)
            if let last = rows.last, last.width + spacing + size.width <= width {
                rows[rows.count - 1] = (last.items + [i], last.width + spacing + size.width, max(last.height, size.height))
            } else {
                rows.append(([i], size.width, size.height))
            }
        }
        return rows
    }
}

/// How many seats the online create / play card aims for (werewolf 5–8).
private struct WerewolfSeatTargetPicker: View {
    @State private var target = WerewolfSettings.target
    @Environment(\.uiScale) private var s

    var body: some View {
        Segmented(
            options: (WerewolfSettings.minPlayers...WerewolfSettings.maxPlayers).map { ($0, LocalizedStringKey("\($0)"), nil) },
            selection: Binding(
                get: { target },
                set: {
                    target = $0
                    WerewolfSettings.setTarget($0)
                }
            ),
            label: "Players"
        )
    }
}

private struct WerewolfLevelPicker: View {
    @State private var level = WerewolfSettings.botLevel
    @Environment(\.uiScale) private var s

    var body: some View {
        Segmented(
            options: [
                (.easy, "Easy", nil),
                (.normal, "Medium", nil),
                (.hard, "Hard", nil),
            ] as [(WerewolfBot.Level, LocalizedStringKey, String?)],
            selection: Binding(
                get: { level },
                set: {
                    level = $0
                    WerewolfSettings.botLevel = $0
                }
            ),
            label: "Level"
        )
    }
}

/// A nearby room: the lobby (or a guest's connecting card) until the game starts, then the board.
private struct RoomView: View {
    @ObservedObject var room: NearbyRoom
    /// The game ended or was left: back to the menu.
    let onExit: () -> Void
    /// Back from the lobby or the connecting card.
    let onLeave: () -> Void
    let onRetry: () -> Void
    @Binding var playing: Bool

    var body: some View {
        screen.onChange(of: room.playing, initial: true) { _, on in playing = on }
    }

    @ViewBuilder private var screen: some View {
        if let table = room.congklak {
            CongklakView(table: table, onExit: onExit)
                .id(ObjectIdentifier(table))
        } else if let table = room.ular {
            UlarTanggaView(table: table, onExit: onExit)
                .id(ObjectIdentifier(table))
        } else if let table = room.ludo {
            LudoView(table: table, onExit: onExit)
                .id(ObjectIdentifier(table))
        } else if let table = room.perangKapal {
            PerangKapalView(table: table, onExit: onExit)
                .id(ObjectIdentifier(table))
        } else if let table = room.gaple {
            GapleView(table: table, onExit: onExit)
                .id(ObjectIdentifier(table))
        } else if let table = room.werewolf {
            WerewolfView(table: table, onExit: onExit)
                .id(ObjectIdentifier(table))
        } else if let table = room.penyusup {
            PenyusupView(table: table, onExit: onExit)
                .id(ObjectIdentifier(table))
        } else if let table = room.kata {
            KataView(table: table, onExit: onExit)
        } else if let table = room.urut {
            UrutView(table: table, onExit: onExit)
                .id(ObjectIdentifier(table))
        } else if let table = room.balok {
            BalokView(table: table, onExit: onExit)
                .id(ObjectIdentifier(table))
        } else if (room.isHost && !room.failed) || room.stage == .lobby {
            RoomLobby(room: room, onLeave: onLeave)
        } else {
            ConnectingScreen(room: room, onCancel: onLeave, onRetry: onRetry)
        }
    }
}

/// The launch arguments, only while the menu appears for the first time. `onAppear` runs again on
/// every return to the menu, where they would open the game the player just left.
@MainActor private enum LaunchArgs {
    private static var used = false

    static var current: [String] {
        guard !used else { return [] }
        // The other `onAppear`s of this same appearance still read them.
        DispatchQueue.main.async { used = true }
        return ProcessInfo.processInfo.arguments
    }
}
