import com.ardeman.krida.core.games.WerewolfBot
import com.ardeman.krida.core.games.WerewolfGame
import com.ardeman.krida.core.games.WerewolfMove
import com.ardeman.krida.core.games.WerewolfNightCard
import com.ardeman.krida.core.games.WerewolfPass
import com.ardeman.krida.core.games.WerewolfPhase
import com.ardeman.krida.core.games.WerewolfState
import com.ardeman.krida.core.games.WerewolfVillageAnimator
import com.ardeman.krida.core.progress.Ranked
import com.ardeman.krida.core.protocol.Krida
import com.ardeman.krida.core.protocol.WerewolfClaims
import kotlin.random.Random

internal val werewolf = Game<WerewolfState, WerewolfMove>(
    WerewolfGame,
    rules = { WerewolfGame },
    bot = { WerewolfBot(WerewolfBot.Level.valueOf(it)) },
    table = ::WebWerewolf,
)

/** What one person sees while they have a shared page at night. */
@JsExport
class WebNightCard internal constructor(card: WerewolfNightCard) {
    val seat: Int = card.seat
    val role: String = card.role
    /** False: nothing to do tonight, so the pick is only a cover. */
    val acts: Boolean = card.acts
    val targets: IntArray = card.targets.toIntArray()
    /** Fellow wolves, and whom each already picked, or -1. */
    val mates: IntArray = card.mates.toIntArray()
    val matePicks: IntArray = card.matePicks.toIntArray()
    val canHeal: Boolean = card.canHeal
    val canPoison: Boolean = card.canPoison
    val needsPick: Boolean = card.needsPick
}

/** A scene in the village; [sinks] fall during it. */
@JsExport
class WebBeat internal constructor(val kind: Int, val sinks: IntArray) {
    val name: String = when (kind) {
        WerewolfVillageAnimator.BEAT_NIGHT -> "night"
        WerewolfVillageAnimator.BEAT_DAWN -> "dawn"
        WerewolfVillageAnimator.BEAT_LYNCH -> "lynch"
        else -> "win"
    }
}

