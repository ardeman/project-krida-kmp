package com.ardeman.krida.balok

import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.ardeman.krida.R
import com.ardeman.krida.account.SeatAvatar
import com.ardeman.krida.account.avatarOf
import com.ardeman.krida.account.balokPiecesList
import com.ardeman.krida.account.balokPiecesOf
import com.ardeman.krida.account.frameOf
import com.ardeman.krida.ads.Ads
import com.ardeman.krida.congklak.VoxelPreview
import com.ardeman.krida.core.games.BalokGame
import com.ardeman.krida.core.games.BalokMove
import com.ardeman.krida.core.games.BalokShatter
import com.ardeman.krida.core.games.BalokState
import com.ardeman.krida.core.protocol.Krida
import com.ardeman.krida.core.games.ResultFeel
import com.ardeman.krida.ui.Haptics
import androidx.compose.ui.platform.LocalView
import com.ardeman.krida.ui.CircleIconButton
import com.ardeman.krida.ui.ResultPanel
import com.ardeman.krida.ui.clay
import com.ardeman.krida.ui.countUp
import com.ardeman.krida.ui.rememberGameNote
import com.ardeman.krida.ui.resultMine
import com.ardeman.krida.ui.LoadingScreen
import com.ardeman.krida.ui.LocalStageTurned
import com.ardeman.krida.ui.LocalTallWindow
import com.ardeman.krida.ui.PlayerSeat
import com.ardeman.krida.ui.PrimaryButton
import com.ardeman.krida.ui.SecondaryButton
import com.ardeman.krida.ui.SoundToggles
import com.ardeman.krida.ui.Sounds
import com.ardeman.krida.ui.DiceOffCover
import com.ardeman.krida.ui.DiceOffGate
import com.ardeman.krida.ui.lastDiceThrow
import com.ardeman.krida.ui.Theme
import com.ardeman.krida.ui.TurnTimer
import com.ardeman.krida.ui.gameInsets
import com.ardeman.krida.ui.GameMusic
import com.ardeman.krida.ui.FinaleEntry
import com.ardeman.krida.ui.WinFinaleGate
import com.ardeman.krida.ui.finalePush
import com.ardeman.krida.ui.rememberFinaleClock
import com.ardeman.krida.ui.rememberGameLifetime
import com.ardeman.krida.ulartangga.pawnColor
import kotlin.random.Random
import kotlinx.coroutines.delay

private val GOLD = Color(0xFFF0B429)
private val WOOD = Color(0xFFC4925A)
private val WOOD_EDGE = Color(0xFF8F552A)

/** The real board, for the menu card. */
@Composable
fun BalokPreview(modifier: Modifier = Modifier, onReady: () -> Unit = {}) =
    VoxelPreview("balok", null, modifier, onReady) { view ->
        BalokRenderer(view).apply {
            val board = MutableList(BalokGame.CELLS) { -1 }
            listOf(9, 10, 11, 12).forEach { board[it] = 0 }
            listOf(19, 20, 27, 28).forEach { board[it] = 1 }
            listOf(34, 42, 43).forEach { board[it] = 2 }
            showBoard(board)
            focus(listOf(9, 10, 11, 12, 19, 20, 27, 28, 34, 42, 43))
            resume()
        }
    }

