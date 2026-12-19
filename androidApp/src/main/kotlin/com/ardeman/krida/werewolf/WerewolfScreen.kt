package com.ardeman.krida.werewolf

import com.ardeman.krida.core.games.WerewolfVillage
import com.ardeman.krida.congklak.VoxelPreview
import com.ardeman.krida.account.AvatarBadge
import com.ardeman.krida.account.BotFace
import com.ardeman.krida.account.SeatAvatar
import com.ardeman.krida.account.avatarOf
import com.ardeman.krida.account.isBot
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.ardeman.krida.R
import com.ardeman.krida.ads.Ads
import com.ardeman.krida.core.games.WerewolfGame
import com.ardeman.krida.core.games.WerewolfMove
import com.ardeman.krida.core.games.WerewolfPhase
import com.ardeman.krida.core.games.WerewolfRole
import com.ardeman.krida.core.games.WerewolfState
import com.ardeman.krida.core.protocol.Krida
import com.ardeman.krida.core.protocol.WerewolfClaims
import com.ardeman.krida.ui.CircleIconButton
import com.ardeman.krida.ui.clay
import com.ardeman.krida.ui.CountdownNotice
import com.ardeman.krida.ui.EmoteHud
import com.ardeman.krida.ui.HostLeaveConfirm
import com.ardeman.krida.ui.LinkDots
import com.ardeman.krida.ui.LocalTallWindow
import com.ardeman.krida.ui.PrimaryButton
import com.ardeman.krida.ui.SecondaryButton
import com.ardeman.krida.ui.SoundToggles
import com.ardeman.krida.ui.Sounds
import com.ardeman.krida.core.games.ResultFeel
import com.ardeman.krida.ui.ResultPanel
import com.ardeman.krida.ui.rememberGameNote
import com.ardeman.krida.ui.Theme
import com.ardeman.krida.ui.TurnTimer
import com.ardeman.krida.ui.gameInsets
import com.ardeman.krida.ui.GameMusic
import com.ardeman.krida.ui.FinaleEntry
import com.ardeman.krida.ui.WinFinaleGate
import com.ardeman.krida.ui.finalePush
import com.ardeman.krida.ui.rememberFinaleClock
import com.ardeman.krida.ui.rememberGameLifetime
import kotlin.random.Random
import kotlinx.coroutines.delay

@Composable
fun WerewolfScreen(table: WerewolfTable, onExit: () -> Unit) {
    Board(table, onExit)
}

/** The real village, for the menu card (same baked-picture path as the other games). */
@Composable
fun WerewolfPreview(modifier: Modifier = Modifier, onReady: () -> Unit = {}) =
    VoxelPreview("werewolf", null, modifier, onReady) { view ->
        WerewolfRenderer(view).apply {
            applyBoard(WerewolfVillage.previewState(), -1, WerewolfVillage.PREVIEW_FOCUS)
            resume()
        }
    }

