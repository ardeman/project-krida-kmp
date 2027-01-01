package com.ardeman.krida.kata

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.dp
import com.ardeman.krida.R
import com.ardeman.krida.account.SeatAvatar
import com.ardeman.krida.account.avatarOf
import com.ardeman.krida.account.frameOf
import com.ardeman.krida.ads.Ads
import com.ardeman.krida.core.games.KataCue
import com.ardeman.krida.core.games.KataCues
import com.ardeman.krida.core.games.KataEnd
import com.ardeman.krida.core.games.KataPhase
import com.ardeman.krida.core.games.KataRefusal
import com.ardeman.krida.core.games.KataRules
import com.ardeman.krida.core.games.KataState
import com.ardeman.krida.core.games.KataWords
import com.ardeman.krida.core.protocol.Krida
import com.ardeman.krida.ui.closeOnTap
import com.ardeman.krida.ui.keepTaps
import com.ardeman.krida.ui.partySeatColor
import com.ardeman.krida.ui.CircleIconButton
import com.ardeman.krida.ui.CountdownNotice
import com.ardeman.krida.ui.BoardPoints
import com.ardeman.krida.ui.EmoteHud
import com.ardeman.krida.ui.FinaleEntry
import com.ardeman.krida.ui.GameMusic
import com.ardeman.krida.ui.HostLeaveConfirm
import com.ardeman.krida.ui.LocalTallWindow
import com.ardeman.krida.ui.PassCover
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
import com.ardeman.krida.ui.clayInset
import com.ardeman.krida.ui.finalePush
import com.ardeman.krida.ui.gameInsets
import com.ardeman.krida.ui.rememberFinaleClock
import com.ardeman.krida.ui.rememberGameLifetime
import com.ardeman.krida.ui.rememberGameNote
import kotlin.random.Random
import kotlinx.coroutines.delay

private const val GAME_ID = "kata_berantai"

@Composable
private fun language() = LocalConfiguration.current.locales[0].language

@Composable
private fun categoryTitle(id: String) = KataWords.byId(id)?.title?.forLanguage(language()).orEmpty()

@Composable
private fun seatName(table: KataTable, seat: Int): String =
    if (seat == table.mySeat) stringResource(R.string.bot_you) else table.name(seat)

/** The menu card's picture: three words linked by their letters. Drawn, so no renderer runs. */
@Composable
fun KataPreview(modifier: Modifier = Modifier, onReady: () -> Unit = {}) {
    LaunchedEffect(Unit) { onReady() }
    Box(modifier.background(Theme.backdropBrush).padding(start = 14.dp, top = 12.dp)) {
        // One staggered row: the Start button covers the lower part of the card.
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("kucing", "gajah", "harimau").forEachIndexed { i, word ->
                Box(
                    Modifier.padding(top = (i * 8).dp).clay(RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 5.dp),
                ) { Text(linked(word, first = i > 0), style = Theme.font(19, FontWeight.Black, Theme.ink), maxLines = 1) }
            }
        }
    }
}

/** [word] with its last letter (and [first] letter) in the accent colour. */
private fun linked(word: String, first: Boolean = false) = buildAnnotatedString {
    val accent = SpanStyle(color = Theme.accent)
    if (first) withStyle(accent) { append(word.take(1)) } else append(word.take(1))
    append(word.drop(1).dropLast(1))
    withStyle(accent) { append(word.takeLast(1)) }
}

/** The last seconds of one's own turn are heard. */
private const val HURRY_SECONDS = 5

private fun playCue(cue: KataCue, category: String) {
    when (cue) {
        KataCue.DEAL -> Sounds.play(Sounds.Effect.Card)
        KataCue.TURN -> Sounds.play(Sounds.Effect.Turn)
        KataCue.LINK -> Sounds.play(Sounds.Effect.Link)
        KataCue.LIFE -> Sounds.play(Sounds.Effect.Life)
        KataCue.SAY_TURN -> Sounds.say(Sounds.Line.YourTurn)
        KataCue.SAY_LIFE -> Sounds.say(Sounds.Line.KataLife)
        KataCue.SAY_OUT -> Sounds.say(Sounds.Line.KataOut)
        KataCue.SAY_CATEGORY -> categoryLine(category)?.let { Sounds.say(it) }
        KataCue.SAY_WIN -> Sounds.say(Sounds.Line.Win)
        KataCue.SAY_LOSE -> Sounds.say(Sounds.Line.Lose)
    }
}

