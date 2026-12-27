package com.ardeman.krida.werewolf

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ardeman.krida.R
import com.ardeman.krida.ui.Sounds
import com.ardeman.krida.core.games.WerewolfNightCard
import com.ardeman.krida.core.games.WerewolfRole
import com.ardeman.krida.ui.PassCover
import com.ardeman.krida.ui.PrimaryButton
import com.ardeman.krida.ui.Theme
import com.ardeman.krida.ui.clay
import com.ardeman.krida.ui.gameInsets
import com.ardeman.krida.ui.partySeatColor
import kotlinx.coroutines.delay

/** Every role keeps the phone at least this long, so a quick turn does not give a villager away. */
private const val HOLD_MS = 5_000L

/**
 * One person's night on a shared phone, behind the pass cover. Every role gets the same layout and
 * colours, and everyone picks somebody: seen from across the table, no turn looks different.
 */
@Composable
internal fun NightCard(table: WerewolfTable, card: WerewolfNightCard, day: Int) {
    var open by remember(day, card.seat) { mutableStateOf(false) }
    if (!open) {
        PassCover(table.name(card.seat), partySeatColor(card.seat), stringResource(R.string.penyusup_no_peek)) { open = true }
        return
    }
    var pick by remember(day, card.seat) { mutableStateOf<Int?>(null) }
    var heal by remember(day, card.seat) { mutableStateOf(false) }
    var held by remember(day, card.seat) { mutableStateOf(false) }
    LaunchedEffect(day, card.seat) {
        delay(HOLD_MS)
        held = true
    }
    val seer = card.acts && card.role == WerewolfRole.SEER
    val witch = card.acts && card.role == WerewolfRole.WITCH
    // The seer learns the role at the first tap, so that pick stands.
    val choosable = !(seer && pick != null) && !(witch && !card.canPoison)
    Box(
        Modifier.fillMaxSize().background(Theme.backdropBrush).pointerInput(Unit) { detectTapGestures { } }
            .windowInsetsPadding(gameInsets).padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 460.dp).fillMaxWidth().clay(RoundedCornerShape(20.dp)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Line("${table.name(card.seat)} · ${stringResource(R.string.werewolf_role_title)}")
                Text(roleLabel(card.role), style = Theme.font(24, FontWeight.Black, Theme.ink), maxLines = 1)
                Box(Modifier.heightIn(min = 58.dp)) { Line(roleBlurb(card.role)) }
                Box(Modifier.height(44.dp), contentAlignment = Alignment.CenterStart) {
                    if (card.canHeal) {
                        Choice(stringResource(R.string.werewolf_heal), heal, Modifier.fillMaxWidth()) { heal = !heal }
                    } else if (card.role == WerewolfRole.WEREWOLF) {
                        Line(
                            if (card.mates.isEmpty()) stringResource(R.string.pass_wolf_alone)
                            else stringResource(R.string.pass_wolf_mates, card.mates.mapIndexed { i, mate ->
                                val chosen = card.matePicks[i]
                                if (chosen < 0) table.name(mate) else "${table.name(mate)} → ${table.name(chosen)}"
                            }.joinToString()),
                        )
                    }
                }
                Text(
                    stringResource(if (!card.acts) R.string.pass_suspect else if (witch) R.string.werewolf_poison_someone else promptForRole(card.role)),
                    style = Theme.font(17, FontWeight.Black, Theme.ink), maxLines = 2,
                )
                // Some roles may not pick everyone; the card keeps one height so that does not show.
                val rows = (table.latest.living().size + 1) / 2
                Column(Modifier.height((rows * 52 - 8).dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    card.targets.chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { seat ->
                                Choice("${seat + 1}  ${table.name(seat)}", pick == seat, Modifier.weight(1f), enabled = choosable) {
                                    pick = if (witch && pick == seat) null else seat
                                }
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.CenterStart) {
                    pick?.let {
                        Text(
                            if (seer) "${table.name(it)}: ${roleLabel(table.peek(it))}"
                            else stringResource(R.string.pass_your_pick, table.name(it)),
                            style = Theme.font(15, FontWeight.Black, Theme.ink), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            PrimaryButton(
                stringResource(R.string.pass_night_done),
                { table.finishNight(pick ?: -1, heal) },
                Modifier.fillMaxWidth(), enabled = held && (pick != null || !card.needsPick),
            )
        }
    }
}

@Composable
private fun Line(text: String) = Text(text, style = Theme.font(14, FontWeight.Bold, Theme.muted))

@Composable
private fun Choice(text: String, on: Boolean, modifier: Modifier, enabled: Boolean = true, onTap: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier.height(44.dp).clip(shape).background(Theme.chip)
            .border(2.dp, if (on) Theme.accent else Color.Transparent, shape)
            .clickable(enabled = enabled, role = Role.Button) { Sounds.play(Sounds.Effect.Tap); onTap() }
            .semantics { selected = on }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) { Text(text, style = Theme.font(14, FontWeight.Bold, Theme.ink), maxLines = 1, overflow = TextOverflow.Ellipsis) }
}