@Composable
private fun Board(table: WerewolfTable, onExit: () -> Unit) {
    val lifetime = rememberGameLifetime(table) {
        table.onUpdate = null
        table.leave()
        Sounds.stopGameAudio()
    }
    var state by remember { mutableStateOf(table.latest) }
    GameMusic(werewolfMusic(state.phase))
    var showRules by remember { mutableStateOf(false) }
    var showRole by remember { mutableStateOf(false) }
    var roleShown by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<Int?>(null) }
    var village by remember { mutableStateOf<WerewolfRenderer?>(null) }
    var labelPoints by remember { mutableStateOf<List<FloatArray>>(emptyList()) }
    var beating by remember { mutableStateOf(false) }
    /** Seats whose Eliminated nameplate is held until their dawn/lynch beat ends. */
    var beatingSinks by remember { mutableStateOf(setOf<Int>()) }
    var autoSkipBeats by remember { mutableStateOf(false) }
    var playedBeats by remember { mutableStateOf(setOf<String>()) }
    var winBeatDone by remember { mutableStateOf(false) }
    val me = table.mySeat
    val autoSeats = remember { mutableStateListOf<Int>() }
    var autoResume by remember { mutableIntStateOf(0) }
    val myRole = state.roles.getOrNull(me).orEmpty()
    LaunchedEffect(myRole, state.day) {
        if (!roleShown && myRole.isNotEmpty() && state.day <= 1) {
            roleShown = true
            showRole = true
        }
    }

    // Phase calls once per phase/day (not on every bot nightDone update).
    var announcedKey by remember { mutableStateOf<String?>(null) }
    var announcedPhase by remember { mutableStateOf<String?>(null) }
    var dawnAudioPlayed by remember { mutableStateOf(setOf<String>()) }
    val audioKey = werewolfAudioKey(state)
    LaunchedEffect(audioKey, lifetime.active) {
        if (!lifetime.active) return@LaunchedEffect
        if (audioKey == announcedKey) return@LaunchedEffect
        announcedKey = audioKey
        val previous = announcedPhase
        announcedPhase = state.phase
        announceWerewolfPhase(state, me, previous, dawnAudioPlayed) { dawnAudioPlayed = it }
    }

    val focusSeat = when {
        picking != null -> picking
        state.phase == WerewolfPhase.VOTE || state.phase == WerewolfPhase.SHERIFF_ELECT ->
            topVotedSeat(state)
        else -> me.takeIf { state.alive.getOrElse(it) { false } }
    }
    LaunchedEffect(village, state, lifetime.active, autoSkipBeats, beating, focusSeat) {
        val r = village ?: return@LaunchedEffect
        if (!lifetime.active) return@LaunchedEffect
        r.applyBoard(state, me, focusSeat)
        if (r.beating || beating) return@LaunchedEffect
        val next = nextVillageBeat(state, playedBeats) ?: return@LaunchedEffect
        playedBeats = playedBeats + next.key
        if (autoSkipBeats) {
            // Settle graves without playing the motion (pending deaths must not stay standing).
            r.playBeat(next.kind, next.sinks)
            r.skipBeat()
            beatingSinks = emptySet()
            if (next.kind == WerewolfBeat.WinTown || next.kind == WerewolfBeat.WinWolves) {
                winBeatDone = true
            }
            return@LaunchedEffect
        }
        beatingSinks = when (next.kind) {
            WerewolfBeat.Dawn, WerewolfBeat.Lynch -> next.sinks.toSet()
            else -> emptySet()
        }
        when {
            next.kind == WerewolfBeat.Lynch -> Sounds.play(Sounds.Effect.Fire)
            next.kind == WerewolfBeat.Dawn && next.sinks.isNotEmpty() -> Sounds.play(Sounds.Effect.Fall)
        }
        beating = true
        r.onBeatEnded = {
            beating = false
            beatingSinks = emptySet()
            if (next.kind == WerewolfBeat.WinTown || next.kind == WerewolfBeat.WinWolves) {
                winBeatDone = true
            }
        }
        r.playBeat(next.kind, next.sinks)
    }

    // Claim chips: the speaker hops with a bubble on the village and the others turn to look.
    val lastClaim = table.claims.lastOrNull()
    var shownClaim by remember { mutableIntStateOf(lastClaim?.n ?: -1) }
    LaunchedEffect(village, lastClaim?.n) {
        val r = village ?: return@LaunchedEffect
        val claim = lastClaim ?: return@LaunchedEffect
        if (claim.n == shownClaim) return@LaunchedEffect
        shownClaim = claim.n
        r.claim(claim.seat, claim.target)
    }

    DisposableEffect(table) {
        table.onUpdate = { update ->
            if (lifetime.active) {
                playBoardEffects(state, update.state)
                state = update.state
                picking = null
            }
        }
        onDispose { table.onUpdate = null }
    }

    fun skipVillageBeat() {
        val r = village ?: return
        if (!r.beating && !beating) return
        autoSkipBeats = true
        r.skipBeat()
        beating = false
        beatingSinks = emptySet()
    }

    val holdEliminated = deathBadgeHold(state, playedBeats, beating, beatingSinks)

    LaunchedEffect(state, table.players, lifetime.active) {
        if (WerewolfGame.isFinished(state) || !lifetime.active) return@LaunchedEffect
        delay(1_200L)
        var guard = 0
        while (lifetime.active && guard++ < 48) {
            if (!table.stepBot()) break
            delay(1_200L)
        }
    }

    // Discuss claim chips on a timer (ready uses stepBot above).
    LaunchedEffect(state.phase, lifetime.active, table.isHost) {
        if (state.phase != WerewolfPhase.DISCUSS || !table.isHost || !lifetime.active) return@LaunchedEffect
        delay(2_000L)
        while (lifetime.active) {
            table.stepDiscussClaim()
            delay(3_500L)
        }
    }

    val activity = LocalActivity.current
    var confirmingLeave by remember { mutableStateOf(false) }
    fun exit() {
        lifetime.stop()
        activity?.let { Ads.afterGame(it, onExit) } ?: onExit()
    }
    fun requestExit() {
        if (table.isHost && table.canEmote) confirmingLeave = true else exit()
    }
    BackHandler(onBack = {
        if (confirmingLeave) confirmingLeave = false else requestExit()
    })

    val phaseTotal = (phaseMs(state.phase) / 1000L).toInt()
    var phaseSeconds by remember { mutableIntStateOf(0) }
    val hostDiscuss = state.phase == WerewolfPhase.DISCUSS && table.isHost
    val myTurn = me in WerewolfGame.actingSeats(state)
    val timerOn = !WerewolfGame.isFinished(state) && lifetime.active && (myTurn || hostDiscuss)
    val timerOnNow by rememberUpdatedState(timerOn)

    LaunchedEffect(timerOn, state.phase, state.day, autoResume) {
        if (!timerOn) {
            phaseSeconds = 0
            return@LaunchedEffect
        }
        val seat = me
        if (hostDiscuss) {
            if (seat !in autoSeats || autoResume > 0) {
                phaseSeconds = phaseTotal
                while (phaseSeconds > 0) {
                    delay(1000L)
                    if (!timerOnNow || !lifetime.active) return@LaunchedEffect
                    phaseSeconds -= 1
                }
                if (table.advanceDiscuss()) Sounds.play(Sounds.Effect.Tap)
            } else {
                phaseSeconds = 0
                delay(Krida.AUTO_PLAY_MS)
                if (timerOnNow && lifetime.active) table.advanceDiscuss()
            }
        } else if (myTurn) {
            if (seat in autoSeats) {
                phaseSeconds = 0
                delay(Krida.AUTO_PLAY_MS)
            } else {
                phaseSeconds = phaseTotal
                while (phaseSeconds > 0) {
                    delay(1000L)
                    if (!timerOnNow || !lifetime.active) return@LaunchedEffect
                    phaseSeconds -= 1
                }
                if (seat !in autoSeats) autoSeats.add(seat)
            }
            if (!timerOnNow || !lifetime.active) return@LaunchedEffect
            val move = WerewolfGame.timeoutMove(state, seat, Random.Default) ?: return@LaunchedEffect
            if (table.play(move)) Sounds.play(Sounds.Effect.Tap)
        }
    }

    fun resumeManual() {
        if (me !in autoSeats) return
        autoSeats.remove(me)
        autoResume += 1
    }

    fun applyTarget(target: Int) {
        autoSeats.remove(me)
        val move = WerewolfMove(target = target)
        if (table.play(move)) Sounds.play(Sounds.Effect.Tap)
        picking = null
    }

    val tall = LocalTallWindow.current
    // Extra air on the cutout side so the seat rail clears the camera the way Ludo's board margin does.
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val cutoutLeft = WindowInsets.displayCutout.getLeft(density, layoutDirection)
    val cutoutRight = WindowInsets.displayCutout.getRight(density, layoutDirection)
    val islandRailGap = if (tall || (cutoutLeft == 0 && cutoutRight == 0)) 0.dp else 72.dp
    val youLabel = stringResource(R.string.bot_you)
    fun bindVillage(renderer: WerewolfRenderer?) {
        village?.onLabelsProjected = null
        village = renderer
        renderer?.onLabelsProjected = { labelPoints = it }
        renderer?.projectLabels()
    }
    @Composable
    fun SideRail(modifier: Modifier = Modifier, endAligned: Boolean) {
        Column(
            modifier,
            horizontalAlignment = if (endAligned) Alignment.End else Alignment.CenterHorizontally,
        ) {
            if (!tall) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SoundToggles()
                    CircleIconButton(R.drawable.ic_help, stringResource(R.string.congklak_rules_title), { showRules = true })
                }
                if (table.canEmote) Spacer(Modifier.height(8.dp))
                EmoteHud(
                    canEmote = table.canEmote,
                    emotes = table.emotes,
                    playerName = { seat -> if (seat == me) youLabel else table.name(seat) },
                    onSend = table::sendEmote,
                )
            }
            ClaimFeed(
                table, me,
                Modifier
                    .then(if (tall) Modifier.heightIn(max = 120.dp) else Modifier.weight(1f))
                    .fillMaxWidth()
                    .padding(top = if (tall) 0.dp else 8.dp),
            )
            if (timerOn && phaseTotal > 0) {
                val night = state.phase == WerewolfPhase.NIGHT
                val timerInk = if (night) Color(0xFFF6EADC) else Color(0xFF2B1D14)
                TurnTimer(
                    if (me in autoSeats && !hostDiscuss) 0 else phaseSeconds,
                    phaseTotal,
                    auto = me in autoSeats && !hostDiscuss,
                    onResume = ::resumeManual,
                    size = if (tall) 44.dp else 52.dp,
                    ink = timerInk,
                )
            }
            Spacer(Modifier.height(8.dp))
            StatusLine(table, state, modifier = Modifier.fillMaxWidth())
        }
    }
    val finale = rememberFinaleClock()
    Box(Modifier.fillMaxSize().background(Theme.backdropBrush).finalePush(finale)) {
        val hudPad = Modifier.fillMaxSize().windowInsetsPadding(gameInsets).padding(horizontal = 24.dp, vertical = 14.dp)
        if (tall) {
            Column(hudPad) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircleIconButton(R.drawable.ic_chevron_left, stringResource(R.string.congklak_back_to_menu), ::requestExit)
                    Text(
                        stringResource(R.string.werewolf_title),
                        style = Theme.font(18, FontWeight.Black, Theme.ink),
                        maxLines = 1,
                        modifier = Modifier.padding(start = 12.dp).weight(1f),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SoundToggles()
                        CircleIconButton(R.drawable.ic_help, stringResource(R.string.congklak_rules_title), { showRules = true })
                    }
                }
                if (table.canEmote) {
                    Spacer(Modifier.height(8.dp))
                    EmoteHud(
                        canEmote = table.canEmote,
                        emotes = table.emotes,
                        playerName = { seat -> if (seat == me) youLabel else table.name(seat) },
                        onSend = table::sendEmote,
                    )
                }
                Spacer(Modifier.height(10.dp))
                PhasePanel(
                    table, state, me, picking,
                    onPick = { picking = it },
                    onAction = { table.play(it) },
                    village = village,
                    onVillage = ::bindVillage,
                    labelPoints = labelPoints,
                    onShowMyRole = { showRole = true },
                    beating = beating,
                    onSkipBeat = ::skipVillageBeat,
                    holdEliminated = holdEliminated,
                    dawnBeat = beating && state.phase != WerewolfPhase.NIGHT &&
                        state.phase != WerewolfPhase.VOTE && state.phase != WerewolfPhase.FINISHED,
                    tall = true,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                SideRail(Modifier.fillMaxWidth(), endAligned = false)
            }
        } else {
            Row(hudPad) {
                Column(
                    Modifier
                        .padding(start = if (cutoutLeft >= cutoutRight) islandRailGap else 0.dp)
                        .width(64.dp)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircleIconButton(R.drawable.ic_chevron_left, stringResource(R.string.congklak_back_to_menu), ::requestExit)
                    Text(stringResource(R.string.werewolf_title), style = Theme.font(14, FontWeight.Black, Theme.ink), maxLines = 2)
                }
                Spacer(Modifier.weight(1f))
                Column(
                    Modifier.widthIn(min = 260.dp, max = 420.dp).fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PhasePanel(
                        table, state, me, picking,
                        onPick = { picking = it },
                        onAction = { table.play(it) },
                        village = village,
                        onVillage = ::bindVillage,
                        labelPoints = labelPoints,
                        onShowMyRole = { showRole = true },
                        beating = beating,
                        onSkipBeat = ::skipVillageBeat,
                        holdEliminated = holdEliminated,
                        dawnBeat = beating && state.phase != WerewolfPhase.NIGHT &&
                            state.phase != WerewolfPhase.VOTE && state.phase != WerewolfPhase.FINISHED,
                        tall = false,
                    )
                }
                Spacer(Modifier.weight(1f))
                SideRail(
                    Modifier
                        .padding(end = if (cutoutRight > cutoutLeft) islandRailGap else 0.dp)
                        .width(148.dp)
                        .fillMaxHeight(),
                    endAligned = true,
                )
            }
        }

        table.waiting?.let { away ->
            CountdownNotice(
                stringResource(R.string.online_waiting_for, away.name),
                away.seconds,
                (Krida.HANDOFF_WAIT_MS / 1000).toInt(),
                Modifier.align(Alignment.TopCenter).padding(top = 16.dp),
            )
        } ?: table.notice?.let {
            Text(
                stringResource(it),
                style = Theme.font(14, FontWeight.Bold, Theme.error),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 16.dp)
                    .background(Theme.surface.copy(alpha = 0.92f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }

        if (showRole && myRole.isNotEmpty() && !WerewolfGame.isFinished(state)) {
            RoleCard(myRole) { showRole = false }
        }
        if (WerewolfGame.isFinished(state) && winBeatDone) {
            val town = state.winnerSide == "town"
            val mine = state.teamOf(table.mySeat) == state.winnerSide
            val entries = if (state.winnerSide == null) emptyList() else listOf(
                FinaleEntry(
                    stringResource(if (town) R.string.finale_team_town else R.string.finale_team_wolves),
                    if (town) TownColor else WolvesColor,
                    mine,
                ),
            )
            val banner = stringResource(
                when {
                    town && mine -> R.string.werewolf_town_wins_you
                    !town && mine -> R.string.werewolf_wolves_win_you
                    town -> R.string.werewolf_town_wins
                    else -> R.string.werewolf_wolves_win
                },
            )
            WinFinaleGate(finale, entries, banner) { ResultOverlay(table, state, onExit = ::requestExit, onRestart = {
                roleShown = false
                showRole = false
                announcedKey = null
                announcedPhase = null
                dawnAudioPlayed = emptySet()
                playedBeats = emptySet()
                beatingSinks = emptySet()
                winBeatDone = false
                autoSkipBeats = false
                activity?.let { Ads.afterGame(it, table::restart) } ?: table.restart()
            }) }
        }
        if (confirmingLeave) {
            HostLeaveConfirm(
                onCancel = { confirmingLeave = false },
                onConfirm = { confirmingLeave = false; exit() },
            )
        }
        if (showRules) RulesSheet { showRules = false }
    }
}

