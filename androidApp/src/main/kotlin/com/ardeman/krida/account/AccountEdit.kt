package com.ardeman.krida.account

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.ardeman.krida.R
import com.ardeman.krida.core.account.Avatar
import com.ardeman.krida.nearby.card
import com.ardeman.krida.nearby.frameList
import com.ardeman.krida.progress.PlusStore
import com.ardeman.krida.ui.PrimaryButton
import com.ardeman.krida.ui.SecondaryButton
import com.ardeman.krida.ui.Sounds
import com.ardeman.krida.ui.Theme
import com.ardeman.krida.ui.clayChip

private enum class AvatarTab { Emoji, Background }

/**
 * The frame stacks the profile and avatar cards in portrait and puts them side by side in landscape
 * (docs/mockups/profile.md). [onDone] leaves edit mode after a successful save or cancel.
 */
@Composable
fun RowScope.AccountEdit(user: Account.User, onDone: () -> Unit, onOpenPlus: () -> Unit) {
    val initial = remember(user.id, user.avatar, user.picture) {
        (Avatar.resolve(user.avatar, user.id, user.picture) as? Avatar.Resolved.Picture)?.emoji
            ?: Avatar.defaultMix(user.id).emoji
    }
    val plus = PlusStore.benefits
    var name by remember(user.id) { mutableStateOf(user.name) }
    var emoji by remember(user.id) { mutableStateOf(initial) }
    val hadGoogle = Avatar.isGooglePictureUrl(user.avatar)
    var useGoogle by remember(user.id) { mutableStateOf(hadGoogle) }
    var tab by remember { mutableStateOf(AvatarTab.Emoji) }
    val google = user.provider == "google" && Avatar.isGooglePictureUrl(user.picture)
    val canSave = name.trim().isNotEmpty() && !Account.savingProfile

    Column(
        Modifier.weight(1f).fillMaxHeight().card().padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        if (useGoogle && google) {
            AvatarBadge(user.picture, user.id, user.picture, 64.dp)
        } else {
            AvatarBadge(emoji.copy(animated = plus).encode(), user.id, size = 64.dp)
        }
        NameField(name, onChange = { name = it; Account.profileError = null })
        Text(
            stringResource(R.string.account_edit_hint),
            style = Theme.font(13, FontWeight.Bold, Theme.muted),
            textAlign = TextAlign.Center,
        )
        Account.profileError?.let { error ->
            val message = when (error) {
                Account.ProfileError.BadName -> R.string.account_edit_bad_name
                Account.ProfileError.BadAvatar -> R.string.account_edit_bad_avatar
                Account.ProfileError.Failed -> R.string.account_failed
            }
            Text(stringResource(message), style = Theme.font(13, FontWeight.Bold, Theme.error), textAlign = TextAlign.Center)
        }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val wide = Modifier.weight(1f)
            SecondaryButton(stringResource(R.string.nearby_cancel), onClick = onDone, tint = Theme.muted, modifier = wide)
            PrimaryButton(stringResource(R.string.account_edit_save), onClick = {
                // Only a new pick is sent, so a shape from an older app stays one until then.
                val google = useGoogle && google
                val avatar = if (google) Avatar.GOOGLE.takeUnless { hadGoogle } else emoji.encode().takeIf { hadGoogle || emoji.emoji != initial.emoji || emoji.background != initial.background }
                Account.saveProfile(name.trim(), avatar) { ok -> if (ok) onDone() }
            }, modifier = wide, enabled = canSave)
        }
    }
    AvatarPicker(
        Modifier.weight(1f).fillMaxHeight(),
        emoji = emoji.copy(animated = plus),
        selected = !useGoogle,
        plus = plus,
        onOpenPlus = onOpenPlus,
        tab = tab,
        onTab = { tab = it },
        onEmoji = { emoji = it; useGoogle = false; Account.profileError = null },
        googlePicture = user.picture.takeIf { google },
        useGoogle = useGoogle,
        onGoogle = { useGoogle = true; Account.profileError = null },
    )
}

