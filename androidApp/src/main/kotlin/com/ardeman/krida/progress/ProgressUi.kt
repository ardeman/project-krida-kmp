package com.ardeman.krida.progress

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ardeman.krida.R
import com.ardeman.krida.account.Account
import com.ardeman.krida.ads.Ads
import com.ardeman.krida.core.progress.Achievements
import com.ardeman.krida.core.progress.ProgressEngine
import com.ardeman.krida.core.progress.Missions
import com.ardeman.krida.core.progress.Progression
import com.ardeman.krida.nearby.NearbyFrame
import com.ardeman.krida.nearby.card
import com.ardeman.krida.ui.Clay
import com.ardeman.krida.ui.LocalTallWindow
import com.ardeman.krida.ui.PrimaryButton
import com.ardeman.krida.ui.SecondaryButton
import com.ardeman.krida.ui.Sounds
import com.ardeman.krida.ui.Theme
import com.ardeman.krida.ui.clay
import com.ardeman.krida.ui.countUp
import com.ardeman.krida.ui.reduceMotion

/**
 * Level, stars and Shop in one header capsule: the left part opens Progress, the right part
 * opens the shop. The XP bar is dropped when the header row is too narrow for it.
 */
@Composable
fun ProgressPill(
    onClick: () -> Unit,
    onShop: () -> Unit,
    modifier: Modifier = Modifier,
    // Fill the width it is given (the progress bar takes the extra room).
    stretch: Boolean = false,
) {
    val info = Progress.levelInfo()
    val stars = Progress.state.stars
    val progressLabel = stringResource(R.string.progress_title)
    val shopLabel = stringResource(R.string.shop_title)
    Row(
        modifier
            .height(44.dp)
            .clay(RoundedCornerShape(22.dp), Theme.surface, Clay.Control),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BoxWithConstraints(
            Modifier
                .weight(1f, fill = stretch)
                .fillMaxHeight()
                .clickable(role = Role.Button) { Sounds.play(Sounds.Effect.Tap); onClick() }
                .semantics { contentDescription = progressLabel },
            contentAlignment = Alignment.Center,
        ) {
            // Stretched: the bar takes the room between level and stars. Compact: the bar goes
            // first when space is tight; the numbers never do.
            val showBar = stretch || maxWidth >= 160.dp
            Row(
                (if (stretch) Modifier.fillMaxWidth() else Modifier).padding(start = 14.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(R.string.progress_level_short, info.level),
                    style = Theme.font(13, FontWeight.ExtraBold, Theme.accent),
                    maxLines = 1,
                    softWrap = false,
                )
                if (showBar) {
                    Box(
                        (if (stretch) Modifier.weight(1f) else Modifier.width(56.dp))
                            .height(8.dp)
                            .background(Theme.chip, RoundedCornerShape(4.dp)),
                    ) {
                        val frac = if (info.need <= 0) 0f else info.into.toFloat() / info.need
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(frac.coerceIn(0f, 1f))
                                .background(Theme.gold, RoundedCornerShape(4.dp)),
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    StarGlyph(Modifier.size(14.dp))
                    Text("$stars", style = Theme.font(14, FontWeight.ExtraBold, Theme.ink), maxLines = 1, softWrap = false)
                }
            }
        }
        Box(Modifier.width(1.5.dp).height(22.dp).background(Theme.border, RoundedCornerShape(1.dp)))
        Box(
            Modifier
                .fillMaxHeight()
                .clickable(role = Role.Button) { Sounds.play(Sounds.Effect.Tap); onShop() }
                .semantics { contentDescription = shopLabel }
                .padding(start = 10.dp, end = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_shopping_bag),
                contentDescription = null,
                tint = Theme.ink,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
fun ProgressScreen(
    onBack: () -> Unit,
    onOpenShop: (() -> Unit)? = null,
    onOpenRanks: (() -> Unit)? = null,
    onOpenCups: (() -> Unit)? = null,
) {
    val state = Progress.state
    val info = Progress.levelInfo()
    val tall = LocalTallWindow.current
    val signedIn = Account.user != null
    NearbyFrame(
        title = stringResource(R.string.progress_title),
        subtitle = stringResource(R.string.progress_subtitle, info.level, info.into, info.need, state.stars),
        online = true,
        backLabel = stringResource(R.string.congklak_back),
        onBack = onBack,
    ) {
        val todayMod = if (tall) Modifier.fillMaxWidth() else Modifier.weight(1f).fillMaxHeight()
        val achMod = if (tall) Modifier.fillMaxWidth() else Modifier.weight(1f).fillMaxHeight()
        val today = @Composable {
            Column(
                todayMod
                    .card()
                    .padding(16.dp)
                    .then(if (tall) Modifier else Modifier.verticalScroll(rememberScrollState())),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.progress_today), style = Theme.font(18, FontWeight.ExtraBold, Theme.ink))
                    Text(
                        stringResource(R.string.progress_streak_day, state.streak.coerceAtLeast(0)),
                        style = Theme.font(13, FontWeight.ExtraBold, Theme.accent),
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clay(RoundedCornerShape(16.dp), Theme.chip, Clay.Tile)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
                // Links on their own row, sharing the width, so their labels are never cut.
                if (onOpenRanks != null || onOpenCups != null || onOpenShop != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (onOpenRanks != null) {
                            SecondaryButton(stringResource(R.string.ranks_open), onOpenRanks, Modifier.weight(1f), height = 36.dp)
                        }
                        if (onOpenCups != null) {
                            SecondaryButton(stringResource(R.string.cups_open), onOpenCups, Modifier.weight(1f), height = 36.dp)
                        }
                        if (onOpenShop != null) {
                            SecondaryButton(stringResource(R.string.shop_open), onOpenShop, Modifier.weight(1f), height = 36.dp)
                        }
                    }
                }
                state.missionIds.forEach { id ->
                    val def = Missions.def(id) ?: return@forEach
                    val count = state.missionCounts[id] ?: 0
                    val claimed = id in state.missionClaimed
                    val ready = count >= def.target && !claimed
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clay(RoundedCornerShape(12.dp), Theme.chip, Clay.Tile)
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(missionTitle(id), style = Theme.font(15, FontWeight.Bold, Theme.ink))
                            Text(
                                when {
                                    claimed -> stringResource(R.string.progress_done)
                                    else -> "$count/${def.target} · +${Progression.MISSION_STARS} ★"
                                },
                                style = Theme.font(12, FontWeight.Bold, Theme.muted),
                            )
                        }
                        if (ready) {
                            PrimaryButton(stringResource(R.string.progress_claim), { Progress.claimMission(id) }, height = 36.dp)
                        }
                    }
                }
                val adLeft = (Progression.AD_PER_DAY - state.dayAdStars).coerceAtLeast(0)
                var adMissing by remember { mutableStateOf(false) }
                LaunchedEffect(adLeft) {
                    if (adLeft > 0) Ads.preloadRewarded()
                }
                if (adLeft > 0) {
                    val activity = LocalContext.current as? android.app.Activity
                    SecondaryButton(
                        stringResource(R.string.progress_watch_ad, Progression.AD_STARS),
                        {
                            if (activity != null) {
                                Ads.rewardedForStars(
                                    activity,
                                    onReward = {
                                        Progress.watchAd()
                                        adMissing = false
                                    },
                                    onUnavailable = { adMissing = true },
                                )
                            }
                        },
                        height = 40.dp,
                    )
                    Text(
                        stringResource(R.string.progress_ad_left, adLeft),
                        style = Theme.font(12, FontWeight.Bold, Theme.muted),
                    )
                } else {
                    Text(stringResource(R.string.progress_ad_done), style = Theme.font(12, FontWeight.Bold, Theme.muted))
                }
                if (adMissing) {
                    Text(stringResource(R.string.progress_ad_unavailable), style = Theme.font(12, FontWeight.Bold, Theme.muted))
                }
                Text(stringResource(R.string.progress_resets), style = Theme.font(12, FontWeight.Bold, Theme.muted))
                if (!signedIn) {
                    Text(stringResource(R.string.progress_sign_in_hint), style = Theme.font(12, FontWeight.Bold, Theme.muted))
                } else if (Account.prizePoints > 0) {
                    Text(
                        stringResource(R.string.cups_prize_points, Account.prizePoints),
                        style = Theme.font(12, FontWeight.Bold, Theme.muted),
                    )
                }
            }
        }
        val achievements = @Composable {
            Column(
                achMod
                    .card()
                    .padding(16.dp)
                    .then(if (tall) Modifier else Modifier.verticalScroll(rememberScrollState())),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (PlusStore.benefits) {
                    Text(stringResource(R.string.plus_stats), style = Theme.font(18, FontWeight.ExtraBold, Theme.ink))
                    Text(stringResource(R.string.stats_note), style = Theme.font(12, FontWeight.Bold, Theme.muted))
                    Achievements.gameIds.forEach { game ->
                        val stats = ProgressEngine.matchStats(state, game)
                        Text(gameName(game), style = Theme.font(15, FontWeight.ExtraBold, Theme.ink))
                        Text(stringResource(R.string.stats_all, ProgressEngine.lifetimeWin(state, game)),
                            style = Theme.font(13, FontWeight.Bold, Theme.muted))
                        if (stats.played > 0) {
                            Text(stringResource(R.string.stats_record, stats.wins, stats.played, stats.winRate),
                                style = Theme.font(13, FontWeight.Bold, Theme.accent))
                            Text(stringResource(R.string.stats_modes, stats.onlineWins, stats.online, stats.localWins, stats.local),
                                style = Theme.font(12, FontWeight.Bold, Theme.muted))
                        }
                    }
                }
                Text(stringResource(R.string.progress_achievements), style = Theme.font(18, FontWeight.ExtraBold, Theme.ink))
                Achievements.ALL.forEach { def ->
                    val unlocked = def.id in state.achievements
                    val progress = achievementProgress(def.id, state)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clay(
                                RoundedCornerShape(12.dp),
                                if (unlocked) Theme.chip else Theme.surfaceSoft,
                                Clay.Tile,
                            )
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AchievementBadge(def, unlocked)
                        Column(Modifier.weight(1f)) {
                            Text(
                                achievementTitle(def.id),
                                style = Theme.font(14, FontWeight.Bold, if (unlocked) Theme.ink else Theme.muted),
                            )
                            Text(
                                when {
                                    unlocked -> stringResource(R.string.progress_ach_done, Progression.ACHIEVEMENT_STARS)
                                    else -> progress
                                },
                                style = Theme.font(11, FontWeight.Bold, Theme.muted),
                            )
                        }
                    }
                }
            }
        }
        if (tall) {
            today()
            achievements()
        } else {
            today()
            achievements()
        }
    }
}

