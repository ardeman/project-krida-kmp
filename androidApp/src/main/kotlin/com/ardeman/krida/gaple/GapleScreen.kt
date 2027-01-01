package com.ardeman.krida.gaple

import com.ardeman.krida.account.AvatarBadge
import com.ardeman.krida.account.BotFace
import com.ardeman.krida.account.avatarOf
import com.ardeman.krida.account.frameOf
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ardeman.krida.R
import com.ardeman.krida.ads.Ads
import com.ardeman.krida.congklak.VoxelPreview
import com.ardeman.krida.core.games.GapleGame
import com.ardeman.krida.core.games.GaplePlaced
import com.ardeman.krida.core.games.GapleState
import com.ardeman.krida.core.games.GapleTile
import com.ardeman.krida.core.protocol.Krida
import com.ardeman.krida.ui.CircleIconButton
import com.ardeman.krida.ui.clay
import com.ardeman.krida.ui.CountdownNotice
import com.ardeman.krida.ui.CountdownRing
import com.ardeman.krida.ui.TurnTimer
import com.ardeman.krida.ui.BoardPoints
import com.ardeman.krida.ui.EmoteHud
import com.ardeman.krida.ui.HostLeaveConfirm
import com.ardeman.krida.ui.LoadingScreen
import com.ardeman.krida.ui.LocalStageTurned
import com.ardeman.krida.ui.PrimaryButton
import com.ardeman.krida.ui.SecondaryButton
import com.ardeman.krida.ui.SoundToggles
import com.ardeman.krida.ui.Sounds
import com.ardeman.krida.ui.PassCover
import com.ardeman.krida.ui.LinkDots
import com.ardeman.krida.ui.PlayerSeat
import com.ardeman.krida.core.games.ResultFeel
import com.ardeman.krida.ui.ResultPanel
import com.ardeman.krida.ui.closeOnTap
import com.ardeman.krida.ui.keepTaps
import com.ardeman.krida.ui.rememberGameNote
import com.ardeman.krida.ui.Theme
import com.ardeman.krida.ui.gameInsets
import com.ardeman.krida.ui.GameMusic
import com.ardeman.krida.ui.FinaleEntry
import com.ardeman.krida.ui.WinFinaleGate
import com.ardeman.krida.ui.finalePush
import com.ardeman.krida.ui.rememberFinaleClock
import com.ardeman.krida.ui.rememberGameLifetime
import com.ardeman.krida.ulartangga.pawnColor
import kotlin.math.hypot
import kotlin.random.Random
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val BOT_PAUSE_MS = 1_200L
private const val SETTLE_MS = 250L
/** How long "Pas!" and the round-end lines run, so the next line waits for them. */
private const val PASS_LINE_MS = 900L
private const val ROUND_LINE_MS = 3_700L
private const val ROOM = "room"
/** HUD that may cover the wooden rim; must not shrink the camera free box. */
private val OVERLAY_HUD = setOf(ROOM, "rollTimer")

@Composable
fun GapleScreen(table: GapleTable, onExit: () -> Unit) {
    var mounted by remember { mutableStateOf(false) }
    var rendered by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        withFrameNanos {}
        withFrameNanos {}
        mounted = true
    }
    LaunchedEffect(mounted, rendered) {
        if (!mounted) return@LaunchedEffect
        delay(if (rendered) 120L else 4000L)
        loading = false
    }
    Box(Modifier.fillMaxSize()) {
        if (mounted) Board(table, onExit, onFirstFrame = { rendered = true }, loading = { loading })
        AnimatedVisibility(loading, enter = EnterTransition.None, exit = fadeOut(tween(250))) { LoadingScreen() }
    }
}

/** The menu card: an upright [6|6] with two tiles laid against it, as the mockup shows. */
@Composable
fun GaplePreview(modifier: Modifier = Modifier, onReady: () -> Unit = {}) =
    VoxelPreview("gaple", null, modifier, onReady) { view ->
        GapleRenderer(view).apply {
            val line = listOf(GaplePlaced(4, 6), GaplePlaced(6, 6), GaplePlaced(6, 3))
            applyState(
                GapleState(
                    players = 2,
                    hands = listOf(emptyList(), emptyList()),
                    handCounts = listOf(0, 5),
                    line = line,
                    origin = 1,
                    scores = listOf(0, 0),
                    passedOn = listOf(emptyList(), emptyList()),
                ),
                viewer = 0,
                animate = false,
            )
            // Zoomed in on the three tiles, with a little felt around them.
            focus = listOf(floatArrayOf(-3.4f, 0f, -2f), floatArrayOf(3.4f, 0f, 2f))
        }
    }