@Composable
fun BalokScreen(table: BalokTable, onExit: () -> Unit) {
    val hapticView = LocalView.current
    GameMusic(Sounds.Music.Balok)
    val lifetime = rememberGameLifetime(table) {
        table.leave()
        Sounds.stopGameAudio()
    }
    var mounted by remember { mutableStateOf(false) }
    var rendered by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var state by remember { mutableStateOf(table.latest) }
    var display by remember { mutableStateOf(table.latest.board) }
    var burst by remember { mutableStateOf<BalokState?>(null) }
    var outSeat by remember { mutableStateOf<Int?>(null) }
    var renderer by remember { mutableStateOf<BalokRenderer?>(null) }
    var selected by remember { mutableStateOf<Int?>(null) }
    var ghost by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var showRules by remember { mutableStateOf(false) }
    var diceVisible by remember { mutableStateOf(false) }
    var auto by remember { mutableStateOf(false) }
    val knownOut = remember { table.latest.out.toMutableList() }
    val scopeActive = rememberUpdatedState(lifetime.active)

    DisposableEffect(table) {
        table.onUpdate = update@{ update ->
            if (!scopeActive.value) return@update
            val next = update.state
            val newly = next.out.mapIndexedNotNull { i, out ->
                i.takeIf { out && !knownOut.getOrElse(i) { false } }
            }
            knownOut.clear()
            knownOut.addAll(next.out)
            if (newly.isNotEmpty()) outSeat = newly.last()
            if (update.fresh && !next.opening && next.lastCells.isNotEmpty()) Sounds.play(Sounds.Effect.Place)
            if (update.fresh && (next.lastRows.isNotEmpty() || next.lastCols.isNotEmpty())) {
                val pre = display.toMutableList()
                val seat = next.lastSeat
                if (seat != null) for (cell in next.lastCells) if (cell in pre.indices) pre[cell] = seat
                // The shards stand in for these blocks, so the board shows the holes underneath.
                for (row in next.lastRows) for (col in 0 until BalokGame.SIZE) {
                    val cell = row * BalokGame.SIZE + col
                    if (cell in pre.indices) pre[cell] = -1
                }
                for (col in next.lastCols) for (row in 0 until BalokGame.SIZE) {
                    val cell = row * BalokGame.SIZE + col
                    if (cell in pre.indices) pre[cell] = -1
                }
                display = pre
                burst = next
            } else {
                display = next.board
                burst = null
            }
            state = next
            selected = null
            ghost = emptySet()
        }
        onDispose { table.onUpdate = null }
    }

    // The loading screen paints first. The board is built under it, and the cover stays until
    // the first frame is up (or four seconds, so a failed frame cannot trap the player).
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

    LaunchedEffect(burst, renderer) {
        val clearing = burst
        if (clearing == null) {
            renderer?.stopShatter()
            return@LaunchedEffect
        }
        Sounds.play(Sounds.Effect.Shatter)
        Haptics.medium(hapticView); com.ardeman.krida.progress.Progress.clearedLines()
        val lines = clearing.lastRows.size + clearing.lastCols.size
        Sounds.say(if (lines > 1) Sounds.Line.Combo else Sounds.Line.LineClear)
        val seat = clearing.lastSeat ?: clearing.turn
        renderer?.playShatter(
            clearing.lastRows,
            clearing.lastCols,
            table.colorOf(seat),
            table.players.balokPiecesOf(seat),
        )
        delay((BalokShatter.DURATION * 1000f).toLong())
        if (lifetime.active && burst === clearing) {
            renderer?.stopShatter()
            display = clearing.board
            burst = null
        }
    }

    LaunchedEffect(outSeat) {
        if (outSeat == null) return@LaunchedEffect
        Sounds.play(Sounds.Effect.Out)
        Sounds.say(Sounds.Line.NoRoom)
        delay(1600)
        outSeat = null
    }

    LaunchedEffect(renderer, display, table.players) {
        renderer?.showBoard(display, table.colors, table.players.balokPiecesList())
    }

    LaunchedEffect(loading, state.turn, state.finished, state.tray, burst, table.players, state.opening, diceVisible) {
        if (loading || !lifetime.active || state.finished || burst != null) return@LaunchedEffect
        if (diceVisible && !state.opening) return@LaunchedEffect
        if (state.turn !in table.botSeats) return@LaunchedEffect
        delay(if (state.opening) 1_500L else 420L)
        if (lifetime.active && burst == null && !(diceVisible && !state.opening)) table.stepBot()
    }

    // Not while the dice card is still up: the last throw is still landing.
    val myTurn = lifetime.active && burst == null && !state.finished && !state.opening && !diceVisible && table.isLocal(state.turn)
    // After the shatter, with room for a clear call that is still finishing.
    LaunchedEffect(myTurn, state.turn) {
        if (!myTurn) return@LaunchedEffect
        delay(1_200L)
        Sounds.say(Sounds.Line.YourTurn)
    }
    LaunchedEffect(state.finished, burst) {
        if (!state.finished || burst != null) return@LaunchedEffect
        val won = table.isLocal(state.winner ?: return@LaunchedEffect)
        Sounds.play(if (won) Sounds.Effect.Win else Sounds.Effect.Lose)
        delay(400L)
        Sounds.say(if (won) Sounds.Line.Win else Sounds.Line.Lose)
    }
    val turnTotal = (Krida.PLAY_TURN_MS / 1000L).toInt()
    var turnSeconds by remember { mutableIntStateOf(0) }
    val myTurnNow by rememberUpdatedState(myTurn)
    LaunchedEffect(loading, myTurn, state.turn, state.tray, auto) {
        if (loading || !myTurn) {
            turnSeconds = 0
            return@LaunchedEffect
        }
        if (auto) {
            turnSeconds = 0
            delay(Krida.AUTO_PLAY_MS)
        } else {
            turnSeconds = turnTotal
            while (turnSeconds > 0) {
                delay(1000)
                if (!myTurnNow) return@LaunchedEffect
                turnSeconds -= 1
            }
            auto = true
        }
        if (!myTurnNow || !auto) return@LaunchedEffect
        BalokGame.timeoutMove(state, state.turn, Random.Default)?.let {
            table.place(state.turn, it.slot, it.row, it.col)
        }
    }

    fun tryPlace(slot: Int, row: Int, col: Int) {
        if (!myTurn) return
        val move = BalokMove(slot, row, col)
        if (BalokGame.validate(state, state.turn, move) != null) return
        auto = false
        table.place(state.turn, slot, row, col)
    }

    val activity = LocalActivity.current
    fun exit() {
        lifetime.stop()
        activity?.let { Ads.afterGame(it, onExit) } ?: onExit()
    }
    BackHandler(onBack = {
        if (showRules) showRules = false else exit()
    })

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, renderer) {
        val own = renderer
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) own?.resume()
            if (event == Lifecycle.Event.ON_PAUSE) own?.pause()
            if (event == Lifecycle.Event.ON_STOP) Sounds.stopGameAudio()
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    var boardOrigin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var cellPx by remember { mutableStateOf(0f) }
    fun cellAt(window: androidx.compose.ui.geometry.Offset): Pair<Int, Int>? {
        val size = cellPx
        if (size <= 0f) return null
        val col = ((window.x - boardOrigin.x) / size).toInt()
        val row = ((window.y - boardOrigin.y) / size).toInt()
        if (row !in 0 until BalokGame.SIZE || col !in 0 until BalokGame.SIZE) return null
        return row to col
    }
    fun ghostAt(slot: Int, window: androidx.compose.ui.geometry.Offset) {
        val at = cellAt(window) ?: run { ghost = emptySet(); return }
        val piece = state.tray.getOrElse(slot) { -1 }
        val cells = BalokGame.placed(piece, at.first, at.second)
        ghost = if (cells != null && cells.all { state.board[it] < 0 }) cells.toSet() else emptySet()
    }

    val tall = LocalTallWindow.current
    val turned = LocalStageTurned.current
    val finale = rememberFinaleClock()
    val pad = Modifier.fillMaxSize().finalePush(finale).background(Theme.backdropBrush).windowInsetsPadding(gameInsets)
        .padding(horizontal = 24.dp, vertical = 14.dp)

    @Composable
    fun Header() {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircleIconButton(R.drawable.ic_chevron_left, stringResource(R.string.congklak_back_to_menu), ::exit)
            androidx.compose.material3.Text(
                stringResource(R.string.balok_title),
                style = Theme.font(20, FontWeight.Black, Theme.ink),
                modifier = Modifier.padding(start = 12.dp).weight(1f),
                maxLines = 1,
            )
            SoundToggles()
            Spacer(Modifier.width(8.dp))
            CircleIconButton(R.drawable.ic_help, stringResource(R.string.congklak_rules_title), { showRules = true })
        }
    }

    @Composable
    fun Board() {
        Box(
            Modifier.aspectRatio(1f).onGloballyPositioned {
                val p = it.positionInWindow()
                boardOrigin = androidx.compose.ui.geometry.Offset(p.x, p.y)
                cellPx = it.size.width / BalokGame.SIZE.toFloat()
            },
        ) {
            if (mounted) key(turned) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        TextureView(ctx).also { view ->
                            renderer = BalokRenderer(view).apply {
                                onFirstFrame = { rendered = true }
                                showBoard(display, table.colors, table.players.balokPiecesList())
                                resume()
                            }
                            view.tag = renderer
                        }
                    },
                    onRelease = { view ->
                        val own = view.tag as? BalokRenderer
                        own?.destroy()
                        if (renderer === own) renderer = null
                    },
                )
            }
            if (ghost.isNotEmpty()) {
                Ghost(ghost, pawnColor(table.colorOf(state.turn)))
            }
            burst?.let { Burst(it, pawnColor(table.colorOf(it.lastSeat ?: it.turn))) }
            if (myTurn) {
                Box(
                    Modifier.fillMaxSize().pointerInput(state.turn, selected) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val slot = selected ?: return@awaitEachGesture
                            var moved = false
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                if (change.positionChange() != androidx.compose.ui.geometry.Offset.Zero) moved = true
                                ghostAt(slot, boardOrigin + change.position)
                            }
                            val at = cellAt(boardOrigin + down.position)
                            ghost = emptySet()
                            if (!moved && at != null) tryPlace(slot, at.first, at.second)
                        }
                    },
                )
            }
        }
    }

    if (tall) {
        Column(pad.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Header()
            PortraitSeats(table, state, myTurn, turnSeconds, turnTotal, auto) { auto = false }
            StatusLine(table, state, burst != null, outSeat, myTurn, turnSeconds, turnTotal, auto, showTimer = false, covered = diceVisible) { auto = false }
            Board()
            Tray(state, selected, myTurn, onSelect = { selected = it }, onDrag = { slot, at ->
                selected = slot
                ghostAt(slot, at)
            }, onDrop = { slot, at ->
                ghost = emptySet()
                val cell = cellAt(at)
                if (cell != null) tryPlace(slot, cell.first, cell.second)
            })
        }
    } else {
        Column(pad, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Header()
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.width(168.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScoreColumn(table, state)
                    Spacer(Modifier.weight(1f))
                    StatusLine(table, state, burst != null, outSeat, myTurn, turnSeconds, turnTotal, auto, covered = diceVisible) { auto = false }
                }
                Box(Modifier.fillMaxHeight().aspectRatio(1f), contentAlignment = Alignment.Center) { Board() }
                Tray(
                    state, selected, myTurn,
                    onSelect = { selected = it },
                    onDrag = { slot, at ->
                        selected = slot
                        ghostAt(slot, at)
                    },
                    onDrop = { slot, at ->
                        ghost = emptySet()
                        val cell = cellAt(at)
                        if (cell != null) tryPlace(slot, cell.first, cell.second)
                    },
                    modifier = Modifier.width(168.dp).fillMaxHeight(),
                    stacked = true,
                )
            }
        }
    }

    if (state.finished && burst == null) {
        val entries = balokRanking(state).map { seat ->
            FinaleEntry(table.name(seat), pawnColor(table.colorOf(seat)), seat == table.mySeat)
        }
        WinFinaleGate(finale, entries, insidePush = false) {
            ResultCard(table, state, onExit = ::exit, onRestart = {
                activity?.let { Ads.afterGame(it, table::restart) } ?: table.restart()
            })
        }
    }
    DiceOffGate(state.opening, state.openingRolls, onVisible = { diceVisible = it }) { waiting ->
        val seat = state.turn
        val you = stringResource(R.string.bot_you)
        fun seatName(s: Int) = if (s == table.mySeat) you else table.name(s)
        val thrown = lastDiceThrow(state.openingRolls)?.first
        DiceOffCover(
            rounds = state.openingRolls,
            tie = state.openingRolls.size > 1,
            yours = table.isLocal(seat),
            name = seatName(seat),
            rolledName = if (thrown == null) "" else seatName(thrown),
            waiting = waiting,
            enabled = lifetime.active && burst == null,
            onThrow = { table.place(seat, 0, 0, 0) },
        )
    }
    if (showRules) BalokRulesSheet(state.clearPlaysAgain) { showRules = false }
    AnimatedVisibility(loading, enter = EnterTransition.None, exit = fadeOut(tween(250))) { LoadingScreen() }
}

