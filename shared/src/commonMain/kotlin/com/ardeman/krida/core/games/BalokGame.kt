package com.ardeman.krida.core.games

import com.ardeman.krida.core.protocol.Codec
import com.ardeman.krida.core.session.Bot
import com.ardeman.krida.core.session.GameRules
import com.ardeman.krida.core.session.LobbyOptionRules
import kotlin.random.Random
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable

/**
 * One placement. [slot] picks a piece in the tray. [row] and [col] are where that piece's
 * top-left cell lands. Pieces do not rotate.
 */
@Serializable
data class BalokMove(val slot: Int, val row: Int, val col: Int) {
    constructor() : this(-1, 0, 0)
}

/**
 * Shared 8×8 block puzzle. The tray holds three pieces. A full row or column clears.
 * A player who cannot place is out; the game ends when one player is left, and the
 * biggest score wins. A tie goes to the last player still in.
 *
 * [board] is row-major, `-1` empty, otherwise the seat who placed the block.
 * [tray] holds piece ids, or `-1` for a slot already used.
 * [lastRows] and [lastCols] are the lines the latest placement cleared, for the burst.
 */
@Serializable
data class BalokState(
    val board: List<Int>,
    val tray: List<Int>,
    val turn: Int = 0,
    val scores: List<Int>,
    val out: List<Boolean>,
    val finished: Boolean = false,
    val winner: Int? = null,
    val lastSeat: Int? = null,
    val lastRows: List<Int> = emptyList(),
    val lastCols: List<Int> = emptyList(),
    /** Points the latest placement added: one per block, plus [BalokGame.LINE] per line. */
    val lastGain: Int = 0,
    /** Cells the latest piece covered, including any that a line clear then emptied. */
    val lastCells: List<Int> = emptyList(),
    /** True while the opening throws are still setting [order]. */
    val opening: Boolean = false,
    /** Rounds of the dice-off. A 0 is a seat that does not throw that round, or has not yet. */
    val openingRolls: List<List<Int>> = emptyList(),
    /** Seats in play order after the dice-off. Empty means seat order. */
    val order: List<Int> = emptyList(),
    /**
     * The host's rule choice: a placement that clears a line lets the same player go again.
     * Absent (false) passes the turn on, which is also what older hosts play.
     */
    val clearPlaysAgain: Boolean = false,
)

object BalokGame : GameRules<BalokState, BalokMove> {
    const val SIZE = 8
    const val CELLS = SIZE * SIZE
    const val TRAY = 3
    /** Points for one cleared row or column. */
    const val LINE = 8

    /**
     * Piece cells are `row * SIZE + col`, with the top-left at 0. Order is fixed:
     * changing it would renumber pieces already in a saved game.
     */
    val pieces: List<List<Int>> = buildPieces()

    override val id = "balok"
    override val minPlayers = 2
    override val maxPlayers = 4
    override val stateSerializer: KSerializer<BalokState> = BalokState.serializer()
    override val moveSerializer: KSerializer<BalokMove> = BalokMove.serializer()

    override fun initialState(players: Int, random: Random): BalokState {
        require(players in minPlayers..maxPlayers) { "balok is 2 to 4 players" }
        return BalokState(
            board = List(CELLS) { -1 },
            tray = deal(random),
            scores = List(players) { 0 },
            out = List(players) { false },
            opening = true,
            openingRolls = DiceOff.fresh(players),
        )
    }

    /**
     * Simulator / screenshot helper: board after a row+column clear, with [lastRows] /
     * [lastCols] set so the UI can play the shatter. Not used in real play.
     */
    fun demoLineClear(): BalokState {
        val board = MutableList(CELLS) { -1 }
        // A few leftover blocks off the cleared cross (row 3, column 5).
        board[0 * SIZE + 0] = 1
        board[0 * SIZE + 1] = 1
        board[1 * SIZE + 0] = 1
        board[6 * SIZE + 6] = 2
        board[6 * SIZE + 7] = 2
        board[7 * SIZE + 6] = 2
        board[0 * SIZE + 7] = 1
        board[4 * SIZE + 0] = 3
        return BalokState(
            board = board,
            tray = listOf(0, 1, 2),
            turn = 0,
            scores = listOf(LINE * 2 + 1, 0),
            out = listOf(false, false),
            lastSeat = 0,
            lastRows = listOf(3),
            lastCols = listOf(5),
            lastGain = LINE * 2 + 1,
            lastCells = listOf(3 * SIZE + 5),
            opening = false,
        )
    }

