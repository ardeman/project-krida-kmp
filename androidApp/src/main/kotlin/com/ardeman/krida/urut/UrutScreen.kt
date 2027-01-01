package com.ardeman.krida.urut

import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ardeman.krida.R
import com.ardeman.krida.account.SeatAvatar
import com.ardeman.krida.account.avatarOf
import com.ardeman.krida.account.frameOf
import com.ardeman.krida.ads.Ads
import com.ardeman.krida.congklak.VoxelPreview
import com.ardeman.krida.core.games.UrutBoard
import com.ardeman.krida.core.games.UrutCue
import com.ardeman.krida.core.games.UrutCues
import com.ardeman.krida.core.games.UrutGrid
import com.ardeman.krida.core.games.UrutPhase
import com.ardeman.krida.core.games.UrutRules
import com.ardeman.krida.core.games.UrutState
import com.ardeman.krida.core.protocol.Krida
import com.ardeman.krida.ui.BoardPoints
import com.ardeman.krida.ui.closeOnTap
import com.ardeman.krida.ui.keepTaps
import com.ardeman.krida.ui.partySeatColor
import com.ardeman.krida.ui.CircleIconButton
import com.ardeman.krida.ui.CountdownNotice
import com.ardeman.krida.ui.DiceOffCover
import com.ardeman.krida.ui.DiceOffGate
import com.ardeman.krida.ui.EmoteHud
import com.ardeman.krida.ui.FinaleEntry
import com.ardeman.krida.ui.GameMusic
import com.ardeman.krida.ui.Haptics
import com.ardeman.krida.ui.HostLeaveConfirm
import com.ardeman.krida.ui.LoadingScreen
import com.ardeman.krida.ui.LocalStageTurned
import com.ardeman.krida.ui.LocalTallWindow
import com.ardeman.krida.ui.PlayerSeat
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
import com.ardeman.krida.ui.lastDiceThrow
import com.ardeman.krida.ui.rememberFinaleClock
import com.ardeman.krida.ui.rememberGameLifetime
import com.ardeman.krida.ui.rememberGameNote
import kotlinx.coroutines.delay

private const val GAME_ID = UrutRules.ID

/** How long a computer looks for its next card (owner, 2026-12-19: about 1.2 s). */
private const val BOT_MS = 1_200L

/** The black of the cards, for the number to find. */
private val CARD = Color(0xFF26211D)

/** The real table, for the menu card. */
@Composable
fun UrutPreview(modifier: Modifier = Modifier, onReady: () -> Unit = {}) =
    VoxelPreview(GAME_ID, null, modifier, onReady) { view ->
        UrutRenderer(view, UrutBoard.grid(12, wide = true), cover = true).apply {
            showCards(listOf(1, 2, 3, 0, 0, 7, 0, 5, 0, 0, 4, 0), marked = 2, wrong = false, snap = true)
            resume()
        }
    }

@Composable
private fun seatName(table: UrutTable, seat: Int) =
    if (seat == table.mySeat) stringResource(R.string.bot_you) else table.name(seat)