/** Portrait: two tiles a row under the header, the timer under each person. Same as Ludo. */
@Composable
private fun PortraitSeats(
    table: BalokTable,
    state: BalokState,
    myTurn: Boolean,
    seconds: Int,
    total: Int,
    auto: Boolean,
    onResume: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.scores.indices.toList().chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { seat ->
                    val live = seat == state.turn && myTurn
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        SeatTile(table, state, seat, Modifier.fillMaxWidth())
                        Box(Modifier.padding(top = 6.dp).size(36.dp), contentAlignment = Alignment.Center) {
                            if (table.isLocal(seat)) {
                                TurnTimer(if (auto || !live) 0 else seconds, total, auto = auto, onResume = onResume, size = 36.dp)
                            }
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SeatTile(table: BalokTable, state: BalokState, seat: Int, modifier: Modifier) {
    PlayerSeat(
        name = if (seat == table.mySeat) stringResource(R.string.bot_you) else table.name(seat),
        color = pawnColor(table.colorOf(seat)),
        avatar = table.players.avatarOf(seat),
        bot = seat in table.botSeats,
        live = seat == state.turn && !state.finished,
        mark = state.scores[seat].toString(),
        linkBars = if (table.linked) table.linkBySeat[seat] ?: 0 else null,
        dimmed = state.out[seat],
        frameId = table.players.frameOf(seat),
        modifier = modifier,
    )
}

@Composable
private fun ScoreColumn(table: BalokTable, state: BalokState) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (seat in state.scores.indices) ScoreChip(table, state, seat, Modifier.fillMaxWidth())
    }
}

@Composable
private fun ScoreChip(table: BalokTable, state: BalokState, seat: Int, modifier: Modifier) {
    SeatTile(table, state, seat, modifier)
}

@Composable
private fun StatusLine(
    table: BalokTable,
    state: BalokState,
    clearing: Boolean,
    outSeat: Int?,
    myTurn: Boolean,
    seconds: Int,
    total: Int,
    auto: Boolean,
    showTimer: Boolean = true,
    /** The dice card is up: it says whose throw it is, and must not be spoiled from here. */
    covered: Boolean = false,
    onResume: () -> Unit,
) {
    val who = if (table.mySeat == state.turn) stringResource(R.string.bot_you) else table.name(state.turn)
    val text = when {
        table.waiting != null -> stringResource(R.string.online_waiting_for, table.waiting!!.name)
        table.notice != null -> stringResource(table.notice!!)
        clearing -> stringResource(R.string.balok_line)
        outSeat != null && outSeat == table.mySeat -> stringResource(R.string.balok_out)
        outSeat != null -> stringResource(R.string.balok_out_named, table.name(outSeat))
        myTurn -> stringResource(R.string.balok_your_turn)
        state.finished -> ""
        // The dice card covers the opening and says whose throw it is once the die has landed.
        covered || state.opening -> ""
        else -> stringResource(R.string.balok_their_turn, who)
    }
    // Fixed height, the timer's size, so the board does not jump when the line changes.
    Row(
        Modifier.fillMaxWidth().height(40.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (showTimer && (myTurn || auto)) TurnTimer(if (auto || !myTurn) 0 else seconds, total, auto, onResume)
        if (text.isNotEmpty()) {
            androidx.compose.material3.Text(text, style = Theme.font(14, FontWeight.Bold, if (clearing) GOLD else Theme.ink), maxLines = 2)
        }
    }
}

@Composable
private fun Tray(
    state: BalokState,
    selected: Int?,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
    onDrag: (Int, androidx.compose.ui.geometry.Offset) -> Unit,
    onDrop: (Int, androidx.compose.ui.geometry.Offset) -> Unit,
    modifier: Modifier = Modifier,
    stacked: Boolean = false,
) {
    val slots = @Composable {
        for (slot in state.tray.indices) {
            PieceSlot(state.tray[slot], slot == selected, enabled && state.tray[slot] >= 0, onSelect = { onSelect(slot) }, onDrag = { onDrag(slot, it) }, onDrop = { onDrop(slot, it) })
        }
    }
    if (stacked) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) { slots() }
    } else {
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) { slots() }
    }
}

