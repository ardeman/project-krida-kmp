package com.ardeman.krida.penyusup

import com.ardeman.krida.ui.LocalSeatColors
import com.ardeman.krida.ui.closeOnTap
import com.ardeman.krida.ui.keepTaps
import com.ardeman.krida.ui.partySeatColor
import com.ardeman.krida.ui.BoardPoints
import com.ardeman.krida.ui.SeatSpot
import com.ardeman.krida.ui.atSpot
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import com.ardeman.krida.R
import com.ardeman.krida.account.BotFace
import com.ardeman.krida.account.SeatAvatar
import com.ardeman.krida.account.avatarOf
import com.ardeman.krida.account.isBot
import com.ardeman.krida.ads.Ads
import com.ardeman.krida.congklak.VoxelPreview
import com.ardeman.krida.core.games.PenyusupCue
import com.ardeman.krida.core.games.PenyusupCues
import com.ardeman.krida.core.games.PenyusupMarket
import com.ardeman.krida.core.games.PenyusupMove
import com.ardeman.krida.core.games.PenyusupPack
import com.ardeman.krida.core.games.PenyusupPacks
import com.ardeman.krida.core.games.PenyusupPhase
import com.ardeman.krida.core.games.PenyusupRules
import com.ardeman.krida.core.games.PenyusupState
import com.ardeman.krida.core.games.PenyusupText
import com.ardeman.krida.core.games.PenyusupTimedCue
import com.ardeman.krida.core.progress.Ranked
import com.ardeman.krida.core.protocol.Krida
import com.ardeman.krida.core.protocol.PenyusupClaims
import com.ardeman.krida.ui.CircleIconButton
import com.ardeman.krida.ui.Clay
import com.ardeman.krida.ui.CountdownNotice
import com.ardeman.krida.ui.EmoteHud
import com.ardeman.krida.ui.FinaleEntry
import com.ardeman.krida.ui.GameLifetime
import com.ardeman.krida.ui.GameMusic
import com.ardeman.krida.ui.HostLeaveConfirm
import com.ardeman.krida.ui.LinkDots
import com.ardeman.krida.ui.LocalTallWindow
import com.ardeman.krida.ui.PrimaryButton
import com.ardeman.krida.ui.ResultPanel
import com.ardeman.krida.ui.SecondaryButton
import com.ardeman.krida.ui.SoundToggles
import com.ardeman.krida.ui.Sounds
import com.ardeman.krida.ui.Theme
import com.ardeman.krida.ui.TurnTimer
import com.ardeman.krida.ui.WinFinaleGate
import com.ardeman.krida.ui.clay
import com.ardeman.krida.ui.finalePush
import com.ardeman.krida.ui.gameInsets
import com.ardeman.krida.ui.reduceMotion
import com.ardeman.krida.ui.rememberFinaleClock
import com.ardeman.krida.ui.rememberGameLifetime
import com.ardeman.krida.ui.rememberGameNote
import com.ardeman.krida.werewolf.ClaimEvent
import kotlin.random.Random
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val rules = PenyusupRules()

/** The secret word: always with its label, never by colour alone. */
private val WordFill = Color(0xFF3B8551)
private val wordInk: Color get() = if (Theme.dark) Color(0xFF6DC28C) else Color(0xFF2F7344)
private val NightTop = Color(0xFF1D1536)
private val NightBottom = Color(0xFF50386F)
private val NightInk = Color(0xFFF6EADC)
private val PlateFace = Color(0xFF241A3D)

/** How long a guest waits for the host to close a reading phase before sending its own "done". */
private const val READING_GRACE_MS = 2000L

/** The real market, for the menu card (same baked-picture path as the other games). */
@Composable
fun PenyusupPreview(modifier: Modifier = Modifier, onReady: () -> Unit = {}) =
    VoxelPreview("penyusup", null, modifier, onReady) { view ->
        PenyusupRenderer(view, reduceMotion = false).apply {
            applyBoard(PenyusupMarket.previewState(), -1, null)
            resume()
        }
    }

private fun phaseMs(phase: String) = when (phase) {
    PenyusupPhase.LOOK, PenyusupPhase.RESULT -> Krida.PENYUSUP_LOOK_MS
    PenyusupPhase.CLUE -> Krida.PENYUSUP_CLUE_MS
    PenyusupPhase.VOTE -> Krida.PENYUSUP_VOTE_MS
    PenyusupPhase.REVOTE, PenyusupPhase.GUESS -> Krida.PENYUSUP_SHORT_MS
    else -> 0L
}

@Composable
private fun text(t: PenyusupText): String = t.forLanguage(LocalConfiguration.current.locales[0].language)

@Composable
private fun seatName(table: PenyusupTable, seat: Int): String =
    if (table.isMe(seat)) stringResource(R.string.bot_you) else table.name(seat)

