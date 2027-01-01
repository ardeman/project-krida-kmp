package com.ardeman.krida.werewolf

import com.ardeman.krida.ui.LocalSeatColors
import com.ardeman.krida.ui.closeOnTap
import com.ardeman.krida.ui.keepTaps
import com.ardeman.krida.ui.partySeatColor
import com.ardeman.krida.ui.BoardPoints
import com.ardeman.krida.ui.SeatSpot
import com.ardeman.krida.ui.atSpot
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextDecoration
import com.ardeman.krida.core.games.WerewolfVillage
import com.ardeman.krida.congklak.VoxelPreview
import com.ardeman.krida.account.BotFace
import com.ardeman.krida.account.SeatAvatar
import com.ardeman.krida.account.avatarOf
import com.ardeman.krida.account.isBot
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
    var labelPoints by remember { mutableStateOf<List<SeatSpot>>(emptyList()) }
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
        announceWerewolfPhase(state, me, table.passing, previous, dawnAudioPlayed) { dawnAudioPlayed = it }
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

    var turn by remember { mutableIntStateOf(me) }
    DisposableEffect(table) {
        table.onUpdate = { update ->
            if (lifetime.active) {
                val before = state
                playBoardEffects(before, update.state)
                state = update.state
                // On a shared phone a computer's vote must not undo the pick being made.
                if (!table.passing || before.phase != state.phase || before.votes.getOrNull(turn) != state.votes.getOrNull(turn)) {
                    picking = null
                }
                turn = table.mySeat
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

    // Again when the last person is done at night: computers waited for that.
    LaunchedEffect(state, table.players, lifetime.active, table.nightCard == null) {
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
    val timerOn = !WerewolfGame.isFinished(state) && lifetime.active && (hostDiscuss || (myTurn && !table.passing))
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
    val youLabel = stringResource(R.string.bot_you)
    fun bindVillage(renderer: WerewolfRenderer?) {
        village?.onLabelsProjected = null
        village = renderer
        renderer?.onLabelsProjected = { labelPoints = it }
        renderer?.projectLabels()
    }
    // A claim waiting for its player: tap one on the board.
    var asking by remember(state.phase) { mutableStateOf<String?>(null) }
    val dawnBeat = beating && state.phase != WerewolfPhase.NIGHT &&
        state.phase != WerewolfPhase.VOTE && state.phase != WerewolfPhase.FINISHED
    val headline = if (dawnBeat) stringResource(R.string.werewolf_phase_dawn) else phaseTitle(state)
    @Composable
    fun Emotes() {
        if (!table.canEmote) return
        EmoteHud(
            canEmote = true,
            emotes = table.emotes,
            playerName = { seat -> if (table.isMe(seat)) youLabel else table.name(seat) },
            onSend = table::sendEmote,
        )
    }
    val finale = rememberFinaleClock()
    Box(Modifier.fillMaxSize().background(Theme.backdropBrush).finalePush(finale)) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(gameInsets)
                .padding(horizontal = if (tall) 16.dp else 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircleIconButton(R.drawable.ic_chevron_left, stringResource(R.string.congklak_back_to_menu), ::requestExit)
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(stringResource(R.string.werewolf_title), style = Theme.font(18, FontWeight.Black, Theme.ink), maxLines = 1)
                    Text(
                        stringResource(R.string.werewolf_day_n, state.day) + " · " + headline,
                        style = Theme.font(12, FontWeight.Bold, Theme.muted),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (timerOn && phaseTotal > 0) {
                    val autoNow = me in autoSeats && !hostDiscuss
                    TurnTimer(if (autoNow) 0 else phaseSeconds, phaseTotal, auto = autoNow, onResume = ::resumeManual, size = 44.dp)
                }
                if (!tall) Emotes()
                SoundToggles()
                CircleIconButton(R.drawable.ic_help, stringResource(R.string.congklak_rules_title), { showRules = true })
            }
            if (tall) Emotes()
            val pickSeats = when {
                beating || !canPlay(state, me) -> null
                state.phase == WerewolfPhase.DISCUSS -> if (asking == null) null else state.living().toSet() - me
                else -> boardPickSeats(state, me)
            }
            val scene = @Composable { m: Modifier ->
                VillagePanel(
                    table, state, me, labelPoints, m,
                    picked = picking,
                    selectable = pickSeats.orEmpty(),
                    holdEliminated = holdEliminated,
                    beating = beating,
                    onVillage = ::bindVillage,
                    current = { village },
                    onTap = { seat ->
                        val claim = asking
                        if (seat !in pickSeats.orEmpty()) {
                            if (seat == me && state.roles.getOrNull(me).orEmpty().isNotEmpty()) showRole = true
                            else if (table.canEmote) table.sendPoint(seat)
                        } else if (claim != null) {
                            Sounds.play(Sounds.Effect.Tap)
                            table.sendClaim(claim, seat)
                            asking = null
                        } else {
                            Sounds.play(Sounds.Effect.Tap)
                            picking = seat
                            // Passed around, a second tap would vote for the next person: confirm in the panel.
                            if (!table.passing) boardPickMove(state, me, seat)?.let { table.play(it) }
                        }
                    },
                    onSkip = ::skipVillageBeat,
                )
            }
            val side = @Composable { m: Modifier ->
                Column(m.clay(RoundedCornerShape(20.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (table.passing) PassPanel(table, state, me, headline, beating, picking) else SidePanel(
                        table, state, me, headline,
                        beating = beating,
                        canPick = pickSeats != null,
                        asking = asking,
                        onAsk = { asking = it },
                        onShowRole = { showRole = true },
                        onAction = { table.play(it) },
                    )
                }
            }
            if (tall) {
                scene(Modifier.weight(1f).fillMaxWidth())
                side(Modifier.fillMaxWidth().height(340.dp))
            } else {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    scene(Modifier.weight(1f).fillMaxHeight())
                    side(Modifier.width(282.dp).fillMaxHeight())
                }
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
        table.nightCard?.let { if (!beating && lifetime.active) NightCard(table, it, state.day) }
        if (WerewolfGame.isFinished(state) && winBeatDone) {
            val town = state.winnerSide == "town"
            val mine = !table.passing && state.teamOf(table.mySeat) == state.winnerSide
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

// The plates sit on the scene, so they keep one look in light and dark, day and night.
private val PlateFace = Color(0xFF1A2332)
private val PlateInk = Color(0xFFF6EADC)

@Composable
private fun VillagePanel(
    table: WerewolfTable,
    state: WerewolfState,
    me: Int,
    spots: List<SeatSpot>,
    modifier: Modifier,
    picked: Int?,
    selectable: Set<Int>,
    holdEliminated: Set<Int>,
    beating: Boolean,
    onVillage: (WerewolfRenderer?) -> Unit,
    current: () -> WerewolfRenderer?,
    onTap: (Int) -> Unit,
    onSkip: () -> Unit,
) {
    val sky = if (state.phase == WerewolfPhase.NIGHT) {
        listOf(Color(0xFF1A2332), Color(0xFF0F1520))
    } else {
        listOf(Color(0xFFB9D4EF), Color(0xFFF3E6D2))
    }
    val crowded = state.players >= 7
    Box(
        modifier.clip(RoundedCornerShape(20.dp)).background(Brush.verticalGradient(sky))
            .then(if (beating) Modifier.clickable(role = Role.Button, onClick = onSkip) else Modifier),
    ) {
        val seatColors = LocalSeatColors.current
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                TextureView(ctx).also { view ->
                    val renderer = WerewolfRenderer(view, seatColors).apply { resume() }
                    view.tag = renderer
                    onVillage(renderer)
                }
            },
            onRelease = { view ->
                val own = view.tag as? WerewolfRenderer
                own?.destroy()
                if (current() === own) onVillage(null)
            },
        )
        spots.forEachIndexed { seat, spot ->
            if (seat >= state.players) return@forEachIndexed
            val canPick = seat in selectable
            val mine = seat == me && state.roles.getOrNull(me).orEmpty().isNotEmpty() && !WerewolfGame.isFinished(state)
            SeatPlate(
                table, state, seat,
                out = !state.alive.getOrElse(seat) { false } && seat !in holdEliminated,
                selected = picked == seat,
                selectable = canPick,
                onTap = if (canPick || (mine && !beating) || table.canEmote) ({ onTap(seat) }) else null,
                modifier = Modifier.atSpot(spot, aside = if (crowded) 28.dp else 0.dp)
                    .widthIn(max = if (crowded) 92.dp else 112.dp),
            )
        }
        BoardPoints(
            points = table.points,
            players = table.players,
            nameOf = { seat -> table.name(seat) },
            colorOf = { seat -> partySeatColor(seat) },
            at = { seat -> spots.getOrNull(seat)?.let { Offset(it.x, it.y) } },
        )
        if (beating) {
            SecondaryButton(
                stringResource(R.string.werewolf_beat_skip), onSkip,
                Modifier.align(Alignment.BottomEnd).padding(10.dp), tint = Theme.muted,
            )
        }
    }
}

/**
 * One line over a villager's head (or under the front row's feet): face, name, number and
 * marks. Gold rim only on seats this player can pick now.
 */
@Composable
private fun SeatPlate(
    table: WerewolfTable,
    state: WerewolfState,
    seat: Int,
    out: Boolean,
    selected: Boolean,
    selectable: Boolean,
    onTap: (() -> Unit)?,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(10.dp)
    val voting = state.phase == WerewolfPhase.VOTE || state.phase == WerewolfPhase.SHERIFF_ELECT
    val outLabel = stringResource(R.string.werewolf_dead)
    val votedLabel = stringResource(R.string.werewolf_voted)
    val sheriffLabel = stringResource(R.string.werewolf_sheriff)
    Column(
        modifier
            .alpha(if (out) 0.6f else 1f)
            .clip(shape)
            .background(if (selected) Theme.accent else PlateFace.copy(alpha = 0.9f))
            .border(
                if (selected || selectable) 2.dp else 1.dp,
                if (selected) Color.White else if (selectable) Theme.gold else Color.White.copy(alpha = 0.35f),
                shape,
            )
            .then(if (onTap != null) Modifier.clickable(role = Role.Button, onClick = onTap) else Modifier)
            .semantics(mergeDescendants = true) { if (out) stateDescription = outLabel }
            .padding(horizontal = 6.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (state.players < 7) SeatFace(table, seat, 16)
            Text(
                if (table.isMe(seat)) stringResource(R.string.bot_you) else table.name(seat),
                style = Theme.font(11, FontWeight.Black, PlateInk)
                    .copy(textDecoration = if (out) TextDecoration.LineThrough else null),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            Text("${seat + 1}", style = Theme.font(9, FontWeight.Black, PlateInk.copy(alpha = 0.7f)))
            if (state.sheriff == seat && !out) {
                Text(
                    "★", style = Theme.font(10, FontWeight.Black, Theme.gold),
                    modifier = Modifier.semantics { contentDescription = sheriffLabel },
                )
            }
            if (voting && !out && state.votes.getOrNull(seat) != null) {
                Text(
                    "✓", style = Theme.font(11, FontWeight.Black, Theme.gold),
                    modifier = Modifier.semantics { contentDescription = votedLabel },
                )
            }
        }
        // A seat the Seer just peeked; the player's own role is in the panel.
        val peeked = state.seerPeekRole.orEmpty()
        if (state.seerPeekTarget == seat && peeked.isNotEmpty() && !WerewolfGame.isFinished(state)) {
            Text(roleLabel(peeked), style = Theme.font(10, FontWeight.Bold, Theme.gold), maxLines = 1)
        }
        if (table.canEmote) LinkDots(table.linkBySeat[seat] ?: 0)
    }
}

/** The seat's picture, or a person on the seat colour. */
@Composable
private fun SeatFace(table: WerewolfTable, seat: Int, size: Int) {
    val avatar = table.players.avatarOf(seat)
    when {
        table.players.isBot(seat) -> BotFace(avatar, size.dp)
        avatar != null -> SeatAvatar(avatar, partySeatColor(seat), size.dp)
        else -> Box(
            Modifier.size(size.dp).clip(CircleShape).background(partySeatColor(seat)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_person), null, Modifier.size((size * 7 / 10).dp), tint = Color.White)
        }
    }
}

/** The Hunter's shot and a fallen Sheriff's successor are picked by a player who is out. */
private fun canPlay(state: WerewolfState, me: Int): Boolean =
    state.alive.getOrElse(me) { false } ||
        (state.phase == WerewolfPhase.HUNTER && state.hunterSeat == me) ||
        (state.phase == WerewolfPhase.SUCCESSOR && state.successorFrom == me)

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
private fun ColumnScope.SidePanel(
    table: WerewolfTable,
    state: WerewolfState,
    me: Int,
    headline: String,
    beating: Boolean,
    canPick: Boolean,
    asking: String?,
    onAsk: (String?) -> Unit,
    onShowRole: () -> Unit,
    onAction: (WerewolfMove) -> Unit,
) {
    val role = state.roles.getOrNull(me).orEmpty()
    val night = state.phase == WerewolfPhase.NIGHT
    val finished = WerewolfGame.isFinished(state)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (role.isNotEmpty()) {
            Row(
                Modifier.clickable(enabled = !finished, role = Role.Button, onClick = onShowRole),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(painterResource(roleIcon(role)), null, Modifier.size(17.dp), tint = roleColor(role))
                Text(roleLabel(role), style = Theme.font(14, FontWeight.Black, roleColor(role)), maxLines = 1)
            }
        }
        // Nothing about the night while its motion still runs; "You died" covers this player.
        val fallen = state.lastDeaths.filter { it != me }
        val line = when {
            beating || night -> null
            fallen.isNotEmpty() -> deathsLine(state, fallen.joinToString { table.name(it) })
            state.lastDeaths.isEmpty() && state.phase == WerewolfPhase.DISCUSS -> stringResource(R.string.werewolf_peaceful_night)
            else -> null
        }
        if (line != null) {
            Text(
                line,
                style = Theme.font(13, FontWeight.Bold, if (fallen.isNotEmpty()) Theme.error else Theme.muted),
                textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
        }
    }
    val feed = Modifier.weight(1f).fillMaxWidth()
    when {
        beating || finished -> Heading(headline)
        !canPlay(state, me) -> {
            Heading(stringResource(R.string.werewolf_you_died))
            ClaimFeed(table, me, feed)
        }
        state.phase == WerewolfPhase.DISCUSS -> Discussion(table, state, me, asking, onAsk, feed) { onAction(WerewolfMove(done = true)) }
        else -> {
            val myTurn = me in WerewolfGame.actingSeats(state)
            val witch = night && myTurn && role == WerewolfRole.WITCH
            val healing = witch && state.witchHealLeft && state.witchHeal == null
            Heading(
                stringResource(
                    when {
                        !myTurn -> R.string.werewolf_waiting_others
                        healing -> R.string.werewolf_heal_ask
                        witch -> if (state.witchPoisonLeft) R.string.werewolf_poison_someone else R.string.werewolf_phase_night
                        night -> promptForRole(role)
                        state.phase == WerewolfPhase.VOTE -> R.string.werewolf_vote_lynch
                        state.phase == WerewolfPhase.SHERIFF_ELECT -> R.string.werewolf_vote_sheriff
                        state.phase == WerewolfPhase.HUNTER -> R.string.werewolf_hunter_shoot
                        state.phase == WerewolfPhase.SUCCESSOR -> R.string.werewolf_name_successor
                        else -> R.string.werewolf_pick_target
                    },
                ),
            )
            if (canPick) Note(stringResource(R.string.werewolf_tap_hint))
            if (state.phase == WerewolfPhase.VOTE || state.phase == WerewolfPhase.SHERIFF_ELECT) {
                val living = state.living()
                Note(stringResource(R.string.werewolf_vote_progress, living.count { state.votes.getOrNull(it) != null }, living.size))
            }
            if (night) Spacer(Modifier.weight(1f)) else ClaimFeed(table, me, feed)
            val wide = Modifier.fillMaxWidth()
            when {
                !myTurn -> Unit
                healing -> {
                    PrimaryButton(stringResource(R.string.werewolf_heal), { onAction(WerewolfMove(witchHeal = true)) }, wide)
                    SecondaryButton(stringResource(R.string.werewolf_skip_heal), { onAction(WerewolfMove(witchHeal = false)) }, wide, tint = Theme.muted)
                }
                witch && state.witchPoisonLeft ->
                    SecondaryButton(stringResource(R.string.werewolf_skip_poison), { onAction(WerewolfMove(target = -1, done = true)) }, wide, tint = Theme.muted)
                witch ->
                    SecondaryButton(stringResource(R.string.werewolf_skip), { onAction(WerewolfMove(done = true)) }, wide, tint = Theme.muted)
                night ->
                    SecondaryButton(stringResource(R.string.werewolf_skip), { onAction(WerewolfMove(target = -1, done = true)) }, wide, tint = Theme.muted)
                state.phase == WerewolfPhase.VOTE ->
                    SecondaryButton(stringResource(R.string.werewolf_abstain), { onAction(WerewolfMove(target = -1)) }, wide, tint = Theme.muted)
            }
        }
    }
}

/** The panel when people pass this phone: who acts now, by name, and never a role. */
@Composable
private fun ColumnScope.PassPanel(
    table: WerewolfTable,
    state: WerewolfState,
    me: Int,
    headline: String,
    beating: Boolean,
    picked: Int?,
) {
    val feed = Modifier.weight(1f).fillMaxWidth()
    if (beating || WerewolfGame.isFinished(state)) {
        Heading(headline)
        return
    }
    if (state.phase != WerewolfPhase.NIGHT) {
        if (state.lastDeaths.isNotEmpty()) {
            Text(
                deathsLine(state, state.lastDeaths.joinToString { table.name(it) }),
                style = Theme.font(13, FontWeight.Bold, Theme.error), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        } else if (state.phase == WerewolfPhase.DISCUSS) {
            Note(stringResource(R.string.werewolf_peaceful_night))
        }
    }
    if (state.phase == WerewolfPhase.DISCUSS) {
        Heading(stringResource(R.string.pass_talk))
        ClaimFeed(table, -1, feed)
        PrimaryButton(stringResource(R.string.pass_start_vote), { table.advanceDiscuss() }, Modifier.fillMaxWidth())
        return
    }
    if (me < 0) {
        Heading(stringResource(R.string.werewolf_waiting_others))
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SeatFace(table, me, 28)
        Heading(table.name(me))
    }
    Heading(
        stringResource(
            when (state.phase) {
                WerewolfPhase.VOTE -> R.string.werewolf_vote_lynch
                WerewolfPhase.SHERIFF_ELECT -> R.string.werewolf_vote_sheriff
                WerewolfPhase.HUNTER -> R.string.werewolf_hunter_shoot
                else -> R.string.werewolf_name_successor
            },
        ),
    )
    Note(stringResource(R.string.werewolf_tap_hint))
    if (state.phase == WerewolfPhase.VOTE || state.phase == WerewolfPhase.SHERIFF_ELECT) {
        val living = state.living()
        Note(stringResource(R.string.werewolf_vote_progress, living.count { state.votes.getOrNull(it) != null }, living.size))
    }
    Spacer(Modifier.weight(1f))
    if (state.phase == WerewolfPhase.VOTE) {
        SecondaryButton(
            stringResource(R.string.werewolf_abstain), { table.play(WerewolfMove(target = -1)) },
            Modifier.fillMaxWidth(), tint = Theme.muted,
        )
    }
    PrimaryButton(
        if (picked == null) stringResource(R.string.penyusup_tap_player) else stringResource(R.string.penyusup_choose, table.name(picked)),
        { picked?.let { table.play(WerewolfMove(target = it)) } },
        Modifier.fillMaxWidth(), enabled = picked != null,
    )
}

/** Who fell: "last night" only when nobody in the list was lynched or shot by day. */
@Composable
private fun deathsLine(state: WerewolfState, names: String): String = stringResource(
    if (state.lastDeathCauses.any { it == "lynch" || it == "hunter" }) R.string.werewolf_day_deaths else R.string.werewolf_dawn_deaths,
    names,
)

@Composable
private fun Heading(text: String) = Text(text, style = Theme.font(17, FontWeight.Black, Theme.ink), maxLines = 2)

@Composable
private fun Note(text: String) = Text(text, style = Theme.font(13, FontWeight.Bold, Theme.muted))

@Composable
private fun Discussion(
    table: WerewolfTable,
    state: WerewolfState,
    me: Int,
    asking: String?,
    onAsk: (String?) -> Unit,
    feed: Modifier,
    onReady: () -> Unit,
) {
    if (asking != null) {
        Text(stringResource(R.string.penyusup_about_who), style = Theme.font(13, FontWeight.Bold, Theme.accent))
    }
    if (table.claims.isEmpty()) {
        Box(feed) { Note(stringResource(R.string.werewolf_discuss_hint)) }
    } else {
        ClaimFeed(table, me, feed)
    }
    if (table.canClaim) {
        // Two a row, so all eight show without scrolling.
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            WerewolfClaims.ALL.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    pair.forEach { item ->
                        val on = asking == item.id
                        Box(
                            Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(10.dp))
                                .background(if (on) Theme.accent else Theme.chip)
                                .clickable(role = Role.Button) {
                                    Sounds.play(Sounds.Effect.Tap)
                                    onAsk(if (item.needsTarget && !on) item.id else null)
                                    if (!item.needsTarget) table.sendClaim(item.id, null)
                                }
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                claimLine(item.id, "…"),
                                style = Theme.font(12, FontWeight.Bold, if (on) Color.White else Theme.ink),
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
    val living = state.living()
    val progress = " · ${living.count { state.isDiscussReady(it) }} / ${living.size}"
    if (state.isDiscussReady(me)) {
        Box(Modifier.fillMaxWidth().height(44.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.werewolf_discuss_you_ready) + progress, style = Theme.font(14, FontWeight.Bold, Theme.muted))
        }
    } else {
        PrimaryButton(stringResource(R.string.werewolf_discuss_ready) + progress, onReady, Modifier.fillMaxWidth())
    }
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
            val color = roleColor(role)
            Text(stringResource(R.string.werewolf_role_title), style = Theme.font(14, FontWeight.Bold, Theme.muted))
            Box(Modifier.size(60.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
                Icon(painterResource(roleIcon(role)), null, Modifier.size(34.dp), tint = Color.White)
            }
            Text(roleLabel(role), style = Theme.font(22, FontWeight.Black, color))
            Text(roleBlurb(role), style = Theme.font(14, FontWeight.Bold, Theme.muted), textAlign = TextAlign.Center)
            PrimaryButton(stringResource(R.string.congklak_rules_close), onDismiss, Modifier.fillMaxWidth())
        }
    }
}

/** Trophy band for the winning side in the finale. */
private val TownColor = Color(0xFF3E9B4F)
private val WolvesColor = Color(0xFFC0392B)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResultOverlay(table: WerewolfTable, state: WerewolfState, onExit: () -> Unit, onRestart: () -> Unit) {
    val town = state.winnerSide == "town"
    val won = !table.passing && ResultFeel.werewolfMine(state, table.mySeat)
    val seat = table.mySeat.takeIf { !table.passing }
    val title = when {
        town && won -> stringResource(R.string.werewolf_town_wins_you)
        !town && won -> stringResource(R.string.werewolf_wolves_win_you)
        town -> stringResource(R.string.werewolf_town_wins)
        else -> stringResource(R.string.werewolf_wolves_win)
    }
    val detail = stringResource(R.string.result_werewolf_detail, state.day)
    val note = rememberGameNote(
        "werewolf", seat, if (seat == null) null else if (won) 1 else 2, null, won, state.winnerSide ?: "",
    )
    ResultPanel(
        title = title, won = won, detail = detail, note = note, gameId = "werewolf", mySeat = seat,
        online = table.canEmote, grantKey = state,
        places = com.ardeman.krida.core.progress.Ranked.placesForTeam(
            state.alive.size,
            state.alive.indices.filter { state.teamOf(it) == state.winnerSide },
        ),
        content = {
        // Who the fallen were, wrapped so eight players still fit a wide phone.
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            state.revealed.forEachIndexed { seat, role ->
                if (role == null) return@forEachIndexed
                val name = if (table.isMe(seat)) stringResource(R.string.bot_you) else table.name(seat)
                Row(
                    Modifier.background(Theme.chip, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(painterResource(roleIcon(role)), null, Modifier.size(13.dp), tint = roleColor(role))
                    Text("$name · ${roleLabel(role)}", style = Theme.font(12, FontWeight.Bold, roleColor(role)), maxLines = 1)
                }
            }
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
    passing: Boolean,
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
            // Passed around, a call for a role would match whoever holds the phone.
            if (!passing) for (role in WerewolfGame.nightCallRoles(state)) {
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
            val won = passing || (town && state.teamOf(me) == "town") || (!town && state.teamOf(me) == "wolves")
            Sounds.play(if (won) Sounds.Effect.Win else Sounds.Effect.Lose)
            delay(400L)
            Sounds.say(if (town) Sounds.Line.TownWin else Sounds.Line.WolvesWin)
        }
        else -> Unit
    }
}

@Composable
private fun RulesSheet(onDismiss: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).closeOnTap(onDismiss).padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth()
                .clay(RoundedCornerShape(20.dp))
                .keepTaps()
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

internal fun promptForRole(role: String) =
    when (role) {
        WerewolfRole.WEREWOLF -> R.string.werewolf_pick_victim
        WerewolfRole.SEER -> R.string.werewolf_peek
        WerewolfRole.DOCTOR -> R.string.werewolf_protect
        else -> R.string.werewolf_pick_target
    }

private fun roleIcon(role: String) = when (role) {
    WerewolfRole.WEREWOLF -> R.drawable.ic_role_wolf
    WerewolfRole.SEER -> R.drawable.ic_role_seer
    WerewolfRole.DOCTOR -> R.drawable.ic_role_doctor
    WerewolfRole.HUNTER -> R.drawable.ic_role_hunter
    WerewolfRole.WITCH -> R.drawable.ic_role_witch
    else -> R.drawable.ic_role_villager
}

@Composable
private fun roleColor(role: String): Color {
    val dark = isSystemInDarkTheme()
    return Color(
        when (role) {
            WerewolfRole.WEREWOLF -> if (dark) 0xFFE0705F else 0xFFB83227
            WerewolfRole.SEER -> if (dark) 0xFFA98BE0 else 0xFF6A4BA8
            WerewolfRole.DOCTOR -> if (dark) 0xFF6DC28C else 0xFF2F7344
            WerewolfRole.HUNTER -> if (dark) 0xFFD9A04A else 0xFF8A5A14
            WerewolfRole.WITCH -> if (dark) 0xFF5FB9C6 else 0xFF1F6E7A
            else -> if (dark) 0xFF9DB2D0 else 0xFF4A5D78
        },
    )
}

@Composable
internal fun roleLabel(role: String) = stringResource(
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
internal fun roleBlurb(role: String) = stringResource(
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
        horizontalAlignment = Alignment.Start,
    ) {
        table.claims.forEach { event ->
            val speaker = shortSeatName(table, event.seat, me, youLabel)
            val target = event.target?.let { shortSeatName(table, it, me, youLabel) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                SeatFace(table, event.seat, 14)
                Text(
                    seatTagged(stringResource(R.string.werewolf_claim_bubble, speaker, claimLine(event.id, target)), Theme.muted),
                    style = Theme.font(12, FontWeight.Bold, Theme.ink),
                )
            }
        }
    }
}