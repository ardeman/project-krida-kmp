import com.ardeman.krida.core.progress.Achievements
import com.ardeman.krida.core.progress.Cosmetics
import com.ardeman.krida.core.progress.CosmeticsEngine
import com.ardeman.krida.core.progress.CosmeticsState
import com.ardeman.krida.core.progress.Missions
import com.ardeman.krida.core.progress.ProgressDelta
import com.ardeman.krida.core.progress.ProgressEngine
import com.ardeman.krida.core.progress.ProgressEvent
import com.ardeman.krida.core.progress.Progression
import com.ardeman.krida.core.progress.Ranked
import com.ardeman.krida.core.progress.StarOp
import com.ardeman.krida.core.progress.StarOutbox
import com.ardeman.krida.core.progress.StarOutboxEngine
import com.ardeman.krida.core.protocol.Emotes

/** A mission or achievement with how far the player is. */
@JsExport
class WebGoal internal constructor(val id: String, val gameId: String?, val count: Int, val target: Int, val done: Boolean)

/** A shop item as this player sees it. */
@JsExport
class WebItem internal constructor(
    val id: String,
    val slot: String,
    /** A [Cosmetics.Price] name. */
    val price: String,
    val stars: Int,
    /** Stars still missing to buy it. */
    val short: Int,
    val owned: Boolean,
    val equipped: Boolean,
    /** CSS color of its preview, or "". */
    val color: String,
)

/** Finished matches of one game, for the Plus statistics. [wins] counts every win, the rest only since matches are counted. */
@JsExport
class WebStats internal constructor(val wins: Int, counted: ProgressEngine.MatchStats) {
    val played: Int = counted.played
    val won: Int = counted.wins
    val rate: Int = counted.winRate
    val online: Int = counted.online
    val onlineWon: Int = counted.onlineWins
    val local: Int = counted.local
    val localWon: Int = counted.localWins
}

/** What a finished game or a claim gave. */
@JsExport
class WebReward internal constructor(delta: ProgressDelta) {
    val xp: Int = delta.xpGained
    val stars: Int = delta.starsGained
    /** The new level, or 0. */
    val level: Int = delta.leveledUpTo ?: 0
    val missionReady: Boolean = delta.missionsReady.isNotEmpty()
}

internal fun css(rgb: FloatArray?): String =
    rgb?.joinToString(" ", "rgb(", ")") { (it.coerceIn(0f, 1f) * 255).toInt().toString() }.orEmpty()

/**
 * A signed-in player's stars, missions and cosmetics, on the apps' own engines and outbox.
 * Made from the page's stored text for each change and stored again right after, so
 * two tabs never keep different copies.
 *
 * Unlike a phone, a browser never earned anything as a guest: the relay's snapshots come
 * first and nothing is handed over on the first visit.
 */
@JsExport
class WebPlayer(account: String, progress: String?, cosmetics: String?, outbox: String?) {
    private var state = progress?.let(ProgressEngine::decode) ?: ProgressEngine.empty()
    private var looks = cosmetics?.let(CosmeticsEngine::decode) ?: CosmeticsEngine.empty()
    private var box = StarOutboxEngine.open(outbox?.let(StarOutboxEngine::decode) ?: StarOutbox(), account)

    fun progressText(): String = ProgressEngine.encode(state)
    fun cosmeticsText(): String = CosmeticsEngine.encode(looks)
    fun outboxText(): String = StarOutboxEngine.encode(box)

    val stars: Int get() = state.stars
    val streak: Int get() = state.streak
    val level: Int get() = Progression.levelInfo(state.totalXp).level
    val levelXp: Int get() = Progression.levelInfo(state.totalXp).into
    val levelNeeds: Int get() = Progression.levelInfo(state.totalXp).need

    // Earning

    fun openDay(day: String) = grant("streak:$day", ProgressEngine.apply(state, ProgressEvent.AppOpened(day), day))

    /** [id] is a fresh UUID: the relay pays each one once. */
    fun finish(game: String, won: Boolean, online: Boolean, day: String, id: String): WebReward = grant(
        "finish:$game:$id",
        ProgressEngine.apply(state, ProgressEvent.Finished(game, won, online), day),
    )

    fun captured(day: String) { state = ProgressEngine.apply(state, ProgressEvent.Captured(), day).state }

    fun rolledSix(day: String) { state = ProgressEngine.apply(state, ProgressEvent.RolledSix(), day).state }

    fun clearedLines(count: Int, day: String) {
        state = ProgressEngine.apply(state, ProgressEvent.ClearedLines(count), day).state
    }

    fun claim(mission: String, day: String): WebReward =
        grant("claim:$mission:$day", ProgressEngine.claimMission(state, mission, day))

    private fun grant(key: String, delta: ProgressDelta): WebReward {
        state = delta.state
        box = StarOutboxEngine.grant(box, key, delta.xpGained, delta.starsGained)
        return WebReward(delta)
    }

    fun missions(day: String): Array<WebGoal> {
        val today = ProgressEngine.ensureDay(state, day)
        return today.missionIds.mapNotNull(Missions::def).map {
            WebGoal(it.id, it.gameId, today.missionCounts[it.id] ?: 0, it.target, it.id in today.missionClaimed)
        }.toTypedArray()
    }

    fun achievements(): Array<WebGoal> = Achievements.ALL.map {
        val count = when (it.kind) {
            Achievements.Kind.FIRST_WIN, Achievements.Kind.WINS_10 -> state.lifetimeWins[it.gameId] ?: 0
            Achievements.Kind.PLAY_ALL -> Achievements.gameIds.count { game -> game in state.lifetimePlayed }
            Achievements.Kind.STREAK_7 -> state.streak
        }
        WebGoal(it.id, it.gameId, count.coerceAtMost(it.target), it.target, it.id in state.achievements)
    }.toTypedArray()