@Composable
fun UrutScreen(table: UrutTable, onExit: () -> Unit) {
    val hapticView = LocalView.current
    val lifetime = rememberGameLifetime(table) {
        table.leave()
        Sounds.stopGameAudio()
    }
    val state = table.state ?: return
    val tall = LocalTallWindow.current
    // Turning the phone must not move a card someone remembers, so the first grid stays.
    val grid = remember(table) { UrutBoard.grid(state.cards, wide = !tall) }
    GameMusic(Sounds.Music.UrutAngka)

    var mounted by remember { mutableStateOf(false) }
    var rendered by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var renderer by remember { mutableStateOf<UrutRenderer?>(null) }
    var diceVisible by remember { mutableStateOf(state.opening) }
    var seconds by remember { mutableIntStateOf(0) }
    /** Seats on this phone that let the timer run out; the host plays them until they tap. */
    var auto by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var showRules by remember { mutableStateOf(false) }
    var confirmingLeave by remember { mutableStateOf(false) }

    /** Changes with every card and every turn, never while a player is still thinking. */
    val turnKey = listOf(state.turns, state.open.size, state.phase)
    val playing = state.phase == UrutPhase.PLAY && !diceVisible && !loading
    val mine = playing && table.isMine(state.turn) && lifetime.active
    val onAuto = state.turn in auto && table.isMine(state.turn)
    /** The autopilot button stays through other players' turns, but gives way to a person's own clock. */
    val autopilot = !diceVisible && !loading && !state.opening && !state.finished && auto.isNotEmpty() && (onAuto || !mine)
    /** A guest's tap is on its way to the host; a second one would open another card. */
    var sent by remember(turnKey, table.refusals) { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        withFrameNanos {}
        withFrameNanos {}
        mounted = true
    }
    // The cover stays until the board's first frame, or four seconds so it cannot trap the player.
    LaunchedEffect(mounted, rendered) {
        if (!mounted) return@LaunchedEffect
        delay(if (rendered) 120L else 4000L)
        loading = false
    }

    fun draw(target: UrutRenderer, snap: Boolean) {
        val marked = state.shown ?: state.open.lastOrNull().takeIf { state.phase == UrutPhase.PLAY }
        target.showCards(state.numbers.indices.map(state::faceUp), marked, wrong = state.phase == UrutPhase.MISS, snap = snap)
    }
    LaunchedEffect(renderer, state) { renderer?.let { draw(it, snap = false) } }

    // The clock: a person's ten seconds per card, a computer's pause, and on the host the
    // moment everyone sees a wrong card and the end of a phone's turn that stays silent.
    val turnConnected = table.isConnected(state.turn)
    LaunchedEffect(turnKey, playing, onAuto, turnConnected, lifetime.active) {
        seconds = 0
        if (loading || diceVisible || state.opening || state.finished || !lifetime.active) return@LaunchedEffect
        when {
            !playing -> if (table.isHost) {
                delay(Krida.URUT_SHOW_MS)
                if (lifetime.active) table.advance()
            }
            table.isBot(state.turn) -> if (table.isHost) {
                delay(BOT_MS)
                if (lifetime.active) table.stepBot()
            }
            mine && onAuto -> {
                delay(Krida.AUTO_PLAY_MS)
                if (lifetime.active) table.autoPlay()
            }
            mine -> {
                seconds = (Krida.URUT_CARD_MS / 1000L).toInt()
                while (seconds > 0) {
                    delay(1000L)
                    seconds -= 1
                }
                if (!lifetime.active) return@LaunchedEffect
                auto = auto + state.turn
                table.timeUp()
            }
            table.isHost && turnConnected -> {
                delay(Krida.URUT_CARD_MS + Krida.KATA_LATE_MS)
                if (lifetime.active) table.endLateTurn()
            }
        }
    }
    LaunchedEffect(state.opening, state.turn, state.openingRolls, loading) {
        if (loading || !state.opening || !table.isHost || !table.isBot(state.turn)) return@LaunchedEffect
        delay(1_500L)
        if (lifetime.active) table.stepBot()
    }

    var before by remember { mutableStateOf(state) }
    LaunchedEffect(state) {
        val old = before
        before = state
        if (!lifetime.active) return@LaunchedEffect
        for (cue in UrutCues.between(old, state, table::isMine)) when (cue) {
            UrutCue.FLIP -> Sounds.play(Sounds.Effect.Card)
            UrutCue.RIGHT -> Sounds.play(Sounds.Effect.Link, UrutCues.pitch(state.open.size, state.cards))
            UrutCue.WRONG -> {
                Sounds.play(Sounds.Effect.Out)
                // Said for people only: computers miss too often to hear it each time.
                if (table.isMine(state.turn)) {
                    Haptics.medium(hapticView)
                    delay(UrutCues.WRONG_SAY_MS)
                    if (lifetime.active) Sounds.say(Sounds.Line.UrutWrong)
                }
            }
            UrutCue.TIME_UP -> {
                Sounds.play(Sounds.Effect.Out)
                if (table.isMine(state.turn)) Sounds.say(Sounds.Line.UrutTime)
            }
            UrutCue.HINT -> {
                Sounds.play(Sounds.Effect.Peek)
                Sounds.say(Sounds.Line.UrutHint)
            }
            UrutCue.TURN -> Unit // Said below, once the dice card is gone.
            UrutCue.WIN -> {
                Sounds.play(Sounds.Effect.Win)
                Sounds.say(Sounds.Line.Win)
            }
            UrutCue.LOSE -> {
                Sounds.play(Sounds.Effect.Lose)
                // With several people on this phone, or only computers beating them, nobody is told off.
                if (table.mySeat >= 0) Sounds.say(Sounds.Line.Lose)
            }
        }
    }
    LaunchedEffect(mine, state.turns) {
        if (mine && state.open.isEmpty()) Sounds.say(Sounds.Line.YourTurn)
    }

    val activity = LocalActivity.current
    fun exit() {
        lifetime.stop()
        activity?.let { Ads.afterGame(it, onExit) } ?: onExit()
    }
    fun requestExit() {
        if (table.isHost && table.canEmote) confirmingLeave = true else exit()
    }
    BackHandler {
        when {
            showRules -> showRules = false
            confirmingLeave -> confirmingLeave = false
            else -> requestExit()
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, renderer) {
        val own = renderer
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) own?.resume()
            if (event == Lifecycle.Event.ON_PAUSE) own?.pause()
            if (event == Lifecycle.Event.ON_STOP) Sounds.stopGameAudio()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    fun tap(card: Int) {
        if (!mine || sent || card in state.open) return
        auto = auto - state.turn
        sent = true
        table.open(card)
    }

    fun point(card: Int) {
        if (!table.canEmote) return
        table.sendPoint(card)
    }

    @Composable
    fun Header() {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircleIconButton(R.drawable.ic_chevron_left, stringResource(R.string.congklak_back_to_menu), ::requestExit)
            Text(
                stringResource(R.string.urut_title), style = Theme.font(20, FontWeight.Black, Theme.ink),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 4.dp),
            )
            if (table.canEmote) {
                val you = stringResource(R.string.bot_you)
                EmoteHud(
                    canEmote = true, emotes = table.emotes,
                    playerName = { seat -> if (seat == table.mySeat) you else table.name(seat) },
                    onSend = table::sendEmote,
                )
            }
            SoundToggles()
            CircleIconButton(R.drawable.ic_help, stringResource(R.string.congklak_rules_title), { showRules = true })
        }
    }

    @Composable
    fun Board(modifier: Modifier) {
        val turned = LocalStageTurned.current
        BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
            val w = if (maxWidth / maxHeight > grid.aspect) maxHeight * grid.aspect else maxWidth
            val h = w / grid.aspect
            Box(Modifier.size(w, h)) {
                val density = LocalDensity.current
                val wPx = with(density) { w.toPx() }
                val hPx = with(density) { h.toPx() }
                if (mounted) key(turned) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { context ->
                            TextureView(context).also { view ->
                                renderer = UrutRenderer(view, grid).apply {
                                    onFirstFrame = { rendered = true }
                                    draw(this, snap = true)
                                    resume()
                                }
                                view.tag = renderer
                            }
                        },
                        onRelease = { view ->
                            val own = view.tag as? UrutRenderer
                            own?.destroy()
                            if (renderer === own) renderer = null
                        },
                    )
                }
                TapAreas(
                    state, grid, w.value, h.value,
                    play = mine,
                    point = table.canEmote,
                    onPlay = ::tap,
                    onPoint = ::point,
                )
                BoardPoints(
                    points = table.points,
                    players = table.players,
                    nameOf = { seat -> table.name(seat) },
                    colorOf = { seat -> partySeatColor(seat) },
                    at = { spot ->
                        if (spot !in state.numbers.indices) null
                        else {
                            val r = grid.rect(spot)
                            Offset((r[0] + r[2] / 2f) * wPx, (r[1] + r[3] / 2f) * hPx)
                        }
                    },
                )
            }
        }
    }

    val finale = rememberFinaleClock()
    Box(Modifier.fillMaxSize().background(Theme.backdropBrush).finalePush(finale)) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(gameInsets).padding(horizontal = if (tall) 16.dp else 24.dp, vertical = 12.dp)) {
            val target = @Composable {
                Target(table, state, seconds, autopilot, covered = diceVisible) {
                    auto = if (onAuto) auto - state.turn else emptySet()
                }
            }
            if (tall) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Header()
                    Seats(table, state, perRow = if (state.players > 4) 3 else state.players)
                    target()
                    Board(Modifier.weight(1f).fillMaxWidth())
                }
            } else {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Header()
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column(Modifier.width(280.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            target()
                            Seats(table, state, perRow = if (state.players > 4) 3 else 2)
                        }
                        Board(Modifier.weight(1f).fillMaxHeight())
                    }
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

        if (state.finished) {
            val entries = ranking(state).take(3).map { FinaleEntry(seatName(table, it), partySeatColor(it), it == table.mySeat) }
            WinFinaleGate(finale, entries) {
                ResultCard(table, state, onExit = ::requestExit) {
                    auto = emptySet()
                    activity?.let { Ads.afterGame(it, table::restart) } ?: table.restart()
                }
            }
        }
        DiceOffGate(state.opening, state.openingRolls, onVisible = { diceVisible = it }) { waiting ->
            val thrown = lastDiceThrow(state.openingRolls)?.first
            DiceOffCover(
                rounds = state.openingRolls,
                tie = state.openingRolls.size > 1,
                yours = table.isMine(state.turn),
                name = seatName(table, state.turn),
                rolledName = if (thrown == null) "" else seatName(table, thrown),
                waiting = waiting,
                enabled = lifetime.active,
                onThrow = table::roll,
            )
        }
        if (confirmingLeave) {
            HostLeaveConfirm(
                onCancel = { confirmingLeave = false },
                onConfirm = { confirmingLeave = false; exit() },
            )
        }
        if (showRules) UrutRulesSheet(state.cards) { showRules = false }
        AnimatedVisibility(loading, enter = EnterTransition.None, exit = fadeOut(tween(250))) { LoadingScreen() }
    }
}