@Composable
private fun PieceSlot(
    piece: Int,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    onDrag: (androidx.compose.ui.geometry.Offset) -> Unit,
    onDrop: (androidx.compose.ui.geometry.Offset) -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val origin = remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.size(width = 108.dp, height = 72.dp)
            .onGloballyPositioned {
                val p = it.positionInWindow()
                origin.value = Offset(p.x, p.y)
            }
            .clip(shape)
            .background(Color(0xFF6B3F24))
            .border(if (selected) 2.dp else 1.5.dp, if (selected) Theme.accent else WOOD_EDGE, shape)
            .then(
                if (!enabled) Modifier else Modifier.pointerInput(piece) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        onSelect()
                        var window = origin.value + down.position
                        var moved = false
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            if (change.positionChange().getDistance() > 6f) moved = true
                            window = origin.value + change.position
                            if (moved) onDrag(window)
                        }
                        if (moved) onDrop(window)
                    }
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (piece >= 0) WoodPiece(piece)
    }
}

@Composable
private fun WoodPiece(piece: Int) {
    val cells = BalokGame.pieces.getOrElse(piece) { emptyList() }
    if (cells.isEmpty()) return
    val coords = cells.map { (it / BalokGame.SIZE) to (it % BalokGame.SIZE) }
    val rows = coords.maxOf { it.first } + 1
    val cols = coords.maxOf { it.second } + 1
    val unit = 14.dp
    Column {
        for (row in 0 until rows) {
            Row {
                for (col in 0 until cols) {
                    Box(
                        Modifier.size(unit).padding(1.dp)
                            .background(if (row to col in coords) WOOD else Color.Transparent, RoundedCornerShape(2.dp)),
                    )
                }
            }
        }
    }
}

