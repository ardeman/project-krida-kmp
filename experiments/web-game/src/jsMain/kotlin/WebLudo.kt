import com.ardeman.krida.core.games.LudoBoard
import com.ardeman.krida.core.games.LudoBot
import com.ardeman.krida.core.games.LudoGame
import com.ardeman.krida.core.games.LudoMove
import com.ardeman.krida.core.games.LudoOptions
import com.ardeman.krida.core.games.LudoRules
import com.ardeman.krida.core.games.LudoState
import com.ardeman.krida.core.games.ResultFeel
import com.ardeman.krida.core.progress.CosmeticsEngine
import com.ardeman.krida.core.progress.Ranked
import kotlin.random.Random

internal val ludo = Game<LudoState, LudoMove>(
    LudoGame,
    rules = {
        LudoRules(
            LudoOptions(
                sixToEnter = it.flag("sixToEnter", true),
                sixRollsAgain = it.flag("sixRollsAgain", true),
                captureRollsAgain = it.flag("captureRollsAgain", true),
                firstFinishEnds = it.flag("firstFinishEnds", false),
                blocksStopPassing = it.flag("blocksStopPassing", true),
            ),
        )
    },
    bot = { LudoBot(LudoBot.Level.valueOf(it)) },
    table = ::WebLudo,
)

/** The shared board shapes and positions, as plain JavaScript values. */
@JsExport
object WebLudoBoard {
    val pawns = LudoGame.PAWNS
    val colors = LudoGame.COLORS
    val cameraTarget: FloatArray = LudoBoard.cameraTarget
    val cameraFov: Float = LudoBoard.CAMERA_VERTICAL_FOV_DEGREES
    val top: Float = LudoBoard.TOP

    /** The camera that has [color]'s yard bottom-left. */
    fun cameraEye(color: Int): FloatArray = LudoBoard.cameraEyeFor(color)
    fun board() = WebMesh(LudoBoard.boardMesh())
    fun pawn(color: Int, pawnsId: String) = WebMesh(LudoBoard.pieceMesh(color, pawnsId))
    fun ring() = WebMesh(LudoBoard.ringMesh())
    fun color(color: Int): String = css(LudoBoard.pieceColor(color))
    fun bounds(): Array<Array<FloatArray>> = corners(LudoBoard.bounds())
    /** The slot of a pawn at home in its yard. */
    fun yard(color: Int, pawn: Int): FloatArray = LudoBoard.tokenAnchor(color, pawn, LudoGame.YARD)
    val grid = LudoBoard.GRID
    /** World XZ of board cell [spot] (`row * 15 + col`). */
    fun cell(spot: Int): FloatArray = LudoBoard.cellCenter(spot % grid, spot / grid)
}

@JsExport
class WebLudo internal constructor(link: WebLink, first: LudoState) :
    WebTable<LudoState, LudoMove>(link, LudoGame, first) {
    private val after: LudoState? get() = pending?.takeIf { it.seat != null && it.move != null }?.state?.takeIf { !shown.opening }

    // The turn being shown

    /** The face just thrown, or 0 when it was thrown before and a pawn is picked now. */
    val face: Int get() = after?.lastRoll?.takeIf { shown.roll == null } ?: 0
    /** The pawn that moves, or -1. */
    val pawn: Int get() = after?.lastPawn ?: -1
    /** Its way, square by square: x, y, z each. */
    fun path(): Array<FloatArray> {
        val state = after ?: return emptyArray()
        val seat = state.lastSeat ?: return emptyArray()
        val pawn = state.lastPawn ?: return emptyArray()
        val way = LudoGame.walk(state.lastFrom ?: return emptyArray(), state.lastTo ?: return emptyArray())
        // The last hop lands on top of a tower or beside another color.
        return (way.dropLast(1).map { LudoBoard.tokenAnchor(state.color(seat), pawn, it) } + LudoBoard.tokenSpot(state, seat, pawn)).toTypedArray()
    }
    val reachesHome: Boolean get() = after?.lastTo == LudoGame.FINISH
    /** The pawns it sends back: seat, pawn each. */
    fun captures(): Array<IntArray> = after?.lastCaptures.orEmpty().map { intArrayOf(it.seat, it.pawn) }.toTypedArray()

    // The board

    override fun rolls(state: LudoState) = state.openingRolls
    override val opening: Boolean get() = shown.opening
    override val seats: Int get() = shown.tokens.size
    fun color(seat: Int): Int = shown.color(seat)
    fun pawnsOf(seat: Int): String = CosmeticsEngine.resolvePeer(link.playerAt(seat)?.cosmetics).ludoPawns
    fun home(seat: Int): Int = ResultFeel.ludoHome(shown, seat)
    /** Seats in play order. */
    fun order(): IntArray = shown.order.ifEmpty { shown.tokens.indices.toList() }.toIntArray()

    /** Where a pawn stands now, or after the turn being shown when [after]. */
    fun spot(seat: Int, pawn: Int, after: Boolean): FloatArray =
        LudoBoard.tokenSpot(pending?.state?.takeIf { after } ?: shown, seat, pawn)

    /** The die is thrown and one of several pawns has to be picked. */
    val picking: Boolean get() = !opening && !finished && shown.roll != null
    /** The pawns the person at this page may move now. */
    fun legal(): IntArray {
        val roll = shown.roll
        return if (!canAct || !picking || roll == null) IntArray(0) else LudoGame.legalPawns(shown, turn, roll).toIntArray()
    }
    private val sameSeat: Boolean get() = !opening && !finished && !picking && shown.lastSeat == turn
    val sixAgain: Boolean get() = sameSeat && shown.lastRoll == 6
    val captureAgain: Boolean get() = sameSeat && shown.lastCaptures.isNotEmpty()
    /** The last player threw a third 6 in a row. */
    val burned: Boolean get() = shown.burnedSix && !finished

    override fun places(): IntArray = Ranked.placesFromOrder(LudoGame.ranking(shown), seats).toIntArray()

    override fun roll(): Boolean = submit(LudoMove())
    fun move(pawn: Int): Boolean = submit(LudoMove(pawn))
    override fun timeOut(auto: Boolean): Boolean =
        if (picking) LudoGame.timeoutMove(shown, turn, Random.Default)?.let(::submit) == true else roll()

    override fun prepare(update: Update<LudoState, LudoMove>) = Unit
}