/** Werewolf. Seats are numbers; -1 stands for nobody, "" for a role this page may not know. */
@JsExport
class WebWerewolf internal constructor(link: WebLink, first: WerewolfState) :
    WebParty<WerewolfState, WerewolfMove>(link, WerewolfGame, first) {
    private val pass = if (link.shared) WerewolfPass(List(first.players) { it }) else null
    private val played = mutableSetOf<String>()
    override val claims get() = WerewolfClaims
    fun claimIds(): Array<String> = WerewolfClaims.ALL.map { it.id }.toTypedArray()

    /** What this page may know: the board anyone sees when several people share it. */
    internal val view: WerewolfState get() = pass?.board(shown) ?: WerewolfGame.viewFor(shown, link.me)

    override val seats: Int get() = shown.players
    val phase: String get() = shown.phase
    val day: Int get() = shown.day
    val night: Boolean get() = phase == WerewolfPhase.NIGHT
    val discussing: Boolean get() = phase == WerewolfPhase.DISCUSS
    val voting: Boolean get() = phase == WerewolfPhase.VOTE || phase == WerewolfPhase.SHERIFF_ELECT
    fun role(seat: Int): String = view.roles.getOrElse(seat) { "" }
    fun revealed(seat: Int): String = shown.revealed[seat].orEmpty()
    fun alive(seat: Int): Boolean = shown.alive.getOrElse(seat) { false }
    fun living(): IntArray = shown.living().toIntArray()
    val sheriff: Int get() = shown.sheriff ?: -1
    fun deaths(): IntArray = shown.lastDeaths.toIntArray()
    /** "wolf", "poison", "lynch" or "hunter" for each of [deaths]. */
    fun causes(): Array<String> = shown.lastDeathCauses.toTypedArray()
    fun hasVoted(seat: Int): Boolean = voting && alive(seat) && shown.votes.getOrNull(seat) != null
    fun isReady(seat: Int): Boolean = shown.isDiscussReady(seat)
    val healLeft: Boolean get() = shown.witchHealLeft
    val poisonLeft: Boolean get() = shown.witchPoisonLeft
    /** Whom this page's seer peeked at last. */
    val peeked: Int get() = view.seerPeekTarget ?: -1
    val peekedRole: String get() = view.seerPeekRole.orEmpty()
    /** The seat with the most votes in sight, or -1. */
    val topVoted: Int get() {
        val counts = mutableMapOf<Int, Int>()
        view.living().forEach { voter ->
            val target = view.votes.getOrNull(voter) ?: -1
            if (target >= 0) counts[target] = (counts[target] ?: 0) + if (voter == shown.sheriff) 2 else 1
        }
        return counts.maxByOrNull { it.value }?.key ?: -1
    }
    /** The night roles the narrator wakes; none around one page, where a call would match whoever has it. */
    fun calls(): Array<String> = if (link.shared) emptyArray() else WerewolfGame.nightCallRoles(shown).toTypedArray()
    val townWon: Boolean get() = shown.winnerSide == "town"
    override fun places(): IntArray {
        return Ranked.placesForTeam(seats, (0 until seats).filter { shown.teamOf(it) == shown.winnerSide }).toIntArray()
    }

    // Who acts

    override val turn: Int get() = when (pass) {
        null -> link.me
        else -> pass.nightSeat(shown).takeIf { it >= 0 } ?: pass.holder(shown).coerceAtLeast(0)
    }
    private val actors: List<Int> get() = WerewolfGame.actingSeats(view)
    override val canAct: Boolean get() = super.canAct && (link.shared || link.me in actors)

    /** Seats this page can pick now, for its night action or its vote. */
    fun targets(): IntArray {
        val seat = turn
        if (finished || discussing || (link.shared && night) || (!link.shared && seat !in actors)) return IntArray(0)
        val own = night && role(seat) == "doctor"
        return shown.living().filter { own || it != seat }.toIntArray()
    }

    fun pick(target: Int): Boolean = submit(WerewolfMove(target = target))
    fun abstain(): Boolean = pick(-1)
    fun potions(heal: Boolean, poison: Int): Boolean = submit(WerewolfMove(target = poison, witchHeal = heal, done = true))
    fun ready(): Boolean = discussing && submit(WerewolfMove(done = true))
    /** Ends the talk for everyone. */
    fun openVote(): Boolean {
        if (!canAct || !link.hosting || !discussing) return false
        link.send(0, WerewolfMove(advance = true))
        return true
    }

    // Around one page

    /** The card of the person whose turn it is at night, or null. */
    fun card(): WebNightCard? {
        val seat = pass?.takeIf { idle && !finished }?.nightSeat(shown) ?: -1
        return if (seat < 0) null else WebNightCard(pass!!.card(shown, seat))
    }
    /** What the seer learns about [target]. */
    fun peek(target: Int): String = pass?.peek(shown, target).orEmpty()
    /** [turn] is done for tonight; once everybody is, their moves are played. */
    fun finishNight(target: Int, heal: Boolean) {
        val moves = pass?.finish(shown, turn, target, heal).orEmpty()
        moves.forEach { link.send(it.seat, it.move) }
    }

    // Clocks

    override val ticks: Boolean get() = !finished && turnSeconds > 0
    override val turnSeconds: Int get() = when {
        discussing -> (Krida.WEREWOLF_DISCUSS_MS / 1000).toInt()
        link.shared -> 0
        night -> (Krida.WEREWOLF_NIGHT_MS / 1000).toInt()
        else -> (Krida.WEREWOLF_VOTE_MS / 1000).toInt()
    }
    /** As in the apps a vote starts the countdown again; at night that would tell who has a role. */
    override val clockKey: String get() = "$deals-$phase-$day" + if (night || discussing) "" else actors.joinToString(",", "-")
    override val autopilot: Boolean get() = false
    override val unhurried: Boolean get() = true

    override fun timeOut(auto: Boolean): Boolean = when {
        discussing && link.hosting -> openVote()
        discussing -> ready()
        link.shared -> false
        else -> WerewolfGame.timeoutMove(view, link.me, Random.Default)?.let(::submit) == true
    }

    override fun chores(): List<Chore> = buildList {
        val acting = WerewolfGame.actingSeats(shown)
        if (acting.any(link::isBot)) add(Chore("bot $moves", 1200) { link.botPlay() })
        if (discussing && !link.shared) {
            add(talk(clockKey, 2000, 3500) { WerewolfBot().chooseClaim(shown, it, Random.Default) })
        }
        // The talk also ends when the host's own player is out.
        if (discussing && !canAct) {
            add(Chore("late $clockKey", turnSeconds * 1000 + LATE_MS) { link.send(0, WerewolfMove(advance = true)) })
        }
    }

    override fun redealt() {
        played.clear()
        pass?.reset()
    }

    /** The next scene of what is shown now, once each; null when there is none left. */
    fun beat(): WebBeat? {
        val deaths = shown.lastDeaths.zip(shown.lastDeathCauses)
        val sign = shown.lastDeaths.sorted().joinToString(",")
        val (lynched, others) = deaths.partition { it.second == "lynch" }
        fun once(key: String, kind: Int, sinks: List<Pair<Int, String>> = emptyList()) =
            if (played.add(key)) WebBeat(kind, sinks.map { it.first }.toIntArray()) else null
        if (lynched.isNotEmpty()) once("lynch-$sign", WerewolfVillageAnimator.BEAT_LYNCH, lynched)?.let { return it }
        if (finished) {
            // Whoever fell last goes first.
            if (others.isNotEmpty()) once("dawn-$day-$sign", WerewolfVillageAnimator.BEAT_DAWN, others)?.let { return it }
            return once("win", if (townWon) WerewolfVillageAnimator.BEAT_WIN_TOWN else WerewolfVillageAnimator.BEAT_WIN_WOLVES)
        }
        return when (phase) {
            WerewolfPhase.NIGHT -> once("night-$day", WerewolfVillageAnimator.BEAT_NIGHT)
            WerewolfPhase.DISCUSS, WerewolfPhase.SHERIFF_ELECT, WerewolfPhase.HUNTER, WerewolfPhase.SUCCESSOR ->
                once("dawn-$day-$sign", WerewolfVillageAnimator.BEAT_DAWN, others)
            else -> null
        }
    }

    private companion object {
        const val LATE_MS = 1500
    }
}