private fun phaseMs(phase: String) = when (phase) {
    WerewolfPhase.NIGHT -> Krida.WEREWOLF_NIGHT_MS
    WerewolfPhase.DISCUSS -> Krida.WEREWOLF_DISCUSS_MS
    WerewolfPhase.VOTE, WerewolfPhase.SHERIFF_ELECT, WerewolfPhase.HUNTER, WerewolfPhase.SUCCESSOR ->
        Krida.WEREWOLF_VOTE_MS
    else -> 0L
}

private fun seatTint(seat: Int): Color {
    val colors = longArrayOf(
        0xFF4A5D78, 0xFF6B4E3D, 0xFF3D5A45, 0xFF5A4568,
        0xFF6B5A3D, 0xFF3D5568, 0xFF684545, 0xFF456068,
    )
    return Color(colors[seat % colors.size])
}

/** Places the chip so its bottom centre sits at pixel ([x], [y]), nudged up by [lift]. */
private fun Modifier.anchoredAbove(x: Int, y: Int, lift: Dp = 4.dp) = layout { measurable, constraints ->
    val p = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    layout(p.width, p.height) {
        p.place(IntOffset(x - p.width / 2, y - p.height - lift.roundToPx()))
    }
}

/** Compact seat chip for the village overlay (same data as the old left-rail tile). */
@Composable
private fun SeatNameplate(
    table: WerewolfTable,
    state: WerewolfState,
    seat: Int,
    modifier: Modifier = Modifier,
    selectable: Boolean = false,
    selected: Boolean = false,
    dimmed: Boolean = false,
    /** False while a dawn/lynch beat still hides this death on the HUD. */
    showEliminated: Boolean = !state.alive.getOrElse(seat) { false },
    onTap: (() -> Unit)? = null,
) {
    val alive = state.alive.getOrElse(seat) { false }
    // Keep the plate looking “living” until the sink beat finishes (matches the 3D body).
    val lookAlive = alive || !showEliminated
    val me = seat == table.mySeat
    val sheriff = state.sheriff == seat
    val acting = seat in WerewolfGame.actingSeats(state)
    val voting = state.phase == WerewolfPhase.VOTE || state.phase == WerewolfPhase.SHERIFF_ELECT
    val voted = voting && alive && state.votes.getOrNull(seat) != null
    val myRole = if (me) state.roles.getOrNull(seat).orEmpty() else ""
    val night = state.phase == WerewolfPhase.NIGHT
    val ink = when {
        !lookAlive -> if (night) Color(0xFFB7A593) else Theme.muted
        night -> Color(0xFFF6EADC)
        else -> Theme.ink
    }
    val face = when {
        !lookAlive -> Color(0xFF2A3344).copy(alpha = 0.88f)
        selected -> Theme.accent.copy(alpha = if (night) 0.55f else 0.85f)
        selectable -> if (night) Color.White.copy(alpha = 0.28f) else Theme.chip
        voted -> if (night) Color.White.copy(alpha = 0.28f) else Theme.chip
        acting -> if (night) Color.White.copy(alpha = 0.28f) else Theme.chip
        night -> Color(0xFF243044).copy(alpha = 0.92f)
        else -> Theme.surface.copy(alpha = 0.94f)
    }
    val line = when {
        selected || selectable -> Theme.accent
        voted -> Theme.accent
        acting && lookAlive -> Theme.accent
        night -> Color.White.copy(alpha = 0.4f)
        else -> Theme.line
    }
    val number = (seat + 1).toString()
    val tint = seatTint(seat)
    val bot = seat in table.botSeats
    val avatar = table.players.avatarOf(seat)
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier
            .widthIn(max = 88.dp)
            .clip(shape)
            .background(face)
            .border(if (selected || selectable || ((acting || voted) && lookAlive)) 2.dp else 1.dp, line, shape)
            .then(if (onTap != null) Modifier.clickable(role = Role.Button, onClick = onTap) else Modifier)
            .padding(horizontal = 5.dp, vertical = 4.dp)
            .alpha(when {
                dimmed -> 0.45f
                lookAlive -> 1f
                else -> 0.72f
            }),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            Box(contentAlignment = Alignment.BottomEnd) {
                when {
                    bot -> BotFace(avatar, 22.dp)
                    avatar != null -> SeatAvatar(avatar, if (lookAlive) tint else Theme.border, 22.dp)
                    else -> Box(
                        Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(if (lookAlive) tint else Theme.border),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            number,
                            style = Theme.font(11, FontWeight.Black, Color(0xFFFFF6E8).copy(alpha = if (lookAlive) 1f else 0.5f)),
                        )
                    }
                }
                if (bot || avatar != null) {
                    Text(
                        number,
                        style = Theme.font(8, FontWeight.Black, Color.White),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(tint)
                            .padding(horizontal = 2.dp),
                    )
                }
            }
            if (sheriff && lookAlive) {
                Text("★", style = Theme.font(9, FontWeight.Black, Theme.gold), modifier = Modifier.align(Alignment.TopEnd))
            }
        }
        Text(
            if (me) stringResource(R.string.bot_you) else table.name(seat),
            style = Theme.font(10, FontWeight.Bold, ink),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (table.canEmote) {
            LinkDots(table.linkBySeat[seat] ?: 0)
        }
        // Own role, or a seat the Seer just peeked — under the name, not in the action strip.
        val knownRole = when {
            myRole.isNotEmpty() -> myRole
            state.seerPeekTarget == seat -> state.seerPeekRole.orEmpty()
            else -> ""
        }
        if (knownRole.isNotEmpty() && !WerewolfGame.isFinished(state)) {
            Text(roleLabel(knownRole), style = Theme.font(8, FontWeight.Bold, Theme.accent), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (voted) {
            Text(stringResource(R.string.werewolf_voted), style = Theme.font(8, FontWeight.Bold, Theme.accent), maxLines = 1)
        }
        if (showEliminated) {
            Text(stringResource(R.string.werewolf_dead), style = Theme.font(8, FontWeight.Bold, Theme.muted), maxLines = 1)
        }
    }
}


/** Living seats the local player may tap on the board right now, or null when not picking. */
private fun boardPickSeats(state: WerewolfState, me: Int): Set<Int>? {
    if (me !in WerewolfGame.actingSeats(state)) return null
    val living = state.living().toSet()
    return when (state.phase) {
        WerewolfPhase.NIGHT -> when (state.roles.getOrNull(me).orEmpty()) {
            WerewolfRole.WITCH -> {
                // Heal buttons first; poison uses the board once heal is decided (or already spent).
                if (!state.witchPoisonLeft) null
                else if (state.witchHealLeft && state.witchHeal == null) null
                else living - me
            }
            WerewolfRole.DOCTOR -> living
            WerewolfRole.WEREWOLF, WerewolfRole.SEER -> living - me
            else -> null
        }
        WerewolfPhase.VOTE, WerewolfPhase.SHERIFF_ELECT, WerewolfPhase.HUNTER, WerewolfPhase.SUCCESSOR ->
            living - me
        else -> null
    }
}

/** Applies the same move the old bottom TargetGrid used for [seat]. */
private fun boardPickMove(state: WerewolfState, me: Int, seat: Int): WerewolfMove? {
    if (seat !in (boardPickSeats(state, me) ?: return null)) return null
    return when (state.phase) {
        WerewolfPhase.NIGHT -> when (state.roles.getOrNull(me).orEmpty()) {
            WerewolfRole.WITCH -> WerewolfMove(target = seat, done = true)
            else -> WerewolfMove(target = seat)
        }
        else -> WerewolfMove(target = seat)
    }
}

@Composable
private fun PhasePanel(
    table: WerewolfTable,
    state: WerewolfState,
    me: Int,
    picking: Int?,
    onPick: (Int) -> Unit,
    onAction: (WerewolfMove) -> Unit,
    village: WerewolfRenderer?,
    onVillage: (WerewolfRenderer?) -> Unit,
    labelPoints: List<FloatArray>,
    onShowMyRole: () -> Unit,
    beating: Boolean,
    onSkipBeat: () -> Unit,
    holdEliminated: Set<Int>,
    dawnBeat: Boolean,
    tall: Boolean,
    modifier: Modifier = Modifier,
) {
    val night = state.phase == WerewolfPhase.NIGHT
    // Day stays a light panel with dark ink so it stays readable in dark appearance too.
    val skyTop = if (night) Color(0xFF1A2332) else Color(0xFFB9D4EF)
    val skyBottom = if (night) Color(0xFF0F1520) else Color(0xFFF3E6D2)
    val ink = if (night) Color(0xFFF6EADC) else Color(0xFF2B1D14)
    val muted = if (night) Color(0xFFB7A593) else Color(0xFF5A4537)
    // Day chips stay white with a stronger rim so they don’t melt into the cream panel.
    val chip = if (night) Color.White.copy(alpha = 0.22f) else Color.White
    val line = if (night) Color.White.copy(alpha = 0.4f) else Color(0xFF8B6F52)
    val shape = RoundedCornerShape(20.dp)
    val youLabel = stringResource(R.string.bot_you)
    fun seatLabel(seat: Int) = if (seat == me) youLabel else table.name(seat)
    val title = if (dawnBeat) {
        stringResource(R.string.werewolf_phase_dawn)
    } else {
        phaseTitle(state)
    }
    // Tall: keep a dedicated ring band; claims scroll under it (sim check buried the ring).
    val actionMax = if (tall) 168.dp else 160.dp
    val ringMin = if (tall) 140.dp else 120.dp
    Box(
        modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .clip(shape)
            .background(Brush.verticalGradient(listOf(skyTop, skyBottom)))
            .border(1.5.dp, line, shape)
            .then(
                if (beating) {
                    Modifier.clickable(role = Role.Button, onClick = onSkipBeat)
                } else {
                    Modifier
                },
            ),
    ) {
        Column(
            Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // One header line so the village gets the height.
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, style = Theme.font(18, FontWeight.Black, ink), maxLines = 1)
                Text(
                    "  ·  " + stringResource(R.string.werewolf_day_n, state.day),
                    style = Theme.font(13, FontWeight.Bold, muted),
                    maxLines = 1,
                )
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .heightIn(min = ringMin),
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        TextureView(ctx).also { view ->
                            val renderer = WerewolfRenderer(view).apply { resume() }
                            view.tag = renderer
                            onVillage(renderer)
                        }
                    },
                    onRelease = { view ->
                        val own = view.tag as? WerewolfRenderer
                        own?.destroy()
                        if (village === own) onVillage(null)
                    },
                )
                val pickSeats = if (beating) null else boardPickSeats(state, me)
                labelPoints.forEachIndexed { seat, xy ->
                    if (seat < state.players) {
                        val canPick = pickSeats?.contains(seat) == true
                        SeatNameplate(
                            table, state, seat,
                            modifier = Modifier.anchoredAbove(xy[0].toInt(), xy[1].toInt()),
                            selectable = canPick,
                            selected = picking == seat,
                            dimmed = pickSeats != null && !canPick,
                            showEliminated = !state.alive.getOrElse(seat) { false } && seat !in holdEliminated,
                            onTap = {
                                when {
                                    canPick -> {
                                        Sounds.play(Sounds.Effect.Tap)
                                        onPick(seat)
                                        boardPickMove(state, me, seat)?.let(onAction)
                                    }
                                    seat == me -> onShowMyRole()
                                }
                            },
                        )
                    }
                }
            }
            // Fixed height (and kept during beats) so short phases do not grow the village —
            // a taller 3D view changes aspect and the FOV looks zoomed in/out.
            Box {
                Column(
                    Modifier
                        .alpha(if (beating) 0f else 1f)
                        .fillMaxWidth()
                        .height(actionMax)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (state.phase != WerewolfPhase.NIGHT) {
                        if (state.lastDeaths.isNotEmpty()) {
                            val names = state.lastDeaths.joinToString { seatLabel(it) }
                            Text(
                                stringResource(R.string.werewolf_dawn_deaths, names),
                                style = Theme.font(13, FontWeight.Bold, Color.White),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(Color(0xFFC0392B))
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        } else if (state.day > 0 && state.phase == WerewolfPhase.DISCUSS) {
                            Text(
                                stringResource(R.string.werewolf_peaceful_night),
                                style = Theme.font(13, FontWeight.Bold, ink),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(chip)
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                    ActionArea(
                        table, state, me, picking, onPick, onAction,
                        ink = ink, muted = muted, chip = chip, line = line,
                    )
                }
                // Hidden chips must not take taps mid-beat; a tap there skips like the rest.
                if (beating) {
                    Box(Modifier.matchParentSize().clickable(role = Role.Button, onClick = onSkipBeat))
                }
            }
        }
        if (beating) {
            SecondaryButton(
                stringResource(R.string.werewolf_beat_skip),
                onSkipBeat,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp),
                tint = muted,
            )
        }
    }
}