/** One button per card over the 3D table, so a screen reader can play too. Sizes are in dp. */
@Composable
private fun TapAreas(
    state: UrutState,
    grid: UrutGrid,
    width: Float,
    height: Float,
    play: Boolean,
    point: Boolean,
    onPlay: (Int) -> Unit,
    onPoint: (Int) -> Unit,
) {
    for (place in state.numbers.indices) {
        val r = remember(grid, place) { grid.rect(place) }
        val number = state.faceUp(place)
        val canPlay = play && number == 0
        val label = if (number > 0) stringResource(R.string.urut_card_open, place + 1, number)
        else stringResource(R.string.urut_card_closed, place + 1)
        val source = remember { MutableInteractionSource() }
        Box(
            Modifier.offset((r[0] * width).dp, (r[1] * height).dp).size((r[2] * width).dp, (r[3] * height).dp)
                .clickable(source, indication = null, enabled = canPlay || point, role = Role.Button) {
                    if (canPlay) onPlay(place) else onPoint(place)
                }
                .semantics { contentDescription = label },
        )
    }
}

/** The number to find, whose turn it is and the clock; after a wrong card, what happened. */
@Composable
private fun Target(table: UrutTable, state: UrutState, seconds: Int, auto: Boolean, covered: Boolean, onResume: () -> Unit) {
    val missed = state.phase == UrutPhase.MISS
    val wrong = missed && state.shown != null
    val number = if (state.finished) state.cards else state.target
    val turn = state.turn
    val upNext = state.next
    val title = when {
        // The dice card is up and says whose throw it is.
        covered || state.opening || state.finished -> stringResource(R.string.urut_title)
        wrong -> stringResource(R.string.urut_wrong, number)
        missed -> stringResource(R.string.urut_time_up)
        state.phase == UrutPhase.HINT -> stringResource(R.string.urut_hint_shown)
        turn == table.mySeat -> stringResource(R.string.urut_your_turn, number)
        table.isMine(turn) -> stringResource(R.string.urut_turn_of, table.name(turn), number)
        else -> stringResource(R.string.urut_their_turn, table.name(turn), number)
    }
    val detail = when {
        covered || state.opening || state.finished -> ""
        missed && upNext == table.mySeat -> stringResource(R.string.urut_closing_you)
        missed -> stringResource(R.string.urut_closing, table.name(upNext))
        state.phase == UrutPhase.HINT && turn == table.mySeat -> stringResource(R.string.urut_hint_next_you)
        state.phase == UrutPhase.HINT -> stringResource(R.string.urut_hint_next, table.name(turn))
        table.isMine(turn) -> stringResource(R.string.urut_tap)
        else -> ""
    }
    Row(
        Modifier.fillMaxWidth().height(60.dp)
            .clay(RoundedCornerShape(16.dp), border = if (missed) BorderStroke(2.dp, Theme.error) else null)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(42.dp).background(CARD, RoundedCornerShape(9.dp)).border(1.5.dp, Theme.border, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
            Text("$number", style = Theme.font(22, FontWeight.Black, Color.White), maxLines = 1)
        }
        Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
            Text(
                title, style = Theme.font(16, FontWeight.Black, if (missed) Theme.error else Theme.ink),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (detail.isNotEmpty()) {
                Text(detail, style = Theme.font(12, FontWeight.Bold, Theme.muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        TurnTimer(if (auto) 0 else seconds, (Krida.URUT_CARD_MS / 1000L).toInt(), auto, onResume)
    }
}

@Composable
private fun Seats(table: UrutTable, state: UrutState, perRow: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        (0 until state.players).chunked(perRow).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { seat ->
                    PlayerSeat(
                        name = seatName(table, seat),
                        color = partySeatColor(seat),
                        avatar = table.players.avatarOf(seat),
                        bot = table.isBot(seat),
                        live = seat == state.turn && !state.finished,
                        detail = best(state, seat),
                        linkBars = if (table.canEmote) table.linkBySeat[seat] ?: 0 else null,
                        frameId = table.players.frameOf(seat),
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun best(state: UrutState, seat: Int) =
    stringResource(R.string.urut_best, state.best[seat].let { if (it == 0) "–" else "$it" })

private fun ranking(state: UrutState): List<Int> = state.places().let { places -> places.indices.sortedBy { places[it] } }

@Composable
private fun ResultCard(table: UrutTable, state: UrutState, onExit: () -> Unit, onRestart: () -> Unit) {
    val places = state.places()
    val me = table.mySeat.takeIf { it >= 0 }
    val won = me != null && me == state.winner
    val note = rememberGameNote(GAME_ID, me, me?.let { places[it] }, null, won, state)
    ResultPanel(
        title = if (won) stringResource(R.string.finale_you_win) else stringResource(R.string.finale_wins, table.name(state.winner ?: 0)),
        won = won,
        detail = stringResource(R.string.urut_result_detail, state.cards),
        note = note, gameId = GAME_ID, mySeat = me,
        online = table.canEmote, grantKey = state,
        places = places,
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ranking(state).chunked(if (state.players > 4) 2 else 1).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { seat ->
                            Row(
                                Modifier.weight(1f).background(Theme.chip, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text("${places[seat]}", style = Theme.font(14, FontWeight.Black, Theme.ink))
                                SeatAvatar(table.players.avatarOf(seat), partySeatColor(seat), 18.dp, bot = table.isBot(seat))
                                Text(
                                    seatName(table, seat), style = Theme.font(12, FontWeight.Bold, Theme.ink),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                                )
                                Text(best(state, seat), style = Theme.font(12, FontWeight.Bold, Theme.muted), maxLines = 1)
                            }
                        }
                        if (row.size == 1 && state.players > 4) Spacer(Modifier.weight(1f))
                    }
                }
            }
        },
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

/** "Cara main"; the lobby shows it too, with the room's card count. */
@Composable
fun UrutRulesSheet(cards: Int, onDismiss: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).closeOnTap(onDismiss).padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth().clay(RoundedCornerShape(20.dp)).keepTaps().padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.urut_rules_title), style = Theme.font(20, FontWeight.Black, Theme.ink))
            Text(stringResource(R.string.urut_lobby_cards, cards), style = Theme.font(14, FontWeight.Black, Theme.accent))
            listOf(R.string.urut_rule_order, R.string.urut_rule_wrong, R.string.urut_rule_win, R.string.urut_rule_time, R.string.urut_rule_hint)
                .forEach { Text(stringResource(it), style = Theme.font(14, FontWeight.Bold, Theme.muted)) }
            PrimaryButton(stringResource(R.string.congklak_rules_close), onDismiss, Modifier.fillMaxWidth())
        }
    }
}
