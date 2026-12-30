import com.ardeman.krida.core.games.DiceOff
import com.ardeman.krida.core.session.GameRules

internal class Update<S, M>(val state: S, val seat: Int?, val move: M?)

/** How the next snapshot came to be. Animate it, call [WebTable.settle] on the way. */
@JsExport
class WebStep internal constructor(
    /** Who moved, -1 for a snapshot without a move (a new game, a rejoin). */
    val seat: Int,
    /** The face [seat] threw in the opening dice-off, or 0. */
    val die: Int,
)

/**
 * One game's board on this page, fed with snapshots by a [WebLink]. Everything read here is the
 * shown state: it trails the rules while a move is animated.
 */
@JsExport
abstract class WebTable<S : Any, M : Any> internal constructor(
    internal val link: WebLink,
    internal val rules: GameRules<S, M>,
    first: S,
) {
    internal var shown: S = first
    internal var pending: Update<S, M>? = null
    private val queue = ArrayDeque<Update<S, M>>()

    /** Snapshots shown so far: the same number means nothing happened. */
    var moves = 0
        private set

    open val turn: Int get() = rules.currentTurn(shown)
    val finished: Boolean get() = rules.isFinished(shown)
    internal abstract fun rolls(state: S): List<List<Int>>
    /** The dice-off for the first turn is still on. */
    abstract val opening: Boolean
    abstract val seats: Int
    /** Finishing place per seat, 1 first; equal seats share one. Only once [finished]. */
    abstract fun places(): IntArray
    val idle: Boolean get() = queue.isEmpty() && pending == null

    /** Dice-off throws per round, one face per seat, 0 where none was thrown. */
    fun rounds(): Array<IntArray> = rolls(shown).map { it.toIntArray() }.toTypedArray()

    /** This page may act now, for the seat in [turn]. */
    open val canAct: Boolean get() = idle && !finished && link.isLocal(turn) && link.ready

    /** The countdown for a person's move; 0 for none. */
    open val turnSeconds: Int get() = 15

    /** The countdown is for everyone to see, also on another player's turn. */
    open val ticks: Boolean get() = false

    /** Whoever let the time run out is played for until they touch the page. */
    open val autopilot: Boolean get() = true

    /** The autopilot leaves what comes now its whole countdown. */
    open val unhurried: Boolean get() = false

    /** The countdowns start again when this changes. */
    open val clockKey: String get() = "$moves"

    /** Throws the die during the dice-off. */
    abstract fun roll(): Boolean

    /** The countdown ran out. [auto]: the player let it happen before, so play on for them. */
    abstract fun timeOut(auto: Boolean): Boolean

    /** Milliseconds until the page that runs the rules calls [hostAct], or -1. */
    open val hostWait: Int get() = when {
        !link.hosting || !idle || finished || !link.isBot(turn) -> -1
        opening -> 1500
        else -> 1200
    }

    /** [hostWait] starts again when this changes. */
    open val hostKey: String get() = clockKey

    /** [hostAct] may leave the board as it was, and has more to do later. */
    open val hostGoesOn: Boolean get() = false

    /** What only the host's clock does: the computer's move, or a game's own timer. */
    open fun hostAct() { if (hostWait >= 0) link.botPlay() }

    /** Plays [move] for the seat in [turn]. False when it is not allowed. */
    internal fun submit(move: M): Boolean {
        val seat = turn
        if (!canAct || rules.validate(shown, seat, move) != null) return false
        link.send(seat, move)
        return true
    }

    internal fun deliver(state: S, seat: Int?, move: M?) {
        queue.addLast(Update(state, seat, move))
        // A tab that slept catches up at once instead of replaying every move.
        if (queue.size > MAX_BEHIND) {
            queue.clear()
            queue.addLast(Update(state, null, null))
        }
    }

    /** Takes the next snapshot, or null when the board is up to date. */
    fun next(): WebStep? {
        if (pending != null) return null
        val update = queue.removeFirstOrNull() ?: return null
        pending = update
        prepare(update)
        if (update.seat == null || update.move == null) return WebStep(-1, 0)
        if (!opening) return WebStep(update.seat, 0)
        val thrown = DiceOff.between(rolls(shown), rolls(update.state))
        return WebStep(thrown?.first ?: -1, thrown?.second ?: 0)
    }

    /** Reads what the game animates from [shown] to [update]. */
    internal abstract fun prepare(update: Update<S, M>)

    /** Shows the snapshot [next] took. True when the game's pieces still had to move. */
    fun settle(): Boolean {
        val update = pending ?: return false
        pending = null
        shown = update.state
        moves++
        return settled()
    }

    internal open fun settled(): Boolean = false

    private companion object {
        const val MAX_BEHIND = 4
    }
}
