import com.ardeman.krida.core.games.GapleBoard
import com.ardeman.krida.core.games.GapleBot
import com.ardeman.krida.core.games.GapleGame
import com.ardeman.krida.core.games.GapleLayout
import com.ardeman.krida.core.games.GapleMove
import com.ardeman.krida.core.games.GapleOptions
import com.ardeman.krida.core.games.GaplePlaced
import com.ardeman.krida.core.games.GapleRules
import com.ardeman.krida.core.games.GapleScene
import com.ardeman.krida.core.games.GapleState
import com.ardeman.krida.core.games.GapleTile
import com.ardeman.krida.core.progress.Ranked
import com.ardeman.krida.core.protocol.Krida
import kotlin.random.Random

internal val gaple = Game<GapleState, GapleMove>(
    GapleGame,
    // What is left out means the same as in a lobby.
    rules = { GapleRules(GapleOptions(it.flag("partners", false), it.flag("draw", false), it.flag("match", false))) },
    bot = { GapleBot(GapleBot.Level.valueOf(it)) },
    table = ::WebGaple,
)

/** A tile's place in [GapleGame.SET], which is how the page names it. */
private val GapleTile.id: Int get() = GapleGame.SET.indexOf(this)
private val GaplePlaced.tile: GapleTile get() = GapleTile(minOf(left, right), maxOf(left, right))
private fun List<GapleTile>.ids(): IntArray = map { it.id }.toIntArray()

private fun matrixIn(line: List<GaplePlaced>, layout: GapleLayout, index: Int): FloatArray =
    GapleScene.tileMatrix(line[index].tile, line[index], layout.tiles[index])

/** Gaple's table and tiles, as plain JavaScript values. A tile is its number in the set. */
@JsExport
object WebGapleTable {
    val tiles = GapleGame.SET.size
    val tileHeight = GapleScene.TILE_H
    val cameraEye: FloatArray get() = GapleScene.cameraEye
    val cameraTarget: FloatArray get() = GapleScene.cameraTarget
    val cameraFov = GapleScene.CAMERA_VERTICAL_FOV_DEGREES
    val handScale = GapleScene.HAND_SCALE
    val liftPlayable = GapleScene.HAND_LIFT_PLAYABLE
    val liftPicked = GapleScene.HAND_LIFT_PICKING
    /** The points per match that win it. */
    val match = GapleGame.MATCH

    fun table() = WebMesh(GapleScene.tableMesh())
    fun tile(tile: Int, tilesId: String) = GapleGame.SET[tile].let { WebMesh(GapleScene.tileMesh(it.a, it.b, tilesId)) }
    fun back() = WebMesh(GapleScene.backMesh())
    fun ring() = WebMesh(GapleScene.ringMesh())
    /** The two numbers on [tile]. */
    fun pips(tile: Int): IntArray = GapleGame.SET[tile].let { intArrayOf(it.a, it.b) }

    /** Corners the picture is fitted to. */
    fun fit(): Array<FloatArray> = GapleScene.fitBounds().toTypedArray()
    /** Corners of your own hand, which must stay on screen. */
    fun handBounds(): Array<FloatArray> = GapleScene.nearHandBounds().toTypedArray()

    /** Where tile [index] of [count] lies in the hand on [side] (0 is nearest, then clockwise). */
    fun handMatrix(side: Int, index: Int, count: Int, lift: Float, scale: Float): FloatArray =
        GapleScene.handMatrix(side, index, count, lift, scale)
    fun handCenter(side: Int): FloatArray = GapleScene.handCenter(side)

    /** The three tiles on the menu's table, as the apps' card. */
    private val sample = listOf(GaplePlaced(4, 6), GaplePlaced(6, 6), GaplePlaced(6, 3))
    fun sampleTiles(): IntArray = sample.map { it.tile }.ids()
    fun sampleMatrix(index: Int): FloatArray = matrixIn(sample, GapleBoard.layout(sample, 1), index)
}