@Composable
private fun Board(table: GapleTable, onExit: () -> Unit, onFirstFrame: () -> Unit, loading: () -> Boolean) {
    var state by remember { mutableStateOf(table.latest) }
    var animating by remember { mutableStateOf(false) }
    var showRules by remember { mutableStateOf(false) }
    var renderer by remember { mutableStateOf<GapleRenderer?>(null) }
    /** A tile that fits both open ends, waiting for the player to tap one. */
    var picking by remember { mutableStateOf<GapleTile?>(null) }
    val queue = remember { ArrayDeque<GapleUpdate>() }
    val me = table.mySeat
    GameMusic(Sounds.Music.Gaple)
    val lifetime = rememberGameLifetime(table) {
        table.onUpdate = null
        queue.clear()
        renderer?.highlightEnds(emptyList())
        table.leave()
        Sounds.stopGameAudio()
    }
    val scope = lifetime.scope
    val voice = remember { arrayOfNulls<Job>(1) }

    /** Speaks [lines] in order, each followed by its pause, beside the board animation. */
    fun speak(lines: List<Pair<Sounds.Line, Long>>) {
        if (lines.isEmpty()) return
        voice[0]?.cancel()
        voice[0] = scope.launch {
            for ((line, pause) in lines) {
                Sounds.say(line)
                delay(pause)
            }
        }
    }

    fun idle() {
        scope.launch {
            while (loading()) delay(100)
            delay(BOT_PAUSE_MS)
            if (!animating && queue.isEmpty()) table.stepBot()
        }
    }

    fun drain() {
        if (animating) return
        val next = queue.removeFirstOrNull() ?: run { idle(); return }
        animating = true
        scope.launch {
            try {
                val r = renderer
                // Read the seat now: passing the phone moves it.
                val me = table.mySeat
                if (r != null) {
                    r.applyState(next.state, me, animate = next.fresh)
                    if (next.fresh) {
                        Sounds.play(Sounds.Effect.Domino)
                        delay((GapleRenderer.FLIGHT_SECONDS * 1000).toLong() + SETTLE_MS)
                    }
                }
                val before = state
                if (next.state.round > before.round) Sounds.play(Sounds.Effect.Shuffle)
                state = next.state
                val lines = mutableListOf<Pair<Sounds.Line, Long>>()
                // Seats that couldn't play after this move passed: "Pas!".
                if (next.fresh && next.state.lastPasses.isNotEmpty()) lines += Sounds.Line.Pass to PASS_LINE_MS
                if (next.state.roundOver && !before.roundOver) {
                    val end = if (next.state.roundEnd == "gaple") Sounds.Line.GapleBlock else Sounds.Line.Domino
                    lines += end to ROUND_LINE_MS
                }
                if (next.state.finished && !before.finished) {
                    // People sharing the phone: the win is somebody's here.
                    val mine = table.passing || next.state.team(me) == next.state.winner?.let(next.state::team)
                    Sounds.play(if (mine) Sounds.Effect.Win else Sounds.Effect.Lose)
                    lines += (if (mine) Sounds.Line.Win else Sounds.Line.Lose) to 0L
                } else if (!next.state.roundOver && next.state.turn == me && before.turn != me) {
                    lines += Sounds.Line.YourTurn to 0L
                }
                speak(lines)
            } finally {
                animating = false
                drain()
            }
        }
    }

    DisposableEffect(table) {
        table.onUpdate = { update ->
            queue.addLast(update)
            drain()
        }
        onDispose { table.onUpdate = null }
    }
    LaunchedEffect(renderer) {
        val r = renderer ?: return@LaunchedEffect
        r.applyState(state, me, animate = false)
        drain()
    }

    val settled = !animating && queue.isEmpty()
    // Passing the phone: when another person on it has to play, a cover hides the board until
    // they take it. Computers' turns keep the last holder's view.
    var cover by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(settled, state, me) {
        if (!table.passing) return@LaunchedEffect
        if (state.roundOver || state.finished) {
            cover = null
        } else if (settled) {
            cover = state.turn.takeIf { it != me && it !in table.botSeats }
        }
    }
    val myTurn = settled && cover == null && !state.roundOver && !state.finished && state.turn == me
    val playable = if (myTurn) GapleGame.playable(state, me) else emptyList()
    LaunchedEffect(myTurn) { if (!myTurn) picking = null }
    // Only the ends this tile can join light up while picking.
    LaunchedEffect(picking, renderer, state.line.size, state.leftEnd, state.rightEnd) {
        val r = renderer ?: return@LaunchedEffect
        r.highlightEnds(picking?.let { GapleGame.endsFor(state, it) }.orEmpty())
    }
    LaunchedEffect(playable, picking, renderer, state) {
        renderer?.highlightHand(playable, picking)
    }

    // Once your timer runs out, the phone plays your turns after a short pause
    // (Krida.AUTO_PLAY_MS) instead of a countdown, until you tap a tile yourself or
    // the autopilot button in the timer slot.
    var auto by remember { mutableStateOf(false) }
    // Bumped when leaving autopilot so the turn timer restarts a normal countdown.
    var autoResume by remember { mutableIntStateOf(0) }

    // The hand's pointerInput job keeps the composition that started it. A tap during
    // your turn was still calling that old play(), which saw myTurn false and dropped
    // the tile. Read the live turn, hand and board instead.
    val myTurnNow = rememberUpdatedState(myTurn)
    val playableNow = rememberUpdatedState(playable)
    val autoNow = rememberUpdatedState(auto)
    val pickingNow = rememberUpdatedState(picking)
    val stateNow = rememberUpdatedState(state)

    fun resumeManual() {
        if (!autoNow.value) return
        auto = false
        autoResume += 1
    }

    fun play(tile: GapleTile) {
        val current = stateNow.value
        val legal = myTurnNow.value && tile in playableNow.value
        // Autopilot ignores the hand until the phone's own turn. A tap on your tile leaves
        // it immediately, including while someone else is playing, so the next turn is yours.
        if (autoNow.value && !legal) {
            resumeManual()
            Sounds.play(Sounds.Effect.Tap)
            return
        }
        if (!legal) return
        auto = false
        // Opening tile, or a tile that fits only one end: play straight away.
        if (current.line.isEmpty()) {
            picking = null
            table.play(tile, null)
            return
        }
        // Fits one end, or both ends show the same number: no choice to make.
        GapleGame.autoEnd(current, tile)?.let { end ->
            picking = null
            Sounds.play(Sounds.Effect.Tap)
            table.play(tile, end)
            return
        }
        // Fits two different ends: pick / unpick, then tap the lit ring.
        val next = if (pickingNow.value == tile) null else tile
        picking = next
        if (next != null) Sounds.play(Sounds.Effect.Tap)
    }

    fun playEnd(end: Int) {
        val tile = pickingNow.value ?: return
        if (end !in GapleGame.endsFor(stateNow.value, tile)) return
        picking = null
        table.play(tile, end)
    }

    // Turn timer: at 0 the phone plays what the easy computer would (GapleGame.timeoutMove).
    val turnTotal = (Krida.PLAY_TURN_MS / 1000L).toInt()
    var turnSeconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(myTurn, state.turn, state.line.size, state.round, autoResume) {
        if (!myTurn) {
            turnSeconds = 0
            return@LaunchedEffect
        }
        if (auto) {
            turnSeconds = 0
            delay(Krida.AUTO_PLAY_MS)
        } else {
            turnSeconds = turnTotal
            while (turnSeconds > 0) {
                delay(1000L)
                if (!myTurnNow.value) return@LaunchedEffect
                turnSeconds -= 1
            }
            auto = true
        }
        if (!myTurnNow.value || !auto) return@LaunchedEffect
        picking = null
        GapleGame.timeoutMove(state, me, Random.Default)?.let { table.play(it.tile!!, it.end) }
    }

    // Round end: the host deals on by itself after the same countdown. Against computers an
    // interstitial may run first; [dealing] keeps the button and the
    // countdown from dealing (or showing an ad) twice.
    val roundCard = settled && state.roundOver && !state.finished
    val activity = LocalActivity.current
    var dealing by remember(state.round) { mutableStateOf(false) }
    fun deal() {
        if (dealing || !table.isHost) return
        dealing = true
        val a = activity
        if (table.isLocal && a != null) Ads.afterGame(a) { table.nextRound() } else table.nextRound()
    }
    var roundSeconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(roundCard, state.round) {
        if (!roundCard) {
            roundSeconds = 0
            return@LaunchedEffect
        }
        roundSeconds = turnTotal
        while (roundSeconds > 0) {
            delay(1000L)
            roundSeconds -= 1
        }
        deal()
    }

    fun leave() {
        lifetime.stop()
        onExit()
    }

    /** Back / Menu: stop the board (and its audio) first, then interstitial, then navigate. */
    fun exit() {
        lifetime.stop()
        activity?.let { Ads.afterGame(it, onExit) } ?: onExit()
    }
    var confirmingLeave by remember { mutableStateOf(false) }
    fun requestExit() {
        if (table.isHost && table.canEmote) confirmingLeave = true else exit()
    }
    BackHandler(onBack = {
        if (confirmingLeave) confirmingLeave = false else requestExit()
    })
    val turned = LocalStageTurned.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, renderer) {
        val r = renderer
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) r?.resume()
            if (e == Lifecycle.Event.ON_PAUSE) r?.pause()
            if (e == Lifecycle.Event.ON_STOP) Sounds.stopGameAudio()
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    var viewOrigin by remember { mutableStateOf(floatArrayOf(0f, 0f)) }
    // Layout listener updates this in place so a tap reads the latest origin, not a stale copy.
    val liveOrigin = remember { floatArrayOf(0f, 0f) }

    val finale = rememberFinaleClock()
    Box(Modifier.fillMaxSize().background(Theme.backdropBrush).finalePush(finale)) {
        key(turned) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    TextureView(ctx).also { view ->
                        view.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                            val loc = IntArray(2)
                            v.getLocationInWindow(loc)
                            liveOrigin[0] = loc[0].toFloat()
                            liveOrigin[1] = loc[1].toFloat()
                            viewOrigin = floatArrayOf(liveOrigin[0], liveOrigin[1])
                        }
                        renderer = GapleRenderer(view).apply {
                            this.onFirstFrame = onFirstFrame
                            resume()
                        }
                        view.tag = renderer
                    }
                },
                onRelease = { view ->
                    val own = view.tag as? GapleRenderer
                    own?.destroy()
                    if (renderer === own) renderer = null
                },
            )
        }

        // The table fills the strip between the side columns. Your hand is voxels on the rim.
        val hud = remember { mutableStateMapOf<String, FloatArray>() }
        fun Modifier.hud(key: String) = onGloballyPositioned {
            val p = it.positionInWindow()
            hud[key] = floatArrayOf(
                p.x - viewOrigin[0], p.y - viewOrigin[1],
                p.x - viewOrigin[0] + it.size.width, p.y - viewOrigin[1] + it.size.height,
            )
        }
        val margin = with(LocalDensity.current) { 4.dp.toPx() }
        LaunchedEffect(renderer) {
            val r = renderer ?: return@LaunchedEffect
            snapshotFlow { hud.toMap() }.collect { boxes ->
                val room = boxes[ROOM] ?: return@collect
                val obstacles = boxes.filterKeys { it !in OVERLAY_HUD }.toSortedMap().values.map {
                    floatArrayOf(it[0] - margin, it[1] - margin, it[2] + margin, it[3] + margin)
                }
                r.fitBoard(room, obstacles)
            }
        }

        val youLabel = stringResource(R.string.bot_you)
        fun seatOn(seat: Int) = seat == state.turn && !state.roundOver && !state.finished

        val reach = with(LocalDensity.current) { 110.dp.toPx() }
        val leftLabel = stringResource(R.string.gaple_end_left)
        val rightLabel = stringResource(R.string.gaple_end_right)
        val sidePad = 24.dp
        val leftW = 128.dp
        val rightW = 136.dp

        // Side chrome only (aligned columns). Drawn under the tap layer; empty centre does not
        // block because the tap layer's padding keeps side hits for these columns.
        Box(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(gameInsets)
                .padding(horizontal = sidePad, vertical = 14.dp)
                .hud(ROOM),
        ) {
            Column(
                Modifier.width(leftW).fillMaxHeight().align(Alignment.CenterStart).hud("left"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircleIconButton(R.drawable.ic_chevron_left, stringResource(R.string.congklak_back_to_menu), ::requestExit)
                Text(stringResource(R.string.gaple_title), style = Theme.font(18, FontWeight.Black, Theme.ink))
                if (state.options.match) Text(
                    stringResource(R.string.gaple_round_to, state.round),
                    style = Theme.font(12, FontWeight.Bold, Theme.muted),
                )
                if (drawing(state)) Text(
                    stringResource(R.string.gaple_pile, GapleGame.asideCount(state)),
                    style = Theme.font(12, FontWeight.Bold, Theme.muted),
                )
                EventPills(table, state, myTurn, picking != null, Modifier.fillMaxWidth())
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (0 until state.players).toList().chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { seat ->
                                PlayerTile(table, state, seat, on = seatOn(seat), Modifier.weight(1f))
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            Column(
                Modifier.width(rightW).fillMaxHeight().align(Alignment.CenterEnd).hud("right"),
                horizontalAlignment = Alignment.End,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SoundToggles()
                    CircleIconButton(R.drawable.ic_help, stringResource(R.string.congklak_rules_title), { showRules = true })
                }
                if (table.canEmote) Spacer(Modifier.height(8.dp))
                EmoteHud(
                    canEmote = table.canEmote,
                    emotes = table.emotes,
                    playerName = { seat -> if (seat == table.you) youLabel else table.name(seat) },
                    onSend = table::sendEmote,
                )
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.hud("rollTimer"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Only while it's your seat, even when the phone plays for you.
                    if (seatOn(me)) {
                        Text(stringResource(R.string.gaple_your_turn), style = Theme.font(13, FontWeight.Bold, Theme.ink))
                    }
                    TurnTimer(
                        if (myTurn) turnSeconds else 0, turnTotal,
                        auto = auto,
                        onResume = ::resumeManual,
                        size = 40.dp,
                    )
                }
            }
        }

        // On top of the board, inset past the side columns so chrome stays tappable. Full
        // height covers the near-rim hand (often below the old centre strip).
        var tapWindow by remember { mutableStateOf(floatArrayOf(0f, 0f)) }
        val tapWindowNow = rememberUpdatedState(tapWindow)
        Box(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(gameInsets)
                .padding(start = sidePad + leftW, end = sidePad + rightW)
                .onGloballyPositioned {
                    val p = it.positionInWindow()
                    tapWindow = floatArrayOf(p.x, p.y)
                }
                .semantics {
                    if (picking != null) {
                        customActions = listOf(
                            CustomAccessibilityAction(leftLabel) { playEnd(GapleGame.LEFT); true },
                            CustomAccessibilityAction(rightLabel) { playEnd(GapleGame.RIGHT); true },
                        )
                    }
                }
                .pointerInput(renderer) {
                    // A finger on a tablet slides a little; the default tap slop treats that as a drag.
                    val slop = 48.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                        val moved = up.position - down.position
                        if (moved.x * moved.x + moved.y * moved.y > slop * slop) return@awaitEachGesture
                        val r = renderer ?: return@awaitEachGesture
                        val win = tapWindowNow.value
                        val x = up.position.x + win[0] - liveOrigin[0]
                        val y = up.position.y + win[1] - liveOrigin[1]
                        if (pickingNow.value != null) {
                            val hit = (0..1).mapNotNull { end -> r.endOnScreen(end)?.let { end to it } }
                                .minByOrNull { (_, xy) -> hypot(xy[0] - x, xy[1] - y) }
                            if (hit != null && hypot(hit.second[0] - x, hit.second[1] - y) <= reach) {
                                playEnd(hit.first)
                                return@awaitEachGesture
                            }
                        }
                        r.handTileAt(x, y, reach)?.let(::play)?.let { return@awaitEachGesture }
                        if (table.canEmote) r.lineTileAt(x, y, reach)?.let(table::sendPoint)
                    }
                },
        )

        BoardPoints(
            points = table.points,
            players = table.players,
            nameOf = { seat -> table.name(seat) },
            colorOf = { seat -> pawnColor(table.colorOf(seat)) },
            at = { spot -> renderer?.lineTileOnScreen(spot)?.let { Offset(it[0], it[1]) } },
        )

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

        cover?.let { next ->
            PassCover(table.name(next), pawnColor(table.colorOf(next))) {
                if (lifetime.active) {
                    Sounds.play(Sounds.Effect.Tap)
                    auto = false
                    picking = null
                    table.handTo(next)
                    renderer?.applyState(state, next, animate = false)
                    cover = null
                }
            }
        }
        if (roundCard) RoundCard(
            table, state, roundSeconds, turnTotal,
            dealing = dealing,
            onExit = ::requestExit,
            onNext = ::deal,
        )
        if (settled && state.finished) {
            val winner = state.winner
            val me = table.you
            val entries = scoreRows(state)
                .sortedWith(compareByDescending<ScoreRow> { winner != null && winner in it.seats }.thenByDescending { it.total })
                .map { row ->
                    FinaleEntry(
                        row.seats.joinToString(" & ") { table.name(it) },
                        pawnColor(table.colorOf(row.seats.first())),
                        me >= 0 && me in row.seats,
                    )
                }
            val banner = when {
                winner == null || !state.partners -> null
                me >= 0 && state.team(winner) == state.team(me) -> stringResource(R.string.gaple_your_team_wins)
                else -> stringResource(R.string.gaple_team_wins, if (state.team(winner) == 0) "A" else "B")
            }
            WinFinaleGate(finale, if (winner == null) emptyList() else entries, banner) {
                ResultCard(
                    table, state,
                    onExit = ::requestExit,
                    onRestart = { activity?.let { Ads.afterGame(it, table::restart) } ?: table.restart() },
                )
            }
        }
        if (confirmingLeave) {
            HostLeaveConfirm(
                onCancel = { confirmingLeave = false },
                onConfirm = { confirmingLeave = false; exit() },
            )
        }
        if (showRules) GapleRulesSheet(state.partners, drawing(state), state.options.match) { showRules = false }
    }
}

