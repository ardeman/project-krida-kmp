package com.ardeman.krida

import android.Manifest
import android.os.Build
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.SideEffect
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.util.lerp
import kotlin.math.absoluteValue
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Brush
import kotlinx.coroutines.launch
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import com.ardeman.krida.update.AppUpdate
import com.ardeman.krida.update.UpdateOfferCard
import com.ardeman.krida.update.WhatsNew
import com.ardeman.krida.update.WhatsNewCard
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import com.ardeman.krida.ui.MoreAppsCard
import com.ardeman.krida.ui.LocalSeatColors
import com.ardeman.krida.ui.PlaySettings
import com.ardeman.krida.ui.partyColor
import com.ardeman.krida.ui.Segmented
import com.ardeman.krida.ui.Clay
import com.ardeman.krida.ui.clay
import com.ardeman.krida.ui.clayChip
import com.ardeman.krida.ui.ClayMargin
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.foundation.BorderStroke
import com.ardeman.krida.ui.LandscapeStage
import com.ardeman.krida.ui.LocalTallWindow
import com.ardeman.krida.ui.frameSide
import com.ardeman.krida.ui.gameInsets
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import android.view.WindowManager
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ardeman.krida.ads.Ads
import com.ardeman.krida.congklak.CongklakScreen
import com.ardeman.krida.account.Account
import com.ardeman.krida.account.AvatarBadge
import com.ardeman.krida.account.InviteCard
import com.ardeman.krida.account.Invites
import com.ardeman.krida.account.AccountScreen
import com.ardeman.krida.congklak.CongklakSettings
import com.ardeman.krida.congklak.BoardPreview
import com.ardeman.krida.congklak.PreviewFiles
import com.ardeman.krida.congklak.CongklakTable
import com.ardeman.krida.congklak.HostTable
import com.ardeman.krida.congklak.VoxelPreview
import com.ardeman.krida.core.games.UlarTanggaBoard
import com.ardeman.krida.ulartangga.UlarTanggaRenderer
import com.ardeman.krida.ulartangga.UlarTanggaScreen
import com.ardeman.krida.ulartangga.UlarTanggaSettings
import com.ardeman.krida.core.games.BalokGame
import com.ardeman.krida.core.games.GapleGame
import com.ardeman.krida.core.games.LudoGame
import com.ardeman.krida.core.games.PerangKapalBot
import com.ardeman.krida.core.games.PerangKapalGame
import com.ardeman.krida.gaple.GapleHostTable
import com.ardeman.krida.gaple.GaplePreview
import com.ardeman.krida.gaple.GapleScreen
import com.ardeman.krida.gaple.GapleSettings
import com.ardeman.krida.gaple.GapleTable
import com.ardeman.krida.core.games.UrutBot
import com.ardeman.krida.core.games.UrutRules
import com.ardeman.krida.urut.UrutHostTable
import com.ardeman.krida.urut.UrutPreview
import com.ardeman.krida.urut.UrutScreen
import com.ardeman.krida.urut.UrutSettings
import com.ardeman.krida.urut.UrutTable
import com.ardeman.krida.kata.KataHostTable
import com.ardeman.krida.kata.KataPreview
import com.ardeman.krida.kata.KataScreen
import com.ardeman.krida.kata.KataSettings
import com.ardeman.krida.kata.KataTable
import com.ardeman.krida.kata.kataLangLabel
import com.ardeman.krida.core.games.KataBot
import com.ardeman.krida.core.games.KataLang
import com.ardeman.krida.penyusup.PenyusupHostTable
import com.ardeman.krida.penyusup.PenyusupPreview
import com.ardeman.krida.penyusup.PenyusupScreen
import com.ardeman.krida.penyusup.PenyusupSettings
import com.ardeman.krida.penyusup.PenyusupTable
import com.ardeman.krida.werewolf.WerewolfHostTable
import com.ardeman.krida.werewolf.WerewolfPreview
import com.ardeman.krida.werewolf.WerewolfScreen
import com.ardeman.krida.werewolf.WerewolfSettings
import com.ardeman.krida.werewolf.WerewolfTable
import com.ardeman.krida.core.games.PenyusupBot
import com.ardeman.krida.core.games.StandardRules
import com.ardeman.krida.core.games.WerewolfBot
import com.ardeman.krida.core.games.WerewolfGame
import com.ardeman.krida.balok.BalokHostTable
import com.ardeman.krida.balok.BalokPreview
import com.ardeman.krida.balok.BalokScreen
import com.ardeman.krida.balok.BalokSettings
import com.ardeman.krida.balok.BalokTable
import com.ardeman.krida.core.games.BalokBot
import com.ardeman.krida.ludo.LudoHostTable
import com.ardeman.krida.ludo.LudoPreview
import com.ardeman.krida.ludo.LudoScreen
import com.ardeman.krida.ludo.LudoSettings
import com.ardeman.krida.ludo.LudoTable
import com.ardeman.krida.perangkapal.PerangKapalHostTable
import com.ardeman.krida.perangkapal.PerangKapalPreview
import com.ardeman.krida.perangkapal.PerangKapalScreen
import com.ardeman.krida.perangkapal.PerangKapalSettings
import com.ardeman.krida.perangkapal.PerangKapalTable
import com.ardeman.krida.ulartangga.UlarTanggaHostTable
import com.ardeman.krida.ulartangga.UlarTanggaTable
import com.ardeman.krida.core.games.CongklakBot
import com.ardeman.krida.core.games.CongklakGame
import com.ardeman.krida.core.games.UlarTanggaGame
import com.ardeman.krida.core.session.BotNames
import com.ardeman.krida.core.session.LocalSeat
import com.ardeman.krida.core.session.LocalSeats
import com.ardeman.krida.core.session.RoomCode
import com.ardeman.krida.core.session.SavedRoom
import com.ardeman.krida.nearby.dashedBorder
import com.ardeman.krida.ulartangga.LocalPlayer
import com.ardeman.krida.ulartangga.pawnColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.stateDescription
import com.ardeman.krida.nearby.ConnectingScreen
import com.ardeman.krida.nearby.JoinScreen
import com.ardeman.krida.nearby.LastRoom
import com.ardeman.krida.nearby.NearbyRoom
import com.ardeman.krida.nearby.RoomLobby
import com.ardeman.krida.nearby.gameTitle
import com.ardeman.krida.playonline.CreateOnlineRoomScreen
import com.ardeman.krida.playonline.JoinOnlineRoomScreen
import com.ardeman.krida.playonline.PlayOnlineScreen
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.ardeman.krida.ui.CircleIconButton
import com.ardeman.krida.ui.Language
import com.ardeman.krida.ui.LanguagePicker
import com.ardeman.krida.ui.LoadingScreen
import com.ardeman.krida.ui.Orientation
import com.ardeman.krida.ui.BrandDie
import com.ardeman.krida.ui.BrandLetters
import com.ardeman.krida.ui.PortraitEars
import com.ardeman.krida.ui.rememberWordmark
import com.ardeman.krida.ui.PrimaryButton
import com.ardeman.krida.ui.SecondaryButton
import com.ardeman.krida.ui.SoundToggles
import com.ardeman.krida.ui.Sounds
import com.ardeman.krida.ui.Theme
import kotlinx.coroutines.delay
import com.ardeman.krida.online.GamesPlayedSender
import com.ardeman.krida.online.InstallReport
import com.ardeman.krida.online.UsageConsentCard
import com.ardeman.krida.ui.openPrivacyPolicy
import com.ardeman.krida.core.session.GamesPlayed
import com.ardeman.krida.online.PlayersOnline

/**
 * Menu: congklak pass-and-play or vs computer on this device, or a nearby room over BLE (host or join),
 * iOS and Android alike. Then the lobby, then the board.
 */
class MainActivity : ComponentActivity() {

    private var roomCode by mutableStateOf("")
    private var joining by mutableStateOf(false)
    /** The join screen takes a 6-letter online code instead of a 4-letter nearby one. */
    private var joinOnline by mutableStateOf(false)
    /** Nearby join/host over Wi‑Fi instead of Bluetooth. */
    private var joinLan by mutableStateOf(false)
    private var creatingOnlineRoom by mutableStateOf(false)
    private var showingAccount by mutableStateOf(false)
    private var showingProgress by mutableStateOf(false)
    private var showingShop by mutableStateOf(false)
    /** Home “What’s New” after a marketing-version bump; cleared on dismiss. */
    private var showingWhatsNew by mutableStateOf(false)
    private var quickMatchRanked by mutableStateOf(false)
    private var showingRanks by mutableStateOf(false)
    private var showingCups by mutableStateOf(false)
    /** Cups opened from the home strip or a reminder: that cup, and whether to check in. */
    private var cupsOpenId by mutableStateOf<String?>(null)
    private var cupsAutoCheckIn by mutableStateOf(false)
    private var playingQuickMatch by mutableStateOf(false)
    private var quickMatchGame by mutableStateOf(CongklakGame.id)
    private var room by mutableStateOf<NearbyRoom?>(null)
    private var passAndPlay by mutableStateOf<CongklakTable?>(null)
    private var ularTable by mutableStateOf<UlarTanggaTable?>(null)
    private var ludoTable by mutableStateOf<LudoTable?>(null)
    private var perangKapalTable by mutableStateOf<PerangKapalTable?>(null)
    private var gapleTable by mutableStateOf<GapleTable?>(null)
    private var werewolfTable by mutableStateOf<WerewolfTable?>(null)
    private var kataTable by mutableStateOf<KataTable?>(null)
    private var urutTable by mutableStateOf<UrutTable?>(null)
    private var penyusupTable by mutableStateOf<PenyusupTable?>(null)
    private var balokTable by mutableStateOf<BalokTable?>(null)
    private var permissionDenied by mutableStateOf(false)
    /** A string resource under the join screen's code: the scanner failed or read another QR. */
    private var joinError by mutableStateOf<Int?>(null)
    private var pendingAction: (() -> Unit)? = null

    /** The menu card's board snapshot is on screen; ends the startup loading screen. */
    private var menuReady by mutableStateOf(false)
    /** Between onStart and onStop: the invites inbox is only open then. */
    private var foreground by mutableStateOf(false)