@Composable
private fun Ghost(cells: Set<Int>, color: Color) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val step = maxWidth / BalokGame.SIZE
        for (cell in cells) {
            val row = cell / BalokGame.SIZE
            val col = cell % BalokGame.SIZE
            Box(Modifier.offset(step * col, step * row).size(step).background(color.copy(alpha = 0.55f)))
        }
    }
}

/** Gold line flash and floating +8. The cubes themselves shatter in Filament. */
@Composable
private fun Burst(state: BalokState, color: Color) {
    val clock = remember { Animatable(0f) }
    LaunchedEffect(state) {
        clock.snapTo(0f)
        clock.animateTo(1f, tween((BalokShatter.DURATION * 1000f).toInt(), easing = LinearEasing))
    }
    val t = clock.value
    val fly = ((t - 0.12f) / 0.88f).coerceIn(0f, 1f)
    val travel = fly * fly
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val step = maxWidth / BalokGame.SIZE
        for (row in state.lastRows) {
            Box(
                Modifier.offset(0.dp, step * row).size(maxWidth, step)
                    .graphicsLayer {
                        scaleY = 1f + (1f - t) * 0.14f
                        alpha = (1f - t) * (1f - t) * 0.8f
                    }
                    .background(GOLD),
            )
        }
        for (col in state.lastCols) {
            Box(
                Modifier.offset(step * col, 0.dp).size(step, maxHeight)
                    .graphicsLayer {
                        scaleX = 1f + (1f - t) * 0.14f
                        alpha = (1f - t) * (1f - t) * 0.8f
                    }
                    .background(GOLD),
            )
        }
        val label = "+${BalokGame.LINE}"
        val fade = if (t < 0.62f) 1f else ((1f - t) / 0.38f).coerceIn(0f, 1f)
        for (row in state.lastRows) {
            androidx.compose.material3.Text(
                label,
                style = Theme.font(16, FontWeight.Black, color),
                modifier = Modifier
                    .offset(step * (BalokGame.SIZE / 2), step * row)
                    .graphicsLayer {
                        translationY = -travel * step.toPx() * 0.7f
                        alpha = fade
                    },
            )
        }
        for (col in state.lastCols) {
            androidx.compose.material3.Text(
                label,
                style = Theme.font(16, FontWeight.Black, color),
                modifier = Modifier
                    .offset(step * col, step * (BalokGame.SIZE / 2))
                    .graphicsLayer {
                        translationY = -travel * step.toPx() * 0.7f
                        alpha = fade
                    },
            )
        }
    }
}