@Composable
fun PenyusupScreen(table: PenyusupTable, onExit: () -> Unit) {
    val lifetime = rememberGameLifetime(table) {
        table.onUpdate = null
        table.leave()
        Sounds.stopGameAudio()
    }
    val me = table.mySeat
    val passing = me < 0
    var state by remember { mutableStateOf(table.latest) }
    var market by remember { mutableStateOf<PenyusupRenderer?>(null) }
    var spots by remember { mutableStateOf<List<SeatSpot>>(emptyList()) }
    var beating by remember { mutableStateOf(false) }
    /** The state the scene has taken in; results wait for it so they never show before the motion. */
    var staged by remember { mutableStateOf<PenyusupState?>(null) }
    var picked by remember { mutableStateOf<Int?>(null) }
    /** Quick-talk chip waiting for the player it is about. */
    var asking by remember { mutableStateOf<String?>(null) }
    var showRules by remember { mutableStateOf(false) }
    var confirmingLeave by remember { mutableStateOf(false) }
    var auto by remember { mutableStateOf(false) }
    var autoResume by remember { mutableIntStateOf(0) }
    val finished = rules.isFinished(state)
    val still = reduceMotion()
    val cues = remember(lifetime) { CuePlayer(lifetime).also { it.still = still } }
    GameMusic(Sounds.Music.Penyusup)
    LaunchedEffect(cues) { cues.play(PenyusupCues.opening(state)) }

    DisposableEffect(table) {
        table.onUpdate = { update ->
            if (lifetime.active) {
                val before = state
                val next = update.state
                if (rules.isFinished(before)) cues.still = still
                cues.play(PenyusupCues.between(before, next, table.mySeat, cues.still))
                state = next
                if (next.phase != before.phase || next.round != before.round) {
                    picked = null
                    asking = null
                }
            }
        }
        onDispose { table.onUpdate = null }
    }

    LaunchedEffect(market, state, picked, lifetime.active) {
        val r = market ?: return@LaunchedEffect
        if (!lifetime.active) return@LaunchedEffect
        r.onBeatEnded = { beating = false }
        r.applyBoard(state, me, picked)
        beating = r.beating
        staged = state
    }
    val settled = staged == state && !beating

    val lastClaim = table.claims.lastOrNull()
    var shownClaim by remember { mutableIntStateOf(lastClaim?.n ?: -1) }
    var talking by remember { mutableStateOf<ClaimEvent?>(null) }
    LaunchedEffect(market, lastClaim?.n) {
        val claim = lastClaim ?: return@LaunchedEffect
        val r = market ?: return@LaunchedEffect
        if (claim.n == shownClaim) return@LaunchedEffect
        shownClaim = claim.n
        r.claim(claim.seat, claim.target)
        talking = claim
        delay(4_000L)
        talking = null
    }

    // Computers: one move at a time, never over a motion, and slower while people still talk.
    LaunchedEffect(state, beating, table.players, lifetime.active) {
        if (finished || beating || !table.isHost || !lifetime.active) return@LaunchedEffect
        while (lifetime.active) {
            delay(
                when (state.phase) {
                    PenyusupPhase.CLUE -> 2_400L
                    PenyusupPhase.VOTE -> if (me < 0 || state.hasVoted(me)) 900L else 3_000L
                    PenyusupPhase.GUESS -> 2_000L
                    else -> 700L
                },
            )
            if (!lifetime.active || !table.stepBot()) break
        }
    }
    LaunchedEffect(state.phase, lifetime.active) {
        if (state.phase != PenyusupPhase.VOTE || !table.isHost || state.spoken) return@LaunchedEffect
        delay(1_500L)
        while (lifetime.active) {
            table.stepClaim()
            delay(4_200L)
        }
    }

    // My own timer. The host's also closes the look and result phases for everyone.
    val acting = !passing && me in rules.actingSeats(state)
    // Passed around, only a clue is timed: looking and voting wait for the phone to arrive.
    val timed = acting && (!table.passing || state.phase == PenyusupPhase.CLUE)
    val reading = state.phase == PenyusupPhase.LOOK || state.phase == PenyusupPhase.RESULT
    val total = (phaseMs(state.phase) / 1000L).toInt()
    val timerOn = timed && lifetime.active && total > 0
    val timerNow by rememberUpdatedState(timerOn)
    var seconds by remember { mutableIntStateOf(0) }
    // Passed around, every turn starts by hand: the same person can clue last and vote first.
    LaunchedEffect(state.round, if (table.passing) Triple(me, state.phase, state.clues.size) else 0) { auto = false }
    LaunchedEffect(timerOn, state.phase, state.round, state.clues.size, autoResume) {
        seconds = 0
        if (!timerOn) return@LaunchedEffect
        if (auto && !reading) {
            delay(Krida.AUTO_PLAY_MS)
        } else {
            seconds = total
            while (seconds > 0) {
                delay(1000L)
                if (!timerNow || !lifetime.active) return@LaunchedEffect
                seconds -= 1
            }
            if (!reading) auto = true
            // The host closes this phase for all; a "done" sent at the same moment is refused.
            if (reading && !table.isHost) delay(READING_GRACE_MS)
        }
        if (!timerNow || !lifetime.active) return@LaunchedEffect
        if (reading && table.isHost) {
            table.advance()
        } else {
            rules.timeoutMove(table.latest, me, Random.Default)?.let(table::play)
        }
    }

    fun act(move: PenyusupMove) {
        auto = false
        table.play(move)
    }
    fun skip() {
        market?.skipBeat()
        beating = false
        cues.skip()
    }
    fun tapSeat(seat: Int) {
        val ask = asking
        when {
            ask != null -> {
                if (seat == me) return
                table.sendClaim(ask, seat)
                asking = null
            }
            seat in pickable(state, me) -> picked = seat
            table.canEmote -> {
                table.sendPoint(seat)
                return
            }
            else -> return
        }
        Sounds.play(Sounds.Effect.Tap)
    }

    val activity = LocalActivity.current
    fun exit() {
        lifetime.stop()
        activity?.let { Ads.afterGame(it, onExit) } ?: onExit()
    }
    fun requestExit() {
        if (table.isHost && table.canEmote) confirmingLeave = true else exit()
    }
    BackHandler { if (confirmingLeave) confirmingLeave = false else requestExit() }

    val tall = LocalTallWindow.current
    val pack = PenyusupPacks.byId(state.pack) ?: PenyusupPacks.ALL.first()
    val finale = rememberFinaleClock()
    val myClue = !passing && state.phase == PenyusupPhase.CLUE && acting
    val peeking = passing && state.phase == PenyusupPhase.LOOK && table.lookers().isNotEmpty()
    /** The clue board or the peek card lies over the scene, so nothing under it is read out. */
    val covered = myClue || peeking

    var stage by remember { mutableStateOf<LayoutCoordinates?>(null) }

    Box(Modifier.fillMaxSize().background(Theme.backdropBrush).finalePush(finale).onGloballyPositioned { stage = it }
        // Any touch means the player is back.
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (auto) {
                    auto = false
                    autoResume += 1
                }
            }
        }) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(gameInsets)
                .padding(horizontal = if (tall) 16.dp else 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircleIconButton(R.drawable.ic_chevron_left, stringResource(R.string.congklak_back_to_menu), ::requestExit)
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(stringResource(R.string.penyusup_title), style = Theme.font(18, FontWeight.Black, Theme.ink), maxLines = 1)
                    Text(
                        stringResource(R.string.penyusup_round, state.round, PenyusupRules.ROUNDS, text(pack.title)),
                        style = Theme.font(12, FontWeight.Bold, Theme.muted),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val autoNow = auto && acting && !reading
                if (seconds > 0 || autoNow) {
                    TurnTimer(seconds, total, auto = autoNow, onResume = { auto = false; autoResume += 1 }, size = 44.dp)
                }
                if (!tall) Emotes(table)
                SoundToggles()
                CircleIconButton(R.drawable.ic_help, stringResource(R.string.congklak_rules_title), { showRules = true })
            }
            if (tall) Emotes(table)

            Box(Modifier.weight(1f).fillMaxWidth()) {
                val scene = @Composable { m: Modifier ->
                    MarketScene(
                        table, state, pack, if (covered) emptyList() else spots, m,
                        picked = picked,
                        selectable = if (asking != null) (0 until state.players).filter { it != me } else pickable(state, me),
                        talking = talking,
                        beating = beating,
                        still = still,
                        onMarket = { r ->
                            market?.onSpots = null
                            market = r
                            r?.onSpots = { spots = it }
                            r?.projectSpots()
                        },
                        current = { market },
                        onTap = ::tapSeat,
                        onSkip = ::skip,
                    )
                }
                val side = @Composable { m: Modifier ->
                    // No panel while covered: its shadow would show past the cover.
                    Column(if (covered) m else m.clay(RoundedCornerShape(20.dp)).padding(14.dp)) {
                        if (!covered) SidePanel(
                            table, state, pack, settled,
                            picked = picked,
                            asking = asking,
                            onAsk = { asking = it },
                            onAct = ::act,
                        )
                    }
                }
                // The scene keeps drawing under the clue board: hiding a TextureView stops it for good.
                if (tall) {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        scene(Modifier.weight(1f).fillMaxWidth())
                        side(Modifier.fillMaxWidth().height(312.dp))
                    }
                } else {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        scene(Modifier.weight(1f).fillMaxHeight())
                        side(Modifier.width(282.dp).fillMaxHeight())
                    }
                }
                if (myClue) {
                    ClueBoard(table, state, pack, tall, Modifier.fillMaxSize().cover(stage).swallowTaps()) { act(PenyusupMove(clue = it)) }
                }
                if (peeking) {
                    PeekCard(table, state, pack, Modifier.fillMaxSize().cover(stage).swallowTaps())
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

        if (finished && settled) {
            val leaders = state.leaders()
            // On equal points this player's own figure goes on top.
            val order = state.scores.indices.sortedWith(
                compareByDescending<Int> { state.scores[it] }.thenBy { if (it == me) 0 else 1 },
            )
            val entries = order.take(3).map { FinaleEntry(seatName(table, it), partySeatColor(it), table.isMe(it)) }
            val shared = if (leaders.size > 1) stringResource(R.string.penyusup_shared_win) else null
            WinFinaleGate(finale, entries, shared) {
                ResultOverlay(table, state, onExit = ::requestExit) {
                    auto = false
                    activity?.let { Ads.afterGame(it, table::restart) } ?: table.restart()
                }
            }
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

/** Seats that can be voted for or accused right now. */
private fun pickable(state: PenyusupState, me: Int): List<Int> = when (state.phase) {
    PenyusupPhase.TALK -> (0 until state.players).toList()
    PenyusupPhase.VOTE, PenyusupPhase.REVOTE ->
        if (me < 0 || state.hasVoted(me)) emptyList() else rules.voteTargets(state, me)
    else -> emptyList()
}

/** Plays the shared cues on time; a new line replaces what was still waiting. */
private class CuePlayer(private val lifetime: GameLifetime) {
    /** Motions are off, so a reveal is heard at once. */
    var still = false
    private var pending: Job? = null
    private var hurry = false

    fun play(cues: List<PenyusupTimedCue>) {
        if (cues.none { it.cue.spoken }) {
            cues.forEach { sound(it.cue) }
            return
        }
        pending?.cancel()
        hurry = false
        pending = lifetime.scope.launch {
            var now = 0L
            for (timed in cues) {
                while (now < timed.atMs && !hurry) {
                    delay(CUE_TICK_MS)
                    now += CUE_TICK_MS
                }
                if (hurry) {
                    hurry = false
                    now = maxOf(now, timed.atMs)
                }
                sound(timed.cue)
            }
        }
    }

    /** The motion was skipped: the next waiting cue plays now, the rest keep their distance. */
    fun skip() {
        still = true
        hurry = pending?.isActive == true
    }

    private fun sound(cue: PenyusupCue) = when (cue) {
        PenyusupCue.DEAL -> Sounds.play(Sounds.Effect.Card)
        PenyusupCue.TURN -> Sounds.play(Sounds.Effect.Turn)
        PenyusupCue.CLUE -> Sounds.play(Sounds.Effect.Place)
        PenyusupCue.VOTE -> Sounds.play(Sounds.Effect.Vote)
        PenyusupCue.UNMASK -> Sounds.play(Sounds.Effect.Unmask)
        PenyusupCue.ESCAPE -> Sounds.play(Sounds.Effect.Escape)
        PenyusupCue.SAY_LOOK -> Sounds.say(Sounds.Line.Look)
        PenyusupCue.SAY_CLUE -> Sounds.say(Sounds.Line.Clue)
        PenyusupCue.SAY_WHO -> Sounds.say(Sounds.Line.Who)
        PenyusupCue.SAY_REVOTE -> Sounds.say(Sounds.Line.Revote)
        PenyusupCue.SAY_CAUGHT -> Sounds.say(Sounds.Line.Caught)
        PenyusupCue.SAY_ESCAPED -> Sounds.say(Sounds.Line.Escaped)
        PenyusupCue.SAY_GUESS -> Sounds.say(Sounds.Line.Guess)
        PenyusupCue.SAY_WIN -> Sounds.say(Sounds.Line.Win)
        PenyusupCue.SAY_LOSE -> Sounds.say(Sounds.Line.Lose)
    }

    private companion object {
        const val CUE_TICK_MS = 50L
    }
}

/** Paints the screen's own backdrop behind this, seamlessly, over whatever lies underneath. */
private fun Modifier.cover(stage: LayoutCoordinates?) = composed {
    var at by remember { mutableStateOf(Offset.Zero) }
    onGloballyPositioned { own -> if (stage?.isAttached == true) at = stage.localPositionOf(own, Offset.Zero) }
        .drawBehind {
            val whole = stage?.size?.toSize() ?: size
            // Out to the screen's sides and bottom, so no edge shows there.
            clipRect(-at.x, 0f, size.width + at.x, maxOf(size.height, whole.height - at.y)) {
                translate(-at.x, -at.y) { drawRect(Theme.backdropBrush, size = whole) }
            }
        }
}

private fun Modifier.swallowTaps() = pointerInput(Unit) { detectTapGestures { } }

@Composable
private fun Emotes(table: PenyusupTable) {
    if (!table.canEmote) return
    val you = stringResource(R.string.bot_you)
    EmoteHud(
        canEmote = true,
        emotes = table.emotes,
        playerName = { seat -> if (seat == table.mySeat) you else table.name(seat) },
        onSend = table::sendEmote,
    )
}

// The scene

@Composable
private fun MarketScene(
    table: PenyusupTable,
    state: PenyusupState,
    pack: PenyusupPack,
    spots: List<SeatSpot>,
    modifier: Modifier,
    picked: Int?,
    selectable: List<Int>,
    talking: ClaimEvent?,
    beating: Boolean,
    still: Boolean,
    onMarket: (PenyusupRenderer?) -> Unit,
    current: () -> PenyusupRenderer?,
    onTap: (Int) -> Unit,
    onSkip: () -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    // The newest clue's plate lights up while its speaker hops.
    var speaking by remember { mutableIntStateOf(-1) }
    LaunchedEffect(state.round, state.clues.size) {
        speaking = state.clues.lastOrNull()?.seat ?: -1
        delay(2_500L)
        speaking = -1
    }
    Box(
        modifier.clip(shape).background(Brush.verticalGradient(listOf(NightTop, NightBottom))).clipToBounds()
            .then(if (beating) Modifier.clickable(role = Role.Button, onClick = onSkip) else Modifier),
    ) {
        val seatColors = LocalSeatColors.current
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                TextureView(ctx).also { view ->
                    val renderer = PenyusupRenderer(view, still, seatColors).apply { resume() }
                    view.tag = renderer
                    onMarket(renderer)
                }
            },
            onRelease = { view ->
                val own = view.tag as? PenyusupRenderer
                own?.destroy()
                if (current() === own) onMarket(null)
            },
        )
        if (!beating) {
            spots.forEachIndexed { seat, spot ->
                if (seat >= state.players) return@forEachIndexed
                val said = talking?.takeIf { it.seat == seat }
                SeatPlate(
                    table, state, pack, seat,
                    said = said,
                    selected = picked == seat,
                    selectable = seat in selectable || table.canEmote,
                    speaking = speaking == seat || said != null,
                    onTap = { onTap(seat) },
                    modifier = Modifier.zIndex(if (said != null) 1f else 0f).atSpot(spot, aside = if (state.players >= 7) 40.dp else 0.dp),
                )
            }
            BoardPoints(
                points = table.points,
                players = table.players,
                nameOf = { seat -> table.name(seat) },
                colorOf = { seat -> partySeatColor(seat) },
                at = { seat -> spots.getOrNull(seat)?.let { Offset(it.x, it.y) } },
            )
        } else {
            SecondaryButton(
                stringResource(R.string.penyusup_skip), onSkip,
                Modifier.align(Alignment.BottomEnd).padding(10.dp), tint = Theme.muted,
            )
        }
    }
}