    override fun currentTurn(state: BalokState): Int = state.turn

    override fun isFinished(state: BalokState): Boolean = state.finished

    override fun validate(state: BalokState, seat: Int, move: BalokMove): String? = when {
        state.finished -> "finished"
        state.opening -> if (seat != state.turn) "not_turn" else null
        seat !in state.scores.indices -> "bad_seat"
        seat != state.turn -> "not_turn"
        state.out[seat] -> "out"
        move.slot !in 0 until TRAY -> "bad_slot"
        state.tray[move.slot] !in pieces.indices -> "empty_slot"
        placed(state.tray[move.slot], move.row, move.col) == null -> "bad_cell"
        placed(state.tray[move.slot], move.row, move.col)!!.any { state.board[it] >= 0 } -> "blocked"
        else -> null
    }

    override fun apply(state: BalokState, seat: Int, move: BalokMove, random: Random): BalokState {
        if (state.opening) return openThrow(state, seat, random.nextInt(1, 7))
        val cells = placed(state.tray[move.slot], move.row, move.col)!!
        val board = state.board.toMutableList()
        for (cell in cells) board[cell] = seat
        val (rows, cols) = fullLines(board)
        for (row in rows) for (col in 0 until SIZE) board[row * SIZE + col] = -1
        for (col in cols) for (row in 0 until SIZE) board[row * SIZE + col] = -1
        val gain = cells.size + LINE * (rows.size + cols.size)
        val scores = state.scores.toMutableList().also { it[seat] += gain }
        val tray = state.tray.toMutableList().also { it[move.slot] = -1 }
        if (tray.all { it < 0 }) {
            val dealt = deal(random)
            for (i in tray.indices) tray[i] = dealt[i]
        }
        val out = state.out.toMutableList()
        val again = state.clearPlaysAgain && rows.size + cols.size > 0
        var turn = if (again) seat else nextIn(seat, out, state.order)
        while (out.count { !it } > 1 && !canPlay(board, tray, turn)) {
            out[turn] = true
            turn = nextIn(turn, out, state.order)
        }
        val finished = out.count { !it } <= 1
        return BalokState(
            board = board,
            tray = tray,
            turn = turn,
            scores = scores,
            out = out,
            finished = finished,
            winner = if (finished) winner(scores, out) else null,
            lastSeat = seat,
            lastRows = rows,
            lastCols = cols,
            lastGain = gain,
            lastCells = cells,
            order = state.order,
            clearPlaysAgain = state.clearPlaysAgain,
        )
    }

    /**
     * What the phone plays for [seat] when its turn timer runs out: the easy computer's
     * placement. Null when it is not [seat]'s turn or no piece fits.
     */
    fun timeoutMove(state: BalokState, seat: Int, random: Random): BalokMove? {
        if (state.opening || state.finished || seat != state.turn || state.out.getOrElse(seat) { true }) return null
        if (legalMoves(state, seat).isEmpty()) return null
        return BalokBot(BalokBot.Level.EASY).chooseMove(state, seat, random)
    }

    /**
     * Top-left cell when the piece is centered on the finger's cell.
     * A drag holds the block under the finger; a tap still uses the tapped cell as the top-left.
     * Null when [piece] is not a real piece. `[0]` is the row, `[1]` the column.
     */
    fun centered(piece: Int, fingerRow: Int, fingerCol: Int): IntArray? {
        val cells = pieces.getOrElse(piece) { return null }
        if (cells.isEmpty()) return null
        var rows = 1
        var cols = 1
        for (rel in cells) {
            rows = maxOf(rows, rel / SIZE + 1)
            cols = maxOf(cols, rel % SIZE + 1)
        }
        return intArrayOf(fingerRow - rows / 2, fingerCol - cols / 2)
    }