    private val myName: String get() = Account.seatName(Build.MODEL ?: "Android")
    private val myAvatar: String? get() = Account.seatAvatar()

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            permissionDenied = !result.values.all { it }
            if (!permissionDenied) pendingAction?.invoke()
            pendingAction = null
        }

    /** Android's notification question after the app's own cup card (Allow). */
    private val notifyPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            // Allowed: the home strip refreshes (keyed on this) and adds the reminders again.
            com.ardeman.krida.progress.CupReminders.answered(this)
        }

    private val appUpdateLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            AppUpdate.onUpdateFlowResult(result.resultCode)
        }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Language.wrap(newBase))
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Dialogs and full-screen ads can bring the bars back; restore the portrait/landscape policy.
        if (hasFocus) applySystemBars()
    }

    /**
     * Portrait menus: status bar visible (time + signal) over the peach ears; nav bar stays
     * hidden. Landscape / boards: immersive — both bars hidden until an edge swipe.
     */
    private fun applySystemBars(showStatus: Boolean = lastShowStatusBar) {
        lastShowStatusBar = showStatus
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            isAppearanceLightStatusBars = !Theme.dark
            hide(WindowInsetsCompat.Type.navigationBars())
            if (showStatus) {
                show(WindowInsetsCompat.Type.statusBars())
            } else {
                hide(WindowInsetsCompat.Type.statusBars())
            }
        }
    }

    private var lastShowStatusBar = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A system theme change recreates the activity, so reading it once here is enough.
        Theme.dark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        WindowCompat.setDecorFitsSystemWindows(window, false)
        applySystemBars(showStatus = false)
        Sounds.init(this)
        // A language change recreates the activity, so this follows the picker.
        Sounds.english = Language.current(this) == Language.Lang.EN
        PlaySettings.init(this)
        CongklakSettings.init(this)
        UlarTanggaSettings.init(this)
        LudoSettings.init(this)
        PerangKapalSettings.init(this)
        GapleSettings.init(this)
        WerewolfSettings.init(this)
        PenyusupSettings.init(this)
        KataSettings.init(this)
        UrutSettings.init(this)
        BalokSettings.init(this)
        LastRoom.init(this)
        Account.init(this)
        com.ardeman.krida.progress.StarSync.init(this)
        com.ardeman.krida.cosmetics.CosmeticsStore.init(this)
        com.ardeman.krida.progress.Progress.init(this)
        if (Account.user != null) com.ardeman.krida.progress.StarSync.sync()
        GamesPlayedSender.init(this)
        InstallReport.init(this)
        AppUpdate.bind(appUpdateLauncher)
        // Language and theme changes recreate this activity with its original launch intent.
        // Apply a room link only on the initial launch so leaving it is not undone later.
        if (savedInstanceState == null) {
            if (Account.handleLink(intent?.data)) showingAccount = true
            else if (Account.handleFriendLink(intent?.data)) { AppUpdate.skipOffer(); showingAccount = true }
            else intent?.data?.toString()?.let(::openRoomLink)
            intent?.getStringExtra(com.ardeman.krida.progress.CupReminders.EXTRA_CUP_ID)?.let { openCup(it, checkIn = true) }
        }
        showingWhatsNew = WhatsNew.shouldShow(this)
        setContent {
            // Nunito for every Text, styled or not (the closest open font to iOS's SF Rounded).
            CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.copy(fontFamily = Theme.fontFamily)) {
                // The ad SDK and the banner's WebView take about a second to start on older phones:
                // start them once the loading screen is on screen, not before the first frame.
                LaunchedEffect(Unit) {
                    withFrameNanos {}
                    withFrameNanos {}
                    Ads.init(this@MainActivity)
                }
                // Keeps the menu's saved state (chosen game, opponent, level) while a game or
                // lobby covers it, so leaving a game lands back on that game's card.
                val menuState = rememberSaveableStateHolder()
                val r = room
                val table = passAndPlay ?: r?.congklak
                val ular = ularTable ?: r?.ular
                val ludo = ludoTable ?: r?.ludo
                val perang = perangKapalTable ?: r?.perangKapal
                val gaple = gapleTable ?: r?.gaple
                val werewolf = werewolfTable ?: r?.werewolf
                val penyusup = penyusupTable ?: r?.penyusup
                val kata = kataTable ?: r?.kata
                val urut = urutTable ?: r?.urut
                val balok = balokTable ?: r?.balok
                // Wide boards: lock landscape (and turn the stage if the OS still opens upright).
                // Else the rotate button can force portrait / landscape when system lock is on.
                val forceLandscape = table != null || gaple != null
                Orientation.forceLandscape = forceLandscape
                val orientPref = Orientation.preferred
                LaunchedEffect(forceLandscape, orientPref) {
                    Orientation.apply(this@MainActivity)
                }
                LandscapeStage(forceLandscape = forceLandscape) {
                    val tall = LocalTallWindow.current
                    // Portrait: show signal / time in the status bar. Landscape boards stay immersive.
                    DisposableEffect(tall) {
                        applySystemBars(showStatus = tall)
                        onDispose { }
                    }
                    val playing = urut != null || kata != null || penyusup != null || balok != null || werewolf != null || gaple != null || perang != null || ludo != null || ular != null || table != null
                    // Games and rooms can sit idle between turns / while waiting for a friend;
                    // keep the screen awake so the phone doesn't sleep mid-session.
                    val keepAwake = playing || r != null
                    DisposableEffect(keepAwake) {
                        val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                        if (keepAwake) window.addFlags(flag) else window.clearFlags(flag)
                        onDispose { window.clearFlags(flag) }
                    }
                    // The inbox is open while the app is signed in and in front. Friend invites
                    // show on a menu only, never over a game, a lobby or a match search (same
                    // rule as room links).
                    val onMenus = !keepAwake && !playingQuickMatch
                    val listening = foreground && Account.user != null
                    LaunchedEffect(playing) { Invites.playing = playing }
                    DisposableEffect(listening) {
                        if (listening) Invites.listen()
                        onDispose { Invites.stop() }
                    }
                    when {
                        balok != null -> BalokScreen(balok, onExit = { balokTable = null; exitGame() })
                        urut != null -> CompositionLocalProvider(LocalSeatColors provides urut.colors) {
                            UrutScreen(urut, onExit = { urutTable = null; exitGame() })
                        }
                        kata != null -> CompositionLocalProvider(LocalSeatColors provides kata.colors) {
                            KataScreen(kata, onExit = { kataTable = null; exitGame() })
                        }
                        penyusup != null -> CompositionLocalProvider(LocalSeatColors provides penyusup.colors) {
                            PenyusupScreen(penyusup, onExit = { penyusupTable = null; exitGame() })
                        }
                        werewolf != null -> CompositionLocalProvider(LocalSeatColors provides werewolf.colors) {
                            WerewolfScreen(werewolf, onExit = { werewolfTable = null; exitGame() })
                        }
                        gaple != null -> GapleScreen(gaple, onExit = { gapleTable = null; exitGame() })
                        perang != null -> PerangKapalScreen(perang, onExit = { perangKapalTable = null; exitGame() })
                        ludo != null -> LudoScreen(ludo, onExit = { ludoTable = null; exitGame() })
                        ular != null -> UlarTanggaScreen(ular, onExit = { ularTable = null; exitGame() })
                        table != null -> CongklakScreen(table, onExit = { passAndPlay = null; exitGame() })
                        r != null -> Lobby(r)
                        creatingOnlineRoom -> CreateOnlineRoomScreen(
                            game = quickMatchGame,
                            onBack = { creatingOnlineRoom = false },
                            onCreate = { public, seats, ranked ->
                                room = NearbyRoom.host(this@MainActivity, myName, nearbyGame(quickMatchGame),
                                    online = true, publicRoom = public, ranked = ranked, seats = seats, avatar = myAvatar)
                                creatingOnlineRoom = false
                            },
                            options = { GameRoomOptions(quickMatchGame) },
                        )
                        playingQuickMatch -> PlayOnlineScreen(
                            game = quickMatchGame,
                            ranked = quickMatchRanked,
                            onCancel = { playingQuickMatch = false },
                            createHost = { code, humans, bots, onReady ->
                                NearbyRoom.host(this@MainActivity, myName, nearbyGame(quickMatchGame),
                                    online = true, code = code, onOnlineReady = onReady, ranked = quickMatchRanked,
                                    standardRules = true, avatar = myAvatar,
                                ).also { it.configureQuickMatch(humans, bots) }
                            },
                            onHost = { matchedRoom -> room = matchedRoom; playingQuickMatch = false },
                            onJoin = { code, reservation ->
                                room = NearbyRoom.join(this@MainActivity, code, myName, online = true, reservation = reservation, avatar = myAvatar)
                                playingQuickMatch = false
                            },
                            onComputer = { count ->
                                val you = getString(R.string.bot_you)
                                val bots = BotNames.pick(count - 1, listOf(you))
                                when (quickMatchGame) {
                                    UlarTanggaGame.id -> ularTable = UlarTanggaHostTable.local(List(count) { seat ->
                                        LocalPlayer(
                                            if (seat == 0) you else bots[seat - 1],
                                            computer = seat != 0,
                                            color = seat,
                                        )
                                    })
                                    LudoGame.id -> ludoTable = LudoHostTable.local(List(count) { seat ->
                                        LocalPlayer(
                                            if (seat == 0) you else bots[seat - 1],
                                            computer = seat != 0,
                                            color = seat,
                                        )
                                    })
                                    PerangKapalGame.id -> perangKapalTable = PerangKapalHostTable.vsComputer(
                                        you, bots.first(), PerangKapalBot.Level.NORMAL, getString(R.string.bot_normal),
                                    )
                                    GapleGame.id -> gapleTable = GapleHostTable.vsComputer(you, count - 1) { n -> bots[n - 1] }
                                    WerewolfGame.id -> werewolfTable = WerewolfHostTable.vsComputer(you, count) { n -> bots[n - 1] }
                                    UrutRules.ID -> urutTable = UrutHostTable.vsComputer(you, count, StandardRules.urutAngka) { n -> bots[n - 1] }
                                    KATA -> kataTable = KataHostTable.vsComputer(you, count, StandardRules.kataBerantai) { n -> bots[n - 1] }
                                    PENYUSUP -> penyusupTable = PenyusupHostTable.vsComputer(you, count) { n -> bots[n - 1] }
                                    else -> passAndPlay = HostTable.vsComputer(
                                        you, bots.first(), CongklakBot.Level.NORMAL, getString(R.string.bot_normal),
                                    )
                                }
                                playingQuickMatch = false
                            },
                        )
                        joining && joinOnline -> JoinOnlineRoomScreen(
                            game = quickMatchGame,
                            code = roomCode,
                            onCode = { roomCode = it; joinError = null },
                            onScan = ::scanRoomQr,
                            onJoin = ::joinRoom,
                            onSearch = { ranked -> quickMatchRanked = ranked; playingQuickMatch = true },
                            onBack = { joining = false; joinError = null },
                            error = joinError,
                        )
                        joining -> JoinScreen(
                            code = roomCode,
                            onCode = { roomCode = it; joinError = null },
                            onScan = ::scanRoomQr,
                            onJoin = ::joinRoom,
                            onBack = { joining = false; joinError = null },
                            error = joinError ?: R.string.nearby_permission_denied.takeIf {
                                permissionDenied && !joinOnline && !joinLan
                            },
                            online = joinOnline,
                            lan = joinLan,
                        )
                        showingAccount -> AccountScreen(
                            onBack = { showingAccount = false },
                            onOpenPlus = { showingAccount = false; showingShop = true },
                        )
                        showingProgress -> com.ardeman.krida.progress.ProgressScreen(
                            onBack = { showingProgress = false },
                            onOpenShop = { showingProgress = false; showingShop = true },
                            onOpenRanks = { showingProgress = false; showingRanks = true },
                            onOpenCups = { showingProgress = false; showingCups = true },
                        )
                        showingRanks -> com.ardeman.krida.progress.RanksScreen(
                            game = quickMatchGame,
                            onBack = { showingRanks = false; showingProgress = true },
                        )
                        showingCups -> com.ardeman.krida.progress.CupsScreen(
                            onBack = {
                                showingCups = false
                                if (cupsOpenId == null) showingProgress = true
                                cupsOpenId = null
                                cupsAutoCheckIn = false
                            },
                            openCupId = cupsOpenId,
                            autoCheckIn = cupsAutoCheckIn,
                            onOpenMatch = { match ->
                                showingCups = false
                                showingProgress = false
                                cupsOpenId = null
                                cupsAutoCheckIn = false
                                com.ardeman.krida.progress.CupMatchRoom.arm(match.matchId, match.gameId)
                                val game = nearbyGame(match.gameId)
                                room = if (match.role == "host") {
                                    NearbyRoom.host(
                                        this@MainActivity, myName, game,
                                        online = true, code = match.code, publicRoom = false,
                                        seats = match.seats, standardRules = true, avatar = myAvatar,
                                    )
                                } else {
                                    NearbyRoom.join(
                                        this@MainActivity, match.code, myName,
                                        online = true, avatar = myAvatar,
                                    )
                                }
                            },
                        )
                        showingShop -> com.ardeman.krida.cosmetics.CosmeticsScreen(
                            onBack = { showingShop = false },
                            onSignIn = { showingAccount = true },
                            onOpenCups = { showingShop = false; showingCups = true },
                        )
                        else -> menuState.SaveableStateProvider("menu") { Menu() }
                    }
                    // One card at a time: the update question waits for What's New.
                    if (onMenus && !joining && !showingAccount && !showingProgress && !showingRanks && !showingCups && !showingShop) {
                        if (showingWhatsNew) {
                            WhatsNewCard(onDismiss = { showingWhatsNew = false })
                        } else if (InstallReport.asking) {
                            UsageConsentCard(onAnswer = InstallReport::answer, onPolicy = { openPrivacyPolicy(this@MainActivity) })
                        } else if (AppUpdate.offer != null) {
                            UpdateOfferCard(
                                onLater = { AppUpdate.postponeOffer(this@MainActivity) },
                                onUpdate = { AppUpdate.acceptOffer(this@MainActivity) },
                            )
                        }
                    }
                    if (onMenus) Invites.current?.let { invite ->
                        InviteCard(invite, onNotNow = { Invites.dismiss(invite.id) }, onJoin = { joinInvite(invite) })
                    }
                    com.ardeman.krida.progress.CupsAskCard(onAllow = {
                        if (android.os.Build.VERSION.SDK_INT >= 33) {
                            notifyPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            com.ardeman.krida.progress.CupReminders.answered(this@MainActivity)
                        }
                    })
                    StartupCover()
                }
        }
        }
    }

    /** A room link (QR or share link) opened while Krida is already running (singleTask). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Back from Google sign-in: finish it whatever is on screen, and show the result
        // on the account screen once the menus are back.
        if (Account.handleLink(intent.data)) { showingAccount = true; return }
        // A running game or lobby stays; the link only applies from the menus.
        if (room == null && passAndPlay == null && ularTable == null && ludoTable == null && perangKapalTable == null && gapleTable == null && werewolfTable == null && penyusupTable == null && kataTable == null && urutTable == null && balokTable == null) {
            intent.getStringExtra(com.ardeman.krida.progress.CupReminders.EXTRA_CUP_ID)?.let {
                if (!playingQuickMatch) openCup(it, checkIn = true)
                return
            }
            if (Account.handleFriendLink(intent.data)) { AppUpdate.skipOffer(); joining = false; showingAccount = true; return }
            intent.data?.toString()?.let(::openRoomLink)
        }
    }

    /** Cups straight on one cup (home strip, reminder); back returns to the menu. */
    private fun openCup(cupId: String, checkIn: Boolean) {
        if (Account.sessionToken == null) return
        showingAccount = false
        showingProgress = false
        showingShop = false
        showingRanks = false
        joining = false
        cupsOpenId = cupId
        cupsAutoCheckIn = checkIn
        showingCups = true
    }

    /**
     * Landscape header in the narrow left column: wordmark, pill and account on one row;
     * without room, the "Krida" letters go (die only); still without room, the pill moves
     * to a second row under the full wordmark and fills it, the account staying beside the
     * wordmark if it fits there (else it goes down with the pill).
     */
    @Composable
    private fun LandscapeHeader() {
        // Beside the wordmark the controls hug their content; on their own row they fill it.
        val stretchedControls = @Composable { stretch: Boolean ->
            Row(
                if (stretch) Modifier.fillMaxWidth() else Modifier,
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                com.ardeman.krida.progress.ProgressPill(
                    onClick = { showingProgress = true },
                    onShop = { showingShop = true },
                    modifier = if (stretch) Modifier.weight(1f) else Modifier,
                    stretch = stretch,
                )
                AccountMenuButton { showingAccount = true }
            }
        }
        val controls = @Composable { stretchedControls(false) }
        val wordmark = @Composable {
            Box {
                Image(
                    rememberWordmark(),
                    contentDescription = stringResource(R.string.app_name),
                    modifier = Modifier.height(40.dp),
                    alignment = Alignment.CenterStart,
                )
                com.ardeman.krida.ui.DebugMark(Modifier.align(Alignment.CenterStart))
            }
        }
        val die = @Composable { BrandDie(height = 40.dp) }
        SubcomposeLayout { constraints ->
            val loose = Constraints()
            val wordW = subcompose("word", wordmark).first().measure(loose).width
            val dieW = subcompose("die", die).first().measure(loose).width
            val controlsW = subcompose("controls", controls).first().measure(loose).width
            val accountW = subcompose("account") { AccountMenuButton {} }.first().measure(loose).width
            val gap = 8.dp.roundToPx()
            val mode = when {
                wordW + gap + controlsW <= constraints.maxWidth -> 0
                dieW + gap + controlsW <= constraints.maxWidth -> 1
                wordW + gap + accountW <= constraints.maxWidth -> 2
                else -> 3
            }
            val placeables = subcompose("header") {
                if (mode == 2) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            wordmark()
                            Spacer(Modifier.weight(1f))
                            AccountMenuButton { showingAccount = true }
                        }
                        com.ardeman.krida.progress.ProgressPill(
                            onClick = { showingProgress = true },
                            onShop = { showingShop = true },
                            modifier = Modifier.fillMaxWidth(),
                            stretch = true,
                        )
                    }
                } else if (mode == 3) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        wordmark()
                        stretchedControls(true)
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (mode == 0) wordmark() else die()
                        Spacer(Modifier.weight(1f))
                        controls()
                    }
                }
            }.map { it.measure(constraints.copy(minHeight = 0)) }
            layout(constraints.maxWidth, placeables.maxOf { it.height }) {
                placeables.forEach { it.place(0, 0) }
            }
        }
    }

    @Composable
    private fun HomeCupsStrip(modifier: Modifier = Modifier) {
        com.ardeman.krida.progress.CupsStrip(
            onOpen = { id, checkIn -> openCup(id, checkIn) },
            onSignIn = { showingAccount = true },
            modifier = modifier,
        )
    }

    /** Join on a friend's invite: straight into the room, as a room link would after Join. */
    private fun joinInvite(invite: Invites.Invite) {
        Invites.dismiss(invite.id)
        joining = false
        creatingOnlineRoom = false
        joinError = null
        room = NearbyRoom.join(this, invite.code, myName, online = true, invite = invite.id, avatar = myAvatar)
    }

    /** Opens the join screen for "krida://join?room=ABCD" or "https://krida.ardeman.com/r/ABC234". */
    private fun openRoomLink(link: String) {
        if (RoomCode.parse(link) != null || RoomCode.parseOnline(link) != null) AppUpdate.skipOffer()
        RoomCode.parse(link)?.let { roomCode = it; joinOnline = false; joining = true; creatingOnlineRoom = false }
            ?: RoomCode.parseOnline(link)?.let { roomCode = it; joinOnline = true; joining = true; creatingOnlineRoom = false }
    }

    override fun onStart() {
        super.onStart()
        com.ardeman.krida.progress.StarSync.resume()
        com.ardeman.krida.progress.PlusStore.checkTrial()
        foreground = true
        Sounds.setActive(true)
        Ads.refresh()
        AppUpdate.checkOnLaunch(this)
    }

    override fun onResume() {
        super.onResume()
        AppUpdate.resumeIfNeeded(this)
    }

    override fun onStop() {
        foreground = false
        Sounds.setActive(false)
        super.onStop()
    }

    override fun onDestroy() {
        room?.leave()
        super.onDestroy()
    }

    /**
     * The loading screen at app start, over the menu while its board snapshot renders
     * underneath: up for at least [STARTUP_MIN_MS] so it doesn't flash, at most [STARTUP_MAX_MS]
     * in case the snapshot never comes (a deep link straight into a game, a slow GPU).
     */
    @Composable
    private fun StartupCover() {
        var minDone by remember { mutableStateOf(false) }
        var maxDone by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            delay(STARTUP_MIN_MS)
            minDone = true
            delay(STARTUP_MAX_MS - STARTUP_MIN_MS)
            maxDone = true
        }
        AnimatedVisibility(
            visible = !(minDone && (menuReady || maxDone)),
            enter = EnterTransition.None,
            exit = fadeOut(tween(300)),
        ) { LoadingScreen() }
    }

    /** Menu account control: the player's avatar when signed in, otherwise the person icon. */
    @Composable
    private fun AccountMenuButton(onClick: () -> Unit) {
        val user = Account.user
        val label = stringResource(R.string.account_title)
        Box(
            Modifier
                .size(44.dp)
                .clay(CircleShape, size = Clay.Control)
                .clickable(role = Role.Button) { Sounds.play(Sounds.Effect.Tap); onClick() }
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            if (user != null) {
                AvatarBadge(user.avatar, user.id, user.picture, size = 44.dp)
            } else {
                Icon(
                    painterResource(R.drawable.ic_person),
                    contentDescription = null,
                    tint = Theme.ink,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }

    @Composable
    private fun Menu() {
        // Until the game list exists, the left card switches between the games. A room
        // link opens the app ready to join; the host's Welcome says which game it plays.
        var game by rememberSaveable { mutableStateOf(Game.CONGKLAK) }
        val playActions = remember { PlayActionBar() }
        val tall = LocalTallWindow.current
        // Portrait only: how much of the 232 game card to give the play column so Start
        // sits above the more-below chevron. Reset when the column's height changes.
        var playClearance by remember { mutableStateOf(0.dp) }
        // The first frame measures from zero. Later game or orientation changes start over.
        var playClearanceReady by remember { mutableStateOf(false) }
        LaunchedEffect(game, tall) {
            if (!playClearanceReady) playClearanceReady = true else playClearance = 0.dp
        }
        // Landscape: 874×460 cap. Portrait: die + account in the peach cutout ears; brown game
        // card starts flush under that band (does not climb to the physical top).
        Box(Modifier.fillMaxSize().background(Theme.backdropBrush), contentAlignment = Alignment.Center) {
            if (tall) {
                val density = LocalDensity.current
                val cutoutTop = with(density) { WindowInsets.displayCutout.getTop(this).toDp() }
                val statusTop = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
                val topPad = maxOf(cutoutTop, statusTop, 59.dp)
                val earTop = PortraitEars.topPadding(topPad)
                // Card clears the inline die / Krida / crown row on peach.
                val cardTop = maxOf(topPad, PortraitEars.brandBlockBottom(topPad) + 8.dp)
                Box(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(
                                WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                                    .union(WindowInsets.ime),
                            )
                            .padding(top = cardTop, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        HomeCupsStrip(Modifier.padding(horizontal = frameSide(true)))
                        GameCard(
                            game,
                            onGame = { game = it },
                            Modifier.fillMaxWidth()
                                .heightIn(max = (232.dp - playClearance).coerceAtLeast(140.dp))
                                .padding(horizontal = frameSide(true)),
                            onReady = { menuReady = true },
                            actions = playActions,
                        )
                        MenuScroll(
                            Modifier.weight(1f).padding(horizontal = frameSide(true)),
                            onStartCovered = { extra ->
                                val next = (playClearance + extra).coerceAtMost(232.dp - 140.dp)
                                if (next > playClearance + 1.dp) playClearance = next
                            },
                        ) {
                            LastRoom.current?.let { RejoinCard(it) }
                            PlayCard(game, playActions)
                            MoreAppsCard()
                        }
                        Row(
                            Modifier.padding(horizontal = frameSide(true)),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SoundToggles(opensUp = true, lobby = true)
                            Spacer(Modifier.weight(1f))
                            LanguagePicker()
                        }
                        Box(Modifier.padding(horizontal = frameSide(true))) {
                            Ads.Banner(trailing = { RemoveAdsButton(maxLines = 2) })
                        }
                    }
                    // Die + Krida + crown on one line (peach), level with each other.
                    Row(
                        Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(top = earTop)
                            .height(PortraitEars.rowHeight())
                            .padding(horizontal = frameSide(true)),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BrandDie(height = PortraitEars.dieHeight)
                        BrandLetters(height = PortraitEars.lettersHeight)
                        // The account button is measured first; the pill takes what is left.
                        Row(
                            Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        ) {
                            com.ardeman.krida.progress.ProgressPill(
                                onClick = { showingProgress = true },
                                onShop = { showingShop = true },
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            AccountMenuButton { showingAccount = true }
                        }
                    }
                }
            } else {
                Box(
                    Modifier.fillMaxSize().windowInsetsPadding(gameInsets),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                    ) {
                        Column(Modifier.width(236.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            LandscapeHeader()
                            GameCard(game, onGame = { game = it }, Modifier.weight(1f), onReady = { menuReady = true }, actions = playActions)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                SoundToggles(opensUp = true, lobby = true)
                                Spacer(Modifier.weight(1f))
                                LanguagePicker()
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            HomeCupsStrip()
                            MenuScroll(Modifier.weight(1f)) {
                                LastRoom.current?.let { RejoinCard(it) }
                                PlayCard(game, playActions)
                                MoreAppsCard()
                            }
                            Ads.Banner(trailing = { RemoveAdsButton() })
                        }
                    }
                }
            }
        }
    }

    /**
     * The cards can end exactly at the column's bottom edge, so nothing tells a first-time
     * player there is more below. While the column can still scroll, the list stops short of
     * a chevron band so the circle does not cover the rules, and a tap scrolls to the end.
     * [onStartCovered] receives how far Start still sits under that band, so portrait home
     * can give the play column that much of the game card.
     */
    @Composable
    private fun MenuScroll(
        modifier: Modifier = Modifier,
        onStartCovered: (Dp) -> Unit = {},
        content: @Composable ColumnScope.() -> Unit,
    ) {
        val scroll = rememberScrollState()
        val scope = rememberCoroutineScope()
        val more = stringResource(R.string.menu_more)
        val density = LocalDensity.current
        // canScrollForward stays true for a leftover pixel once the column is already
        // at the end, which left the chevron up. A few dp still count as the bottom.
        val slop = with(density) { 8.dp.roundToPx() }
        val moreBelow by remember(slop) {
            derivedStateOf { scroll.maxValue - scroll.value > slop }
        }
        val fold = remember { MenuFold() }
        fold.band = with(density) { MenuFold.Band.toPx() }
        fold.slop = with(density) { 8.dp.toPx() }
        fold.density = density
        fold.onCovered = onStartCovered
        // Drawn over the list so the card fades out and the circle sits in the fade.
        // Hidden at the end, so the last buttons are not left under an orange band.
        Box(
            modifier.onGloballyPositioned {
                fold.top = it.positionInWindow().y
                fold.height = it.size.height
                fold.placed = true
                fold.report()
            },
        ) {
            CompositionLocalProvider(LocalMenuStart provides fold::note) {
                // The scroll clips its top edge; the column reaches ClayMargin higher and pads the same
                // inside, so the cards stay put and their clay glow isn't cut flat.
                Column(
                    Modifier
                        .layout { measurable, constraints ->
                            val bleed = ClayMargin.roundToPx()
                            val taller = if (constraints.hasBoundedHeight) constraints.maxHeight + bleed else constraints.maxHeight
                            val placeable = measurable.measure(constraints.copy(minHeight = constraints.minHeight + bleed, maxHeight = taller))
                            layout(placeable.width, placeable.height - bleed) { placeable.place(0, -bleed) }
                        }
                        .fillMaxSize()
                        .verticalScroll(scroll)
                        .padding(top = ClayMargin),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    content = content,
                )
            }
            androidx.compose.animation.AnimatedVisibility(
                moreBelow,
                Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                Box(
                    Modifier.fillMaxWidth().height(MenuFold.Band)
                        .background(
                            Brush.verticalGradient(
                                0f to Theme.backdrop.copy(alpha = 0f),
                                0.55f to Theme.backdrop,
                                1f to Theme.backdrop,
                            )
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(32.dp).clay(CircleShape, size = Clay.Tile)
                            .clickable(role = Role.Button) { scope.launch { scroll.animateScrollTo(scroll.maxValue) } }
                            .semantics { contentDescription = more },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(R.drawable.ic_chevron_down), contentDescription = null, tint = Theme.accent, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }
    }

/** Start's place in the menu scroll. Null outside [MenuScroll]. */
private val LocalMenuStart = staticCompositionLocalOf<((LayoutCoordinates) -> Unit)?> { null }

    /**
     * Where Start sits in the menu scroll, so a short portrait home can lift it clear of the
     * chevron. Layout callbacks write the fields; [report] runs only after the viewport exists.
     */
    private class MenuFold {
        var top = 0f
        var height = 0
        var bottom = 0f
        var band = 0f
        var slop = 0f
        var placed = false
        var density: androidx.compose.ui.unit.Density? = null
        var onCovered: (Dp) -> Unit = {}

        fun note(coords: LayoutCoordinates) {
            bottom = coords.positionInWindow().y + coords.size.height - top
            report()
        }

        fun report() {
            val density = density ?: return
            if (!placed || height <= 0 || bottom <= 0f) return
            val overflow = bottom - (height - band)
            if (overflow > slop) onCovered(with(density) { overflow.toDp() })
        }

        companion object {
            val Band = 64.dp
        }
    }

    /**
     * "Hapus iklan" beside the banner where the ad is: the cards above keep the full height.
     * The price shows in Play's purchase sheet, not on the button. Only while ads are on and
     * Play knows the product. Portrait uses [maxLines] 2 so the label wraps and the banner
     * gets the leftover width.
     */
    @Composable
    private fun RemoveAdsButton(maxLines: Int = 1) {
        // Don't wait for Play's price string — closed testers / slow Billing still need a
        // way in; the purchase sheet shows the price.
        val shape = RoundedCornerShape(14.dp)
        Box(
            Modifier
                .height(if (maxLines > 1) 52.dp else 50.dp)
                .then(if (maxLines > 1) Modifier.width(80.dp) else Modifier)
                .clay(shape, size = Clay.Control, border = BorderStroke(1.5.dp, Theme.accent))
                .clickable(role = Role.Button) { Sounds.play(Sounds.Effect.Tap); Ads.buyRemoveAds(this@MainActivity) }
                .padding(horizontal = if (maxLines > 1) 8.dp else 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                stringResource(R.string.shop_remove_ads),
                style = Theme.font(14, color = Theme.accent),
                maxLines = maxLines,
                textAlign = TextAlign.Center,
            )
        }
    }

    /** A running game this device left as a guest: go back to the same seat, or forget it. */
    @Composable
    private fun RejoinCard(saved: SavedRoom) {
        val shape = RoundedCornerShape(20.dp)
        Row(
            Modifier.fillMaxWidth().clay(shape, border = BorderStroke(1.5.dp, Theme.accent))
                .padding(start = 18.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.rejoin_title, gameTitle(saved.game)), style = Theme.font(15, FontWeight.Bold, Theme.ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Detail(stringResource(R.string.rejoin_detail, saved.code))
            }
            SecondaryButton(stringResource(R.string.rejoin_forget), onClick = { LastRoom.clear() }, tint = Theme.muted)
            PrimaryButton(
                stringResource(R.string.rejoin_button),
                onClick = {
                    // Backing out of a failed rejoin lands on the join screen, as after a typed code.
                    joining = true
                    joinOnline = saved.online
                    quickMatchGame = saved.game
                    roomCode = saved.code
                    joinRoom()
                },
            )
        }
    }

    /**
     * One card for every way to play: this phone, nearby, or online, with seats, the
     * computer's level, and the rules. Start, Join, and Create room sit on the board preview.
     */
    @Composable
    private fun PlayCard(game: Game, actions: PlayActionBar) {
        var place by rememberSaveable { mutableStateOf(Place.PHONE) }
        var nearbyLink by rememberSaveable { mutableStateOf(NearbyLink.BLUETOOTH) }
        val ular = game == Game.ULAR_TANGGA
        val ludo = game == Game.LUDO
        val kapal = game == Game.PERANG_KAPAL
        val gaple = game == Game.GAPLE
        val werewolf = game == Game.WEREWOLF
        val penyusup = game == Game.PENYUSUP
        val kata = game == Game.KATA
        val urut = game == Game.URUT
        val balok = game == Game.BALOK
        val multi = ular || ludo
        // A room with other phones, over Bluetooth, Wi‑Fi, or the internet.
        val nearby = place != Place.PHONE
        val online = nearby && place == Place.ONLINE
        val lan = nearby && !online && nearbyLink == NearbyLink.WIFI
        LaunchedEffect(werewolf, nearby, online) {
            if (werewolf && nearby && !online) nearbyLink = NearbyLink.WIFI
        }
        val seats = when {
            ular -> UlarTanggaSettings.seats
            ludo -> LudoSettings.seats
            kapal -> PerangKapalSettings.seats
            gaple -> GapleSettings.seats
            balok -> BalokSettings.seats
            urut -> UrutSettings.seats
            kata -> KataSettings.seats
            penyusup -> PenyusupSettings.seats
            werewolf -> WerewolfSettings.seats
            else -> CongklakSettings.seats
        }
        val computers = seats.count { it == LocalSeat.COMPUTER }
        val people = seats.count { it == LocalSeat.PERSON }
        // Every seat on this phone picks its colour: one of eight, except the four homes
        // of a Ludo board. The games without pawns have their own eight, worn by the figures.
        val party = werewolf || penyusup || kata || urut
        val colorOrder = if (party) PlaySettings.partyColors else if (ludo) PlaySettings.pawnColors else PlaySettings.boardColors
        val seatColors = LocalSeats.colors(seats, colorOrder)
        // The table has no empty seats, so its colours skip them too.
        val tableColors = seatColors.filter { it >= 0 }
        val tileColors = seatColors.map { if (it < 0) Theme.border else if (party) partyColor(it) else pawnColor(it) }
        val colorNames = listOf(
            R.string.ular_player_red, R.string.ular_player_blue, R.string.ular_player_green, R.string.ular_player_yellow,
            R.string.color_purple, R.string.color_teal, R.string.color_pink, R.string.color_gray,
        ).map { stringResource(it) }
        val partyNames = listOf(
            R.string.ular_player_blue, R.string.ular_player_red, R.string.ular_player_green, R.string.color_purple,
            R.string.ular_player_yellow, R.string.color_teal, R.string.color_pink, R.string.color_gray,
        ).map { stringResource(it) }
        val level = CongklakSettings.botLevel
        val kapalLevel = PerangKapalSettings.botLevel
        val names = listOf(stringResource(R.string.congklak_player_1), stringResource(R.string.congklak_player_2))
        val you = stringResource(R.string.bot_you)
        val levelName = stringResource(levelLabel(level))
        val kapalLevelName = stringResource(levelLabel(kapalLevel))
        val shape = RoundedCornerShape(20.dp)
        Column(
            Modifier.fillMaxWidth().clay(shape)
                .padding(start = 18.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SettingRow(stringResource(R.string.play_where)) {
                Segmented(
                    options = Place.entries.map { it to stringResource(it.label) },
                    current = place,
                    label = stringResource(R.string.play_where),
                    onChange = { place = it },
                    icons = Place.entries.map { it.icon },
                    fill = true,
                )
            }
            // Online too, so the rows below don't jump when the place changes.
            if (kata) KataLangRow()
            if (nearby && !online && !werewolf) {
                SettingRow(stringResource(R.string.nearby_link)) {
                    Segmented(
                        options = NearbyLink.entries.map { it to stringResource(it.label) },
                        current = nearbyLink,
                        label = stringResource(R.string.nearby_link),
                        onChange = { nearbyLink = it },
                        fill = true,
                    )
                }
            }
            // In a nearby room everyone who joins plays, up to 4. Perang kapal on this phone
            // has its own two tiles below (the second: computer or person).
            if (werewolf && nearby) SettingRow(stringResource(R.string.play_players)) {
                Segmented(
                    options = (WerewolfSettings.MIN_SEATS..WerewolfSettings.MAX_SEATS).map { it to "$it" },
                    current = WerewolfSettings.targetSeats,
                    label = stringResource(R.string.play_players),
                    onChange = WerewolfSettings::chooseSeats,
                    fill = true,
                )
            }
            // Bluetooth holds the host and three guests; larger tables need Wi‑Fi or online.
            val penyusupMax = if (nearby && !online && !lan) PenyusupSettings.MAX_BLUETOOTH_SEATS else PenyusupSettings.MAX_SEATS
            val penyusupSeats = PenyusupSettings.targetSeats.coerceAtMost(penyusupMax)
            if (penyusup && nearby) SettingRow(stringResource(R.string.play_players)) {
                Segmented(
                    options = (PenyusupSettings.MIN_SEATS..penyusupMax).map { it to "$it" },
                    current = penyusupSeats,
                    label = stringResource(R.string.play_players),
                    onChange = PenyusupSettings::chooseSeats,
                    fill = true,
                )
            }
            val kataMax = if (nearby && !online && !lan) KataSettings.MAX_BLUETOOTH_SEATS else KataSettings.MAX_SEATS
            val kataSeats = KataSettings.targetSeats.coerceAtMost(kataMax)
            if (kata && nearby) SettingRow(stringResource(R.string.play_players)) {
                Segmented(
                    options = (KataSettings.MIN_SEATS..kataMax).map { it to "$it" },
                    current = kataSeats,
                    label = stringResource(R.string.play_players),
                    onChange = KataSettings::chooseSeats,
                    fill = true,
                )
            }
            val urutMax = if (nearby && !online && !lan) UrutSettings.MAX_BLUETOOTH_SEATS else UrutSettings.MAX_SEATS
            val urutSeats = UrutSettings.roomSeats.coerceAtMost(urutMax)
            // An online room asks for its seats on the next screen.
            if (urut && nearby && !online) SettingRow(stringResource(R.string.play_players)) {
                Segmented(
                    options = (UrutSettings.MIN_SEATS..urutMax).map { it to "$it" },
                    current = urutSeats,
                    label = stringResource(R.string.play_players),
                    onChange = UrutSettings::chooseRoomSeats,
                    fill = true,
                )
            }
            if (urut && !nearby) SettingRow(stringResource(R.string.play_players)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Six tiles in one row are too narrow for their labels.
                    for (from in seats.indices step 3) SeatTiles(
                        seats = seats.subList(from, from + 3),
                        colors = tileColors.subList(from, from + 3),
                        tappable = if (from == 0) setOf(1, 2) else setOf(0, 1, 2),
                        onTap = { UrutSettings.tapSeat(from + it) },
                        first = from,
                    )
                }
            }
            if ((kata || penyusup || werewolf) && !nearby) SettingRow(stringResource(R.string.play_players)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (from in seats.indices step 4) SeatTiles(
                        seats = seats.subList(from, from + 4),
                        colors = tileColors.subList(from, from + 4),
                        tappable = if (from == 0) setOf(1, 2, 3) else setOf(0, 1, 2, 3),
                        onTap = {
                            when {
                                kata -> KataSettings.tapSeat(from + it)
                                penyusup -> PenyusupSettings.tapSeat(from + it)
                                else -> WerewolfSettings.tapSeat(from + it)
                            }
                        },
                        first = from,
                    )
                }
            }
            if (!nearby && gaple) SettingRow(stringResource(R.string.play_players)) {
                SeatTiles(
                    seats = seats,
                    colors = tileColors,
                    // The first seat is always a person; the others are a person, a computer or empty.
                    tappable = setOf(1, 2, 3),
                    onTap = GapleSettings::tapSeat,
                )
            }
            if (!nearby && balok) SettingRow(stringResource(R.string.play_players)) {
                SeatTiles(
                    seats = seats,
                    colors = tileColors,
                    tappable = setOf(1, 2, 3),
                    onTap = BalokSettings::tapSeat,
                )
            }
            if (!nearby && !kapal && !gaple && !werewolf && !penyusup && !kata && !balok && !urut) SettingRow(stringResource(R.string.play_players)) {
                SeatTiles(
                    seats = seats,
                    colors = tileColors,
                    // Congklak's first seat is always a person; the second is a person or the computer.
                    tappable = if (multi) seats.indices.toSet() else setOf(1),
                    onTap = { i ->
                        when {
                            ular -> UlarTanggaSettings.tapSeat(i)
                            ludo -> LudoSettings.tapSeat(i)
                            else -> CongklakSettings.tapSeat(i)
                        }
                    },
                )
            }
            if (!nearby && kapal) {
                SettingRow(stringResource(R.string.play_players)) {
                    SeatTiles(
                        seats = seats,
                        colors = tileColors,
                        tappable = setOf(1),
                        onTap = PerangKapalSettings::tapSeat,
                    )
                }
            }
            if (!nearby) SettingRow(stringResource(R.string.seat_colors)) {
                SeatColorPicker(
                    game = game.id,
                    seatColors = seatColors,
                    count = colorOrder.size,
                    color = { if (party) partyColor(it) else pawnColor(it) },
                    names = if (party) partyNames else colorNames,
                    onPick = if (party) PlaySettings::choosePartyColor else if (ludo) PlaySettings::choosePawnColor else PlaySettings::chooseBoardColor,
                )
            }
            // What this choice means (or the computer's level). The buttons that start a game
            // sit on the board preview; this only keeps their labels and clicks in step.
            val joinLabel = if (!nearby) 0 else if (online) R.string.room_join else R.string.nearby_join_with_code
            val startLabel = if (online) R.string.room_create else if (nearby) R.string.nearby_host else R.string.bot_start
            val gameId = when {
                ular -> UlarTanggaGame.id
                ludo -> LudoGame.id
                kapal -> PerangKapalGame.id
                gaple -> GapleGame.id
                werewolf -> WerewolfGame.id
                penyusup -> PENYUSUP
                kata -> KATA
                urut -> UrutRules.ID
                balok -> BalokGame.id
                else -> CongklakGame.id
            }
            SideEffect {
                actions.joinLabel = joinLabel
                actions.startLabel = startLabel
                actions.onJoin = {
                    if (joinOnline != online || joinLan != lan) roomCode = ""
                    joinOnline = online
                    joinLan = lan
                    quickMatchGame = gameId
                    joining = true
                }
                actions.onStart = {
                    when {
                        online -> {
                            quickMatchGame = gameId
                            creatingOnlineRoom = true
                        }
                        nearby -> {
                            val startHost = {
                                room = NearbyRoom.host(
                                    this@MainActivity, myName,
                                    when {
                                        ular -> NearbyRoom.Game.ULAR_TANGGA
                                        ludo -> NearbyRoom.Game.LUDO
                                        kapal -> NearbyRoom.Game.PERANG_KAPAL
                                        gaple -> NearbyRoom.Game.GAPLE
                                        werewolf -> NearbyRoom.Game.WEREWOLF
                                        penyusup -> NearbyRoom.Game.PENYUSUP
                                        kata -> NearbyRoom.Game.KATA
                                        urut -> NearbyRoom.Game.URUT
                                        balok -> NearbyRoom.Game.BALOK
                                        else -> NearbyRoom.Game.CONGKLAK
                                    },
                                    lan = werewolf || lan,
                                    seats = when {
                                        werewolf -> WerewolfSettings.targetSeats
                                        kata -> kataSeats
                                        urut -> urutSeats
                                        else -> penyusupSeats.takeIf { penyusup }
                                    },
                                    avatar = myAvatar,
                                )
                            }
                            if (werewolf || lan) startHost() else withBlePermissions { startHost() }
                        }
                        balok -> {
                            val botNames = BotNames.pick(computers, listOf(you))
                            balokTable = BalokHostTable.onPhone(
                                BalokSettings.seats,
                                personName = { n -> if (people == 1) you else getString(R.string.gaple_player_n, n) },
                                computerName = { n -> botNames[n - 1] },
                                level = BalokSettings.botLevel,
                                colors = seatColors,
                            )
                        }
                        urut -> {
                            val botNames = BotNames.pick(computers, listOf(you))
                            urutTable = UrutHostTable.onPhone(
                                seats,
                                personName = { n -> if (people == 1) you else getString(R.string.gaple_player_n, n) },
                                computerName = { n -> botNames[n - 1] },
                                colors = tableColors,
                            )
                        }
                        kata -> {
                            val botNames = BotNames.pick(computers, listOf(you))
                            kataTable = KataHostTable.onPhone(
                                seats,
                                personName = { n -> if (people == 1) you else getString(R.string.gaple_player_n, n) },
                                computerName = { n -> botNames[n - 1] },
                                colors = tableColors,
                            )
                        }
                        penyusup -> {
                            val botNames = BotNames.pick(computers, listOf(you))
                            penyusupTable = PenyusupHostTable.onPhone(
                                seats,
                                personName = { n -> if (people == 1) you else getString(R.string.gaple_player_n, n) },
                                computerName = { n -> botNames[n - 1] },
                                colors = tableColors,
                            )
                        }
                        werewolf -> {
                            val botNames = BotNames.pick(computers, listOf(you))
                            werewolfTable = WerewolfHostTable.onPhone(
                                seats,
                                personName = { n -> if (people == 1) you else getString(R.string.gaple_player_n, n) },
                                computerName = { n -> botNames[n - 1] },
                                colors = tableColors,
                            )
                        }
                        gaple -> {
                            val botNames = BotNames.pick(computers, listOf(you))
                            gapleTable = GapleHostTable.onPhone(
                                seats,
                                personName = { n -> if (people == 1) you else getString(R.string.gaple_player_n, n) },
                                computerName = { n -> botNames[n - 1] },
                                colors = seatColors,
                            )
                        }
                        kapal -> perangKapalTable = if (computers > 0) {
                            PerangKapalHostTable.vsComputer(
                                you, BotNames.next(listOf(you)), kapalLevel, kapalLevelName, seatColors,
                            )
                        } else {
                            PerangKapalHostTable.passAndPlay(names, seatColors)
                        }
                        multi -> {
                            val botNames = BotNames.pick(computers, listOf(you) + colorNames)
                            var nextComputer = 0
                            val players = seats.mapIndexedNotNull { i, kind ->
                                val color = seatColors[i].takeIf { it >= 0 } ?: return@mapIndexedNotNull null
                                when (kind) {
                                    LocalSeat.EMPTY -> null
                                    LocalSeat.COMPUTER -> LocalPlayer(botNames[nextComputer++], computer = true, color = color)
                                    LocalSeat.PERSON -> LocalPlayer(
                                        if (people == 1) you else colorNames[color],
                                        computer = false,
                                        color = color,
                                    )
                                }
                            }
                            if (ludo) ludoTable = LudoHostTable.local(players)
                            else ularTable = UlarTanggaHostTable.local(players)
                        }
                        computers > 0 -> passAndPlay = HostTable.vsComputer(
                            you, BotNames.next(listOf(you)), level, levelName, seatColors,
                        )
                        else -> passAndPlay = HostTable.passAndPlay(names, seatColors)
                    }
                }
            }
            SettingRow(if (!nearby && !werewolf && !penyusup && !kata && !urut && !multi && !gaple && computers > 0) stringResource(R.string.play_level) else "") {
                Box(Modifier.fillMaxWidth()) {
                    when {
                            online -> Detail(stringResource(when {
                                ular -> R.string.ular_detail_online
                                ludo -> R.string.ludo_detail_online
                                kapal -> R.string.perang_kapal_detail_online
                                gaple -> R.string.gaple_detail_online
                                werewolf -> R.string.werewolf_detail_online
                                penyusup -> R.string.penyusup_detail_online
                                kata -> R.string.kata_detail_online
                                urut -> R.string.urut_detail_online
                                balok -> R.string.balok_detail_online
                                else -> R.string.online_detail
                            }))
                            nearby && urut -> Detail(stringResource(R.string.urut_detail_nearby))
                            nearby && kata -> Detail(stringResource(R.string.kata_detail_nearby))
                            nearby && penyusup -> Detail(stringResource(R.string.penyusup_detail_nearby))
                            lan -> Detail(stringResource(if (werewolf) R.string.werewolf_detail_nearby else R.string.nearby_detail_wifi))
                            nearby -> Detail(stringResource(when {
                                ular -> R.string.ular_detail_nearby
                                ludo -> R.string.ludo_detail_nearby
                                kapal -> R.string.perang_kapal_detail_nearby
                                gaple -> R.string.gaple_detail_nearby
                                werewolf -> R.string.werewolf_detail_nearby
                                balok -> R.string.balok_detail_nearby
                                else -> R.string.nearby_detail
                            }))
                            werewolf -> Detail(stringResource(if (people == 1) R.string.werewolf_detail_computer else R.string.werewolf_detail_pass))
                            urut -> Detail(stringResource(when {
                                computers == 0 -> R.string.urut_detail_phone
                                people == 1 -> R.string.urut_detail_computer
                                else -> R.string.urut_detail_mixed
                            }))
                            kata -> Detail(stringResource(when {
                                computers == 0 -> R.string.kata_detail_pass
                                people == 1 -> R.string.kata_detail_computer
                                else -> R.string.kata_detail_mixed
                            }))
                            penyusup -> Detail(stringResource(when {
                                computers == 0 -> R.string.penyusup_detail_pass
                                people == 1 -> R.string.penyusup_detail_computer
                                else -> R.string.penyusup_detail_mixed
                            }))
                            gaple -> Detail(stringResource(when {
                                people == 1 -> R.string.gaple_detail_computer
                                computers == 0 -> R.string.gaple_detail_phone
                                else -> R.string.gaple_detail_mixed
                            }))
                            balok && computers > 0 -> LevelPicker(BalokSettings.botLevel, BalokSettings::chooseLevel)
                            balok -> Detail(stringResource(if (computers == 0) R.string.balok_detail_phone else R.string.balok_detail_mixed))
                            kapal && computers > 0 -> LevelPicker(kapalLevel, PerangKapalSettings::chooseLevel)
                            kapal -> Detail(stringResource(R.string.mode_pass_detail))
                            !multi && computers > 0 -> LevelPicker(level, CongklakSettings::chooseLevel)
                            !multi -> Detail(stringResource(R.string.mode_pass_detail))
                            computers == 0 -> Detail(stringResource(if (ludo) R.string.ludo_detail_phone else R.string.ular_detail_phone))
                            people == 1 -> Detail(stringResource(if (ludo) R.string.ludo_detail_computer else R.string.ular_detail_computer))
                            else -> Detail(stringResource(if (ludo) R.string.ludo_detail_mixed else R.string.ular_detail_mixed))
                        }
                    }
                }
            if (!online) GameRoomOptions(game, onPhone = !nearby, onCard = true)
            if (permissionDenied && !online && !lan) {
                Text(stringResource(R.string.nearby_permission_denied), style = Theme.font(14, FontWeight.Bold, Theme.error))
            }
        }
    }

    /** Joins the room [roomCode] names: online, Wi‑Fi nearby, or Bluetooth nearby. */
    private fun joinRoom() {
        joinError = null
        if (joinOnline) {
            if (RoomCode.isValidOnline(roomCode)) room = NearbyRoom.join(this, roomCode, myName, online = true, avatar = myAvatar)
            return
        }
        if (!RoomCode.isValid(roomCode)) return
        if (joinLan) {
            val e2eHost = intent?.getStringExtra(EXTRA_E2E_LAN_HOST)
            val e2ePort = intent?.getIntExtra(EXTRA_E2E_LAN_PORT, 0) ?: 0
            room = NearbyRoom.join(
                this, roomCode, myName, lan = true, avatar = myAvatar,
                lanHost = e2eHost, lanPort = e2ePort,
            )
            return
        }
        withBlePermissions { room = NearbyRoom.join(this@MainActivity, roomCode, myName, avatar = myAvatar) }
    }

    /** Google's code scanner (no camera permission; Play services shows the camera). */
    private fun scanRoomQr() {
        joinError = null
        val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        GmsBarcodeScanning.getClient(this, options).startScan()
            .addOnSuccessListener { barcode ->
                // Either kind of room, whichever join screen is open.
                val raw = barcode.rawValue
                val nearbyCode = raw?.let(RoomCode::parse)
                val onlineCode = raw?.let(RoomCode::parseOnline)
                if (nearbyCode == null && onlineCode == null) {
                    joinError = R.string.nearby_scan_not_room
                } else {
                    joinOnline = nearbyCode == null
                    roomCode = nearbyCode ?: onlineCode!!
                    joinRoom()
                }
            }
            .addOnFailureListener { joinError = R.string.nearby_scan_failed }
    }

    private fun exitGame() {
        com.ardeman.krida.progress.RankedRoom.clear()
        com.ardeman.krida.progress.CupMatchRoom.clear()
        room = null
        joining = false
    }

    @Composable
    private fun Lobby(r: NearbyRoom) {
        // Leaving a room the guest got into, or the host's own, goes back to the menu; backing
        // out of a search or a failure goes back to the join screen.
        fun leave() {
            r.leave()
            room = null
            if (r.isHost || r.stage == NearbyRoom.Stage.LOBBY) joining = false
        }
        if ((r.isHost && !r.failed) || r.stage == NearbyRoom.Stage.LOBBY) {
            RoomLobby(r, onLeave = ::leave)
        } else {
            ConnectingScreen(r, onCancel = ::leave, onRetry = { room = r.retry(this@MainActivity, myName, myAvatar) })
        }
    }

    private fun withBlePermissions(action: () -> Unit) {
        val needed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT,
            )
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        pendingAction = action
        permissionLauncher.launch(needed)
    }
}

private fun levelLabel(level: CongklakBot.Level) = when (level) {
    CongklakBot.Level.EASY -> R.string.bot_easy
    CongklakBot.Level.HARD -> R.string.bot_hard
    else -> R.string.bot_normal
}

private fun levelLabel(level: BalokBot.Level) = when (level) {
    BalokBot.Level.EASY -> R.string.bot_easy
    BalokBot.Level.HARD -> R.string.bot_hard
    else -> R.string.bot_normal
}

private fun levelLabel(level: PerangKapalBot.Level) = when (level) {
    PerangKapalBot.Level.EASY -> R.string.bot_easy
    PerangKapalBot.Level.HARD -> R.string.bot_hard
    else -> R.string.bot_normal
}

/** Where the game is played; the play card's first choice. */
private enum class Place(val label: Int, val icon: Int) {
    PHONE(R.string.opponent_phone, R.drawable.ic_people),
    NEARBY(R.string.opponent_nearby, R.drawable.ic_nearby),
    ONLINE(R.string.opponent_online, R.drawable.ic_globe),
}

/** Nearby radio: Bluetooth (default) or Wi‑Fi/hotspot (docs/decisions.md). */
private enum class NearbyLink(val label: Int) {
    BLUETOOTH(R.string.nearby_bluetooth),
    WIFI(R.string.nearby_wifi),
}

/**
 * One tile per seat of a game on this phone: a person, a computer, or empty (dashed). A tap
 * on a seat in [tappable] moves it on (see [LocalSeats.next]).
 */
@Composable
private fun SeatTiles(seats: List<LocalSeat>, colors: List<Color>, tappable: Set<Int>, onTap: (Int) -> Unit, first: Int = 0) {
    val change = stringResource(R.string.seat_change)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        seats.forEachIndexed { i, kind ->
            val shape = RoundedCornerShape(12.dp)
            val empty = kind == LocalSeat.EMPTY
            val circle = colors[i]
            val kindLabel = stringResource(
                when (kind) {
                    LocalSeat.PERSON -> R.string.seat_person
                    LocalSeat.COMPUTER -> R.string.opponent_computer
                    LocalSeat.EMPTY -> R.string.seat_empty
                },
            )
            val seatLabel = stringResource(R.string.seat_n, first + i + 1)
            Column(
                Modifier.weight(1f).height(60.dp)
                    .then(if (empty) Modifier.dashedBorder(1.5.dp, Theme.line, 12.dp) else Modifier.clay(shape, Theme.surfaceSoft, Clay.Tile))
                    .clip(shape)
                    .then(
                        if (i in tappable) {
                            Modifier.clickable(role = Role.Button, onClickLabel = change) { Sounds.play(Sounds.Effect.Tap); onTap(i) }
                        } else {
                            Modifier
                        },
                    )
                    .semantics(mergeDescendants = true) {
                        contentDescription = seatLabel
                        stateDescription = kindLabel
                    }
                    .padding(horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            ) {
                Box(
                    Modifier.size(28.dp).then(
                        if (empty) Modifier.dashedBorder(1.5.dp, Theme.border, 14.dp) else Modifier.clip(CircleShape).background(circle),
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    val icon = when (kind) {
                        LocalSeat.PERSON -> R.drawable.ic_people
                        LocalSeat.COMPUTER -> R.drawable.ic_computer
                        LocalSeat.EMPTY -> R.drawable.ic_add
                    }
                    val tint = if (empty) Theme.muted else if (circle.luminance() > 0.5f) Theme.inkOnLight else Color.White
                    Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
                }
                Text(
                    kindLabel,
                    style = Theme.font(12, FontWeight.Bold, if (empty) Theme.muted else Theme.ink),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * A dot per filled seat on this phone in its colour. Tapping one opens the colours for that seat;
 * a colour another seat plays shows that seat's number, and picking it switches the two.
 * [seatColors] is `-1` at empty seats. Same as iOS.
 */
@Composable
private fun SeatColorPicker(
    game: String,
    seatColors: List<Int>,
    count: Int,
    color: (Int) -> Color,
    names: List<String>,
    onPick: (Int, Int) -> Unit,
) {
    var chosen by remember(game) { mutableStateOf<Int?>(null) }
    val open = chosen?.takeIf { seatColors.getOrElse(it) { -1 } >= 0 }
    val filled = seatColors.indices.filter { seatColors[it] >= 0 }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ColorDots(filled.size) { i, dot ->
            val seat = filled[i]
            val c = seatColors[seat]
            ColorDot(
                color(c), "${i + 1}", ring = seat == open, modifier = dot,
                label = "${stringResource(R.string.seat_n, i + 1)}, ${names[c]}",
            ) { chosen = if (seat == open) null else seat }
        }
        if (open != null) {
            ColorDots(count, Modifier.clay(RoundedCornerShape(14.dp), Theme.surfaceSoft, Clay.Tile)) { c, dot ->
                val holder = filled.indexOfFirst { seatColors[it] == c }
                val mine = seatColors[open] == c
                ColorDot(
                    color(c), if (mine) "✓" else if (holder >= 0) "${holder + 1}" else "", ring = mine, modifier = dot,
                    label = when {
                        mine -> stringResource(R.string.nearby_color_chosen, names[c])
                        holder >= 0 -> stringResource(R.string.seat_color_switch, names[c], holder + 1)
                        else -> names[c]
                    },
                ) { onPick(open, c) }
            }
        }
    }
}

/** Up to eight dots in one row, each in an equal share of eight so both rows line up. */
@Composable
private fun ColorDots(count: Int, modifier: Modifier = Modifier, dot: @Composable (Int, Modifier) -> Unit) {
    Row(modifier.fillMaxWidth()) {
        for (i in 0 until maxOf(count, PlaySettings.PARTY_COLORS)) {
            if (i < count) dot(i, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun ColorDot(color: Color, text: String, ring: Boolean, label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(44.dp)
            .clickable(interactionSource = null, indication = null, role = Role.Button) { Sounds.play(Sounds.Effect.Tap); onClick() }
            .clearAndSetSemantics { contentDescription = label; selected = ring },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(34.dp)
                .then(if (ring) Modifier.border(2.dp, Theme.ink, CircleShape).padding(4.dp) else Modifier)
                .clip(CircleShape).background(color),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, style = Theme.font(13, FontWeight.Black, if (color.luminance() > 0.5f) Theme.inkOnLight else Color.White), maxLines = 1)
        }
    }
}

/** Penyusup has no rules object of its own to take the id from. */
private val PENYUSUP = StandardRules.penyusup.id
private val KATA = StandardRules.kataBerantai.id

/** The games the left card switches between, until the game list exists. */
private enum class Game(val id: String, val title: Int, val players: Int, val tagline: Int, val face: Color, val edge: Color) {
    CONGKLAK(CongklakGame.id, R.string.congklak_title, R.string.congklak_card_players, R.string.congklak_card_tagline, Theme.wood, Theme.woodShadow),
    ULAR_TANGGA(UlarTanggaGame.id, R.string.ular_title, R.string.ular_card_players, R.string.ular_card_tagline, Color(0xFF4F8A3B), Color(0xFF3B6A2B)),
    LUDO(LudoGame.id, R.string.ludo_title, R.string.ludo_card_players, R.string.ludo_card_tagline, Color(0xFF3D6EB5), Color(0xFF2A5085)),
    PERANG_KAPAL(PerangKapalGame.id, R.string.perang_kapal_title, R.string.perang_kapal_card_players, R.string.perang_kapal_card_tagline, Color(0xFF1B4F72), Color(0xFF123A54)),
    GAPLE(GapleGame.id, R.string.gaple_title, R.string.gaple_card_players, R.string.gaple_card_tagline, Color(0xFF7B2D3B), Color(0xFF5A1F2B)),
    WEREWOLF(WerewolfGame.id, R.string.werewolf_title, R.string.werewolf_card_players, R.string.werewolf_card_tagline, Color(0xFF1A2332), Color(0xFF0F1520)),
    PENYUSUP(StandardRules.penyusup.id, R.string.penyusup_title, R.string.penyusup_card_players, R.string.penyusup_card_tagline, Color(0xFF3B2752), Color(0xFF2A1B3C)),
    BALOK(BalokGame.id, R.string.balok_title, R.string.balok_card_players, R.string.balok_card_tagline, Theme.wood, Theme.woodShadow),
    KATA(StandardRules.kataBerantai.id, R.string.kata_title, R.string.kata_card_players, R.string.kata_card_tagline, Color(0xFF1F6B63), Color(0xFF154B45)),
    URUT(UrutRules.ID, R.string.urut_title, R.string.urut_card_players, R.string.urut_card_tagline, Color(0xFF3A332D), Color(0xFF26211D)),
}

private fun nearbyGame(id: String) = when (id) {
    LudoGame.id -> NearbyRoom.Game.LUDO
    UlarTanggaGame.id -> NearbyRoom.Game.ULAR_TANGGA
    PerangKapalGame.id -> NearbyRoom.Game.PERANG_KAPAL
    GapleGame.id -> NearbyRoom.Game.GAPLE
    WerewolfGame.id -> NearbyRoom.Game.WEREWOLF
    PENYUSUP -> NearbyRoom.Game.PENYUSUP
    KATA -> NearbyRoom.Game.KATA
    UrutRules.ID -> NearbyRoom.Game.URUT
    BalokGame.id -> NearbyRoom.Game.BALOK
    else -> NearbyRoom.Game.CONGKLAK
}

/** Words Kata Berantai accepts in games started here, apart from the app's language. */
@Composable
private fun KataLangRow() {
    SettingRow(stringResource(R.string.kata_lang)) {
        Segmented(
            options = KataLang.ALL.map { it to stringResource(kataLangLabel(it)) },
            current = KataSettings.lang,
            label = stringResource(R.string.kata_lang),
            onChange = KataSettings::chooseLang,
            fill = true,
        )
    }
}

/** [onCard]: on the play card, which shows the word language under the place itself. */
@Composable
private fun GameRoomOptions(game: Any, onPhone: Boolean = false, onCard: Boolean = false) {
    val ular = game == Game.ULAR_TANGGA || game == UlarTanggaGame.id
    val ludo = game == Game.LUDO || game == LudoGame.id
    val kapal = game == Game.PERANG_KAPAL || game == PerangKapalGame.id
    val gaple = game == Game.GAPLE || game == GapleGame.id
    val werewolf = game == Game.WEREWOLF || game == WerewolfGame.id
    val balok = game == Game.BALOK
    val penyusup = game == Game.PENYUSUP || game == PENYUSUP
    val kata = game == Game.KATA || game == KATA
    val urut = game == Game.URUT || game == UrutRules.ID
    when {
        urut -> {
            // Nine cards only suit a small table; a bigger one plays twelve.
            val nine = !onPhone || UrutSettings.seats.count { it != LocalSeat.EMPTY } <= UrutRules.MAX_PLAYERS_NINE
            SettingRow(stringResource(R.string.urut_cards)) {
                Segmented(
                    options = UrutRules.CARDS.filter { it != 9 || nine }.map {
                        it to when (it) {
                            9 -> stringResource(R.string.urut_cards_9)
                            16 -> stringResource(R.string.urut_cards_16)
                            else -> "$it"
                        }
                    },
                    current = if (nine) UrutSettings.cards else UrutSettings.cards.coerceAtLeast(UrutRules.DEFAULT_CARDS),
                    label = stringResource(R.string.urut_cards),
                    onChange = UrutSettings::chooseCards,
                    fill = true,
                )
            }
            if (!onPhone || UrutSettings.seats.any { it == LocalSeat.COMPUTER }) {
                SettingRow(stringResource(R.string.play_level)) {
                    Segmented(
                        options = UrutBot.Level.entries.map {
                            it to stringResource(
                                when (it) {
                                    UrutBot.Level.EASY -> R.string.bot_easy
                                    UrutBot.Level.HARD -> R.string.bot_hard
                                    else -> R.string.bot_normal
                                },
                            )
                        },
                        current = UrutSettings.botLevel,
                        label = stringResource(R.string.play_level),
                        onChange = UrutSettings::chooseLevel,
                        fill = true,
                    )
                }
            }
            Hint(stringResource(R.string.urut_hint))
        }
        kata -> {
            if (!onCard) KataLangRow()
            if (!onPhone || KataSettings.seats.any { it == LocalSeat.COMPUTER }) {
                SettingRow(stringResource(R.string.play_level)) {
                    Segmented(
                        options = KataBot.Level.entries.map {
                            it to stringResource(
                                when (it) {
                                    KataBot.Level.EASY -> R.string.bot_easy
                                    KataBot.Level.HARD -> R.string.bot_hard
                                    else -> R.string.bot_normal
                                },
                            )
                        },
                        current = KataSettings.botLevel,
                        label = stringResource(R.string.play_level),
                        onChange = KataSettings::chooseLevel,
                        fill = true,
                    )
                }
            }
            Hint(stringResource(R.string.kata_hint))
        }
        penyusup -> {
            // Nobody but people when the phone is passed around.
            if (!onPhone || PenyusupSettings.seats.any { it == LocalSeat.COMPUTER }) {
                SettingRow(stringResource(R.string.play_level)) {
                    Segmented(
                        options = PenyusupBot.Level.entries.map {
                            it to stringResource(
                                when (it) {
                                    PenyusupBot.Level.EASY -> R.string.bot_easy
                                    PenyusupBot.Level.HARD -> R.string.bot_hard
                                    else -> R.string.bot_normal
                                },
                            )
                        },
                        current = PenyusupSettings.botLevel,
                        label = stringResource(R.string.play_level),
                        onChange = PenyusupSettings::chooseLevel,
                        fill = true,
                    )
                }
                Hint(stringResource(R.string.penyusup_hint))
            }
        }
        werewolf -> {
            SettingRow(stringResource(R.string.play_level)) {
                Segmented(
                    options = WerewolfBot.Level.entries.map {
                        it to stringResource(
                            when (it) {
                                WerewolfBot.Level.EASY -> R.string.bot_easy
                                WerewolfBot.Level.HARD -> R.string.bot_hard
                                else -> R.string.bot_normal
                            },
                        )
                    },
                    current = WerewolfSettings.botLevel,
                    label = stringResource(R.string.play_level),
                    onChange = WerewolfSettings::chooseLevel,
                    fill = true,
                )
            }
            Hint(stringResource(R.string.werewolf_hint))
        }
        gaple -> {
            // Partners only make sense with four at the table; a room may fill to four.
            if (game != Game.GAPLE || !onPhone || GapleSettings.players == 4) SettingRow(stringResource(R.string.gaple_partners)) {
                Segmented(
                    options = listOf(false to stringResource(R.string.gaple_partners_off), true to stringResource(R.string.gaple_partners_across)),
                    current = GapleSettings.options.partners,
                    label = stringResource(R.string.gaple_partners),
                    onChange = GapleSettings::choosePartners,
                    fill = true,
                )
            }
            // Drawing needs face-down tiles, so fewer than four at the table; a room may stay below four.
            if (game != Game.GAPLE || !onPhone || GapleSettings.players < 4) SettingRow(stringResource(R.string.gaple_draw)) {
                Segmented(
                    options = listOf(false to stringResource(R.string.gaple_draw_off), true to stringResource(R.string.gaple_draw_on)),
                    current = GapleSettings.options.draw,
                    label = stringResource(R.string.gaple_draw),
                    onChange = GapleSettings::chooseDraw,
                    fill = true,
                )
            }
            SettingRow(stringResource(R.string.gaple_match)) {
                Segmented(
                    options = listOf(false to stringResource(R.string.gaple_match_off), true to stringResource(R.string.gaple_match_on)),
                    current = GapleSettings.options.match,
                    label = stringResource(R.string.gaple_match),
                    onChange = GapleSettings::chooseMatch,
                    fill = true,
                )
            }
            Hint(stringResource(if (GapleSettings.options.match) R.string.gaple_hint_match else R.string.gaple_hint))
        }
        ular -> SettingRow(stringResource(R.string.play_rules)) { UlarTanggaOptionChips() }
        ludo -> SettingRow(stringResource(R.string.play_rules)) { LudoOptionChips() }
        kapal -> SettingRow(stringResource(R.string.play_rules)) { PerangKapalOptionChips() }
        balok -> SettingRow(stringResource(R.string.play_rules)) { BalokOptionChips() }
        else -> SettingRow(stringResource(R.string.play_rules)) { CongklakOptionChips() }
    }
}

/** Perang kapal's rule option as a toggle chip, saved as it changes. Same shape as balok. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun PerangKapalOptionChips() {
    val on = PerangKapalSettings.options.hitPlaysAgain
    var touched by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val shape = RoundedCornerShape(10.dp)
            Box(
                Modifier.height(34.dp).clayChip(shape, on)
                    .toggleable(value = on, role = Role.Checkbox) {
                        touched = true
                        PerangKapalSettings.chooseHitPlaysAgain(it)
                    }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(R.string.perang_kapal_option_again), style = Theme.font(13, color = if (on) Theme.accent else Theme.muted), maxLines = 1)
            }
        }
        Hint(stringResource(if (!touched) R.string.perang_kapal_hint else if (on) R.string.perang_kapal_hint_again_on else R.string.perang_kapal_hint_again_off))
    }
}

/** Ludo's rule options as toggle chips, saved as they change. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun LudoOptionChips() {
    val o = LudoSettings.options
    val chips = listOf(
        Triple(R.string.ludo_option_six_enter, o.sixToEnter) { v: Boolean -> o.copy(sixToEnter = v) },
        Triple(R.string.ludo_option_six_again, o.sixRollsAgain) { v: Boolean -> o.copy(sixRollsAgain = v) },
        Triple(R.string.ludo_option_capture_again, o.captureRollsAgain) { v: Boolean -> o.copy(captureRollsAgain = v) },
        Triple(R.string.ludo_option_first_ends, o.firstFinishEnds) { v: Boolean -> o.copy(firstFinishEnds = v) },
        Triple(R.string.ludo_option_block_pass, o.blocksStopPassing) { v: Boolean -> o.copy(blocksStopPassing = v) },
    )
    val hints = listOf(
        R.string.ludo_hint_six_enter_on to R.string.ludo_hint_six_enter_off,
        R.string.ludo_hint_six_again_on to R.string.ludo_hint_six_again_off,
        R.string.ludo_hint_capture_again_on to R.string.ludo_hint_capture_again_off,
        R.string.ludo_hint_first_ends_on to R.string.ludo_hint_first_ends_off,
        R.string.ludo_hint_block_pass_on to R.string.ludo_hint_block_pass_off,
    )
    var last by rememberSaveable { mutableStateOf(-1) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            chips.forEach { (label, on, change) ->
                val shape = RoundedCornerShape(10.dp)
                Box(
                    Modifier.height(34.dp).clayChip(shape, on)
                        .toggleable(value = on, role = Role.Checkbox) {
                            last = chips.indexOfFirst { c -> c.first == label }
                            LudoSettings.chooseOptions(change(it))
                        }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(stringResource(label), style = Theme.font(13, color = if (on) Theme.accent else Theme.muted), maxLines = 1)
                }
            }
        }
        Hint(stringResource(hints.getOrNull(last)?.let { if (chips[last].second) it.first else it.second } ?: R.string.ludo_hint_tap))
    }
}

/** Balok's rule option as a toggle chip, saved as it changes. Same shape as congklak. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun BalokOptionChips() {
    val on = BalokSettings.options.clearPlaysAgain
    var touched by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val shape = RoundedCornerShape(10.dp)
            Box(
                Modifier.height(34.dp).clayChip(shape, on)
                    .toggleable(value = on, role = Role.Checkbox) {
                        touched = true
                        BalokSettings.chooseClearPlaysAgain(it)
                    }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(R.string.balok_option_again), style = Theme.font(13, color = if (on) Theme.accent else Theme.muted), maxLines = 1)
            }
        }
        Hint(stringResource(if (!touched) R.string.balok_hint else if (on) R.string.balok_hint_again_on else R.string.balok_hint_again_off))
    }
}

/** Congklak's rule options as toggle chips, saved as they change. Same shape as ular tangga. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun CongklakOptionChips() {
    val pastStore = CongklakSettings.tembakAfterStore
    val nextPlayer = CongklakSettings.storeEndsTurn
    val chips = listOf(
        Triple(R.string.capture_after_store, pastStore, CongklakSettings::chooseTembakAfterStore),
        Triple(R.string.store_next_player, nextPlayer, CongklakSettings::chooseStoreEndsTurn),
    )
    val hints = listOf(
        R.string.capture_hint_after_store to R.string.capture_hint_anytime,
        R.string.store_hint_next to R.string.store_hint_again,
    )
    var last by rememberSaveable { mutableStateOf(-1) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            chips.forEach { (label, on, change) ->
                val shape = RoundedCornerShape(10.dp)
                Box(
                    Modifier.height(34.dp).clayChip(shape, on)
                        .toggleable(value = on, role = Role.Checkbox) {
                            last = chips.indexOfFirst { c -> c.first == label }
                            change(it)
                        }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(stringResource(label), style = Theme.font(13, color = if (on) Theme.accent else Theme.muted), maxLines = 1)
                }
            }
        }
        Hint(stringResource(hints.getOrNull(last)?.let { if (chips[last].second) it.first else it.second } ?: R.string.ular_hint_tap))
    }
}

/** Ular tangga's rule options as toggle chips, saved as they change. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun UlarTanggaOptionChips() {
    val o = UlarTanggaSettings.options
    val chips = listOf(
        Triple(R.string.ular_option_six_again, o.sixRollsAgain) { v: Boolean -> o.copy(sixRollsAgain = v) },
        Triple(R.string.ular_option_six_to_enter, o.sixToEnter) { v: Boolean -> o.copy(sixToEnter = v) },
        Triple(R.string.ular_option_bounce, o.bounceBack) { v: Boolean -> o.copy(bounceBack = v) },
        Triple(R.string.ular_option_first_ends, o.firstFinishEnds) { v: Boolean -> o.copy(firstFinishEnds = v) },
    )
    // What each chip means when on and off, in chip order.
    val hints = listOf(
        R.string.ular_hint_six_again_on to R.string.ular_hint_six_again_off,
        R.string.ular_hint_six_to_enter_on to R.string.ular_hint_six_to_enter_off,
        R.string.ular_hint_bounce_on to R.string.ular_hint_bounce_off,
        R.string.ular_hint_first_ends_on to R.string.ular_hint_first_ends_off,
    )
    // The chip tapped last; its meaning shows under the chips.
    var last by rememberSaveable { mutableStateOf(-1) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            chips.forEach { (label, on, change) ->
                val shape = RoundedCornerShape(10.dp)
                Box(
                    Modifier.height(34.dp).clayChip(shape, on)
                        .toggleable(value = on, role = Role.Checkbox) { last = chips.indexOfFirst { c -> c.first == label }; UlarTanggaSettings.chooseOptions(change(it)) }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(stringResource(label), style = Theme.font(13, color = if (on) Theme.accent else Theme.muted), maxLines = 1)
                }
            }
        }
        Hint(stringResource(hints.getOrNull(last)?.let { if (chips[last].second) it.first else it.second } ?: R.string.ular_hint_tap))
    }
}

/** A small label above its control; an empty label keeps the rows' spacing. */
@Composable
private fun SettingRow(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = Theme.font(13, FontWeight.Bold, Theme.muted), maxLines = 1)
        Box(Modifier.fillMaxWidth().heightIn(min = 44.dp), contentAlignment = Alignment.CenterStart) { content() }
    }
}

/** A short explanation under a rule control. */
@Composable
private fun Hint(text: String) =
    Text(text, style = Theme.font(12, FontWeight.SemiBold, Theme.muted), maxLines = 2, overflow = TextOverflow.Ellipsis)

@Composable
private fun Detail(text: String) =
    Text(text, style = Theme.font(14, FontWeight.SemiBold, Theme.muted), maxLines = 2, overflow = TextOverflow.Ellipsis)

/** Mudah / Sedang / Sulit segmented picker. */
@Composable
private fun LevelPicker(level: CongklakBot.Level, onChange: (CongklakBot.Level) -> Unit) = Segmented(
    fill = true,
    options = listOf(CongklakBot.Level.EASY, CongklakBot.Level.NORMAL, CongklakBot.Level.HARD).map { it to stringResource(levelLabel(it)) },
    current = level,
    label = stringResource(R.string.bot_level),
    onChange = onChange,
)

@Composable
private fun LevelPicker(level: BalokBot.Level, onChange: (BalokBot.Level) -> Unit) = Segmented(
    fill = true,
    options = listOf(BalokBot.Level.EASY, BalokBot.Level.NORMAL, BalokBot.Level.HARD).map { it to stringResource(levelLabel(it)) },
    current = level,
    label = stringResource(R.string.bot_level),
    onChange = onChange,
)

@Composable
private fun LevelPicker(level: PerangKapalBot.Level, onChange: (PerangKapalBot.Level) -> Unit) = Segmented(
    fill = true,
    options = listOf(PerangKapalBot.Level.EASY, PerangKapalBot.Level.NORMAL, PerangKapalBot.Level.HARD).map { it to stringResource(levelLabel(it)) },
    current = level,
    label = stringResource(R.string.bot_level),
    onChange = onChange,
)

/**
 * Start / Join / Create room, drawn on the current game's board preview.
 * Labels are state so the card recomposes only when the words change; the clicks are
 * plain vars updated every frame from the play card. Call them through the bar (`{ onStart() }`),
 * never pass them on: the buttons do not recompose, so they would keep an old choice.
 */
private class PlayActionBar {
    var joinLabel by mutableStateOf(0)
    var startLabel by mutableStateOf(R.string.bot_start)
    var onJoin: () -> Unit = {}
    var onStart: () -> Unit = {}
}

@Composable
private fun PlayActionButtons(actions: PlayActionBar, modifier: Modifier = Modifier) {
    val join = actions.joinLabel
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // The landscape game card is about 236 dp wide, too narrow for "Gabung" and
        // "Buat room" side by side. A wide portrait card keeps them on one row.
        val stack = join != 0 && maxWidth < 280.dp
        if (stack) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(stringResource(join), { actions.onJoin() }, Modifier.fillMaxWidth(), tint = Theme.muted)
                PrimaryButton(stringResource(actions.startLabel), { actions.onStart() }, Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (join != 0) {
                    SecondaryButton(stringResource(join), { actions.onJoin() }, Modifier.weight(1f), tint = Theme.muted)
                }
                PrimaryButton(stringResource(actions.startLabel), { actions.onStart() }, Modifier.weight(1f))
            }
        }
    }
}

/**
 * The game tile on the home screen, with a snapshot of the real board; the arrows or a swipe
 * slide to the next game (the play card on the right follows). The buttons that start a game
 * sit on this card's preview and follow the play card's choice.
 */
@Composable
private fun GameCard(
    game: Game,
    onGame: (Game) -> Unit,
    modifier: Modifier,
    onReady: () -> Unit,
    actions: PlayActionBar,
) {
    val games = Game.entries
    val n = games.size
    // A looping carousel: the pages repeat the games, starting far from both ends, so a swipe or
    // an arrow slides the next card in attached to the current one.
    val pager = rememberPagerState(initialPage = n * 500 + game.ordinal) { n * 1000 }
    val scope = rememberCoroutineScope()
    val pick by rememberUpdatedState(onGame)
    val slide = tween<Float>(420, easing = FastOutSlowInEasing)
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { pick(games[it % n]) } }
    // Keeps the pager on [game] if it changes from outside (smooth, same as a swipe).
    LaunchedEffect(game) {
        val shown = games[pager.settledPage % n]
        if (shown != game) {
            pager.animateScrollToPage(pager.settledPage + game.ordinal - shown.ordinal, animationSpec = slide)
        }
    }
    fun step(d: Int) {
        scope.launch { pager.animateScrollToPage(pager.targetPage + d, animationSpec = slide) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            GamesPlayedSender.send()
            InstallReport.sync()
            PlayersOnline.refresh()
            delay(60_000)
        }
    }
    val context = LocalContext.current
    var baking by remember { mutableStateOf(Game.entries.first()) }
    var installed by remember { mutableStateOf(PreviewFiles.cardsReady(context)) }
    LaunchedEffect(Unit) { if (installed) onReady() }
    val bakingNow by rememberUpdatedState(baking)
    fun advanceBake() {
        if (installed) return
        val all = Game.entries
        val i = all.indexOf(bakingNow)
        if (i < 0 || i + 1 >= all.size) {
            installed = true
            onReady()
        } else {
            baking = all[i + 1]
        }
    }
    Box(modifier.fillMaxWidth()) {
        if (!installed) {
            // First launch draws every card under the loading screen and keeps the picture.
            GameCardFace(baking, onReady = { advanceBake() }, Modifier.fillMaxSize())
            LaunchedEffect(baking) {
                delay(2500)
                advanceBake()
            }
            return@Box
        }
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
            pageSpacing = 14.dp,
            beyondViewportPageCount = 1,
            flingBehavior = PagerDefaults.flingBehavior(state = pager, snapAnimationSpec = slide),
            key = { it },
        ) { page ->
            val offset = ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue
            val pageGame = games[page % n]
            GameCardFace(pageGame, {}, Modifier.graphicsLayer {
                // Neighbours ease smaller and fade a little while the finger drags.
                val t = offset.coerceIn(0f, 1f)
                alpha = lerp(1f, 0.72f, t)
                val scale = lerp(1f, 0.94f, t)
                scaleX = scale
                scaleY = scale
            }, actions = if (pageGame == game) actions else null)
        }
        // The arrows stay put above the sliding cards, so they're always in the same spot.
        Row(Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SwitchArrow(R.drawable.ic_chevron_left, stringResource(R.string.menu_prev_game)) { step(-1) }
            SwitchArrow(R.drawable.ic_chevron_right, stringResource(R.string.menu_next_game)) { step(1) }
        }
    }
}

@Composable
private fun GameCardFace(
    game: Game,
    onReady: () -> Unit,
    modifier: Modifier = Modifier,
    actions: PlayActionBar? = null,
) {
    val shape = RoundedCornerShape(22.dp)
    val cream = Color(0xFFF3DDBE)
    Box(modifier.fillMaxSize().background(game.edge, shape)) {
        Column(
            Modifier.fillMaxSize().padding(bottom = 6.dp).background(game.face, shape).padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Room on the right for the arrows, which GameCard draws above the pages.
            Column(Modifier.padding(end = 80.dp).heightIn(min = 34.dp), verticalArrangement = Arrangement.Center) {
                Text(stringResource(game.title), style = Theme.font(20, FontWeight.Black, Color(0xFFFFF6E8)).copy(lineHeight = 22.sp), maxLines = 2)
                val online = PlayersOnline.counts[game.id] ?: 0
                val players = stringResource(game.players)
                Text(
                    if (online > 0) stringResource(R.string.card_players_online, players, online) else players,
                    style = Theme.font(13, FontWeight.Bold, cream),
                    maxLines = 1,
                )
            }
            Box(Modifier.fillMaxWidth().weight(1f).heightIn(min = 80.dp).padding(end = 6.dp)) {
                val preview = Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp))
                when (game) {
                    Game.CONGKLAK -> BoardPreview(preview, onReady = onReady)
                    Game.ULAR_TANGGA -> VoxelPreview("ular_tangga", null, preview, onReady) { view ->
                        // Zoomed in on the first rows: ladder 4→25 and snake 27→5, both whole.
                        UlarTanggaRenderer(view).apply {
                            val pawns = (0 until UlarTanggaBoard.PIECES).map { UlarTanggaBoard.pieceSpot(0, it, true) }
                            pawns.forEachIndexed { seat, spot -> place(seat, spot) }
                            frame(listOf(4, 5, 25, 27).map { UlarTanggaBoard.squareAnchor(it) })
                        }
                    }
                    Game.LUDO -> LudoPreview(preview, onReady = onReady)
                    Game.PERANG_KAPAL -> PerangKapalPreview(preview, onReady = onReady)
                    Game.GAPLE -> GaplePreview(preview, onReady = onReady)
                    Game.WEREWOLF -> WerewolfPreview(preview, onReady = onReady)
                    Game.PENYUSUP -> PenyusupPreview(preview, onReady = onReady)
                    Game.BALOK -> BalokPreview(preview, onReady = onReady)
                    Game.KATA -> KataPreview(preview, onReady = onReady)
                    Game.URUT -> UrutPreview(preview, onReady = onReady)
                }
                if (actions != null) {
                    PlayActionButtons(
                        actions,
                        Modifier.align(Alignment.BottomCenter).padding(horizontal = 8.dp, vertical = 8.dp),
                    )
                }
            }
            Row(Modifier.padding(end = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
                Text(stringResource(game.tagline), style = Theme.font(13, FontWeight.SemiBold, cream), modifier = Modifier.weight(1f))
                val played = PlayersOnline.played[game.id] ?: 0
                if (played > 0) {
                    val language = LocalContext.current.resources.configuration.locales[0].language
                    val count = GamesPlayed.compact(played, indonesian = language == "in" || language == "id")
                    Text(pluralStringResource(R.plurals.card_played, played.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), count), style = Theme.font(13, FontWeight.Bold, cream), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun SwitchArrow(icon: Int, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f))
            .clickable(role = Role.Button) { Sounds.play(Sounds.Effect.Tap); onClick() }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = Color(0xFFFFF6E8), modifier = Modifier.size(20.dp))
    }
}

private const val STARTUP_MIN_MS = 700L
private const val STARTUP_MAX_MS = 8000L

/** Emulator LAN e2e: TCP via adb forward (`scripts/test-android-lan.mjs`). */
const val EXTRA_E2E_LAN_HOST = "e2eLanHost"
const val EXTRA_E2E_LAN_PORT = "e2eLanPort"