@Composable
private fun ActionArea(
    table: WerewolfTable,
    state: WerewolfState,
    me: Int,
    picking: Int?,
    onPick: (Int) -> Unit,
    onAction: (WerewolfMove) -> Unit,
    ink: Color,
    muted: Color,
    chip: Color,
    line: Color,
) {
    val myTurn = me in WerewolfGame.actingSeats(state)
    when (state.phase) {
        WerewolfPhase.FINISHED -> Unit
        WerewolfPhase.DISCUSS -> {
            val living = state.living()
            val readyCount = living.count { state.isDiscussReady(it) }
            Text(
                stringResource(R.string.werewolf_discuss_hint),
                style = Theme.font(13, FontWeight.Bold, muted),
            )
            Text(
                stringResource(R.string.werewolf_discuss_ready_progress, readyCount, living.size),
                style = Theme.font(12, FontWeight.Bold, muted),
            )
            if (me in living) {
                if (state.isDiscussReady(me)) {
                    Text(
                        stringResource(R.string.werewolf_discuss_you_ready),
                        style = Theme.font(13, FontWeight.Bold, ink),
                    )
                } else {
                    PrimaryButton(
                        stringResource(R.string.werewolf_discuss_ready),
                        { onAction(WerewolfMove(done = true)) },
                    )
                }
            }
            if (table.canClaim && state.alive.getOrElse(me) { false }) {
                ClaimChips(table, me, ink = ink, muted = muted, chip = chip, line = line)
            }
        }
        WerewolfPhase.NIGHT -> nightActions(table, state, me, myTurn, picking, onPick, onAction, ink, muted, chip, line)
        WerewolfPhase.VOTE, WerewolfPhase.SHERIFF_ELECT, WerewolfPhase.HUNTER, WerewolfPhase.SUCCESSOR ->
            voteActions(
                table, state, me, myTurn, picking, onPick, onAction,
                abstain = state.phase == WerewolfPhase.VOTE, ink = ink, muted = muted, chip = chip, line = line,
            )
        else -> {
            if (!myTurn) Text(stringResource(R.string.werewolf_waiting_others), style = Theme.font(13, FontWeight.Bold, muted))
        }
    }
}

