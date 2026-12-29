import com.ardeman.krida.core.games.BalokBoard
import com.ardeman.krida.core.games.BalokBot
import com.ardeman.krida.core.games.BalokGame
import com.ardeman.krida.core.games.BalokMove
import com.ardeman.krida.core.games.BalokOptions
import com.ardeman.krida.core.games.BalokRules
import com.ardeman.krida.core.games.BalokShatter
import com.ardeman.krida.core.games.BalokState
import com.ardeman.krida.core.games.ResultFeel
import com.ardeman.krida.core.progress.Cosmetics
import com.ardeman.krida.core.progress.CosmeticsEngine
import kotlin.random.Random

internal val balok = Game<BalokState, BalokMove>(
    BalokGame,
    rules = { BalokRules(BalokOptions(it.flag("clearPlaysAgain", false))) },
    bot = { BalokBot(BalokBot.Level.valueOf(it)) },
    table = ::WebBalok,
)

/** Balok's wood board and its blocks, as plain JavaScript values. */
@JsExport
object WebBalokBoard {
    val size = BalokGame.SIZE
    val fitHalf: Float = BalokBoard.fitHalf()
    /** The height the blocks lie on. */
    val top: Float = BalokBoard.TOP
    val maxShards = BalokShatter.MAX_SHARDS
    val shatterMs: Int = (BalokShatter.DURATION * 1000).toInt()
    /** Points for one line. */
    val line = BalokGame.LINE

    fun board() = WebMesh(BalokBoard.boardMesh())
    /** White: each block is tinted with [tint]. */
    fun block() = WebMesh(BalokBoard.blockMesh())
    fun cell(cell: Int): FloatArray = BalokBoard.cellCenter(cell / size, cell % size)
    /** The color of [seat]'s blocks with cosmetics item [piecesId]. */
    fun tint(seat: Int, piecesId: String): FloatArray =
        Cosmetics.balokSeatTint(BalokBoard.SEAT_RGB[seat % BalokBoard.SEAT_RGB.size], piecesId)
    fun seatColor(seat: Int): String = css(BalokBoard.SEAT_RGB[seat % BalokBoard.SEAT_RGB.size])
    /** The cells of [piece], as `row * size + column` from its top-left. */
    fun piece(piece: Int): IntArray = BalokGame.pieces.getOrNull(piece).orEmpty().toIntArray()
}

/** The apps' line blast: call [step] each frame while [active]. */
@JsExport
class WebBalokShatter {
    private val shatter = BalokShatter()
    val active: Boolean get() = shatter.active
    val count: Int get() = shatter.shardCount
    fun play(rows: IntArray, cols: IntArray) = shatter.play(rows.toList(), cols.toList())
    fun step(seconds: Float): Boolean = shatter.step(seconds)
    fun visible(shard: Int): Boolean = shatter.visible(shard)
    fun matrix(shard: Int): FloatArray = shatter.matrix(shard)
}

@JsExport
class WebBalok internal constructor(link: WebLink, first: BalokState) :
    WebTable<BalokState, BalokMove>(link, BalokGame, first) {
    /** Seats that ran out of room with the snapshot being shown. */
    var newlyOut: IntArray = IntArray(0)
        private set

    override fun rolls(state: BalokState) = state.openingRolls
    override val opening: Boolean get() = shown.opening
    override val seats: Int get() = shown.scores.size
    override fun places(): IntArray = IntArray(seats) { ResultFeel.balokPlace(shown, it) ?: seats }

    /** The seat on each cell, -1 where it is empty. */
    fun board(): IntArray = shown.board.toIntArray()
    /** Piece ids, -1 for a slot already used. */
    fun tray(): IntArray = shown.tray.toIntArray()
    fun score(seat: Int): Int = shown.scores[seat]
    fun isOut(seat: Int): Boolean = shown.out[seat]
    val clearPlaysAgain: Boolean get() = shown.clearPlaysAgain

    /** What the last placement covered and cleared. */
    val lastSeat: Int get() = shown.lastSeat ?: -1
    fun lastCells(): IntArray = shown.lastCells.toIntArray()
    fun lastRows(): IntArray = shown.lastRows.toIntArray()
    fun lastCols(): IntArray = shown.lastCols.toIntArray()

    /** The cosmetics item [seat] plays with. */
    fun piecesOf(seat: Int): String = CosmeticsEngine.resolvePeer(link.playerAt(seat)?.cosmetics).balokPieces

    fun canPlace(slot: Int, row: Int, col: Int): Boolean =
        canAct && !opening && BalokGame.validate(shown, turn, BalokMove(slot, row, col)) == null

    /** Row and column of the top-left of the piece in [slot] when a finger on [row], [col] holds its middle. */
    fun centered(slot: Int, row: Int, col: Int): IntArray? =
        shown.tray.getOrNull(slot)?.let { BalokGame.centered(it, row, col) }

    fun place(slot: Int, row: Int, col: Int): Boolean = !opening && submit(BalokMove(slot, row, col))
    override fun roll(): Boolean = opening && submit(BalokMove(0, 0, 0))
    override fun timeOut(auto: Boolean): Boolean =
        if (opening) roll() else BalokGame.timeoutMove(shown, turn, Random.Default)?.let(::submit) == true

    override fun prepare(update: Update<BalokState, BalokMove>) {
        newlyOut = if (update.seat == null) IntArray(0) else
            update.state.out.indices.filter { update.state.out[it] && !shown.out[it] }.toIntArray()
    }
}