/**
 * Rewards row + optional Double stars for the result card. Call once per finished game
 * with a stable [key]. Skip when [mySeat] is null (pass-and-play).
 */
@Composable
fun ColumnScope.ResultRewards(
    gameId: String,
    mySeat: Int?,
    won: Boolean,
    online: Boolean,
    key: Any,
    places: List<Int>? = null,
    seatCount: Int = 0,
    draw: Boolean = false,
) {
    if (mySeat == null) return
    val rankedPlaces = places ?: if (seatCount == 2) {
        com.ardeman.krida.core.progress.Ranked.twoPlayer(mySeat, won, draw)
    } else {
        null
    }
    LaunchedEffect(key) {
        if (rankedPlaces != null) {
            RankedRoom.report(gameId, mySeat, rankedPlaces)
            CupMatchRoom.report(mySeat, rankedPlaces)
        }
    }
    val ranked = RankedRoom.outcome
    val cupOutcome = CupMatchRoom.outcome
    val context = LocalContext.current
    val reduce = reduceMotion()
    val delta = remember(key) {
        Progress.finish(gameId, mySeat, won, online)
    } ?: return
    DisposableEffect(key) {
        onDispose { Progress.clearCardGrant() }
    }
    var doubled by remember(key) { mutableStateOf(false) }
    var showLevel by remember(key) { mutableStateOf(delta.leveledUpTo != null) }
    val xp = countUp(delta.xpGained, reduce)
    val stars = countUp(delta.starsGained, reduce)
    val missionChip = if (delta.missionsReady.isNotEmpty()) {
        " · " + stringResource(R.string.progress_mission_chip, Progression.MISSION_STARS)
    } else ""
    if (delta.xpGained > 0 || delta.starsGained > 0 || missionChip.isNotEmpty()) {
        Text(
            buildString {
                if (delta.xpGained > 0) append("+$xp XP")
                if (delta.starsGained > 0) {
                    if (isNotEmpty()) append(" · ")
                    append("+$stars ★")
                }
                append(missionChip)
            },
            style = Theme.font(14, FontWeight.ExtraBold, Theme.accent),
            modifier = Modifier
                .clay(RoundedCornerShape(12.dp), Theme.chip, Clay.Tile)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
    if (rankedPlaces != null && ranked != null) {
        val line = when (ranked.status) {
            "applied" -> stringResource(
                R.string.ranked_result,
                stringResource(tierName(ranked.tier)),
                ranked.rating,
                ranked.delta,
            )
            "pending" -> stringResource(R.string.ranked_pending)
            else -> stringResource(R.string.ranked_not_counted)
        }
        Text(
            line,
            style = Theme.font(14, FontWeight.ExtraBold, if (ranked.delta < 0) Theme.error else Theme.ink),
            modifier = Modifier
                .clay(RoundedCornerShape(12.dp), Theme.surface, Clay.Tile)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
    if (cupOutcome != null) {
        val wonCup = cupOutcome.winnerId != null && cupOutcome.winnerId == Account.user?.id
        val line = when (cupOutcome.status) {
            "done" -> stringResource(if (wonCup) R.string.cups_match_win else R.string.cups_match_loss)
            "pending" -> stringResource(R.string.cups_match_pending)
            "void" -> stringResource(R.string.cups_match_void)
            else -> stringResource(R.string.cups_match_loss)
        }
        Text(
            line,
            style = Theme.font(14, FontWeight.ExtraBold, Theme.accent),
            modifier = Modifier
                .clay(RoundedCornerShape(12.dp), Theme.surface, Clay.Tile)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!doubled && Progress.lastCardStars > 0) {
            SecondaryButton(
                stringResource(R.string.progress_double_stars),
                {
                    val activity = context as? android.app.Activity
                    if (activity != null && !Ads.removed) {
                        Ads.rewarded(activity) {
                            Progress.doubleStars()
                            doubled = true
                        }
                    } else {
                        Progress.doubleStars()
                        doubled = true
                    }
                },
                height = 40.dp,
            )
        }
        val leveled = delta.leveledUpTo
        if (showLevel && leveled != null) {
            Text(
                stringResource(R.string.progress_level_up, leveled),
                style = Theme.font(14, FontWeight.Bold, Theme.muted),
                modifier = Modifier
                    .clay(RoundedCornerShape(12.dp), Theme.chip, Clay.Tile)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .clickable { showLevel = false },
            )
        }
    }
}

private fun tierName(tier: String) = when (tier) {
    "silver" -> R.string.ranked_silver
    "gold" -> R.string.ranked_gold
    "master" -> R.string.ranked_master
    else -> R.string.ranked_bronze
}

@Composable
private fun StarGlyph(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = size.minDimension / 2f
        val path = Path()
        for (i in 0 until 5) {
            val a = Math.toRadians(-90.0 + i * 72.0)
            val b = Math.toRadians(-90.0 + i * 72.0 + 36.0)
            val ox = (cx + kotlin.math.cos(a) * r).toFloat()
            val oy = (cy + kotlin.math.sin(a) * r).toFloat()
            val ix = (cx + kotlin.math.cos(b) * r * 0.45f).toFloat()
            val iy = (cy + kotlin.math.sin(b) * r * 0.45f).toFloat()
            if (i == 0) path.moveTo(ox, oy) else path.lineTo(ox, oy)
            path.lineTo(ix, iy)
        }
        path.close()
        drawPath(path, Theme.gold)
    }
}

@Composable
private fun missionTitle(id: String): String = stringResource(
    when (id) {
        "play_any_1" -> R.string.progress_mission_play_any
        "win_any_1" -> R.string.progress_mission_win_any
        "win_congklak_1" -> R.string.progress_mission_win_congklak
        "win_ludo_1" -> R.string.progress_mission_win_ludo
        "win_ular_1" -> R.string.progress_mission_win_ular
        "win_gaple_1" -> R.string.progress_mission_win_gaple
        "win_kapal_1" -> R.string.progress_mission_win_kapal
        "win_balok_1" -> R.string.progress_mission_win_balok
        "win_werewolf_1" -> R.string.progress_mission_win_werewolf
        "win_kata_1" -> R.string.progress_mission_win_kata
        "win_urut_1" -> R.string.progress_mission_win_urut
        "win_penyusup_1" -> R.string.progress_mission_win_penyusup
        "roll_six_3" -> R.string.progress_mission_roll_six
        "clear_line_2" -> R.string.progress_mission_clear_line
        "capture_3" -> R.string.progress_mission_capture
        "play_online_1" -> R.string.progress_mission_play_online
        else -> R.string.progress_mission_play_any
    },
)

@Composable
private fun achievementTitle(id: String): String {
    val def = Achievements.def(id) ?: return id
    return when (def.kind) {
        Achievements.Kind.FIRST_WIN -> stringResource(R.string.progress_ach_first, gameName(def.gameId!!))
        Achievements.Kind.WINS_10 -> stringResource(R.string.progress_ach_wins10, gameName(def.gameId!!))
        Achievements.Kind.PLAY_ALL -> stringResource(R.string.progress_ach_play_all)
        Achievements.Kind.STREAK_7 -> stringResource(R.string.progress_ach_streak)
    }
}

@Composable
private fun gameName(id: String): String = stringResource(
    when (id) {
        "congklak" -> R.string.congklak_title
        "ludo" -> R.string.ludo_title
        "ular_tangga" -> R.string.ular_title
        "gaple" -> R.string.gaple_title
        "perang_kapal" -> R.string.perang_kapal_title
        "balok" -> R.string.balok_title
        "werewolf" -> R.string.werewolf_title
        "penyusup" -> R.string.penyusup_title
        "kata_berantai" -> R.string.kata_title
        "urut_angka" -> R.string.urut_title
        else -> R.string.app_name
    },
)

private fun achievementProgress(id: String, state: com.ardeman.krida.core.progress.ProgressState): String {
    val def = Achievements.def(id) ?: return ""
    return when (def.kind) {
        Achievements.Kind.FIRST_WIN -> "0/1"
        Achievements.Kind.WINS_10 -> "${state.lifetimeWins[def.gameId] ?: 0}/10"
        Achievements.Kind.PLAY_ALL -> "${state.lifetimePlayed.count { it in Achievements.gameIds }}/${Achievements.gameIds.size}"
        Achievements.Kind.STREAK_7 -> if (state.hadStreak7) "7/7" else "${state.streak}/7"
    }
}

// Achievement badges, drawn in code (no image assets). iOS draws the same badge in
// ProgressScreen.swift (AchievementBadge); keep the two in step. Geometry is in a unit box.

/** Bronze ring for a first win. Not a theme token: it only appears on these badges. */
private val BadgeBronze = Color(0xFFB87333)

/** The face colour of each game's home card (MainActivity `Game.face`). */
private fun badgeGameColor(id: String?): Color = when (id) {
    "ular_tangga" -> Color(0xFF4F8A3B)
    "ludo" -> Color(0xFF3D6EB5)
    "perang_kapal" -> Color(0xFF1B4F72)
    "gaple" -> Color(0xFF7B2D3B)
    "werewolf" -> Color(0xFF1A2332)
    "penyusup" -> Color(0xFF3B2752)
    "kata_berantai" -> Color(0xFF1F6B63)
    "urut_angka" -> Color(0xFF3A332D)
    "congklak", "balok" -> Theme.wood
    else -> Theme.accent
}

/**
 * Game glyph in a ring: the ring gives the tier (bronze first win, gold 10 wins,
 * accent for the special ones), the disc the game. Locked shows a grey silhouette.
 */
@Composable
private fun AchievementBadge(def: Achievements.Def, unlocked: Boolean) {
    val tier = when (def.kind) {
        Achievements.Kind.FIRST_WIN -> BadgeBronze
        Achievements.Kind.WINS_10 -> Theme.gold
        else -> Theme.accent
    }
    val gap = Theme.surface
    val disc = if (unlocked) badgeGameColor(def.gameId) else Theme.track
    val glyph = if (unlocked) Theme.seed else Theme.muted.copy(alpha = 0.45f)
    val ring = if (unlocked) tier else tier.copy(alpha = 0.45f)
    val checkFill = Theme.accent
    val checkMark = Theme.seed
    val glyphId = when (def.kind) {
        Achievements.Kind.PLAY_ALL -> "play_all"
        Achievements.Kind.STREAK_7 -> "streak_7"
        else -> def.gameId ?: ""
    }
    Canvas(Modifier.size(34.dp)) {
        val d = size.minDimension
        val c = Offset(d / 2, d / 2)
        drawCircle(ring, d * 0.5f, c)
        drawCircle(gap, d * 0.42f, c)
        drawCircle(disc, d * 0.37f, c)
        val box = d * 0.44f
        val o = Offset((d - box) / 2, (d - box) / 2)
        badgeGlyph(glyphId, o, box, glyph, disc)
        if (unlocked) {
            val cc = Offset(d * 0.84f, d * 0.84f)
            drawCircle(gap, d * 0.2f, cc)
            drawCircle(checkFill, d * 0.16f, cc)
            val check = Path().apply {
                moveTo(cc.x - d * 0.075f, cc.y + d * 0.0f)
                lineTo(cc.x - d * 0.02f, cc.y + d * 0.055f)
                lineTo(cc.x + d * 0.08f, cc.y - d * 0.055f)
            }
            drawPath(check, checkMark, style = Stroke(d * 0.045f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** One glyph in the box at [o] of side [b]; [cut] is the disc colour, for holes and pips. */
private fun DrawScope.badgeGlyph(id: String, o: Offset, b: Float, ink: Color, cut: Color) {
    fun p(x: Float, y: Float) = Offset(o.x + x * b, o.y + y * b)
    fun rect(x: Float, y: Float, w: Float, h: Float, r: Float, color: Color = ink) =
        drawRoundRect(color, p(x, y), Size(w * b, h * b), CornerRadius(r * b))
    fun dot(x: Float, y: Float, r: Float, color: Color = ink) = drawCircle(color, r * b, p(x, y))
    when (id) {
        "congklak" -> { // three seeds
            dot(0.5f, 0.3f, 0.19f); dot(0.27f, 0.68f, 0.19f); dot(0.73f, 0.68f, 0.19f)
        }
        "ludo" -> { // die showing three
            rect(0.08f, 0.08f, 0.84f, 0.84f, 0.2f)
            dot(0.3f, 0.3f, 0.09f, cut); dot(0.5f, 0.5f, 0.09f, cut); dot(0.7f, 0.7f, 0.09f, cut)
        }
        "ular_tangga" -> { // ladder
            rect(0.18f, 0.02f, 0.14f, 0.96f, 0.07f); rect(0.68f, 0.02f, 0.14f, 0.96f, 0.07f)
            rect(0.25f, 0.22f, 0.5f, 0.11f, 0.03f); rect(0.25f, 0.45f, 0.5f, 0.11f, 0.03f); rect(0.25f, 0.68f, 0.5f, 0.11f, 0.03f)
        }
        "gaple" -> { // upright domino, one and two
            rect(0.24f, 0.0f, 0.52f, 1.0f, 0.12f)
            rect(0.32f, 0.475f, 0.36f, 0.05f, 0.02f, cut)
            dot(0.5f, 0.24f, 0.08f, cut); dot(0.38f, 0.66f, 0.07f, cut); dot(0.62f, 0.84f, 0.07f, cut)
        }
        "perang_kapal" -> { // ship: hull, cabin, funnel
            drawPath(Path().apply {
                val a = p(0.0f, 0.56f); moveTo(a.x, a.y)
                p(1.0f, 0.56f).let { lineTo(it.x, it.y) }
                p(0.82f, 0.86f).let { lineTo(it.x, it.y) }
                p(0.18f, 0.86f).let { lineTo(it.x, it.y) }
                close()
            }, ink)
            rect(0.3f, 0.32f, 0.4f, 0.28f, 0.05f)
            rect(0.44f, 0.1f, 0.13f, 0.26f, 0.03f)
        }
        "balok" -> { // L of three blocks
            rect(0.06f, 0.06f, 0.42f, 0.42f, 0.09f); rect(0.06f, 0.52f, 0.42f, 0.42f, 0.09f); rect(0.52f, 0.52f, 0.42f, 0.42f, 0.09f)
        }
        "werewolf" -> { // crescent moon
            dot(0.5f, 0.5f, 0.46f); dot(0.7f, 0.34f, 0.38f, cut)
        }
        "penyusup" -> { // hat over an eye mask
            rect(0.24f, 0.04f, 0.52f, 0.4f, 0.1f); rect(0.0f, 0.36f, 1.0f, 0.13f, 0.06f)
            rect(0.1f, 0.58f, 0.8f, 0.34f, 0.16f)
            dot(0.32f, 0.75f, 0.09f, cut); dot(0.68f, 0.75f, 0.09f, cut)
        }
        "kata_berantai" -> { // two speech tiles, linked
            rect(0.0f, 0.1f, 0.62f, 0.4f, 0.12f); rect(0.38f, 0.5f, 0.62f, 0.4f, 0.12f)
            dot(0.16f, 0.3f, 0.06f, cut); dot(0.31f, 0.3f, 0.06f, cut); dot(0.46f, 0.3f, 0.06f, cut)
            dot(0.54f, 0.7f, 0.06f, cut); dot(0.69f, 0.7f, 0.06f, cut); dot(0.84f, 0.7f, 0.06f, cut)
        }
        "urut_angka" -> { // two by two cards, the first one open on 1
            rect(0.06f, 0.06f, 0.42f, 0.42f, 0.09f); rect(0.52f, 0.06f, 0.42f, 0.42f, 0.09f)
            rect(0.06f, 0.52f, 0.42f, 0.42f, 0.09f); rect(0.52f, 0.52f, 0.42f, 0.42f, 0.09f)
            rect(0.23f, 0.14f, 0.09f, 0.26f, 0.02f, cut)
        }
        "play_all" -> { // trophy
            drawPath(Path().apply {
                val a = p(0.2f, 0.06f); moveTo(a.x, a.y)
                p(0.8f, 0.06f).let { lineTo(it.x, it.y) }
                val c1 = p(0.8f, 0.62f); val e = p(0.5f, 0.62f)
                quadraticTo(c1.x, c1.y, e.x, e.y)
                val c2 = p(0.2f, 0.62f)
                quadraticTo(c2.x, c2.y, a.x, a.y)
                close()
            }, ink)
            rect(0.44f, 0.58f, 0.12f, 0.2f, 0.02f)
            rect(0.24f, 0.78f, 0.52f, 0.16f, 0.05f)
            dot(0.12f, 0.24f, 0.11f); dot(0.88f, 0.24f, 0.11f)
            dot(0.12f, 0.24f, 0.05f, cut); dot(0.88f, 0.24f, 0.05f, cut)
        }
        "streak_7" -> { // flame
            drawPath(Path().apply {
                val s = p(0.5f, 0.0f); moveTo(s.x, s.y)
                fun cub(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float) {
                    val a = p(x1, y1); val b2 = p(x2, y2); val e = p(x, y); cubicTo(a.x, a.y, b2.x, b2.y, e.x, e.y)
                }
                cub(0.66f, 0.22f, 0.88f, 0.38f, 0.88f, 0.62f)
                cub(0.88f, 0.84f, 0.7f, 1.0f, 0.5f, 1.0f)
                cub(0.3f, 1.0f, 0.12f, 0.84f, 0.12f, 0.62f)
                cub(0.12f, 0.46f, 0.24f, 0.36f, 0.32f, 0.26f)
                cub(0.34f, 0.4f, 0.4f, 0.48f, 0.48f, 0.5f)
                cub(0.46f, 0.34f, 0.42f, 0.16f, 0.5f, 0.0f)
                close()
            }, ink)
            dot(0.5f, 0.76f, 0.13f, cut)
        }
    }
}