/** A category from a newer app version has no line. */
private fun categoryLine(id: String): Sounds.Line? = when (id) {
    "food" -> Sounds.Line.KataFood
    "animals" -> Sounds.Line.KataAnimals
    "plants" -> Sounds.Line.KataPlants
    "places" -> Sounds.Line.KataPlaces
    "things" -> Sounds.Line.KataThings
    "jobs" -> Sounds.Line.KataJobs
    "sports" -> Sounds.Line.KataSports
    "nature" -> Sounds.Line.KataNature
    else -> null
}

/**
 * This screen pads itself for the keyboard. Without this the system also pans the window to
 * show the text field, and the word card leaves the screen.
 */
@Composable
private fun KeyboardWithoutPan() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val before = window.attributes.softInputMode
        @Suppress("DEPRECATION")
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        onDispose { window.setSoftInputMode(before) }
    }
}

@Composable
fun KataScreen(table: KataTable, onExit: () -> Unit) {
    KeyboardWithoutPan()
    val lifetime = rememberGameLifetime(table) {
        table.leave()
        Sounds.stopGameAudio()
    }
    val state = table.state ?: return
    val me = table.mySeat
    val passing = me < 0
    val finished = state.phase == KataPhase.FINISHED
    val playing = state.phase == KataPhase.PLAY
    val mine = playing && table.isMine(state.turn)
    /** Changes with every accepted word and every round, never while a player is still thinking. */
    val turnKey = listOf(state.round, state.chain.size, state.phase, state.lives)

    var typed by remember { mutableStateOf("") }
    var seconds by remember { mutableIntStateOf(0) }
    var showRules by remember { mutableStateOf(false) }
    var confirmingLeave by remember { mutableStateOf(false) }
    /** One phone passed around: the clock waits until the next person has it. */
    var ready by remember(turnKey) { mutableStateOf(!passing || table.isBot(state.turn)) }
    val covered = passing && playing && !ready
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    GameMusic(Sounds.Music.KataBerantai)

    // The turn clock. The host's also opens rounds and ends the turn of a phone that stays silent.
    val turnConnected = table.isConnected(state.turn)
    LaunchedEffect(turnKey, ready, turnConnected, lifetime.active) {
        seconds = 0
        if (finished || covered || !lifetime.active) return@LaunchedEffect
        val total = if (playing) Krida.KATA_TURN_MS else Krida.KATA_INTRO_MS
        seconds = (total / 1000L).toInt()
        while (seconds > 0) {
            delay(1000L)
            seconds -= 1
            if (mine && seconds in 1..HURRY_SECONDS && lifetime.active) Sounds.play(Sounds.Effect.Step)
        }
        if (!lifetime.active) return@LaunchedEffect
        when {
            !playing -> table.openRound()
            mine -> table.giveUp()
            // Computers move on their own below; a dropped player gets the usual 15 seconds to return.
            table.isHost && !table.isBot(state.turn) && turnConnected -> {
                delay(Krida.KATA_LATE_MS)
                if (lifetime.active) table.endLateTurn()
            }
        }
    }
    val botTurn = playing && table.isBot(state.turn)
    LaunchedEffect(turnKey, botTurn, lifetime.active) {
        if (!botTurn || !table.isHost || !lifetime.active) return@LaunchedEffect
        delay(Random.nextLong(1_800L, 5_500L))
        if (lifetime.active) table.stepBot()
    }

    var before by remember { mutableStateOf(state) }
    LaunchedEffect(state) {
        val old = before
        before = state
        if (state.round != old.round || (state.chain.size > old.chain.size && table.isMine(old.turn))) typed = ""
        // A newer state cancels the cues still waiting.
        val cues = if (old === state) KataCues.opening(state) else KataCues.between(old, state, me)
        var now = 0L
        for (timed in cues) {
            delay(timed.atMs - now)
            now = timed.atMs
            if (!lifetime.active) return@LaunchedEffect
            playCue(timed.cue, state.category)
        }
    }
    LaunchedEffect(table.refused) { if (table.refused != null) Sounds.play(Sounds.Effect.Miss) }
    LaunchedEffect(mine, ready, finished) {
        if (mine && ready) runCatching { focus.requestFocus() }
        if (covered || finished) focusManager.clearFocus()
    }

    fun send() {
        if (mine && ready && lifetime.active) table.playWord(typed.trim())
    }

    val activity = LocalActivity.current
    fun exit() {
        lifetime.stop()
        activity?.let { Ads.afterGame(it, onExit) } ?: onExit()
    }
    fun requestExit() {
        focusManager.clearFocus()
        if (table.isHost && table.canEmote) confirmingLeave = true else exit()
    }
    BackHandler { if (confirmingLeave) confirmingLeave = false else requestExit() }

    val finale = rememberFinaleClock()
    val tall = LocalTallWindow.current
    Box(Modifier.fillMaxSize().background(Theme.backdropBrush).finalePush(finale)) {
        BoxWithConstraints(
            // The system shows its navigation bar with any keyboard, even a small floating one.
            Modifier.fillMaxSize().windowInsetsPadding(gameInsets.union(WindowInsets.navigationBars)).padding(horizontal = if (tall) 16.dp else 24.dp, vertical = 10.dp),
        ) {
            // A phone on its side with the keyboard up leaves room for one row and the word.
            val tight = maxHeight < 260.dp
            val roomy = maxHeight >= 420.dp
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!tight) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircleIconButton(R.drawable.ic_chevron_left, stringResource(R.string.congklak_back_to_menu), ::requestExit)
                        Column(Modifier.weight(1f).padding(start = 4.dp)) {
                            Text(
                                stringResource(R.string.kata_title), style = Theme.font(18, FontWeight.Black, Theme.ink),
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                stringResource(R.string.kata_round, state.round, categoryTitle(state.category)) + "\u00a0· " + kataLangName(state.lang),
                                style = Theme.font(12, FontWeight.Bold, Theme.muted), maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (table.canEmote) {
                            val you = stringResource(R.string.bot_you)
                            EmoteHud(
                                canEmote = true, emotes = table.emotes,
                                playerName = { seat -> if (seat == me) you else table.name(seat) },
                                onSend = table::sendEmote,
                            )
                        }
                        SoundToggles()
                        CircleIconButton(R.drawable.ic_help, stringResource(R.string.congklak_rules_title), {
                            focusManager.clearFocus()
                            showRules = true
                        })
                    }
                    Seats(table, state, perRow = if (tall && state.players > 5) 4 else 8)
                }
                WordCard(table, state, seconds, tight, roomy, Modifier.weight(1f).fillMaxWidth(), ::requestExit)
                if (!finished) {
                    if (!passing && !state.isAlive(me)) {
                        Text(
                            stringResource(R.string.kata_you_out), style = Theme.font(14, FontWeight.Bold, Theme.muted),
                            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        )
                    } else {
                        Entry(
                            table, state, typed, enabled = mine && ready, focus = focus,
                            onType = {
                                // The keyboard stays up between turns, but only the player whose turn it is types.
                                if (mine && ready) {
                                    typed = it.take(KataWords.MAX_WORD_LENGTH)
                                    table.clearRefused()
                                }
                            },
                            onSend = ::send, onGiveUp = { if (mine && ready) table.giveUp() },
                        )
                    }
                }
            }
        }

        if (covered) PassCover(table.name(state.turn), partySeatColor(state.turn)) { ready = true }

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

        if (finished) {
            val places = state.places()
            val winners = state.winners()
            val entries = places.indices.sortedWith(compareBy({ places[it] }, { if (it == me) 0 else 1 })).take(3)
                .map { FinaleEntry(seatName(table, it), partySeatColor(it), it == me) }
            val shared = if (winners.size > 1) stringResource(R.string.penyusup_shared_win) else null
            WinFinaleGate(finale, entries, shared) {
                ResultOverlay(table, state, onExit = ::requestExit) {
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
        if (showRules) KataRulesSheet(state.lang) { showRules = false }
    }
}

@Composable
private fun Seats(table: KataTable, state: KataState, perRow: Int) {
    val spots = remember { mutableStateMapOf<Int, Offset>() }
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.onGloballyPositioned {
            val p = it.positionInWindow()
            origin = Offset(p.x, p.y)
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            (0 until state.players).chunked(perRow).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { seat ->
                        Column(
                            Modifier.weight(1f)
                                .onGloballyPositioned {
                                    val p = it.positionInWindow()
                                    spots[seat] = Offset(
                                        p.x - origin.x + it.size.width / 2f,
                                        p.y - origin.y + it.size.height / 2f,
                                    )
                                }
                                .then(
                                    if (table.canEmote) Modifier.clickable { table.sendPoint(seat) }
                                    else Modifier,
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            PlayerSeat(
                                name = seatName(table, seat),
                                color = partySeatColor(seat),
                                avatar = table.players.avatarOf(seat),
                                bot = table.isBot(seat),
                                live = seat == state.turn && state.phase != KataPhase.FINISHED,
                                linkBars = if (table.canEmote) table.linkBySeat[seat] ?: 0 else null,
                                dimmed = !state.isAlive(seat),
                                frameId = table.players.frameOf(seat),
                            )
                            Hearts(state.lives[seat], KataRules.startLives(state.players), Modifier.padding(top = 3.dp))
                        }
                    }
                }
            }
        }
        BoardPoints(
            points = table.points,
            players = table.players,
            nameOf = { seat -> table.name(seat) },
            colorOf = { seat -> partySeatColor(seat) },
            at = { seat -> spots[seat] },
        )
    }
}