@Composable
private fun NameField(value: String, onChange: (String) -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val clipped = value.take(24)
    BasicTextField(
        value = clipped,
        onValueChange = { onChange(it.take(24)) },
        singleLine = true,
        textStyle = Theme.font(16, FontWeight.Bold, Theme.ink),
        cursorBrush = SolidColor(Theme.accent),
        modifier = Modifier.fillMaxWidth(),
        decorationBox = { field ->
            // Row so the counter sits on the trailing edge (padding on the Box left a gap
            // after "n/24" because CenterEnd was inside end padding reserved for the counter).
            Row(
                Modifier
                    .height(44.dp)
                    .clip(shape)
                    .background(Theme.chip)
                    .border(2.dp, Theme.accent, shape)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { field() }
                Text(
                    "${clipped.length}/24",
                    style = Theme.font(13, FontWeight.Bold, Theme.muted),
                )
            }
        },
    )
}

@Composable
private fun AvatarPicker(
    modifier: Modifier,
    emoji: Avatar.Emoji,
    selected: Boolean,
    plus: Boolean,
    onOpenPlus: () -> Unit,
    tab: AvatarTab,
    onTab: (AvatarTab) -> Unit,
    onEmoji: (Avatar.Emoji) -> Unit,
    googlePicture: String?,
    useGoogle: Boolean,
    onGoogle: () -> Unit,
) {
    Column(modifier.card().padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.account_avatar), style = Theme.font(20, FontWeight.Black, Theme.ink))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AvatarTab.entries.forEach { t ->
                val on = t == tab
                val shape = RoundedCornerShape(20.dp)
                Box(
                    Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(shape)
                        .background(if (on) Theme.accent else Theme.chip)
                        .border(1.5.dp, if (on) Theme.accent else Theme.line, shape)
                        .clickable(role = Role.Button) { Sounds.play(Sounds.Effect.Tap); onTab(t) },
                    contentAlignment = Alignment.Center,
                ) {
                    val label = when (t) {
                        AvatarTab.Emoji -> R.string.account_avatar_emoji
                        AvatarTab.Background -> R.string.account_avatar_background
                    }
                    Text(stringResource(label), style = Theme.font(15, FontWeight.Bold, if (on) Color.White else Theme.muted), maxLines = 1)
                }
            }
        }
        Column(
            frameList(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (tab) {
                AvatarTab.Emoji -> {
                    if (!plus) PlusNote(onOpenPlus)
                    var theme by remember { mutableStateOf(Avatar.Theme.of(emoji.emoji)) }
                    ThemeRow(theme) { theme = it }
                    EmojiGrid(theme, emoji, selected, onEmoji)
                }
                AvatarTab.Background -> ColourGrid(emoji.background) { onEmoji(emoji.copy(background = it)) }
            }
        }
        if (googlePicture != null) {
            val shape = RoundedCornerShape(14.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(shape)
                    .background(Theme.surface)
                    .border(1.5.dp, if (useGoogle) Theme.accent else Theme.line, shape)
                    .clickable(role = Role.Button) { Sounds.play(Sounds.Effect.Tap); onGoogle() }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AvatarBadge(googlePicture, size = 28.dp)
                Text(stringResource(R.string.account_avatar_google), style = Theme.font(15, FontWeight.Bold, Theme.muted), maxLines = 1)
            }
        }
    }
}

@Composable
private fun AvatarChoiceGrid(
    count: Int,
    columns: Int,
    content: @Composable (index: Int, cell: Dp, badge: Dp) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Leave a little slack so rounding cannot clip the first/last cell.
        val cell = min(48.dp, (maxWidth - 2.dp) / columns)
        val badge = min(44.dp, cell - 4.dp)
        val rows = (0 until count).chunked(columns)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rows.forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    row.forEach { index -> content(index, cell, badge) }
                    repeat(columns - row.size) { Box(Modifier.size(cell)) }
                }
            }
        }
    }
}