@Composable
private fun SeatPlate(
    table: PenyusupTable,
    state: PenyusupState,
    pack: PenyusupPack,
    seat: Int,
    said: ClaimEvent?,
    selected: Boolean,
    selectable: Boolean,
    speaking: Boolean,
    onTap: () -> Unit,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(10.dp)
    val voting = state.phase == PenyusupPhase.VOTE || state.phase == PenyusupPhase.REVOTE
    val turn = state.phase == PenyusupPhase.CLUE && seat in rules.actingSeats(state)
    val clues = state.cluesOf(seat).map { text(pack.clues[it].text) }
    val line = when {
        said != null -> claimText(said, table)
        turn -> stringResource(R.string.penyusup_picking)
        clues.isNotEmpty() -> clues.joinToString("\n")
        else -> null
    }
    Column(
        modifier.widthIn(max = if (said != null) 130.dp else if (state.players >= 7) 72.dp else if (state.players == 6) 88.dp else 104.dp).clip(shape)
            .background(if (selected) Theme.accent else if (speaking) Color.White else PlateFace.copy(alpha = 0.9f))
            .border(
                if (selected || selectable || turn) 2.dp else 1.dp,
                if (selected) Color.White else if (selectable || turn) Theme.gold else Color.White.copy(alpha = 0.35f),
                shape,
            )
            .then(if (selectable) Modifier.clickable(role = Role.Button, onClick = onTap) else Modifier)
            .padding(horizontal = 6.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val ink = if (selected) Color.White else if (speaking) Theme.inkOnLight else NightInk
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (state.players < 7) Face(table, seat, 16)
            Text(
                seatName(table, seat), style = Theme.font(11, FontWeight.Black, ink),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            if (voting && state.hasVoted(seat)) Text("✓", style = Theme.font(11, FontWeight.Black, if (speaking) Theme.inkOnLight else Theme.gold))
        }
        if (line != null) {
            Text(
                line, style = Theme.font(10, FontWeight.Bold, ink).copy(lineHeight = Theme.font(12, FontWeight.Bold, ink).fontSize),
                textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
        }
        if (table.canEmote) LinkDots(table.linkBySeat[seat] ?: 0)
    }
}

/** The seat's picture, or its number on the seat colour. */
@Composable
private fun Face(table: PenyusupTable, seat: Int, size: Int) {
    val avatar = table.players.avatarOf(seat)
    when {
        table.players.isBot(seat) -> BotFace(avatar, size.dp)
        avatar != null -> SeatAvatar(avatar, partySeatColor(seat), size.dp)
        else -> SeatNumber(seat, size)
    }
}

@Composable
private fun SeatNumber(seat: Int, size: Int, modifier: Modifier = Modifier) {
    Box(modifier.size(size.dp).clip(CircleShape).background(partySeatColor(seat)), contentAlignment = Alignment.Center) {
        Text("${seat + 1}", style = Theme.font(size * 6 / 10, FontWeight.Black, Color.White))
    }
}

// The panel beside (or under) the scene

@Composable
private fun ColumnScope.SidePanel(
    table: PenyusupTable,
    state: PenyusupState,
    pack: PenyusupPack,
    settled: Boolean,
    picked: Int?,
    asking: String?,
    onAsk: (String?) -> Unit,
    onAct: (PenyusupMove) -> Unit,
) {
    val me = table.mySeat
    val passing = me < 0
    val ready = (0 until state.players).count { state.isReady(it) }
    // Nothing about the outcome while its motion still runs.
    if (state.caught != null && !settled) {
        Heading(stringResource(R.string.penyusup_who))
        return
    }
    when (state.phase) {
        PenyusupPhase.LOOK -> {
            Spacer(Modifier.weight(1f))
            if (me >= 0) WordCard(state, pack, me)
            Spacer(Modifier.weight(1f))
            if (me >= 0 && !state.isReady(me)) {
                PrimaryButton(stringResource(R.string.penyusup_got_it), { onAct(PenyusupMove(done = true)) }, Modifier.fillMaxWidth())
            } else {
                Note(stringResource(R.string.penyusup_waiting, ready, state.players))
            }
        }
        PenyusupPhase.CLUE -> {
            val turn = rules.actingSeats(state).firstOrNull() ?: 0
            Heading(stringResource(R.string.penyusup_their_clue, seatName(table, turn)))
            if (!table.passing) MyWord(state, pack, me)
            Spacer(Modifier.height(8.dp))
            WordGrid(pack, Modifier.weight(1f), marked = state.word)
        }
        PenyusupPhase.TALK -> {
            Heading(stringResource(R.string.penyusup_who))
            Note(stringResource(R.string.penyusup_talk, seatName(table, state.starter)))
            Spacer(Modifier.height(8.dp))
            WordGrid(pack, Modifier.weight(1f))
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(
                    stringResource(R.string.penyusup_accuse_nobody),
                    { onAct(PenyusupMove(accuse = PenyusupState.ABSTAIN)) },
                    Modifier.weight(1f), tint = Theme.muted,
                )
                PrimaryButton(
                    if (picked == null) stringResource(R.string.penyusup_tap_player) else stringResource(R.string.penyusup_accuse, seatName(table, picked)),
                    { picked?.let { onAct(PenyusupMove(accuse = it)) } },
                    Modifier.weight(1f), enabled = picked != null,
                )
            }
        }
        PenyusupPhase.VOTE, PenyusupPhase.REVOTE -> {
            Heading(stringResource(if (state.phase == PenyusupPhase.REVOTE) R.string.penyusup_tie else R.string.penyusup_who))
            if (!table.passing) {
                MyWord(state, pack, me)
            } else if (me >= 0) {
                Note(stringResource(R.string.pass_talk_first))
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Face(table, me, 28)
                    Text(stringResource(R.string.pass_turn_vote, table.name(me)), style = Theme.font(17, FontWeight.Black, Theme.ink), maxLines = 1)
                }
            }
            Spacer(Modifier.height(8.dp))
            if (table.canClaim) QuickTalk(table, asking, onAsk)
            Spacer(Modifier.weight(1f))
            val voted = (0 until state.players).count { state.hasVoted(it) }
            Note(stringResource(R.string.penyusup_voted_count, voted, state.players))
            Spacer(Modifier.height(6.dp))
            if (!passing && !state.hasVoted(me)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton(
                        stringResource(R.string.penyusup_abstain),
                        { onAct(PenyusupMove(vote = PenyusupState.ABSTAIN)) },
                        Modifier.weight(0.55f), tint = Theme.muted,
                    )
                    PrimaryButton(
                        if (picked == null) stringResource(R.string.penyusup_tap_player) else stringResource(R.string.penyusup_choose, seatName(table, picked)),
                        { picked?.let { onAct(PenyusupMove(vote = it)) } },
                        Modifier.weight(1f), enabled = picked != null,
                    )
                }
            }
        }
        PenyusupPhase.GUESS -> {
            Heading(stringResource(R.string.penyusup_caught))
            if (state.spoken || state.impostor == me) {
                var word by remember(state.round) { mutableStateOf<Int?>(null) }
                Note(
                    if (table.passing) stringResource(R.string.penyusup_their_guess, seatName(table, state.impostor))
                    else stringResource(R.string.penyusup_guess_tip),
                )
                Spacer(Modifier.height(8.dp))
                WordGrid(pack, Modifier.weight(1f), chosen = word) { word = it }
                Spacer(Modifier.height(8.dp))
                val pick = word
                PrimaryButton(
                    if (pick == null) stringResource(R.string.penyusup_guess) else stringResource(R.string.penyusup_guess_word, text(pack.words[pick])),
                    { pick?.let { onAct(PenyusupMove(guess = it)) } },
                    Modifier.fillMaxWidth(), enabled = pick != null,
                )
            } else {
                Note(stringResource(R.string.penyusup_their_guess, seatName(table, state.impostor)))
                if (!table.passing) MyWord(state, pack, me)
                Spacer(Modifier.height(8.dp))
                WordGrid(pack, Modifier.weight(1f), marked = state.word)
            }
        }
        else -> {
            RoundSummary(table, state, pack, Modifier.weight(1f))
            if (state.phase == PenyusupPhase.RESULT) {
                Spacer(Modifier.height(6.dp))
                when {
                    passing -> PrimaryButton(stringResource(R.string.penyusup_next_round), { table.advance() }, Modifier.fillMaxWidth())
                    !state.isReady(me) ->
                        PrimaryButton(stringResource(R.string.penyusup_next_round), { onAct(PenyusupMove(done = true)) }, Modifier.fillMaxWidth())
                    else -> Note(stringResource(R.string.penyusup_waiting, ready, state.players))
                }
            }
        }
    }
}

