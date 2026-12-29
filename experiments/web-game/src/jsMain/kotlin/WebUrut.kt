import com.ardeman.krida.core.games.UrutBoard
import com.ardeman.krida.core.games.UrutBot
import com.ardeman.krida.core.games.UrutCues
import com.ardeman.krida.core.games.UrutFlips
import com.ardeman.krida.core.games.UrutMove
import com.ardeman.krida.core.games.UrutOptions
import com.ardeman.krida.core.games.UrutPhase
import com.ardeman.krida.core.games.UrutRules
import com.ardeman.krida.core.games.UrutState
import com.ardeman.krida.core.protocol.Krida

internal val urut = Game<UrutState, UrutMove>(
    UrutRules(),
    rules = { UrutRules(UrutOptions(it.number("cards", UrutRules.DEFAULT_CARDS))) },
    bot = { UrutBot(UrutBot.Level.valueOf(it)) },
    table = ::WebUrut,
)

/** Urut Angka's wood table with its turning cards, for one game. The grid never changes. */
@JsExport
class WebUrutCards(val cards: Int, wide: Boolean) {
    private val grid = UrutBoard.grid(cards, wide)
    private val flips = UrutFlips(grid)
    val width: Float = grid.width
    val depth: Float = grid.depth
    /** The height the cards lie on. */
    val top: Float = UrutBoard.TOP

    /** Left, top, width and height of a card's place, as shares of the table. */
    fun rect(place: Int): FloatArray = grid.rect(place)
    fun table() = WebMesh(UrutBoard.tableMesh(grid))
    fun card() = WebMesh(UrutBoard.cardMesh())
    fun back(underside: Boolean) = WebMesh(UrutBoard.backMesh(underside))
    fun digits(number: Int) = WebMesh(UrutBoard.digitsMesh(number))
    fun halo(wrong: Boolean) = WebMesh(UrutBoard.haloMesh(wrong))
    fun cross() = WebMesh(UrutBoard.crossMesh())

    fun show(faces: IntArray, snap: Boolean) = flips.show(faces.toList(), snap)
    /** True while a card is still turning. */
    fun step(seconds: Float): Boolean = flips.step(seconds)
    fun number(place: Int): Int = flips.number(place)
    fun settled(place: Int): Boolean = flips.settled(place)
    fun matrix(place: Int): FloatArray = flips.matrix(place)
    fun flat(place: Int): FloatArray = flips.flat(place)
}

@JsExport
class WebUrut internal constructor(link: WebLink, first: UrutState) :
    WebTable<UrutState, UrutMove>(link, UrutRules(), first) {
    /** What the snapshot being shown sounds like: `UrutCue` names. */
    var cues: Array<String> = emptyArray()
        private set

    override fun rolls(state: UrutState) = state.openingRolls
    override val opening: Boolean get() = shown.opening
    override val seats: Int get() = shown.players
    override fun places(): IntArray = shown.places().toIntArray()

    val cards: Int get() = shown.cards
    /** The number to find now. */
    val target: Int get() = if (shown.finished) shown.cards else shown.target
    /** Cards opened this turn. */
    val found: Int get() = shown.open.size
    /** Turns taken, this one included. */
    val turns: Int get() = shown.turns
    /** A [UrutPhase]. */
    val phase: String get() = shown.phase
    /** The turn was lost to the clock, not to a card. */
    val late: Boolean get() = shown.phase == UrutPhase.MISS && shown.shown == null
    val nextSeat: Int get() = shown.next
    /** The place with a rim, or -1. */
    val marked: Int get() = shown.shown ?: shown.open.lastOrNull().takeIf { shown.phase == UrutPhase.PLAY } ?: -1
    fun best(seat: Int): Int = shown.best[seat]
    /** The number on each card, 0 face down. */
    fun faces(): IntArray = IntArray(shown.cards, shown::faceUp)
    /** Playback rate of the sound for the card just found. */
    fun pitch(): Float = UrutCues.pitch(shown.open.size, shown.cards)

    override val canAct: Boolean get() = super.canAct && (shown.opening || shown.phase == UrutPhase.PLAY)
    override val turnSeconds: Int get() = if (opening) super.turnSeconds else (Krida.URUT_CARD_MS / 1000).toInt()

    fun play(card: Int): Boolean = !opening && submit(UrutMove.open(card))
    override fun roll(): Boolean = opening && submit(UrutMove.roll())
    override fun timeOut(auto: Boolean): Boolean = when {
        opening -> roll()
        auto -> submit(UrutMove.auto())
        else -> submit(UrutMove.timeUp())
    }

    /** The host also closes shown cards, and ends the turn of a player whose page stays silent. */
    override val hostWait: Int get() = when {
        !link.hosting || !idle || finished -> -1
        shown.phase == UrutPhase.MISS || shown.phase == UrutPhase.HINT -> Krida.URUT_SHOW_MS.toInt()
        link.isBot(turn) || opening || link.isLocal(turn) || !link.isHere(turn) -> super.hostWait
        else -> (Krida.URUT_CARD_MS + Krida.KATA_LATE_MS).toInt()
    }

    override fun hostAct() {
        when {
            hostWait < 0 -> Unit
            shown.phase == UrutPhase.MISS || shown.phase == UrutPhase.HINT -> link.send(0, UrutMove.advance())
            link.isBot(turn) -> super.hostAct()
            else -> link.send(0, UrutMove.timeUp())
        }
    }

    override fun prepare(update: Update<UrutState, UrutMove>) {
        cues = if (update.seat == null) emptyArray() else
            UrutCues.between(shown, update.state, link::isLocal).map { it.name }.toTypedArray()
    }
}
