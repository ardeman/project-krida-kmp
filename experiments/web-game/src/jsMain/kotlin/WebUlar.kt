import com.ardeman.krida.core.games.UlarTanggaBoard
import com.ardeman.krida.core.games.UlarTanggaBot
import com.ardeman.krida.core.games.UlarTanggaGame
import com.ardeman.krida.core.games.UlarTanggaMove
import com.ardeman.krida.core.games.UlarTanggaOptions
import com.ardeman.krida.core.games.UlarTanggaPlay
import com.ardeman.krida.core.games.UlarTanggaRules
import com.ardeman.krida.core.games.UlarTanggaState
import com.ardeman.krida.core.progress.Ranked

internal val ular = Game<UlarTanggaState, UlarTanggaMove>(
    UlarTanggaGame,
    rules = {
        UlarTanggaRules(
            UlarTanggaOptions(
                bounceBack = it.flag("bounceBack", false),
                sixToEnter = it.flag("sixToEnter", false),
                firstFinishEnds = it.flag("firstFinishEnds", false),
                sixRollsAgain = it.flag("sixRollsAgain", true),
            ),
        )
    },
    bot = { UlarTanggaBot },
    table = ::WebUlar,
)

/** The corners of the boxes in [parts], x, y, z each. */
internal fun corners(parts: List<List<FloatArray>>): Array<Array<FloatArray>> =
    parts.map { it.toTypedArray() }.toTypedArray()

/** The shared board shapes and positions, as plain JavaScript values. */
@JsExport
object WebUlarBoard {
    val cameraEye: FloatArray = UlarTanggaBoard.cameraEye
    val cameraTarget: FloatArray = UlarTanggaBoard.cameraTarget
    val cameraFov: Float = UlarTanggaBoard.CAMERA_VERTICAL_FOV_DEGREES
    val top: Float = UlarTanggaBoard.TOP
    val colors = UlarTanggaGame.COLORS

    fun board(boardId: String) = WebMesh(UlarTanggaBoard.boardMesh(boardId))
    /** The start, under squares 1 and 2 or on the [left] of the board. */
    fun pad(left: Boolean, boardId: String) = WebMesh(UlarTanggaBoard.startPadMesh(left, boardId))
    fun snakes(): Array<WebMesh> = UlarTanggaBoard.snakeMeshes().map(::WebMesh).toTypedArray()
    fun pawn(color: Int) = WebMesh(UlarTanggaBoard.pieceMesh(color))
    fun color(color: Int): String = css(UlarTanggaBoard.pieceColor(color))
    /** The corners of the board, then of the start. */
    fun bounds(left: Boolean): Array<Array<FloatArray>> = corners(UlarTanggaBoard.bounds(left))
    fun spot(square: Int, seat: Int, shared: Boolean, left: Boolean): FloatArray =
        UlarTanggaBoard.pieceSpot(square, seat, shared, left)
    /** World position of square [square] (1..100). */
    fun anchor(square: Int): FloatArray = UlarTanggaBoard.squareAnchor(square)
}

@JsExport
class WebUlar internal constructor(link: WebLink, first: UlarTanggaState) :
    WebTable<UlarTanggaState, UlarTanggaMove>(link, UlarTanggaGame, first) {
    private var play: UlarTanggaPlay? = null

    /** The face thrown in the turn being shown, or 0. */
    val face: Int get() = play?.roll ?: 0
    /** The squares its pawn walks, one by one; none when it can't move. */
    fun steps(): IntArray = play?.steps.orEmpty().toIntArray()
    /** The way up a ladder or down a snake after that: x, y, z each. */
    fun jump(): Array<FloatArray> {
        val at = play?.takeIf { it.jumpTo != null }?.steps?.last() ?: return emptyArray()
        return (if (at in UlarTanggaGame.LADDERS) UlarTanggaBoard.ladderPath(at) else UlarTanggaBoard.snakePath(at)).toTypedArray()
    }
    val climbs: Boolean get() = play?.steps?.lastOrNull() in UlarTanggaGame.LADDERS
    /** That turn brings the pawn to 100. */
    val reaches: Boolean get() = play?.let { it.state.finishOrder.size > shown.finishOrder.size } == true

    override fun rolls(state: UlarTanggaState) = state.openingRolls
    override val opening: Boolean get() = shown.opening
    override val seats: Int get() = shown.positions.size
    fun square(seat: Int): Int = shown.positions[seat]
    fun color(seat: Int): Int = shown.color(seat)
    /** Seats in play order. */
    fun order(): IntArray = shown.playOrder.toIntArray()
    /** Whoever moved last threw a 6 and plays again. */
    val again: Boolean get() = !finished && !opening && shown.lastSeat == turn && shown.lastRoll == 6

    /** Where [seat]'s pawn stands now, or after the turn being shown when [after]. */
    fun spot(seat: Int, left: Boolean, after: Boolean): FloatArray {
        val positions = (pending?.state?.takeIf { after } ?: shown).positions
        val square = positions[seat]
        return UlarTanggaBoard.pieceSpot(square, seat, positions.count { it == square } > 1, left)
    }

    override fun places(): IntArray = Ranked.placesFromOrder(UlarTanggaGame.ranking(shown), seats).toIntArray()

    override fun roll(): Boolean = submit(UlarTanggaMove())
    override fun timeOut(auto: Boolean): Boolean = roll()

    override fun prepare(update: Update<UlarTanggaState, UlarTanggaMove>) {
        val seat = update.seat
        val roll = update.state.lastRoll
        play = if (seat == null || update.move == null || roll == null || shown.opening || shown.finished) null
        else UlarTanggaGame.play(shown, seat, roll)
    }
}