@Composable
private fun nightActions(
    table: WerewolfTable,
    state: WerewolfState,
    me: Int,
    myTurn: Boolean,
    picking: Int?,
    onPick: (Int) -> Unit,
    onAction: (WerewolfMove) -> Unit,
    ink: Color,
    muted: Color,
    chip: Color,
    line: Color,
) {
    val role = state.roles.getOrNull(me).orEmpty()
    if (!myTurn) {
        Text(stringResource(R.string.werewolf_waiting_others), style = Theme.font(13, FontWeight.Bold, muted))
        return
    }
    when (role) {
        WerewolfRole.WITCH -> WitchPanel(table, state, me, picking, onPick, onAction, ink, muted, chip, line)
        WerewolfRole.WEREWOLF, WerewolfRole.SEER, WerewolfRole.DOCTOR -> {
            Text(promptForRole(role), style = Theme.font(13, FontWeight.Bold, ink))
            Text(stringResource(R.string.werewolf_tap_hint), style = Theme.font(12, FontWeight.Bold, muted))
            SecondaryButton(stringResource(R.string.werewolf_skip), { onAction(WerewolfMove(target = -1, done = true)) }, tint = muted)
        }
        else -> Text(stringResource(R.string.werewolf_waiting_others), style = Theme.font(13, FontWeight.Bold, muted))
    }
}

@Composable
private fun WitchPanel(
    table: WerewolfTable,
    state: WerewolfState,
    me: Int,
    picking: Int?,
    onPick: (Int) -> Unit,
    onAction: (WerewolfMove) -> Unit,
    ink: Color,
    muted: Color,
    chip: Color,
    line: Color,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            state.witchHealLeft && state.witchHeal == null -> {
                SecondaryButton(stringResource(R.string.werewolf_heal), { onAction(WerewolfMove(witchHeal = true)) }, tint = muted)
                SecondaryButton(stringResource(R.string.werewolf_skip_heal), { onAction(WerewolfMove(witchHeal = false)) }, tint = muted)
            }
            state.witchPoisonLeft -> {
                Text(stringResource(R.string.werewolf_poison_someone), style = Theme.font(12, FontWeight.Bold, ink))
                Text(stringResource(R.string.werewolf_tap_hint), style = Theme.font(12, FontWeight.Bold, muted))
                SecondaryButton(stringResource(R.string.werewolf_skip_poison), { onAction(WerewolfMove(target = -1, done = true)) }, tint = muted)
            }
            else -> SecondaryButton(stringResource(R.string.werewolf_skip), { onAction(WerewolfMove(done = true)) }, tint = muted)
        }
    }
}

@Composable
private fun voteActions(
    table: WerewolfTable,
    state: WerewolfState,
    me: Int,
    myTurn: Boolean,
    picking: Int?,
    onPick: (Int) -> Unit,
    onAction: (WerewolfMove) -> Unit,
    abstain: Boolean,
    ink: Color,
    muted: Color,
    chip: Color,
    line: Color,
) {
    val living = state.living()
    val cast = living.count { state.votes.getOrNull(it) != null }
    if (state.phase == WerewolfPhase.VOTE || state.phase == WerewolfPhase.SHERIFF_ELECT) {
        Text(
            stringResource(R.string.werewolf_vote_progress, cast, living.size),
            style = Theme.font(12, FontWeight.Bold, muted),
        )
    }
    if (!myTurn) {
        Text(stringResource(R.string.werewolf_waiting_others), style = Theme.font(13, FontWeight.Bold, muted))
        return
    }
    val prompt = when (state.phase) {
        WerewolfPhase.VOTE -> R.string.werewolf_vote_lynch
        WerewolfPhase.SHERIFF_ELECT -> R.string.werewolf_vote_sheriff
        WerewolfPhase.HUNTER -> R.string.werewolf_hunter_shoot
        WerewolfPhase.SUCCESSOR -> R.string.werewolf_name_successor
        else -> R.string.werewolf_pick_target
    }
    Text(stringResource(prompt), style = Theme.font(13, FontWeight.Bold, ink))
    Text(stringResource(R.string.werewolf_tap_hint), style = Theme.font(12, FontWeight.Bold, muted))
    if (abstain) {
        SecondaryButton(stringResource(R.string.werewolf_abstain), { onAction(WerewolfMove(target = -1)) }, tint = muted)
    }
}