    /** Cells a piece covers when its top-left lands on [row], [col], or null if it leaves the board. */
    fun placed(piece: Int, row: Int, col: Int): List<Int>? {
        if (piece !in pieces.indices || row !in 0 until SIZE || col !in 0 until SIZE) return null
        val cells = ArrayList<Int>(pieces[piece].size)
        for (rel in pieces[piece]) {
            val r = row + rel / SIZE
            val c = col + rel % SIZE
            if (r !in 0 until SIZE || c !in 0 until SIZE) return null
            cells += r * SIZE + c
        }
        return cells
    }

    fun legalMoves(state: BalokState, seat: Int): List<BalokMove> {
        if (state.opening || state.finished || seat != state.turn || state.out[seat]) return emptyList()
        val moves = ArrayList<BalokMove>()
        for (slot in 0 until TRAY) {
            val piece = state.tray[slot]
            if (piece !in pieces.indices) continue
            for (row in 0 until SIZE) for (col in 0 until SIZE) {
                val move = BalokMove(slot, row, col)
                if (validate(state, seat, move) == null) moves += move
            }
        }
        return moves
    }

    /**
     * Placements that clear the most lines, then use the largest piece.
     * [open] also prefers the board with more empty cells left.
     */
    fun bestMoves(state: BalokState, seat: Int, open: Boolean): List<BalokMove> {
        val moves = legalMoves(state, seat)
        if (moves.isEmpty()) return moves
        var bestLines = -1
        var bestSize = -1
        var bestOpen = -1
        val picked = ArrayList<BalokMove>()
        for (move in moves) {
            val cells = placed(state.tray[move.slot], move.row, move.col)!!
            val board = state.board.toMutableList()
            for (cell in cells) board[cell] = seat
            val (rows, cols) = fullLines(board)
            val lines = rows.size + cols.size
            for (row in rows) for (col in 0 until SIZE) board[row * SIZE + col] = -1
            for (col in cols) for (row in 0 until SIZE) board[row * SIZE + col] = -1
            val size = cells.size
            val holes = if (open) board.count { it < 0 } else 0
            val better = lines > bestLines ||
                lines == bestLines && size > bestSize ||
                lines == bestLines && size == bestSize && holes > bestOpen
            if (better) {
                bestLines = lines
                bestSize = size
                bestOpen = holes
                picked.clear()
            }
            if (lines == bestLines && size == bestSize && holes == bestOpen) picked += move
        }
        return picked
    }

    private fun canPlay(board: List<Int>, tray: List<Int>, seat: Int): Boolean {
        for (piece in tray) {
            if (piece !in pieces.indices) continue
            for (row in 0 until SIZE) for (col in 0 until SIZE) {
                val cells = placed(piece, row, col) ?: continue
                if (cells.all { board[it] < 0 }) return true
            }
        }
        return false
    }

    private fun fullLines(board: List<Int>): Pair<List<Int>, List<Int>> {
        val rows = (0 until SIZE).filter { row ->
            (0 until SIZE).all { col -> board[row * SIZE + col] >= 0 }
        }
        val cols = (0 until SIZE).filter { col ->
            (0 until SIZE).all { row -> board[row * SIZE + col] >= 0 }
        }
        return rows to cols
    }

    private fun openThrow(state: BalokState, seat: Int, face: Int): BalokState {
        val step = DiceOff.roll(state.openingRolls, state.scores.size, seat, face)
        return state.copy(
            openingRolls = step.rounds,
            turn = step.turn,
            opening = step.opening,
            order = if (step.opening) state.order else step.order,
            lastSeat = null,
            lastRows = emptyList(),
            lastCols = emptyList(),
            lastGain = 0,
            lastCells = emptyList(),
        )
    }

    /** Next seat who is not out, starting after [seat], walking [order] when it is set. */
    private fun nextIn(seat: Int, out: List<Boolean>, order: List<Int>): Int {
        val ring = if (order.size == out.size) order else out.indices.toList()
        val start = ring.indexOf(seat).let { if (it < 0) 0 else it }
        for (step in 1..ring.size) {
            val i = ring[(start + step) % ring.size]
            if (!out[i]) return i
        }
        return seat
    }