private fun balokRanking(state: BalokState): List<Int> = state.scores.indices.sortedWith(
    compareByDescending<Int> { state.scores[it] }.thenBy { if (it == state.winner) 0 else 1 },
)

@Composable
private fun ResultCard(table: BalokTable, state: BalokState, onExit: () -> Unit, onRestart: () -> Unit) {
    val ranking = balokRanking(state)
    val you = table.mySeat
    val winner = state.winner
    val won = you != null && winner == you
    val soClose = ResultFeel.balokSoClose(state, you)
    val title = when {
        won -> stringResource(R.string.congklak_you_win)
        soClose -> stringResource(R.string.result_so_close)
        winner != null -> stringResource(R.string.congklak_wins, table.name(winner))
        else -> stringResource(R.string.balok_title)
    }
    val focus = you ?: ranking.firstOrNull()
    val score = focus?.let { ResultFeel.balokScore(state, it) }
    val detail = score?.let { stringResource(R.string.result_balok_detail, it) }
    val note = rememberGameNote(
        "balok", you, you?.let { ResultFeel.balokPlace(state, it) },
        you?.let { ResultFeel.balokScore(state, it) }, won, state,
    )
    ResultPanel(
        title = title, won = won, detail = detail, note = note, gameId = "balok", mySeat = you,
        online = table.linked, grantKey = state,
        places = com.ardeman.krida.core.progress.Ranked.placesFromOrder(ranking, ranking.size),
        content = {
        ranking.forEachIndexed { index, seat ->
            Row(
                Modifier.fillMaxWidth().resultMine(seat == you).padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SeatAvatar(table.players.avatarOf(seat), pawnColor(table.colorOf(seat)), 18.dp, bot = seat in table.botSeats)
                androidx.compose.material3.Text(
                    "${index + 1}. ${if (seat == you) stringResource(R.string.bot_you) else table.name(seat)}",
                    style = Theme.font(16, FontWeight.Bold, Theme.ink),
                    modifier = Modifier.weight(1f),
                )
                androidx.compose.material3.Text(countUp(state.scores[seat]).toString(), style = Theme.font(16, FontWeight.Black, Theme.ink))
            }
        }
    }, buttons = {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(stringResource(R.string.congklak_to_menu), onExit, Modifier.weight(1f), tint = Theme.muted)
            if (table.canRestart) PrimaryButton(stringResource(R.string.congklak_play_again), onRestart, Modifier.weight(1f))
        }
    })
}

@Composable
internal fun BalokRulesSheet(clearPlaysAgain: Boolean, onDismiss: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth()
                .clay(RoundedCornerShape(20.dp))
                .padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Text(
                    stringResource(R.string.congklak_rules_title),
                    style = Theme.font(20, FontWeight.Black, Theme.ink),
                    modifier = Modifier.weight(1f),
                )
                CircleIconButton(R.drawable.ic_close, stringResource(R.string.congklak_rules_close), onDismiss)
            }
            Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val again = if (clearPlaysAgain) listOf(R.string.balok_rule_again) else emptyList()
                (listOf(R.string.balok_rule_place, R.string.balok_rule_clear) + again + R.string.balok_rule_out).forEach {
                    androidx.compose.material3.Text(stringResource(it), style = Theme.font(16, FontWeight.SemiBold, Theme.ink))
                }
            }
        }
    }
}