@Composable
private fun Hearts(lives: Int, total: Int, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.kata_lives, lives)
    Row(modifier.semantics { contentDescription = label }, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        repeat(total) { i ->
            Icon(
                painterResource(R.drawable.ic_heart), contentDescription = null,
                tint = if (i < lives) Theme.error else Theme.muted.copy(alpha = 0.3f),
                modifier = Modifier.size(12.dp),
            )
        }
    }
}

/** The word to continue from, whose turn it is and the clock; between rounds, the new category. */
@Composable
private fun WordCard(
    table: KataTable,
    state: KataState,
    seconds: Int,
    tight: Boolean,
    roomy: Boolean,
    modifier: Modifier,
    onBack: () -> Unit,
) {
    val intro = state.phase == KataPhase.INTRO
    val mine = table.mySeat == state.turn
    val total = ((if (intro) Krida.KATA_INTRO_MS else Krida.KATA_TURN_MS) / 1000L).toInt()
    Row(
        modifier.clay(RoundedCornerShape(20.dp)).padding(horizontal = 14.dp, vertical = if (tight) 4.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // The header is gone in a tight window, so the way out moves here.
        if (tight) CircleIconButton(R.drawable.ic_chevron_left, stringResource(R.string.congklak_back_to_menu), onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).semantics { liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (roomy) 6.dp else 2.dp),
        ) {
            if (intro) {
                if (state.ended != null) Ended(table, state)
                val fresh = stringResource(R.string.kata_new_category)
                Text(if (tight) fresh + " · " + kataLangName(state.lang) else fresh, style = Theme.font(12, FontWeight.Bold, Theme.muted))
                Text(
                    categoryTitle(state.category), style = Theme.font(if (roomy) 26 else 20, FontWeight.Black, Theme.accent),
                    textAlign = TextAlign.Center,
                )
                Text(stringResource(R.string.kata_first_word, state.opener), style = Theme.font(15, FontWeight.Bold, Theme.ink), textAlign = TextAlign.Center)
                Text(
                    if (mine) stringResource(R.string.kata_you_start) else stringResource(R.string.kata_starts, table.name(state.turn)),
                    style = Theme.font(13, FontWeight.Bold, Theme.muted),
                )
            } else {
                val trail = listOf(state.opener) + state.chain.map { it.word }
                if (roomy && trail.size > 1) {
                    Text(
                        trail.dropLast(1).takeLast(4).joinToString(" → "), style = Theme.font(13, FontWeight.Bold, Theme.muted),
                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (tight) Text(categoryTitle(state.category) + " · " + kataLangName(state.lang), style = Theme.font(12, FontWeight.Bold, Theme.muted), maxLines = 1)
                Text(linked(state.word), style = Theme.font(if (roomy) 34 else 26, FontWeight.Black, Theme.ink), textAlign = TextAlign.Center)
                Text(
                    stringResource(R.string.kata_next_letter, state.letter.uppercase()),
                    style = Theme.font(15, FontWeight.Black, Theme.accent),
                )
                if (!tight) Text(
                    if (mine) stringResource(R.string.kata_your_turn) else stringResource(R.string.kata_their_turn, table.name(state.turn)),
                    style = Theme.font(13, FontWeight.Bold, if (mine) Theme.ink else Theme.muted),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        TurnTimer(seconds, total, auto = false, onResume = {}, size = 44.dp)
    }
}

/** How the last round ended. */
@Composable
private fun Ended(table: KataTable, state: KataState) {
    val seat = state.endedSeat
    val line = when {
        state.ended == KataEnd.DEAD_END || seat == null -> stringResource(R.string.kata_dead_end)
        seat == table.mySeat -> stringResource(R.string.kata_you_missed)
        else -> stringResource(R.string.kata_missed, table.name(seat))
    }
    Text(line, style = Theme.font(14, FontWeight.Black, Theme.error), textAlign = TextAlign.Center)
    state.example?.let {
        Text(stringResource(R.string.kata_example, it), style = Theme.font(12, FontWeight.Bold, Theme.muted), textAlign = TextAlign.Center)
    }
}

@Composable
private fun refusalText(refused: KataRefused, letter: String): String? = when (refused.reason) {
    KataRefusal.EMPTY -> stringResource(R.string.kata_refused_empty)
    KataRefusal.LETTER -> stringResource(R.string.kata_refused_letter, refused.word, letter)
    KataRefusal.USED -> stringResource(R.string.kata_refused_used, refused.word)
    KataRefusal.CATEGORY -> stringResource(R.string.kata_refused_category, refused.word)
    KataRefusal.UNKNOWN -> stringResource(R.string.kata_refused_unknown, refused.word)
    // A second tap or a word that crossed the end of the turn: the table already shows why.
    else -> null
}

/**
 * The text field stays up between turns so the keyboard does not jump; what is
 * typed outside one's own turn is ignored.
 */
@Composable
private fun Entry(
    table: KataTable,
    state: KataState,
    typed: String,
    enabled: Boolean,
    focus: FocusRequester,
    onType: (String) -> Unit,
    onSend: () -> Unit,
    onGiveUp: () -> Unit,
) {
    val letter = state.letter.uppercase()
    val hint = stringResource(R.string.kata_placeholder, letter)
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(14.dp)
    val error = table.refused?.let { refusalText(it, letter) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            error.orEmpty(), style = Theme.font(13, FontWeight.Bold, Theme.error), maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.height(18.dp).semantics { liveRegion = LiveRegionMode.Assertive },
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton(stringResource(R.string.kata_give_up), onGiveUp, Modifier.alpha(if (enabled) 1f else 0.45f), tint = Theme.muted)
            BasicTextField(
                value = typed,
                onValueChange = onType,
                singleLine = true,
                textStyle = Theme.font(18, FontWeight.Bold, Theme.ink),
                cursorBrush = SolidColor(Theme.accent),
                interactionSource = source,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Send,
                ),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
                modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = hint },
                decorationBox = { field ->
                    Box(
                        Modifier.fillMaxWidth().height(48.dp).clayInset(shape, Theme.chip)
                            .then(if (focused && enabled) Modifier.border(2.dp, Theme.accent, shape) else Modifier)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (typed.isEmpty() && state.phase == KataPhase.PLAY) {
                            Text("$letter…", style = Theme.font(18, FontWeight.Bold, Theme.muted.copy(alpha = 0.6f)), maxLines = 1)
                        }
                        field()
                    }
                },
            )
            PrimaryButton(stringResource(R.string.kata_send), onSend, enabled = enabled && typed.isNotBlank())
        }
    }
}

@Composable
private fun ResultOverlay(table: KataTable, state: KataState, onExit: () -> Unit, onRestart: () -> Unit) {
    val winners = state.winners()
    val places = state.places()
    val me = table.mySeat.takeIf { it >= 0 }
    val won = me != null && me in winners
    val title = when {
        winners.size > 1 && won -> stringResource(R.string.penyusup_shared_win)
        winners.size > 1 -> stringResource(R.string.penyusup_shared_names, winners.joinToString(", ") { table.name(it) })
        won -> stringResource(R.string.finale_you_win)
        else -> stringResource(R.string.finale_wins, table.name(winners.first()))
    }
    val note = rememberGameNote(GAME_ID, me, me?.let { places[it] }, null, won, state)
    ResultPanel(
        title = title, won = won,
        detail = stringResource(R.string.kata_result_detail, state.round),
        note = note, gameId = GAME_ID, mySeat = me,
        online = table.canEmote, grantKey = state,
        places = places,
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                places.indices.sortedBy { places[it] }.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { seat ->
                            Row(
                                Modifier.weight(1f).background(Theme.chip, RoundedCornerShape(10.dp)).padding(horizontal = 6.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text("${places[seat]}", style = Theme.font(14, FontWeight.Black, Theme.ink))
                                SeatAvatar(table.players.avatarOf(seat), partySeatColor(seat), 18.dp, bot = table.isBot(seat))
                                Text(
                                    seatName(table, seat), style = Theme.font(12, FontWeight.Bold, Theme.ink),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                                )
                                Hearts(state.lives[seat], state.lives[seat])
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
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

/** "Cara main"; the lobby shows it too. [lang] adds which words this room takes. */
@Composable
fun KataRulesSheet(lang: String? = null, onDismiss: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).closeOnTap(onDismiss).padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth().clay(RoundedCornerShape(20.dp)).keepTaps().padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.kata_rules_title), style = Theme.font(20, FontWeight.Black, Theme.ink))
            lang?.let {
                Text(
                    kataLangLine(it),
                    style = Theme.font(14, FontWeight.Black, Theme.accent),
                )
            }
            listOf(
                R.string.kata_rule_word,
                R.string.kata_rule_category,
                R.string.kata_rule_time,
                R.string.kata_rule_round,
                R.string.kata_rule_win,
                R.string.kata_rule_list,
            ).forEach { Text(stringResource(it), style = Theme.font(14, FontWeight.Bold, Theme.muted)) }
            PrimaryButton(stringResource(R.string.congklak_rules_close), onDismiss, Modifier.fillMaxWidth())
        }
    }
}

fun kataLangLabel(lang: String): Int = when (lang) {
    com.ardeman.krida.core.games.KataLang.ID -> R.string.kata_lang_id
    com.ardeman.krida.core.games.KataLang.EN -> R.string.kata_lang_en
    else -> R.string.kata_lang_both
}

/** The words a room takes, readable without the setting's label: "Both" is spelled out. */
@Composable
fun kataLangName(lang: String): String =
    stringResource(if (kataLangLabel(lang) == R.string.kata_lang_both) R.string.kata_lang_mixed else kataLangLabel(lang))

/** "Words: Indonesian", for the lobby and the rules. */
@Composable
fun kataLangLine(lang: String): String = stringResource(R.string.kata_lang) + ": " + kataLangName(lang)