    /** Highest score. Among a tie, the last player still in; otherwise the lowest seat. */
    private fun winner(scores: List<Int>, out: List<Boolean>): Int {
        val best = scores.max()
        val tied = scores.indices.filter { scores[it] == best }
        val last = out.indexOfFirst { !it }
        return if (last in tied) last else tied.min()
    }

    private fun deal(random: Random): List<Int> = List(TRAY) { random.nextInt(pieces.size) }
}

/** The balok rule options guests see in the lobby (see `LobbyOptions`). */
@Serializable
data class BalokOptions(
    /** A placement that clears a line lets the same player go again. */
    val clearPlaysAgain: Boolean = false,
) {
    /** For Swift, which does not see Kotlin default arguments. */
    constructor() : this(false)
}

/**
 * Balok with options chosen before the game: [BalokGame] in every respect, except that new
 * games (and restarts) start with [options]. Give this to the host's `HostSession` and the
 * this-phone game; guests read the rules from the state (and from the lobby).
 */
class BalokRules(val options: BalokOptions) :
    GameRules<BalokState, BalokMove> by BalokGame, LobbyOptionRules {
    override val lobbyOptions = Codec.json.encodeToJsonElement(BalokOptions.serializer(), options)

    override fun initialState(players: Int, random: Random): BalokState =
        BalokGame.initialState(players, random).copy(clearPlaysAgain = options.clearPlaysAgain)
}

/**
 * Places the piece that clears the most lines, otherwise the largest piece.
 * [Level.EASY] often plays a smaller piece instead. [Level.HARD] also keeps the board open.
 */
class BalokBot(val level: Level) : Bot<BalokState, BalokMove> {
    enum class Level { EASY, NORMAL, HARD }

    override fun chooseMove(state: BalokState, seat: Int, random: Random): BalokMove {
        if (state.opening) return BalokMove(0, 0, 0)
        val moves = BalokGame.legalMoves(state, seat)
        require(moves.isNotEmpty()) { "No legal move for seat $seat" }
        if (level == Level.EASY && moves.size > 1 && random.nextDouble() < 0.5) {
            val biggest = moves.maxOf { BalokGame.pieces[state.tray[it.slot]].size }
            val smaller = moves.filter { BalokGame.pieces[state.tray[it.slot]].size < biggest }
            return (smaller.ifEmpty { moves }).random(random)
        }
        return BalokGame.bestMoves(state, seat, open = level == Level.HARD).random(random)
    }
}

private fun buildPieces(): List<List<Int>> = buildList {
    fun addRotations(cells: List<Pair<Int, Int>>) {
        var cur = cells
        repeat(4) {
            val norm = normalize(cur)
            if (norm !in this) add(norm)
            cur = cur.map { (r, c) -> c to -r }
        }
    }
    addRotations(listOf(0 to 0))
    addRotations((0..1).map { 0 to it })
    addRotations((0..2).map { 0 to it })
    addRotations((0..3).map { 0 to it })
    addRotations((0..4).map { 0 to it })
    addRotations(listOf(0 to 0, 0 to 1, 1 to 0, 1 to 1))
    addRotations((0..2).flatMap { r -> (0..2).map { c -> r to c } })
    addRotations(listOf(0 to 0, 1 to 0, 1 to 1))
    addRotations(listOf(0 to 0, 1 to 0, 2 to 0, 2 to 1))
    addRotations(listOf(0 to 0, 1 to 0, 2 to 0, 2 to -1))
    addRotations(listOf(0 to 0, 0 to 1, 0 to 2, 1 to 1))
    addRotations(listOf(0 to 1, 0 to 2, 1 to 0, 1 to 1))
    addRotations(listOf(0 to 0, 0 to 1, 1 to 1, 1 to 2))
    addRotations(listOf(0 to 1, 1 to 0, 1 to 1, 1 to 2, 2 to 1))
}

private fun normalize(cells: List<Pair<Int, Int>>): List<Int> {
    val minR = cells.minOf { it.first }
    val minC = cells.minOf { it.second }
    return cells.map { (r, c) -> (r - minR) * BalokGame.SIZE + (c - minC) }.sorted()
}