/** Every avatar moves with Plus; a tap opens the Plus card. */
@Composable
private fun PlusNote(onOpenPlus: () -> Unit) = Text(
    stringResource(R.string.account_avatar_plus),
    style = Theme.font(13, FontWeight.Bold, Theme.accent),
    modifier = Modifier
        .fillMaxWidth()
        .clickable(role = Role.Button) { Sounds.play(Sounds.Effect.Tap); onOpenPlus() }
        .padding(vertical = 8.dp),
)

/** The emoji themes; one shows at a time. */
@Composable
private fun ThemeRow(current: Avatar.Theme, onChange: (Avatar.Theme) -> Unit) = Row(
    // Vertical room keeps the chips' shadows unclipped.
    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(6.dp),
) {
    Avatar.Theme.entries.forEach { theme ->
        val on = theme == current
        val label = when (theme) {
            Avatar.Theme.FACES -> R.string.account_avatar_faces
            Avatar.Theme.GESTURES -> R.string.account_avatar_gestures
            Avatar.Theme.ANIMALS -> R.string.account_avatar_animals
            Avatar.Theme.NATURE -> R.string.account_avatar_nature
            Avatar.Theme.FOOD -> R.string.account_avatar_food
            Avatar.Theme.PLAY -> R.string.account_avatar_play
            Avatar.Theme.TRAVEL -> R.string.account_avatar_travel
            Avatar.Theme.THINGS -> R.string.account_avatar_things
            Avatar.Theme.SYMBOLS -> R.string.account_avatar_symbols
        }
        val shown = remember { BringIntoViewRequester() }
        LaunchedEffect(on) { if (on) shown.bringIntoView() }
        Text(
            stringResource(label),
            style = Theme.font(13, FontWeight.ExtraBold, if (on) Theme.ink else Theme.muted),
            modifier = Modifier
                .bringIntoViewRequester(shown)
                .semantics { selected = on }
                .clayChip(RoundedCornerShape(16.dp), on)
                .clickable(role = Role.Tab) { Sounds.play(Sounds.Effect.Tap); onChange(theme) }
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun EmojiGrid(theme: Avatar.Theme, current: Avatar.Emoji, marked: Boolean, onPick: (Avatar.Emoji) -> Unit) {
    // Six across so a half-width card on Pixel XL / island-narrowed iPhones does not clip.
    AvatarChoiceGrid(theme.emoji.size, columns = 6) { place, cell, badge ->
        val index = theme.emoji[place]
        val choice = current.copy(emoji = index)
        val on = marked && choice == current
        val name = String(Character.toChars(Avatar.EMOJI[index].toInt(16)))
        Box(
            Modifier
                .size(cell)
                .semantics { contentDescription = name; selected = on }
                .clickable(role = Role.Button) { Sounds.play(Sounds.Effect.Tap); onPick(choice) },
            contentAlignment = Alignment.Center,
        ) {
            AvatarBadge(choice.encode(), size = if (on) badge - 6.dp else badge, ring = on)
        }
    }
}

@Composable
private fun ColourGrid(selected: Int, onPick: (Int) -> Unit) {
    AvatarChoiceGrid(Avatar.COLOUR_COUNT, columns = 7) { i, cell, badge ->
        val on = i == selected
        Box(
            Modifier
                .size(cell)
                .clickable(role = Role.Button) {
                    Sounds.play(Sounds.Effect.Tap); onPick(i)
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(if (on) badge - 6.dp else badge)
                    .then(if (on) Modifier.border(3.dp, Theme.accent, CircleShape) else Modifier)
                    .clip(CircleShape)
                    .background(Color(Avatar.COLOURS[i]))
                    .border(1.5.dp, Theme.line, CircleShape),
            )
        }
    }
}