@Composable
private fun Heading(text: String) = Text(text, style = Theme.font(17, FontWeight.Black, Theme.ink), maxLines = 2)

@Composable
private fun Note(text: String) = Text(text, style = Theme.font(13, FontWeight.Bold, Theme.muted), maxLines = 4)

/** "Word: Bakso", or that this player is the impostor. */
@Composable
private fun MyWord(state: PenyusupState, pack: PenyusupPack, me: Int) {
    if (me < 0) return
    val word = pack.words.getOrNull(state.word)
    Text(
        if (word != null) stringResource(R.string.penyusup_word_is, text(word)) else stringResource(R.string.penyusup_you_impostor),
        style = Theme.font(14, FontWeight.Black, if (word != null) wordInk else Theme.accent),
        maxLines = 1,
    )
}

/** What [seat] learns at the start of a round, from that seat's own view. */
@Composable
private fun WordCard(view: PenyusupState, pack: PenyusupPack, seat: Int) {
    val impostor = view.impostor == seat
    val word = pack.words.getOrNull(view.word)
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (impostor || word == null) {
            Text(
                stringResource(R.string.penyusup_you_impostor), textAlign = TextAlign.Center,
                style = Theme.font(24, FontWeight.Black, Theme.accent),
            )
        } else {
            Text(stringResource(R.string.penyusup_secret_word), style = Theme.font(14, FontWeight.Bold, Theme.muted))
            Text(text(word), textAlign = TextAlign.Center, style = Theme.font(28, FontWeight.Black, wordInk))
        }
        Text(
            stringResource(if (impostor) R.string.penyusup_impostor_tip else R.string.penyusup_look_tip),
            style = Theme.font(14, FontWeight.Bold, Theme.muted), textAlign = TextAlign.Center,
        )
    }
}