/** Bots: seat number only (face + board nameplate carry identity). Humans: name #number. */
private fun seatChipLabel(table: WerewolfTable, seat: Int, me: Int, youLabel: String): String = when {
    seat == me -> youLabel
    table.players.isBot(seat) -> "${seat + 1}"
    else -> namedSeat(table, seat)
}

/** Claim feed labels always include the seat number (bots keep their picked name). */
private fun shortSeatName(
    table: WerewolfTable,
    seat: Int,
    me: Int,
    youLabel: String,
): String = when {
    seat == me -> youLabel
    else -> namedSeat(table, seat)
}

// Private-use marks around a seat tag; stripped from names so a typed "#3" stays plain.
private const val TAG_OPEN = '\uE000'
private const val TAG_CLOSE = '\uE001'

/** `name #N`, with the `#N` marked for [seatTagged]. */
private fun namedSeat(table: WerewolfTable, seat: Int): String {
    val name = table.name(seat).filterNot { it == TAG_OPEN || it == TAG_CLOSE }
    return "$name $TAG_OPEN#${seat + 1}$TAG_CLOSE"
}

/** [text] with the marks dropped and the seat tags [namedSeat] marked in [muted]. */
private fun seatTagged(text: String, muted: Color): AnnotatedString = buildAnnotatedString {
    var tagStart = -1
    text.forEach { c ->
        when (c) {
            TAG_OPEN -> tagStart = length
            TAG_CLOSE -> if (tagStart >= 0) {
                addStyle(SpanStyle(color = muted), tagStart, length)
                tagStart = -1
            }
            else -> append(c)
        }
    }
}

@Composable
private fun SeatChipFace(table: WerewolfTable, seat: Int) {
    val avatar = table.players.avatarOf(seat)
    when {
        table.players.isBot(seat) -> BotFace(avatar, 18.dp)
        avatar != null -> AvatarBadge(avatar, size = 18.dp)
    }
}

@Composable
private fun StatusLine(table: WerewolfTable, state: WerewolfState, modifier: Modifier = Modifier) {
    val me = table.mySeat
    val text = when {
        WerewolfGame.isFinished(state) -> ""
        state.phase == WerewolfPhase.DISCUSS -> stringResource(R.string.werewolf_phase_discuss)
        me in WerewolfGame.actingSeats(state) -> stringResource(R.string.werewolf_your_action)
        else -> stringResource(R.string.werewolf_waiting_others)
    }
    if (text.isNotEmpty()) {
        Text(text, style = Theme.font(13, FontWeight.Bold, Theme.ink), textAlign = TextAlign.End, modifier = modifier)
    }
}

@Composable
private fun RoleCard(role: String, onDismiss: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).clickable(
            role = Role.Button,
            onClick = onDismiss,
        ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .padding(horizontal = 24.dp)
                .widthIn(max = 360.dp)
                .fillMaxWidth()
                .clay(RoundedCornerShape(20.dp))
                .clickable(enabled = false, onClick = {})
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.werewolf_role_title), style = Theme.font(20, FontWeight.Black, Theme.ink))
            Text(roleLabel(role), style = Theme.font(18, FontWeight.Bold, Theme.ink))
            Text(roleBlurb(role), style = Theme.font(13, FontWeight.Bold, Theme.muted), textAlign = TextAlign.Center)
            PrimaryButton(stringResource(R.string.congklak_rules_close), onDismiss, Modifier.fillMaxWidth())
        }
    }
}

/** Trophy band for the winning side in the finale. */
private val TownColor = Color(0xFF3E9B4F)
private val WolvesColor = Color(0xFFC0392B)

