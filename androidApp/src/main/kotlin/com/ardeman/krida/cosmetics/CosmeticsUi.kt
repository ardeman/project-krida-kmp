package com.ardeman.krida.cosmetics

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.material3.Icon
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.heightIn
import com.ardeman.krida.R
import com.ardeman.krida.account.Account
import com.ardeman.krida.ads.Ads
import com.ardeman.krida.core.progress.Cosmetics
import com.ardeman.krida.core.progress.CosmeticsEngine
import com.ardeman.krida.core.progress.Plus
import com.ardeman.krida.core.progress.Season
import com.ardeman.krida.core.protocol.Krida
import com.ardeman.krida.nearby.NearbyFrame
import com.ardeman.krida.progress.Progress
import com.ardeman.krida.ui.Clay
import com.ardeman.krida.ui.Language
import com.ardeman.krida.ui.LocalTallWindow
import com.ardeman.krida.ui.PrimaryButton
import com.ardeman.krida.ui.SecondaryButton
import com.ardeman.krida.ui.Sounds
import com.ardeman.krida.ui.Theme
import com.ardeman.krida.ui.clay
import com.ardeman.krida.ui.clayChip

private enum class ShopTab { Shop, Locker }

@Composable
fun CosmeticsScreen(onBack: () -> Unit, onSignIn: () -> Unit, onOpenCups: (() -> Unit)? = null) {
    var tab by remember { mutableStateOf(ShopTab.Shop) }
    var filter by remember { mutableStateOf(Cosmetics.Filter.ALL) }
    var confirmId by remember { mutableStateOf<String?>(null) }
    val tall = LocalTallWindow.current
    val stars = Progress.state.stars
    val prizePoints = Account.prizePoints
    NearbyFrame(
        title = stringResource(R.string.shop_title),
        subtitle = if (prizePoints > 0) {
            stringResource(R.string.shop_subtitle_with_prizes, stars, prizePoints)
        } else {
            stringResource(R.string.shop_subtitle, stars)
        },
        online = true,
        backLabel = stringResource(R.string.congklak_back),
        onBack = onBack,
        scrolls = false,
    ) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // The Shop / Locker bar sits on top, full width, on both tabs: switching never moves it.
            Row(
                Modifier
                    .fillMaxWidth()
                    .clay(RoundedCornerShape(12.dp), Theme.chip, Clay.Tile)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                ShopTab.entries.forEach { t ->
                    val on = tab == t
                    val label = when (t) {
                        ShopTab.Shop -> stringResource(R.string.shop_tab_shop)
                        ShopTab.Locker -> stringResource(R.string.shop_tab_locker)
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .height(36.dp)
                            .then(
                                if (on) Modifier.clay(RoundedCornerShape(10.dp), Theme.raised, Clay.Tile)
                                else Modifier,
                            )
                            .clickable(role = Role.Tab) {
                                Sounds.play(Sounds.Effect.Tap)
                                tab = t
                                confirmId = null
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, style = Theme.font(14, FontWeight.Bold, if (on) Theme.ink else Theme.muted))
                    }
                }
            }
            if (tall && tab == ShopTab.Shop) PlusCard(wide = false, onSignIn = onSignIn, onOpenCups = onOpenCups)
            Row(
                Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!tall && tab == ShopTab.Shop) PlusCard(wide = true, onSignIn = onSignIn, onOpenCups = onOpenCups)
                Column(
                    Modifier.weight(1f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
            FilterRow(filter) { filter = it; confirmId = null }
            val catalog = Cosmetics.forFilter(filter).let { list ->
                if (tab == ShopTab.Locker) list.filter { CosmeticsStore.owns(it.id) } else list
            }
            var cardHeight by remember(filter, tab) { mutableStateOf(0.dp) }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = if (tall) 140.dp else 160.dp),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                // Room inside the grid's clip for the cards' clay shadows.
                contentPadding = PaddingValues(top = 6.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(catalog, key = { it.id }) { item ->
                    CosmeticsCard(
                        item = item,
                        locker = tab == ShopTab.Locker,
                        confirming = confirmId == item.id,
                        onConfirmToggle = {
                            confirmId = if (confirmId == item.id) null else item.id
                        },
                        onBuy = {
                            if (CosmeticsStore.buy(item.id)) confirmId = null
                        },
                        onEquip = { CosmeticsStore.equip(item.id) },
                        minHeight = cardHeight,
                        onMeasured = { if (it > cardHeight) cardHeight = it },
                    )
                }
            }
                }
            }
        }
    }
}