/** The 12 words of the category. [marked] is the secret one, [chosen] the one being guessed. */
@Composable
private fun WordGrid(
    pack: PenyusupPack,
    modifier: Modifier,
    marked: Int = PenyusupState.HIDDEN,
    chosen: Int? = null,
    onPick: ((Int) -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        pack.words.indices.chunked(3).forEach { row ->
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                row.forEach { i ->
                    val on = i == marked || i == chosen
                    val shape = RoundedCornerShape(10.dp)
                    Box(
                        Modifier.weight(1f).fillMaxHeight().clip(shape)
                            .background(if (i == marked) WordFill else if (on) Theme.accent else Theme.chip)
                            .then(
                                if (onPick != null) Modifier.clickable(role = Role.Button) {
                                    Sounds.play(Sounds.Effect.Tap)
                                    onPick(i)
                                } else Modifier,
                            )
                            .padding(horizontal = 3.dp),
                        contentAlignment = Alignment.Center,
                    ) { ChipText(text(pack.words[i]), if (on) Color.White else Theme.ink) }
                }
            }
        }
    }
}

@Composable
private fun ChipText(text: String, ink: Color) {
    val style = Theme.font(12, FontWeight.Bold, ink)
    Text(
        text, style = style.copy(lineHeight = Theme.font(13, FontWeight.Bold, ink).fontSize),
        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickTalk(table: PenyusupTable, asking: String?, onAsk: (String?) -> Unit) {
    Text(
        stringResource(if (asking == null) R.string.penyusup_quick_talk else R.string.penyusup_about_who),
        style = Theme.font(13, FontWeight.Bold, if (asking == null) Theme.muted else Theme.accent),
    )
    Spacer(Modifier.height(5.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PenyusupClaims.ALL.forEach { item ->
            val on = asking == item.id
            val shape = RoundedCornerShape(10.dp)
            Box(
                Modifier.heightIn(min = 36.dp).clip(shape).background(if (on) Theme.accent else Theme.chip)
                    .clickable(role = Role.Button) {
                        Sounds.play(Sounds.Effect.Tap)
                        when {
                            on -> onAsk(null)
                            item.needsTarget -> onAsk(item.id)
                            else -> {
                                onAsk(null)
                                table.sendClaim(item.id, null)
                            }
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(
                        when (item.id) {
                            "suspect" -> R.string.penyusup_claim_suspect
                            "trust" -> R.string.penyusup_claim_trust
                            "odd_clue" -> R.string.penyusup_claim_odd_clue
                            "too_vague" -> R.string.penyusup_claim_too_vague
                            else -> R.string.penyusup_claim_know_word
                        },
                    ),
                    style = Theme.font(12, FontWeight.Bold, if (on) Color.White else Theme.ink), maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun claimText(claim: ClaimEvent, table: PenyusupTable): String {
    val target = claim.target?.let { seatName(table, it) } ?: return stringResource(R.string.penyusup_claim_know_word)
    return stringResource(
        when (claim.id) {
            "suspect" -> R.string.penyusup_say_suspect
            "trust" -> R.string.penyusup_say_trust
            "odd_clue" -> R.string.penyusup_say_odd_clue
            else -> R.string.penyusup_say_too_vague
        },
        target,
    )
}

@Composable
private fun RoundSummary(table: PenyusupTable, state: PenyusupState, pack: PenyusupPack, modifier: Modifier) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Heading(stringResource(if (state.caught == true) R.string.penyusup_caught else R.string.penyusup_escaped))
        Text(
            stringResource(R.string.penyusup_was, seatName(table, state.impostor)),
            style = Theme.font(14, FontWeight.Bold, Theme.accent), maxLines = 1,
        )
        pack.words.getOrNull(state.word)?.let {
            Text(stringResource(R.string.penyusup_word_is, text(it)), style = Theme.font(14, FontWeight.Bold, wordInk), maxLines = 1)
        }
        if (state.caught == true) {
            val guess = pack.words.getOrNull(state.guess ?: PenyusupState.ABSTAIN)
            Note(
                when {
                    guess == null -> stringResource(R.string.penyusup_guess_none)
                    state.guess == state.word -> stringResource(R.string.penyusup_guess_right, text(guess))
                    else -> stringResource(R.string.penyusup_guess_wrong, text(guess))
                },
            )
        }
        Spacer(Modifier.height(4.dp))
        Scores(table, state, showGain = true)
    }
}

/** Every player's points, best first, two a row. */
@Composable
private fun Scores(table: PenyusupTable, state: PenyusupState, showGain: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        state.scores.indices.sortedByDescending { state.scores[it] }.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { seat ->
                    Row(
                        Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(Theme.chip).padding(horizontal = 6.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Face(table, seat, 18)
                        Text(
                            seatName(table, seat), style = Theme.font(12, FontWeight.Bold, Theme.ink),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                        val gain = state.gained.getOrElse(seat) { 0 }
                        if (showGain && gain > 0) Text("+$gain", style = Theme.font(12, FontWeight.Black, wordInk))
                        Text("${state.scores[seat]}", style = Theme.font(14, FontWeight.Black, Theme.ink))
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

// My clue turn: words and chips take the whole board

@Composable
private fun ClueBoard(
    table: PenyusupTable,
    state: PenyusupState,
    pack: PenyusupPack,
    tall: Boolean,
    modifier: Modifier,
    onGive: (Int) -> Unit,
) {
    var chosen by remember(state.round, state.clues.size) { mutableStateOf<Int?>(null) }
    val words = @Composable { m: Modifier ->
        Column(m.clay(RoundedCornerShape(18.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text(pack.title), style = Theme.font(14, FontWeight.Black, Theme.ink), modifier = Modifier.weight(1f), maxLines = 1)
                if (table.passing) PeekWord(table, state, pack) else MyWord(state, pack, table.mySeat)
            }
            WordGrid(pack, Modifier.weight(1f), marked = state.word)
        }
    }
    val chips = @Composable { m: Modifier ->
        Column(m, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            pack.clues.indices.chunked(4).forEach { row ->
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { i ->
                        val by = state.clues.firstOrNull { it.clue == i }?.seat
                        ClueChip(text(pack.clues[i].text), chosen == i, by, Modifier.weight(1f).fillMaxHeight()) { chosen = i }
                    }
                }
            }
            val pick = chosen
            PrimaryButton(
                if (pick == null) stringResource(R.string.penyusup_your_clue) else stringResource(R.string.penyusup_give_clue, text(pack.clues[pick].text)),
                { pick?.let(onGive) }, Modifier.fillMaxWidth(), enabled = pick != null,
            )
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SeatStrip(table, state, pack, if (!tall) 8 else if (state.players <= 4) 2 else if (state.players <= 6) 3 else 4)
        if (tall) {
            words(Modifier.fillMaxWidth().weight(1f))
            chips(Modifier.fillMaxWidth().weight(1.15f))
        } else {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                words(Modifier.weight(0.42f).fillMaxHeight())
                chips(Modifier.weight(0.58f).fillMaxHeight())
            }
        }
    }
}

/** The word stays off the open clue board; the player whose turn it is holds this to read it again. */
@Composable
private fun PeekWord(table: PenyusupTable, state: PenyusupState, pack: PenyusupPack) {
    val seat = table.mySeat
    if (seat < 0) return
    var holding by remember(state.round, seat, state.clues.size) { mutableStateOf(false) }
    val hold = stringResource(R.string.pass_my_word)
    Box(
        Modifier.height(36.dp).clip(RoundedCornerShape(10.dp)).background(Theme.chip)
            .pointerInput(state.round, seat, state.clues.size) {
                detectTapGestures(onPress = {
                    holding = true
                    tryAwaitRelease()
                    holding = false
                })
            }
            .semantics { onClick(hold) { holding = !holding; true } }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (holding) MyWord(table.peek(seat), pack, seat)
        else Text(hold, style = Theme.font(13, FontWeight.Black, Theme.accent), maxLines = 1)
    }
}

@Composable
private fun ClueChip(text: String, on: Boolean, usedBy: Int?, modifier: Modifier, onTap: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    if (usedBy != null) {
        // Used: flat and faded, with the number of the seat that gave it.
        Box(modifier.border(1.dp, Theme.border, shape).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
            ChipText(text, Theme.muted)
            SeatNumber(usedBy, 15, Modifier.align(Alignment.TopEnd).offset(y = 2.dp))
        }
        return
    }
    Box(
        modifier.clay(shape, if (on) Theme.accent else Theme.surface, Clay.Tile)
            .clickable(role = Role.Button) { Sounds.play(Sounds.Effect.Tap); onTap() }
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) { ChipText(text, if (on) Color.White else Theme.ink) }
}

/** Everyone and the clues they gave, [perRow] to a row. */
@Composable
private fun SeatStrip(table: PenyusupTable, state: PenyusupState, pack: PenyusupPack, perRow: Int) {
    val turn = rules.actingSeats(state).firstOrNull()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        (0 until state.players).chunked(perRow).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { seat ->
                    Row(
                        Modifier.weight(1f).height(if (perRow == 8) 46.dp else 50.dp)
                            .clay(RoundedCornerShape(12.dp), size = Clay.Tile, border = if (seat == turn) BorderStroke(2.dp, partySeatColor(seat)) else null)
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        // The number that marks this seat's used chips.
                        SeatNumber(seat, 20)
                        Column(Modifier.weight(1f)) {
                            Text(seatName(table, seat), style = Theme.font(11, FontWeight.Black, Theme.ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val clues = state.cluesOf(seat).map { text(pack.clues[it].text) }
                            Text(
                                if (clues.isEmpty()) (if (seat == turn) stringResource(R.string.penyusup_picking) else "–") else clues.joinToString(" · "),
                                style = Theme.font(10, FontWeight.Bold, Theme.muted).copy(lineHeight = Theme.font(11, FontWeight.Bold, Theme.muted).fontSize),
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                repeat(if (state.players > perRow) perRow - row.size else 0) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

// One phone passed around: each player peeks alone

@Composable
private fun PeekCard(table: PenyusupTable, state: PenyusupState, pack: PenyusupPack, modifier: Modifier) {
    val left = table.lookers()
    val seat = left.firstOrNull() ?: return
    var holding by remember(state.round, seat) { mutableStateOf(false) }
    var seen by remember(state.round, seat) { mutableStateOf(false) }
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 460.dp).fillMaxWidth().clay(RoundedCornerShape(20.dp)).padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Face(table, seat, 28)
                Text(stringResource(R.string.penyusup_give_phone, table.name(seat)), style = Theme.font(20, FontWeight.Black, Theme.ink), maxLines = 2)
            }
            Box(Modifier.fillMaxWidth().height(118.dp), contentAlignment = Alignment.Center) {
                // Read on demand: the word is on screen only while the finger is down.
                if (holding) WordCard(table.peek(seat), pack, seat)
                else Text(stringResource(R.string.penyusup_no_peek), style = Theme.font(15, FontWeight.Bold, Theme.muted))
            }
            val hold = stringResource(R.string.penyusup_hold)
            Box(
                Modifier.fillMaxWidth().height(52.dp)
                    .clay(RoundedCornerShape(14.dp), if (holding) Theme.chip else Theme.surface, Clay.Control)
                    .pointerInput(state.round, seat) {
                        detectTapGestures(onPress = {
                            Sounds.play(Sounds.Effect.Card)
                            holding = true
                            tryAwaitRelease()
                            holding = false
                            seen = true
                        })
                    }
                    // A screen reader can't hold, so its tap toggles.
                    .semantics { onClick(hold) { holding = !holding; seen = true; true } },
                contentAlignment = Alignment.Center,
            ) { Text(hold, style = Theme.font(16, FontWeight.Black, Theme.accent)) }
            val last = state.spoken && left.size == 1
            PrimaryButton(
                stringResource(if (last) R.string.penyusup_start_talk else R.string.penyusup_pass_on),
                { table.playLocal(seat, PenyusupMove(done = true)) },
                Modifier.fillMaxWidth(), enabled = seen && !holding,
            )
        }
    }
}

@Composable
private fun ResultOverlay(table: PenyusupTable, state: PenyusupState, onExit: () -> Unit, onRestart: () -> Unit) {
    val leaders = state.leaders()
    val me = table.mySeat.takeIf { it >= 0 && !table.passing }
    val won = me != null && me in leaders
    val title = when {
        leaders.size > 1 && won -> stringResource(R.string.penyusup_shared_win)
        leaders.size > 1 -> stringResource(R.string.penyusup_shared_names, leaders.joinToString(", ") { table.name(it) })
        won -> stringResource(R.string.finale_you_win)
        else -> stringResource(R.string.finale_wins, table.name(leaders.first()))
    }
    val points = me?.let { state.scores[it] }
    val place = points?.let { p -> 1 + state.scores.count { it > p } }
    val note = rememberGameNote("penyusup", me, place, points?.takeIf { it > 0 }, won, state)
    ResultPanel(
        title = title, won = won,
        detail = points?.let { stringResource(R.string.penyusup_result_detail, it) },
        note = note, gameId = "penyusup", mySeat = me,
        online = table.canEmote, grantKey = state,
        places = Ranked.placesForTeam(state.players, leaders),
        content = { Scores(table, state, showGain = false) },
        buttons = {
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
        },
    )
}

@Composable
private fun RulesSheet(onDismiss: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).closeOnTap(onDismiss).padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth().clay(RoundedCornerShape(20.dp)).keepTaps().padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.penyusup_rules_title), style = Theme.font(20, FontWeight.Black, Theme.ink))
            listOf(
                R.string.penyusup_rule_word,
                R.string.penyusup_rule_clue,
                R.string.penyusup_rule_vote,
                R.string.penyusup_rule_guess,
                R.string.penyusup_rule_score,
            ).forEach { Text(stringResource(it), style = Theme.font(14, FontWeight.Bold, Theme.muted)) }
            PrimaryButton(stringResource(R.string.congklak_rules_close), onDismiss, Modifier.fillMaxWidth())
        }
    }
}