    fun stats(game: String) = WebStats(ProgressEngine.lifetimeWin(state, game), ProgressEngine.matchStats(state, game))

    // Cosmetics

    /** The items of a [Cosmetics.Filter], by name. */
    fun items(filter: String): Array<WebItem> = Cosmetics.forFilter(Cosmetics.Filter.valueOf(filter)).map {
        WebItem(
            it.id, it.slot.name, it.price.name, it.stars, CosmeticsEngine.starsShort(looks, state.stars, it.id),
            CosmeticsEngine.owns(looks, it.id), equipped(it.slot) == it.id, css(Cosmetics.previewRgb(it.id)),
        )
    }.toTypedArray()

    fun buy(item: String): Boolean {
        val bought = CosmeticsEngine.buy(looks, state.stars, item) ?: return false
        state = ProgressEngine.spendStars(state, bought.spent) ?: return false
        looks = bought.cosmetics
        box = StarOutboxEngine.buy(box, item, bought.spent)
        return true
    }

    fun equip(item: String) { looks = CosmeticsEngine.equip(looks, item) }

    private fun equipped(slot: Cosmetics.Slot) = CosmeticsEngine.equippedId(looks, slot)
    val boardId: String get() = equipped(Cosmetics.Slot.CONGKLAK_BOARD)
    val seedsId: String get() = equipped(Cosmetics.Slot.CONGKLAK_SEEDS)
    val balokId: String get() = equipped(Cosmetics.Slot.BALOK_PIECES)
    val gapleId: String get() = equipped(Cosmetics.Slot.GAPLE_TILES)
    val kapalId: String get() = equipped(Cosmetics.Slot.KAPAL_SHIPS)
    val diceId: String get() = equipped(Cosmetics.Slot.DICE)
    val villageId: String get() = equipped(Cosmetics.Slot.WEREWOLF_RING)
    val ularId: String get() = equipped(Cosmetics.Slot.ULAR_BOARD)
    val frame: String get() = css(Cosmetics.frameRgb(equipped(Cosmetics.Slot.FRAME)))
    fun emotes(): Array<String> = Emotes.forPack(equipped(Cosmetics.Slot.EMOTES)).map { it.id }.toTypedArray()
    /** For the `hello` of a room. */
    fun loadout(): String = CosmeticsEngine.encodeLoadout(CosmeticsEngine.resolved(looks))

    // The relay (docs/protocol.md, "Progress")

    /** The oldest waiting request, or null. */
    fun nextPath(): String? = StarOutboxEngine.next(box)?.let(StarOutboxEngine::path)
    fun nextBody(): String? = StarOutboxEngine.next(box)?.let(StarOutboxEngine::body)

    /** Takes the answer to [sentBody]. False: keep it and try later. */
    fun answered(sentBody: String, status: Int, body: String): Boolean {
        val op: StarOp = StarOutboxEngine.next(box) ?: return true
        if (StarOutboxEngine.body(op) != sentBody) return true
        when (StarOutboxEngine.answer(status)) {
            StarOutboxEngine.Answer.RETRY -> return false
            StarOutboxEngine.Answer.REFUSED -> {
                box = StarOutboxEngine.settled(box)
                if (op.item.isNotEmpty()) looks = StarOutboxEngine.refuse(looks, op.item)
            }
            StarOutboxEngine.Answer.DONE -> {
                box = StarOutboxEngine.settled(box)
                if (op.item.isEmpty()) takeProgress(body)
                else StarOutboxEngine.decodeBought(body)?.let {
                    looks = known(it.cosmetics, keepLoadout = true)
                    state = StarOutboxEngine.withRelayStars(state, it.stars, box)
                }
            }
        }
        return true
    }

    /** Counters only: the relay counts the stars. */
    fun syncBody(): String = StarOutboxEngine.syncBody(state)

    fun takeProgress(body: String): Boolean {
        val remote = ProgressEngine.decode(body) ?: return false
        state = StarOutboxEngine.adopt(state, remote, box)
        return true
    }

    /** [keepLoadout]: something was equipped here that the relay does not know yet. */
    fun takeCosmetics(body: String, keepLoadout: Boolean): Boolean {
        looks = known(CosmeticsEngine.decode(body) ?: return false, keepLoadout)
        return true
    }

    /** The relay's items plus purchases still on their way. */
    private fun known(remote: CosmeticsState, keepLoadout: Boolean): CosmeticsState {
        val waiting = box.ops.mapNotNull { op -> op.item.ifEmpty { null } }
        val next = CosmeticsState(CosmeticsEngine.owned(remote) + waiting, if (keepLoadout) looks.equipped else remote.equipped)
        return next.copy(equipped = CosmeticsEngine.resolved(next))
    }
}

/** The report of a finished cup table (docs/protocol.md, "Cups"), as its JSON body. */
@JsExport
fun cupReport(game: String, mySeat: Int, places: IntArray): String {
    val list = places.toList()
    return """{"digest":"${Ranked.digest(game, list)}","mySeat":$mySeat,"humans":${list.size},"places":$list}"""
}

/** The ranked report of a finished game (docs/protocol.md, "Ranked rooms"), as its JSON body. */
@JsExport
fun rankedReport(game: String, room: String, mySeat: Int, places: IntArray): String {
    val list = places.toList()
    return """{"roomId":"$room","game":"$game","digest":"${Ranked.digest(game, list)}","mySeat":$mySeat,"humans":${list.size},"places":$list}"""
}