@Composable
private fun ResultOverlay(table: WerewolfTable, state: WerewolfState, onExit: () -> Unit, onRestart: () -> Unit) {
    val town = state.winnerSide == "town"
    val won = ResultFeel.werewolfMine(state, table.mySeat)
    val title = when {
        town && won -> stringResource(R.string.werewolf_town_wins_you)
        !town && won -> stringResource(R.string.werewolf_wolves_win_you)
        town -> stringResource(R.string.werewolf_town_wins)
        else -> stringResource(R.string.werewolf_wolves_win)
    }
    val detail = stringResource(R.string.result_werewolf_detail, state.day)
    val note = rememberGameNote(
        "werewolf", table.mySeat, if (won) 1 else 2, null, won, state.winnerSide ?: "",
    )
    ResultPanel(
        title = title, won = won, detail = detail, note = note, gameId = "werewolf", mySeat = table.mySeat,
        online = table.canEmote, grantKey = state,
        places = com.ardeman.krida.core.progress.Ranked.placesForTeam(
            state.alive.size,
            state.alive.indices.filter { state.teamOf(it) == state.winnerSide },
        ),
        content = {
        state.alive.indices.filter { !state.alive[it] }.forEach { seat ->
            val revealed = state.revealed.getOrNull(seat)?.let { roleLabel(it) } ?: "?"
            Text(
                "${table.name(seat)} · $revealed",
                style = Theme.font(14, FontWeight.Bold, Theme.muted),
                textAlign = TextAlign.Center,
            )
        }
    }, buttons = {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            SecondaryButton(stringResource(R.string.congklak_to_menu), onExit, Modifier.weight(1f), tint = Theme.muted)
            if (table.canRestart) {
                PrimaryButton(stringResource(R.string.congklak_play_again), onRestart, Modifier.weight(1f))
            } else {
                Text(
                    stringResource(R.string.congklak_wait_host),
                    style = Theme.font(14, FontWeight.Bold, Theme.muted),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    })
}

private data class VillageBeatWant(val key: String, val kind: WerewolfBeat, val sinks: List<Int>)

/**
 * Seats that died this reveal but whose dawn/lynch beat has not finished — keep “Eliminated”
 * off the nameplate until the motion (and its VO) has played.
 */
private fun deathBadgeHold(
    state: WerewolfState,
    playedBeats: Set<String>,
    beating: Boolean,
    beatingSinks: Set<Int>,
): Set<Int> {
    if (beating) return beatingSinks
    val next = nextVillageBeat(state, playedBeats) ?: return emptySet()
    return when (next.kind) {
        WerewolfBeat.Dawn, WerewolfBeat.Lynch -> next.sinks.toSet()
        else -> emptySet()
    }
}

/** Next Night / Dawn / Lynch / win motion that has not played yet this match. */
private fun nextVillageBeat(state: WerewolfState, played: Set<String>): VillageBeatWant? {
    val side = state.winnerSide
    if (state.phase == WerewolfPhase.FINISHED && side != null) {
        val key = "win-$side"
        if (key !in played) {
            val kind = if (side == "town") WerewolfBeat.WinTown else WerewolfBeat.WinWolves
            return VillageBeatWant(key, kind, emptyList())
        }
    }
    val deathSig = state.lastDeaths.sorted().joinToString(",")
    val lynchSeats = state.lastDeaths.filterIndexed { i, _ ->
        state.lastDeathCauses.getOrNull(i) == "lynch"
    }
    // Night / poison / hunter sinks only — lynch has its own walk-to-fire beat.
    val dawnSeats = state.lastDeaths.filterIndexed { i, _ ->
        state.lastDeathCauses.getOrNull(i) != "lynch"
    }
    if (lynchSeats.isNotEmpty()) {
        val key = "lynch-$deathSig"
        if (key !in played) return VillageBeatWant(key, WerewolfBeat.Lynch, lynchSeats)
    }
    when (state.phase) {
        WerewolfPhase.NIGHT -> {
            val key = "night-${state.day}"
            if (key !in played) return VillageBeatWant(key, WerewolfBeat.Night, emptyList())
        }
        // Reveal at first post-night step (hunter / election / discuss), not only after election.
        WerewolfPhase.DISCUSS, WerewolfPhase.SHERIFF_ELECT, WerewolfPhase.HUNTER, WerewolfPhase.SUCCESSOR -> {
            val key = "dawn-${state.day}-$deathSig"
            if (key !in played) return VillageBeatWant(key, WerewolfBeat.Dawn, dawnSeats)
        }
    }
    return null
}

/** Seat with the most weighted ballots so far (sheriff ×2), or null when none. */
private fun topVotedSeat(state: WerewolfState): Int? {
    val counts = mutableMapOf<Int, Int>()
    for (voter in state.living()) {
        val target = state.votes.getOrNull(voter) ?: continue
        if (target < 0) continue
        val weight = if (voter == state.sheriff) 2 else 1
        counts[target] = (counts[target] ?: 0) + weight
    }
    return counts.maxByOrNull { it.value }?.key
}

/** Stable key so night bots finishing actions do not re-trigger “Night!”. */
private fun werewolfAudioKey(state: WerewolfState): String {
    val deaths = state.lastDeaths.sorted().joinToString(",")
    return "${state.phase}-${state.day}-$deaths-${state.winnerSide}"
}

/** Night is quiet and tense, both ballots pulse, and the rest of the day is lighter. */
private fun werewolfMusic(phase: String): Sounds.Music = when (phase) {
    WerewolfPhase.NIGHT -> Sounds.Music.WerewolfNight
    WerewolfPhase.VOTE, WerewolfPhase.SHERIFF_ELECT -> Sounds.Music.WerewolfVote
    else -> Sounds.Music.WerewolfDay
}

/** A ballot for each new vote, and a shimmer when this seer's peek comes back. */
private fun playBoardEffects(before: WerewolfState, after: WerewolfState) {
    val voting = after.phase == WerewolfPhase.VOTE || after.phase == WerewolfPhase.SHERIFF_ELECT
    if (voting && before.phase == after.phase && after.votes.count { it != null } > before.votes.count { it != null }) {
        Sounds.play(Sounds.Effect.Vote)
    }
    if (after.seerPeekTarget != null && after.seerPeekTarget != before.seerPeekTarget) {
        Sounds.play(Sounds.Effect.Peek)
    }
}

/** How long each narrator line runs, plus a short breath, so the next line waits for it. */
private object WerewolfVoice {
    const val INTRO_MS = 4_900L
    const val VERDICT_MS = 4_300L
    const val NIGHT_MS = 5_000L
    const val WAKE_MS = 4_100L
    const val NEW_HEAD_MS = 2_500L
    /** Lead-in for an effect that plays before a line. */
    const val SHOT_MS = 900L
    const val BELL_MS = 700L
}

private fun wakeLine(role: String): Sounds.Line? = when (role) {
    WerewolfRole.WEREWOLF -> Sounds.Line.WolvesWake
    WerewolfRole.SEER -> Sounds.Line.SeerWake
    WerewolfRole.DOCTOR -> Sounds.Line.DoctorWake
    WerewolfRole.WITCH -> Sounds.Line.WitchWake
    else -> null
}

/**
 * Night / dawn / day / vote calls with transition SFX; spaced so lines don’t overlap.
 * [previous] is the phase of the last call, so a vote result or a new head is told once.
 */
private suspend fun announceWerewolfPhase(
    state: WerewolfState,
    me: Int,
    previous: String?,
    dawnAudioPlayed: Set<String>,
    onDawnAudioPlayed: (Set<String>) -> Unit,
) {
    val deaths = state.lastDeaths.sorted().joinToString(",")
    val dawnKey = "dawn-${state.day}-$deaths"
    val nightReveal = state.lastDeaths.isEmpty() ||
        state.lastDeaths.indices.any { state.lastDeathCauses.getOrNull(it) != "lynch" }
    suspend fun playDawnReveal() {
        if (dawnKey in dawnAudioPlayed || !nightReveal) return
        onDawnAudioPlayed(dawnAudioPlayed + dawnKey)
        Sounds.play(Sounds.Effect.Dawn)
        delay(350L)
        if (state.lastDeaths.isEmpty()) Sounds.say(Sounds.Line.Peaceful)
        else Sounds.say(Sounds.Line.Dawn)
        // Narrative dawn / peaceful lines run ~3.5–4.1 s.
        delay(4_300L)
        if (me in state.lastDeaths && state.lastDeathCauses.getOrNull(state.lastDeaths.indexOf(me)) != "lynch") {
            Sounds.say(Sounds.Line.YouDied)
            delay(1_800L)
        }
    }
    suspend fun say(line: Sounds.Line, waitMs: Long) {
        Sounds.say(line)
        delay(waitMs)
    }
    val fromVote = previous == WerewolfPhase.VOTE
    val lynched = "lynch" in state.lastDeathCauses
    if (previous == WerewolfPhase.HUNTER && "hunter" in state.lastDeathCauses) {
        Sounds.play(Sounds.Effect.Shot)
        delay(WerewolfVoice.SHOT_MS)
    }
    when (state.phase) {
        WerewolfPhase.NIGHT -> {
            if (previous == null && state.day == 1) {
                say(Sounds.Line.Intro, WerewolfVoice.INTRO_MS)
            } else if (fromVote) {
                say(if (lynched) Sounds.Line.Lynched else Sounds.Line.NoLynch, WerewolfVoice.VERDICT_MS)
            }
            Sounds.play(Sounds.Effect.Night)
            delay(350L)
            say(Sounds.Line.Night, WerewolfVoice.NIGHT_MS)
            for (role in WerewolfGame.nightCallRoles(state)) {
                say(wakeLine(role) ?: continue, WerewolfVoice.WAKE_MS)
            }
        }
        WerewolfPhase.HUNTER, WerewolfPhase.SUCCESSOR -> {
            if (fromVote) say(Sounds.Line.Lynched, WerewolfVoice.VERDICT_MS) else playDawnReveal()
            Sounds.say(if (state.phase == WerewolfPhase.HUNTER) Sounds.Line.HunterShot else Sounds.Line.Successor)
        }
        WerewolfPhase.SHERIFF_ELECT -> {
            playDawnReveal()
            Sounds.say(Sounds.Line.Election)
        }
        WerewolfPhase.DISCUSS -> {
            playDawnReveal()
            if (previous == WerewolfPhase.SHERIFF_ELECT || previous == WerewolfPhase.SUCCESSOR) {
                Sounds.play(Sounds.Effect.Bell)
                delay(WerewolfVoice.BELL_MS)
                say(Sounds.Line.NewHead, WerewolfVoice.NEW_HEAD_MS)
            }
            Sounds.say(Sounds.Line.Day)
        }
        WerewolfPhase.VOTE -> Sounds.say(Sounds.Line.Vote)
        WerewolfPhase.FINISHED -> {
            val town = state.winnerSide == "town"
            val won = (town && state.teamOf(me) == "town") || (!town && state.teamOf(me) == "wolves")
            Sounds.play(if (won) Sounds.Effect.Win else Sounds.Effect.Lose)
            delay(400L)
            Sounds.say(if (town) Sounds.Line.TownWin else Sounds.Line.WolvesWin)
        }
        else -> Unit
    }
}

@Composable
private fun RulesSheet(onDismiss: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth()
                .clay(RoundedCornerShape(20.dp))
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.werewolf_rules_title), style = Theme.font(20, FontWeight.Black, Theme.ink))
            listOf(
                R.string.werewolf_rule_setup,
                R.string.werewolf_rule_wolves,
                R.string.werewolf_rule_town,
                R.string.werewolf_rule_sheriff,
                R.string.werewolf_rule_win,
            ).forEach {
                Text(stringResource(it), style = Theme.font(14, FontWeight.Bold, Theme.muted))
            }
            PrimaryButton(stringResource(R.string.congklak_rules_close), onDismiss, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun phaseTitle(state: WerewolfState) = stringResource(
    when (state.phase) {
        WerewolfPhase.NIGHT -> R.string.werewolf_phase_night
        WerewolfPhase.DISCUSS -> R.string.werewolf_phase_discuss
        WerewolfPhase.VOTE -> R.string.werewolf_phase_vote
        WerewolfPhase.SHERIFF_ELECT -> R.string.werewolf_phase_election
        WerewolfPhase.HUNTER -> R.string.werewolf_phase_hunter
        WerewolfPhase.SUCCESSOR -> R.string.werewolf_phase_successor
        WerewolfPhase.FINISHED -> R.string.werewolf_phase_result
        else -> R.string.werewolf_title
    },
)

@Composable
private fun promptForRole(role: String) = stringResource(
    when (role) {
        WerewolfRole.WEREWOLF -> R.string.werewolf_pick_victim
        WerewolfRole.SEER -> R.string.werewolf_peek
        WerewolfRole.DOCTOR -> R.string.werewolf_protect
        else -> R.string.werewolf_pick_target
    },
)

@Composable
private fun roleLabel(role: String) = stringResource(
    when (role) {
        WerewolfRole.WEREWOLF -> R.string.werewolf_role_werewolf
        WerewolfRole.VILLAGER -> R.string.werewolf_role_villager
        WerewolfRole.SEER -> R.string.werewolf_role_seer
        WerewolfRole.DOCTOR -> R.string.werewolf_role_doctor
        WerewolfRole.HUNTER -> R.string.werewolf_role_hunter
        WerewolfRole.WITCH -> R.string.werewolf_role_witch
        else -> R.string.werewolf_role_unknown
    },
)

@Composable
private fun roleBlurb(role: String) = stringResource(
    when (role) {
        WerewolfRole.WEREWOLF -> R.string.werewolf_role_blurb_werewolf
        WerewolfRole.SEER -> R.string.werewolf_role_blurb_seer
        WerewolfRole.DOCTOR -> R.string.werewolf_role_blurb_doctor
        WerewolfRole.HUNTER -> R.string.werewolf_role_blurb_hunter
        WerewolfRole.WITCH -> R.string.werewolf_role_blurb_witch
        else -> R.string.werewolf_role_blurb_villager
    },
)

@Composable
private fun claimLine(id: String, targetName: String?): String = when (id) {
    "suspect" -> stringResource(R.string.werewolf_claim_suspect, targetName.orEmpty())
    "trust" -> stringResource(R.string.werewolf_claim_trust, targetName.orEmpty())
    "saw_wolf" -> stringResource(R.string.werewolf_claim_saw_wolf, targetName.orEmpty())
    "i_seer" -> stringResource(R.string.werewolf_claim_i_seer)
    "i_doctor" -> stringResource(R.string.werewolf_claim_i_doctor)
    "i_villager" -> stringResource(R.string.werewolf_claim_i_villager)
    "i_hunter" -> stringResource(R.string.werewolf_claim_i_hunter)
    else -> stringResource(R.string.werewolf_claim_pass)
}

@Composable
private fun claimChipLabel(id: String): String = when (id) {
    "suspect" -> stringResource(R.string.werewolf_claim_suspect, "…")
    "trust" -> stringResource(R.string.werewolf_claim_trust, "…")
    "saw_wolf" -> stringResource(R.string.werewolf_claim_saw_wolf, "…")
    "i_seer" -> stringResource(R.string.werewolf_claim_i_seer)
    "i_doctor" -> stringResource(R.string.werewolf_claim_i_doctor)
    "i_villager" -> stringResource(R.string.werewolf_claim_i_villager)
    "i_hunter" -> stringResource(R.string.werewolf_claim_i_hunter)
    else -> stringResource(R.string.werewolf_claim_pass)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClaimChips(
    table: WerewolfTable,
    me: Int,
    ink: Color,
    muted: Color,
    chip: Color,
    line: Color,
) {
    var pending by remember { mutableStateOf<String?>(null) }
    val youLabel = stringResource(R.string.bot_you)
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.werewolf_claims_title), style = Theme.font(12, FontWeight.Bold, muted))
        val pick = pending
        if (pick != null && WerewolfClaims.needsTarget(pick)) {
            Text(stringResource(R.string.werewolf_claim_pick_target), style = Theme.font(12, FontWeight.Bold, ink))
            // Same packing as night/election targets: as many as fit across the panel.
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                table.latest.living().filter { it != me }.forEach { seat ->
                    Row(
                        Modifier
                            .heightIn(min = 36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(chip)
                            .border(1.5.dp, line, RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button) {
                                Sounds.play(Sounds.Effect.Tap)
                                table.sendClaim(pick, seat)
                                pending = null
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        SeatChipFace(table, seat)
                        Text(
                            seatTagged(seatChipLabel(table, seat, me, youLabel), muted),
                            style = Theme.font(12, FontWeight.Bold, ink),
                            maxLines = 1,
                        )
                    }
                }
            }
            Box(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(14.dp))
                    .background(Color.White)
                    .border(1.5.dp, line, RoundedCornerShape(14.dp))
                    .clickable(role = Role.Button) { pending = null }
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(R.string.congklak_rules_close), style = Theme.font(16, FontWeight.Bold, Theme.inkOnLight))
            }
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                WerewolfClaims.ALL.forEach { item ->
                    Box(
                        Modifier.clip(RoundedCornerShape(10.dp)).background(chip)
                            .border(1.dp, line, RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button) {
                                Sounds.play(Sounds.Effect.Tap)
                                if (item.needsTarget) pending = item.id
                                else table.sendClaim(item.id, null)
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(claimChipLabel(item.id), style = Theme.font(11, FontWeight.Bold, ink), maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun ClaimFeed(table: WerewolfTable, me: Int, modifier: Modifier = Modifier) {
    if (table.claims.isEmpty()) {
        Spacer(modifier)
        return
    }
    val youLabel = stringResource(R.string.bot_you)
    val scroll = rememberScrollState()
    val newest = table.claims.lastOrNull()?.n
    LaunchedEffect(newest) {
        if (newest != null) scroll.animateScrollTo(scroll.maxValue)
    }
    Column(
        modifier.verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = Alignment.End,
    ) {
        table.claims.forEach { event ->
            val speaker = shortSeatName(table, event.seat, me, youLabel)
            val target = event.target?.let { shortSeatName(table, it, me, youLabel) }
            val avatar = table.players.avatarOf(event.seat)
            Row(
                Modifier
                    .background(Theme.surface.copy(alpha = 0.92f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                when {
                    table.players.isBot(event.seat) -> BotFace(avatar, 16.dp)
                    avatar != null -> AvatarBadge(avatar, size = 16.dp)
                }
                Text(
                    seatTagged(stringResource(R.string.werewolf_claim_bubble, speaker, claimLine(event.id, target)), Theme.muted),
                    style = Theme.font(11, FontWeight.Bold, Theme.ink),
                )
            }
        }
    }
}