/** The draw rule is on and this table has face-down tiles (2–3 seats). */
private fun drawing(state: GapleState) = state.options.draw && state.players < 4

/** "You", a player's name, or "Team A" with partners. */
@Composable
private fun seatName(table: GapleTable, seat: Int): String =
    if (seat == table.you) stringResource(R.string.bot_you) else table.name(seat)

@Composable
private fun teamName(team: Int) = stringResource(R.string.gaple_team, if (team == 0) "A" else "B")

/** Status pills in the left column: whose turn it is and the last thing that happened. */
@Composable
private fun EventPills(table: GapleTable, state: GapleState, myTurn: Boolean, picking: Boolean, modifier: Modifier) {
    val turn = when {
        state.roundOver || state.finished -> null
        picking -> stringResource(R.string.gaple_pick_end)
        // "Your turn" itself sits by the countdown ring.
        myTurn -> state.mustPlay?.let { stringResource(R.string.gaple_must_open, it.a, it.b) }
        // Your seat while the phone plays for you: the ring's label already says so.
        state.turn == table.mySeat -> null
        else -> stringResource(R.string.gaple_turn_of, table.name(state.turn))
    }
    val passes = state.lastDraws.withIndex().filter { it.value > 0 }
        .map { (seat, n) -> stringResource(R.string.gaple_drew, seatName(table, seat), n) } +
        state.lastPasses.map { stringResource(R.string.gaple_pass, seatName(table, it)) }
    val played = state.lastSeat?.let { seat ->
        state.lastTile?.let {
            if (seat == table.you) stringResource(R.string.gaple_you_play, it.left, it.right)
            else stringResource(R.string.gaple_plays, table.name(seat), it.left, it.right)
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        (listOfNotNull(played) + passes).takeLast(2).forEach { Pill(it, Theme.muted) }
        turn?.let { Pill(it, Theme.ink) }
    }
}

@Composable
private fun Pill(text: String, color: Color) {
    Text(
        text,
        style = Theme.font(12, FontWeight.Bold, color),
        // Long names wrap to a second line instead of being clipped.
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.background(Theme.surface.copy(alpha = 0.9f), RoundedCornerShape(14.dp))
            .border(1.dp, Theme.line, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** Seat tile for every seat count, two a row like ludo / ular tangga: avatar large, score in the corner. */
@Composable
private fun PlayerTile(table: GapleTable, state: GapleState, seat: Int, on: Boolean, modifier: Modifier = Modifier) {
    val score = state.scores.getOrElse(seat) { 0 }
    val tiles = state.handCounts.getOrElse(seat) { 0 }
    val team = if (state.partners) " · ${if (state.team(seat) == 0) "A" else "B"}" else ""
    PlayerSeat(
        name = seatName(table, seat),
        color = pawnColor(table.colorOf(seat)),
        avatar = table.players.avatarOf(seat),
        bot = seat in table.botSeats,
        live = on,
        mark = score.toString(),
        detail = stringResource(R.string.gaple_tiles_left, tiles) + team,
        linkBars = if (table.canEmote) table.linkBySeat[seat] ?: 0 else null,
        frameId = table.players.frameOf(seat),
        modifier = modifier,
    )
}

@Composable
private fun CardFrame(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth(0.72f)
                .clay(RoundedCornerShape(20.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { content() }
    }
}

/** Rows of the round table: per seat, or per team with partners. */
private class ScoreRow(val seats: List<Int>, val pips: Int, val points: Int, val total: Int)

private fun scoreRows(state: GapleState): List<ScoreRow> {
    val n = state.players
    val groups = if (state.partners) listOf(listOf(0, 2), listOf(1, 3)) else (0 until n).map { listOf(it) }
    return groups.map { g ->
        ScoreRow(
            seats = g,
            pips = g.sumOf { state.roundPips.getOrElse(it) { 0 } },
            points = state.roundPoints.getOrElse(g[0]) { 0 },
            total = state.scores.getOrElse(g[0]) { 0 },
        )
    }
}

@Composable
private fun ScoreTable(table: GapleTable, state: GapleState, rows: List<ScoreRow>) {
    @Composable
    fun Cell(text: String, w: Dp, bold: Boolean = false, color: Color = Theme.ink) =
        Text(text, style = Theme.font(13, if (bold) FontWeight.Black else FontWeight.Bold, color), textAlign = TextAlign.End, modifier = Modifier.width(w))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.weight(1f))
        Cell(stringResource(R.string.gaple_col_pips), 56.dp, color = Theme.muted)
        Cell(stringResource(R.string.gaple_col_points), 56.dp, color = Theme.muted)
        Cell(stringResource(R.string.gaple_col_total), 56.dp, color = Theme.muted)
    }
    rows.forEach { row ->
        val won = state.roundWinner?.let { it in row.seats } == true
        val shape = RoundedCornerShape(10.dp)
        Row(
            Modifier.fillMaxWidth().clip(shape)
                .background(if (won) Theme.gold.copy(alpha = 0.28f) else Color.Transparent)
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            row.seats.forEach { Box(Modifier.size(12.dp).clip(CircleShape).background(pawnColor(table.colorOf(it)))) }
            val name = if (state.partners) teamName(state.team(row.seats[0])) + " · " + row.seats.map { seatName(table, it) }.joinToString(" + ")
            else seatName(table, row.seats[0])
            Text(name, style = Theme.font(13, FontWeight.Bold, Theme.ink), maxLines = 1, modifier = Modifier.weight(1f))
            Cell("${row.pips}", 50.dp)
            Cell(if (row.points > 0) "+${row.points}" else "0", 50.dp)
            Cell("${row.total}", 50.dp, bold = true)
        }
    }
}

@Composable
private fun RoundCard(
    table: GapleTable,
    state: GapleState,
    seconds: Int,
    total: Int,
    dealing: Boolean,
    onExit: () -> Unit,
    onNext: () -> Unit,
) {
    val winner = state.roundWinner
    val title = when {
        state.roundEnd == "gaple" -> stringResource(R.string.gaple_gaple)
        winner == table.you -> stringResource(R.string.gaple_domino_you)
        winner != null -> stringResource(R.string.gaple_domino, table.name(winner))
        else -> ""
    }
    CardFrame {
        Text(title, style = Theme.font(20, FontWeight.Black, Theme.ink))
        ScoreTable(table, state, scoreRows(state))
        if (state.roundDoubled) Text(
            stringResource(R.string.gaple_doubled),
            style = Theme.font(14, FontWeight.Bold, Theme.muted),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!dealing) CountdownRing(seconds, total, size = 40.dp)
            if (!table.isHost) {
                Text(stringResource(R.string.gaple_waiting_host), style = Theme.font(14, FontWeight.Bold, Theme.muted))
            } else if (dealing) {
                // Ad (if any) then next deal — no second tap after the interstitial closes.
                Text(stringResource(R.string.gaple_starting_round), style = Theme.font(14, FontWeight.Bold, Theme.muted))
            } else {
                PrimaryButton(stringResource(R.string.gaple_next_round), onNext, Modifier.width(200.dp))
            }
        }
        // The card covers the HUD back button; leave without waiting for the next deal.
        SecondaryButton(stringResource(R.string.congklak_to_menu), onExit, Modifier.fillMaxWidth(), tint = Theme.muted)
    }
}

@Composable
private fun ResultCard(table: GapleTable, state: GapleState, onExit: () -> Unit, onRestart: () -> Unit) {
    val winner = state.winner
    val me = table.you.takeIf { it >= 0 }
    val won = when {
        winner == null || me == null -> false
        state.partners -> state.team(winner) == state.team(me)
        else -> winner == me
    }
    val soClose = ResultFeel.gapleSoClose(state, me)
    val title = when {
        winner == null -> stringResource(R.string.gaple_title)
        won && state.partners -> stringResource(R.string.gaple_your_team_wins)
        won -> stringResource(R.string.ludo_you_win)
        soClose -> stringResource(R.string.result_so_close)
        state.partners -> stringResource(R.string.gaple_team_wins, if (state.team(winner) == 0) "A" else "B")
        else -> stringResource(R.string.ludo_wins, table.name(winner))
    }
    val reason = when {
        state.roundEnd == "gaple" -> stringResource(R.string.gaple_gaple)
        me != null && winner == me -> stringResource(R.string.gaple_domino_you)
        winner != null -> stringResource(R.string.gaple_domino, table.name(winner))
        else -> null
    }
    val focus = me ?: winner
    val detail = listOfNotNull(
        reason,
        focus?.let { stringResource(R.string.result_gaple_detail, ResultFeel.gapleScore(state, it)) },
    ).joinToString(" · ").ifBlank { null }
    val note = rememberGameNote(
        "gaple", me, me?.let { ResultFeel.gaplePlace(state, it) },
        me?.let { ResultFeel.gapleScore(state, it) }, won, state,
    )
    val places = if (state.partners && winner != null) {
        com.ardeman.krida.core.progress.Ranked.placesForTeam(
            state.scores.size,
            state.scores.indices.filter { state.team(it) == state.team(winner) },
        )
    } else {
        com.ardeman.krida.core.progress.Ranked.placesForWinner(state.scores.size, winner ?: -1)
    }
    ResultPanel(
        title = title, won = won, detail = detail, note = note, gameId = "gaple", mySeat = me,
        online = table.canEmote, grantKey = state, places = places, content = {
        ScoreTable(table, state, scoreRows(state).sortedByDescending { it.total })
        if (state.roundDoubled) Text(
            stringResource(R.string.gaple_doubled),
            style = Theme.font(14, FontWeight.Bold, Theme.muted),
        )
    }, buttons = {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            SecondaryButton(stringResource(R.string.congklak_to_menu), onExit, Modifier.weight(1f), tint = Theme.muted)
            if (table.isHost) PrimaryButton(stringResource(R.string.congklak_play_again), onRestart, Modifier.weight(1f))
        }
    })
}

@Composable
internal fun GapleRulesSheet(partners: Boolean, drawing: Boolean, match: Boolean, onDismiss: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).closeOnTap(onDismiss).padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth()
                .clay(RoundedCornerShape(20.dp))
                .keepTaps()
                .padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.congklak_rules_title), style = Theme.font(20, FontWeight.Black, Theme.ink), modifier = Modifier.weight(1f))
                CircleIconButton(R.drawable.ic_close, stringResource(R.string.congklak_rules_close), onDismiss)
            }
            Spacer(Modifier.height(12.dp))
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                listOfNotNull(
                    R.string.gaple_rule_tiles,
                    R.string.gaple_rule_open,
                    if (match) R.string.gaple_rule_open_next else null,
                    R.string.gaple_rule_play,
                    if (drawing) R.string.gaple_rule_draw else R.string.gaple_rule_pass,
                    if (match) R.string.gaple_rule_hand_end else R.string.gaple_rule_end,
                    if (partners) R.string.gaple_rule_score_partners else R.string.gaple_rule_score,
                    R.string.gaple_rule_double,
                    if (match) R.string.gaple_rule_match else null,
                    if (partners) R.string.gaple_rule_partners else null,
                    R.string.gaple_rule_timer,
                ).forEach {
                    Text(stringResource(it), style = Theme.font(15, FontWeight.SemiBold, Theme.ink))
                }
            }
        }
    }
}
