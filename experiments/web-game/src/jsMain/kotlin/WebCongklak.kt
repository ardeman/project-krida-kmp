import com.ardeman.krida.core.games.CongklakBoard
import com.ardeman.krida.core.games.CongklakBot
import com.ardeman.krida.core.games.CongklakGame
import com.ardeman.krida.core.games.CongklakMove
import com.ardeman.krida.core.games.CongklakRules
import com.ardeman.krida.core.games.CongklakSeeds
import com.ardeman.krida.core.games.CongklakStarter
import com.ardeman.krida.core.games.CongklakState
import com.ardeman.krida.core.games.SowStep
import com.ardeman.krida.core.progress.Cosmetics
import kotlin.random.Random

internal val congklak = Game<CongklakState, CongklakMove>(
    CongklakGame,
    rules = { CongklakRules(it.flag("afterStore", true), CongklakStarter.RANDOM, it.flag("storeNext", false)) },
    bot = { CongklakBot(CongklakBot.Level.valueOf(it)) },
    table = ::WebCongklak,
)

/** The shared board shapes and positions, as plain JavaScript values. */
@JsExport
object WebCongklakBoard {
    val pits = CongklakGame.PITS
    val holes = CongklakGame.HOLES
    val seedCount = CongklakBoard.SEED_COUNT
    val cameraEye: FloatArray = CongklakBoard.cameraEye
    val cameraTarget: FloatArray = CongklakBoard.cameraTarget
    val cameraFov: Float = CongklakBoard.CAMERA_HORIZONTAL_FOV_DEGREES

    /** The board in the wood of cosmetics item [boardId]. */
    fun board(boardId: String): WebMesh {
        val (wood, dark) = Cosmetics.congklakWood(boardId)
        return WebMesh(CongklakBoard.boardMesh(wood, dark))
    }
    fun seed(variant: Int, seedsId: String) =
        WebMesh(CongklakBoard.seedMesh(variant, Cosmetics.congklakSeeds(seedsId)[variant]))
    fun ring() = WebMesh(CongklakBoard.ringMesh())
    fun seedVariant(seed: Int): Int = CongklakBoard.seedVariant(seed)
    fun yaw(seed: Int): Float = CongklakBoard.yaw(seed)
    fun pitAnchor(pit: Int): FloatArray = CongklakBoard.pitAnchor(pit)
    fun ringOrigin(pit: Int): FloatArray = CongklakBoard.ringOrigin(pit)
    fun isStore(pit: Int): Boolean = CongklakGame.isStore(pit)

    /** Where the seeds lie before a game, for the menu. */
    fun start(): FloatArray = CongklakSeeds(CongklakGame.initialState(2, Random.Default).pits).targets()
}

/** A Congklak board. A move is shown with [step], [stepCount] times, then [settle]. */
@JsExport
class WebCongklak internal constructor(link: WebLink, first: CongklakState) :
    WebTable<CongklakState, CongklakMove>(link, CongklakGame, first) {
    private val seeds = CongklakSeeds(first.pits)
    private var steps: List<SowStep> = emptyList()

    val stepCount: Int get() = steps.size
    /** The move being shown takes seeds from the other side. */
    var captured = false
        private set
    /** The seat that moved last plays again. */
    var extraTurn = false
        private set

    override fun rolls(state: CongklakState) = state.openingRolls
    override val opening: Boolean get() = shown.opening
    override val seats: Int get() = 2

    fun score(seat: Int): Int = CongklakGame.score(shown, seat)
    fun counts(): IntArray = seeds.counts().toIntArray()
    fun hand(): Int = seeds.handCount()
    fun targets(): FloatArray = seeds.targets()

    /** The rules of this game, chosen before it (or by the host). */
    val captureAfterStore: Boolean get() = shown.tembakAfterStore
    val storeEndsTurn: Boolean get() = shown.storeEndsTurn

    override fun places(): IntArray {
        val winner = CongklakGame.winner(shown) ?: -1
        return IntArray(2) { if (winner < 0 || it == winner) 1 else 2 }
    }

    fun canPlay(hole: Int): Boolean =
        canAct && !shown.opening && CongklakGame.validate(shown, shown.turn, CongklakMove(hole)) == null

    /** The hole the hard computer would play, or -1. */
    fun hint(): Int = if (!canAct || shown.opening) -1 else
        CongklakBot(CongklakBot.Level.HARD).chooseMove(shown, shown.turn, Random.Default).hole

    fun play(hole: Int): Boolean = submit(CongklakMove(hole))

    override fun roll(): Boolean = opening && play(0)

    override fun timeOut(auto: Boolean): Boolean =
        play(if (opening) 0 else CongklakGame.timeoutMove(shown, shown.turn, Random.Default)?.hole ?: 0)

    override fun prepare(update: Update<CongklakState, CongklakMove>) {
        steps = emptyList()
        captured = false
        extraTurn = false
        val seat = update.seat ?: return
        val move = update.move ?: return
        val before = shown
        if (before.opening || before.finished || before.turn != seat || CongklakGame.validate(before, seat, move) != null) return
        val play = CongklakGame.play(before, seat, move)
        steps = CongklakSeeds.steps(before.pits, CongklakGame.pit(seat, move.hole), play.path)
        captured = play.capturedFrom != null
        extraTurn = play.extraTurn && !update.state.finished
    }

    /** Shows step [i] of the move. Returns the pit a seed fell into, -1 for a pick-up. */
    fun step(i: Int): Int {
        val step = steps[i]
        seeds.apply(step)
        return if (step.pickUp) -1 else step.pit
    }

    override fun settled(): Boolean {
        if (seeds.counts() == shown.pits) return false
        seeds.settle(shown.pits)
        return true
    }
}