@Composable
private fun FilterRow(current: Cosmetics.Filter, onChange: (Cosmetics.Filter) -> Unit) {
    Row(
        // Scrolls inside the column's width; vertical room keeps the chips' shadows unclipped.
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cosmetics.Filter.entries.forEach { f ->
            val label = filterLabel(f)
            Text(
                label,
                style = Theme.font(12, FontWeight.ExtraBold, if (current == f) Theme.ink else Theme.muted),
                modifier = Modifier
                    .clayChip(RoundedCornerShape(16.dp), current == f)
                    .clickable(role = Role.Tab) { Sounds.play(Sounds.Effect.Tap); onChange(f) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun CosmeticsCard(
    item: Cosmetics.Item,
    locker: Boolean,
    confirming: Boolean,
    onConfirmToggle: () -> Unit,
    onBuy: () -> Unit,
    onEquip: () -> Unit,
    minHeight: Dp,
    onMeasured: (Dp) -> Unit,
) {
    val density = LocalDensity.current
    val owned = CosmeticsStore.owns(item.id)
    val equipped = CosmeticsStore.equipped(item.slot) == item.id
    val stars = Progress.state.stars
    val short = CosmeticsEngine.starsShort(CosmeticsStore.state, stars, item.id)
    Column(
        Modifier
            .fillMaxWidth()
            // Every card takes the height of the tallest one shown, so the grid stays even.
            .heightIn(min = minHeight)
            .onSizeChanged { onMeasured(with(density) { it.height.toDp() }) }
            .clay(RoundedCornerShape(14.dp), Theme.surface, Clay.Tile)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ItemPreview(item)
        // What the item dresses: several slots share a name ("Classic"), so say which.
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                slotLabel(item.slot),
                style = Theme.font(11, FontWeight.Bold, Theme.muted),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            Text(
                itemTitle(item.id),
                style = Theme.font(13, FontWeight.ExtraBold, Theme.ink),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
        when {
            item.price == Cosmetics.Price.PLUS && !owned -> {
                Text(
                    stringResource(R.string.plus_title),
                    style = Theme.font(12, FontWeight.ExtraBold, Theme.accent),
                    textAlign = TextAlign.Center,
                )
                Text(
                    stringResource(R.string.shop_coming_plus),
                    style = Theme.font(11, FontWeight.Bold, Theme.muted),
                    textAlign = TextAlign.Center,
                )
            }
            item.price == Cosmetics.Price.PLUS && owned -> {
                if (equipped) {
                    Text(
                        stringResource(R.string.shop_equipped),
                        style = Theme.font(12, FontWeight.ExtraBold, Theme.accent),
                    )
                } else {
                    SecondaryButton(stringResource(R.string.shop_equip), onEquip, height = 34.dp)
                }
            }
            item.price == Cosmetics.Price.TESTER && !owned -> {
                Text(
                    stringResource(R.string.shop_tester_reward),
                    style = Theme.font(11, FontWeight.Bold, Theme.muted),
                    textAlign = TextAlign.Center,
                )
            }
            item.price == Cosmetics.Price.SEASON && !owned -> {
                Text(
                    stringResource(R.string.shop_season_reward),
                    style = Theme.font(11, FontWeight.Bold, Theme.muted),
                    textAlign = TextAlign.Center,
                )
            }
            locker || owned -> {
                if (equipped) {
                    Text(
                        stringResource(R.string.shop_equipped),
                        style = Theme.font(12, FontWeight.ExtraBold, Theme.accent),
                    )
                } else {
                    SecondaryButton(stringResource(R.string.shop_equip), onEquip, height = 34.dp)
                }
            }
            confirming -> {
                Text(
                    stringResource(R.string.shop_buy_confirm, item.stars),
                    style = Theme.font(11, FontWeight.Bold, Theme.muted),
                    textAlign = TextAlign.Center,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SecondaryButton(stringResource(R.string.shop_cancel), onConfirmToggle, height = 34.dp)
                    PrimaryButton(stringResource(R.string.shop_buy), onBuy, height = 34.dp)
                }
            }
            else -> {
                if (short > 0) {
                    Text(
                        stringResource(R.string.shop_need_more, short),
                        style = Theme.font(11, FontWeight.Bold, Theme.muted),
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        stringResource(R.string.shop_price_stars, item.stars),
                        style = Theme.font(12, FontWeight.ExtraBold, Theme.muted),
                    )
                } else {
                    PrimaryButton(
                        stringResource(R.string.shop_price_stars, item.stars),
                        onConfirmToggle,
                        height = 34.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun ItemPreview(item: Cosmetics.Item) {
    val fill = previewColor(item.id)
    Box(
        Modifier
            .size(56.dp)
            .background(Theme.chip, RoundedCornerShape(14.dp))
            .padding(8.dp),
        contentAlignment = Alignment.Center,
    ) {
        when (item.slot) {
            Cosmetics.Slot.FRAME -> Box(
                Modifier
                    .fillMaxSize()
                    .border(3.dp, fill ?: Theme.border, CircleShape)
                    .padding(4.dp)
                    .background(Theme.accent, CircleShape),
            )
            Cosmetics.Slot.TITLE -> Text(
                if (item.id == Season.TITLE) "100" else "—",
                style = Theme.font(18, FontWeight.Black, Theme.ink),
            )
            Cosmetics.Slot.EMOTES -> Text("👍", style = Theme.font(22))
            else -> Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.4f)
                    .background(fill ?: Theme.tan, RoundedCornerShape(8.dp)),
            )
        }
    }
}

private fun previewColor(id: String): Color? {
    val rgb = Cosmetics.previewRgb(id) ?: return null
    return Color(rgb[0], rgb[1], rgb[2])
}

@Composable
private fun slotLabel(slot: Cosmetics.Slot): String = stringResource(
    when (slot) {
        Cosmetics.Slot.FRAME -> R.string.shop_filter_frame
        Cosmetics.Slot.TITLE -> R.string.shop_filter_title
        Cosmetics.Slot.EMOTES -> R.string.shop_filter_emotes
        Cosmetics.Slot.DICE -> R.string.shop_slot_dice
        Cosmetics.Slot.CONGKLAK_BOARD -> R.string.shop_slot_congklak_board
        Cosmetics.Slot.CONGKLAK_SEEDS -> R.string.shop_slot_congklak_seeds
        Cosmetics.Slot.LUDO_PAWNS -> R.string.shop_slot_ludo_pawns
        Cosmetics.Slot.ULAR_BOARD -> R.string.shop_slot_ular_board
        Cosmetics.Slot.GAPLE_TILES -> R.string.shop_slot_gaple_tiles
        Cosmetics.Slot.KAPAL_SHIPS -> R.string.shop_slot_kapal_ships
        Cosmetics.Slot.BALOK_PIECES -> R.string.shop_slot_balok_pieces
        Cosmetics.Slot.WEREWOLF_RING -> R.string.shop_slot_werewolf_ring
    },
)

@Composable
private fun filterLabel(f: Cosmetics.Filter): String = stringResource(
    when (f) {
        Cosmetics.Filter.ALL -> R.string.shop_filter_all
        Cosmetics.Filter.CONGKLAK -> R.string.congklak_title
        Cosmetics.Filter.LUDO -> R.string.ludo_title
        Cosmetics.Filter.ULAR -> R.string.ular_title
        Cosmetics.Filter.GAPLE -> R.string.gaple_title
        Cosmetics.Filter.KAPAL -> R.string.perang_kapal_title
        Cosmetics.Filter.BALOK -> R.string.balok_title
        Cosmetics.Filter.WEREWOLF -> R.string.werewolf_title
        Cosmetics.Filter.FRAME -> R.string.shop_filter_frame
        Cosmetics.Filter.TITLE -> R.string.shop_filter_title
        Cosmetics.Filter.EMOTES -> R.string.shop_filter_emotes
    },
)

@Composable
fun itemTitle(id: String): String = stringResource(
    when (id) {
        "frame_default" -> R.string.shop_item_frame_default
        "frame_gold" -> R.string.shop_item_frame_gold
        "frame_seed" -> R.string.shop_item_frame_seed
        "frame_plus" -> R.string.shop_item_frame_plus
        "frame_season" -> R.string.shop_item_frame_season
        "frame_tester" -> R.string.shop_item_frame_tester
        "title_none" -> R.string.shop_item_title_none
        "title_top100" -> R.string.shop_item_title_top100
        "title_cup" -> R.string.shop_item_title_cup
        "emotes_default" -> R.string.shop_item_emotes_default
        "emotes_ramai" -> R.string.shop_item_emotes_ramai
        "emotes_plus" -> R.string.shop_item_emotes_plus
        "dice_classic" -> R.string.shop_item_dice_classic
        "dice_ocean" -> R.string.dice_ocean
        "dice_orchid" -> R.string.dice_orchid
        "dice_gold" -> R.string.shop_item_dice_gold
        "congklak_board_teak" -> R.string.shop_item_congklak_board_teak
        "congklak_board_ebony" -> R.string.shop_item_congklak_board_ebony
        "congklak_seeds_classic" -> R.string.shop_item_congklak_seeds_classic
        "congklak_seeds_jade" -> R.string.shop_item_congklak_seeds_jade
        "ludo_pawn_classic" -> R.string.shop_item_ludo_pawn_classic
        "ludo_pawn_clay" -> R.string.shop_item_ludo_pawn_clay
        "ular_board_classic" -> R.string.shop_item_ular_board_classic
        "ular_board_batik" -> R.string.shop_item_ular_board_batik
        "gaple_tile_classic" -> R.string.shop_item_gaple_tile_classic
        "gaple_tile_ivory" -> R.string.shop_item_gaple_tile_ivory
        "kapal_ship_classic" -> R.string.shop_item_kapal_ship_classic
        "kapal_ship_pinisi" -> R.string.shop_item_kapal_ship_pinisi
        "balok_classic" -> R.string.shop_item_balok_classic
        "balok_candy" -> R.string.shop_item_balok_candy
        "werewolf_village_classic" -> R.string.shop_item_werewolf_classic
        "werewolf_village_dusk" -> R.string.shop_item_werewolf_dusk
        else -> R.string.shop_title
    },
)

/** Offer until the relay reports a verified subscription. A store receipt alone never flips this. */
private enum class PlusCardStatus { Offer, Active, Grace }

@Composable
private fun PlusCard(wide: Boolean, onSignIn: () -> Unit, onOpenCups: (() -> Unit)? = null) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val signedIn = Account.user != null
    val store = com.ardeman.krida.progress.PlusStore
    val trial = store.onTrial
    val adsRemoved = Ads.removed && !trial
    val plusPrice = Ads.plusPrice
    val yearlyPrice = Ads.yearlyPrice
    val stars = Plus.MONTHLY_STARS
    // Offer / Active / Grace come from the relay — never from a store receipt alone.
    val status = when (store.status) {
        Plus.Status.ACTIVE -> PlusCardStatus.Active
        Plus.Status.GRACE -> PlusCardStatus.Grace
        else -> PlusCardStatus.Offer
    }
    var restoreNote by remember { mutableStateOf<String?>(null) }
    var trialFailed by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val subscribed = status != PlusCardStatus.Offer
    Column(
        Modifier
            .then(if (wide) Modifier.width(280.dp).fillMaxHeight() else Modifier.fillMaxWidth())
            .clay(RoundedCornerShape(20.dp), Theme.surface, Clay.Card)
            .then(if (wide) Modifier.verticalScroll(scroll) else Modifier)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.size(36.dp).clay(CircleShape, Theme.gold, Clay.Tile),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_crown), contentDescription = null, tint = Theme.inkOnLight, modifier = Modifier.size(20.dp))
            }
            Text(
                stringResource(if (subscribed) R.string.plus_active else if (trial) R.string.plus_trial_on else R.string.plus_title),
                style = Theme.font(18, FontWeight.ExtraBold, Theme.ink),
            )
        }
        Spacer(Modifier.height(4.dp))
        if (subscribed) {
            PlusBenefit(R.drawable.ic_star, stringResource(R.string.plus_monthly_stars, stars))
            if (status == PlusCardStatus.Grace) {
                Text(stringResource(R.string.plus_grace), style = Theme.font(13, FontWeight.Bold, Theme.muted))
            }
            if (onOpenCups != null) {
                PlusBenefit(R.drawable.ic_trophy, stringResource(R.string.plus_cups_link), onOpenCups)
            }
            Spacer(Modifier.height(4.dp))
            PlusAction(stringResource(R.string.plus_manage), enabled = true) { openPage(context, plusManageUrl()) }
        } else {
            if (trial) {
                Text(
                    stringResource(R.string.plus_trial_until, com.ardeman.krida.progress.cupDay(context, store.trialEnd)),
                    style = Theme.font(13, FontWeight.Bold, Theme.muted),
                )
            }
            PlusBenefit(R.drawable.ic_block, plusLine(stringResource(R.string.plus_no_ads), adsRemoved))
            PlusBenefit(R.drawable.ic_hint, plusLine(stringResource(R.string.plus_hints), adsRemoved))
            PlusBenefit(R.drawable.ic_star, stringResource(R.string.plus_monthly_stars, stars))
            PlusBenefit(R.drawable.ic_dice, stringResource(R.string.plus_looks))
            if (onOpenCups != null) {
                PlusBenefit(R.drawable.ic_trophy, stringResource(R.string.plus_cups_link), onOpenCups)
            } else {
                PlusBenefit(R.drawable.ic_trophy, stringResource(R.string.plus_tournaments))
            }
            Spacer(Modifier.height(4.dp))
            if (signedIn && store.trialAvailable) {
                PlusAction(stringResource(R.string.plus_trial_start), enabled = !store.startingTrial) {
                    trialFailed = false
                    store.startTrial { ok -> trialFailed = !ok }
                }
                PlusFine(stringResource(if (trialFailed) R.string.match_error_detail else R.string.plus_trial_note))
            }
            when {
                !signedIn -> PlusAction(stringResource(R.string.plus_sign_in), enabled = true, onClick = onSignIn)
                activity != null && (plusPrice != null || yearlyPrice != null) -> {
                    // A first purchase may carry a partner code; it is attached before Play opens.
                    com.ardeman.krida.account.PurchasePartnerCode(Modifier.padding(bottom = 4.dp))
                    val ready = !Account.claiming
                    if (plusPrice != null) PlusAction(stringResource(R.string.plus_subscribe, plusPrice), enabled = ready) {
                        Account.claimThenBuy { Ads.buyPlus(activity, yearly = false) }
                    }
                    if (yearlyPrice != null) PlusAction(stringResource(R.string.plus_yearly, yearlyPrice), enabled = ready) {
                        Account.claimThenBuy { Ads.buyPlus(activity, yearly = true) }
                    }
                }
                else -> PlusAction(stringResource(R.string.plus_unavailable), enabled = false) {}
            }
            PlusFine(stringResource(R.string.plus_fine))
        }
        val id = Language.current(context) == Language.Lang.ID
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            PlusLink(stringResource(R.string.plus_restore)) {
                Ads.checkPlus { found ->
                    // checkPlus refreshes SUBS; Billing invokes PlusStore.verifyPlay on a token.
                    if (found) Ads.refresh()
                    restoreNote = context.getString(
                        restoreMessage(found || store.status.benefits),
                    )
                }
            }
            Text(" · ", style = Theme.font(11, FontWeight.Bold, Theme.accent))
            PlusLink(stringResource(R.string.plus_privacy)) {
                openPage(context, if (id) Krida.PRIVACY_URL_ID else Krida.PRIVACY_URL_EN)
            }
            Text(" · ", style = Theme.font(11, FontWeight.Bold, Theme.accent))
            PlusLink(stringResource(R.string.plus_terms)) {
                openPage(context, if (id) Krida.TERMS_URL_ID else Krida.TERMS_URL_EN)
            }
        }
        restoreNote?.let { PlusFine(it) }
    }
}

@Composable
private fun PlusFine(text: String) {
    Text(
        text,
        style = Theme.font(11, FontWeight.Bold, Theme.muted),
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun restoreMessage(found: Boolean): Int =
    if (found) R.string.plus_restored else R.string.plus_none

private fun plusManageUrl(): String =
    "https://play.google.com/store/account/subscriptions?sku=${Plus.PRODUCT_ID}&package=com.ardeman.krida"

private fun openPage(context: android.content.Context, url: String) {
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
}

@Composable
private fun plusLine(label: String, already: Boolean): String =
    if (already) "$label · ${stringResource(R.string.plus_already)}" else label

/** One Plus benefit: an accent icon in a soft chip circle, then its text; a link row ends in ›. */
@Composable
private fun PlusBenefit(icon: Int, text: String, onClick: (() -> Unit)? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.clickable(role = Role.Button) { Sounds.play(Sounds.Effect.Tap); onClick() }
                } else {
                    Modifier
                },
            )
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(28.dp).background(Theme.chip, CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = null, tint = Theme.accent, modifier = Modifier.size(16.dp))
        }
        Text(
            text,
            style = Theme.font(13, FontWeight.Bold, if (onClick != null) Theme.accent else Theme.ink),
            modifier = Modifier.weight(1f),
        )
        if (onClick != null) {
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = Theme.accent,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun PlusLink(text: String, onClick: () -> Unit) {
    Text(
        text,
        style = Theme.font(11, FontWeight.Bold, Theme.accent),
        modifier = Modifier.clickable(role = Role.Button) {
            Sounds.play(Sounds.Effect.Tap)
            onClick()
        },
    )
}

@Composable
private fun PlusAction(text: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .clay(RoundedCornerShape(14.dp), Theme.accent, Clay.Control)
            .clickable(enabled = enabled, role = Role.Button) {
                Sounds.play(Sounds.Effect.Tap)
                onClick()
            }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = Theme.font(15, color = Color.White),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}