@JsExport
class WebGaple internal constructor(link: WebLink, first: GapleState) :
    WebTable<GapleState, GapleMove>(link, GapleGame, first) {
    private var layout = GapleBoard.layout(first.line, first.origin)
    /** Several people share this page: who has it now. */
    private var holder = 0

    override fun rolls(state: GapleState) = emptyList<List<Int>>()
    override val opening: Boolean get() = false
    override fun roll(): Boolean = false
    override val seats: Int get() = shown.players
    /** As the phones report it to the relay: a winner, or a winning team, and the rest second. */
    override fun places(): IntArray {
        val winner = shown.winner ?: -1
        val places = if (shown.partners && winner >= 0) {
            Ranked.placesForTeam(seats, (0 until seats).filter { shown.team(it) == shown.team(winner) })
        } else Ranked.placesForWinner(seats, winner)
        return places.toIntArray()
    }

    val round: Int get() = shown.round
    /** Hands go on until someone has [WebGapleTable.match] points. */
    val match: Boolean get() = shown.options.match
    val partners: Boolean get() = shown.partners
    /** Tiles still face down to draw from, or -1 without drawing. */
    val pile: Int get() = if (shown.options.draw && seats < 4) GapleGame.asideCount(shown) else -1
    /** Team of [seat], 0 or 1; the seat itself without partners. */
    fun team(seat: Int): Int = shown.team(seat)

    // Hands

    /** Whose side is nearest. */
    val viewer: Int get() = if (link.shared) holder else link.me
    fun side(seat: Int): Int = GapleScene.side(seat, viewer, seats)
    fun count(seat: Int): Int = shown.handCounts[seat]
    /** The tiles of [seat] that this page may show; empty when they lie face down. */
    fun hand(seat: Int): IntArray =
        if (shown.roundOver || (seat == viewer && !covered)) shown.hands[seat].ids() else IntArray(0)

    /** The next person has not taken the page yet: every hand is face down and the clock waits. */
    val covered: Boolean get() =
        link.shared && idle && !shown.roundOver && !link.isBot(turn) && turn != holder
    fun take() { holder = turn }

    // The line

    fun line(): IntArray = shown.line.map { it.tile }.ids()
    fun lineMatrix(index: Int): FloatArray = matrixIn(shown.line, layout, index)
    /** The place in [line] of the tile played last. */
    val lastIndex: Int get() = when (shown.lastEnd) {
        GapleGame.LEFT -> 0
        GapleGame.RIGHT -> shown.line.size - 1
        else -> shown.origin
    }
    /** Middle of the square the next tile covers at [end], 0 left and 1 right. */
    fun ringAt(end: Int): FloatArray? = (if (end == GapleGame.LEFT) layout.left else layout.right)?.let(GapleScene::ringCenter)

    // The last move

    val lastSeat: Int get() = shown.lastSeat ?: -1
    /** The numbers on the tile played last, left one first. */
    fun lastTile(): IntArray? = shown.lastTile?.let { intArrayOf(it.left, it.right) }
    /** Seats that had nothing to play after it. */
    fun passes(): IntArray = shown.lastPasses.toIntArray()
    fun drew(seat: Int): Int = shown.lastDraws.getOrNull(seat) ?: 0

    // The end of a hand

    val roundOver: Boolean get() = shown.roundOver
    /** Nobody could play. Otherwise somebody's hand is empty. */
    val blocked: Boolean get() = shown.roundEnd == "gaple"
    val roundWinner: Int get() = shown.roundWinner ?: -1
    val doubled: Boolean get() = shown.roundDoubled
    fun pipsLeft(seat: Int): Int = shown.roundPips.getOrNull(seat) ?: 0
    fun points(seat: Int): Int = shown.roundPoints.getOrNull(seat) ?: 0
    fun score(seat: Int): Int = shown.scores[seat]

    /** Deals the next hand; only the host does. */
    fun deal(): Boolean {
        if (!link.hosting || !idle || !shown.roundOver || finished) return false
        link.send(0, GapleMove(next = true))
        return true
    }

    // Playing

    override val canAct: Boolean get() = super.canAct && !shown.roundOver && !covered
    fun playable(): IntArray = if (canAct) GapleGame.playable(shown, turn).ids() else IntArray(0)
    /** The tile that has to open the game, or -1. */
    val mustPlay: Int get() = shown.mustPlay?.id ?: -1

    /** The ends to choose from for [tile]; empty when it goes down without asking. */
    fun choices(tile: Int): IntArray {
        val it = GapleGame.SET[tile]
        if (shown.line.isEmpty() || GapleGame.autoEnd(shown, it) != null) return IntArray(0)
        return GapleGame.endsFor(shown, it).toIntArray()
    }

    /** Plays [tile] on [end], or where [choices] left nothing to ask with -1. */
    fun play(tile: Int, end: Int): Boolean {
        val it = GapleGame.SET[tile]
        return submit(GapleMove(it, if (end >= 0) end else GapleGame.autoEnd(shown, it)))
    }

    override fun timeOut(auto: Boolean): Boolean =
        canAct && GapleGame.timeoutMove(shown, turn, Random.Default)?.let(::submit) == true

    // Between hands a countdown runs for everyone, and the host deals at its end.
    private val between: Boolean get() = shown.roundOver && !finished
    override val ticks: Boolean get() = between
    override val hostWait: Int get() = when {
        !between -> super.hostWait
        link.hosting && idle -> Krida.PLAY_TURN_MS.toInt()
        else -> -1
    }
    override fun hostAct() { if (between) deal() else super.hostAct() }

    override fun prepare(update: Update<GapleState, GapleMove>) = Unit
    override fun settled(): Boolean {
        layout = GapleBoard.layout(shown.line, shown.origin)
        return false
    }
}
