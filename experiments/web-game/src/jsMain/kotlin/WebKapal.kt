import com.ardeman.krida.core.games.PerangKapalBoard
import com.ardeman.krida.core.games.PerangKapalBot
import com.ardeman.krida.core.games.PerangKapalGame
import com.ardeman.krida.core.games.PerangKapalMove
import com.ardeman.krida.core.games.PerangKapalOptions
import com.ardeman.krida.core.games.PerangKapalRules
import com.ardeman.krida.core.games.PerangKapalShip
import com.ardeman.krida.core.games.PerangKapalState
import com.ardeman.krida.core.games.ResultFeel
import com.ardeman.krida.core.progress.Ranked
import com.ardeman.krida.core.protocol.Krida
import kotlin.random.Random

internal val kapal = Game<PerangKapalState, PerangKapalMove>(
    PerangKapalGame,
    rules = { PerangKapalRules(PerangKapalOptions(it.flag("hitPlaysAgain", false))) },
    bot = { PerangKapalBot(PerangKapalBot.Level.valueOf(it)) },
    table = ::WebKapal,
)

/** A ship on an ocean: its [kind], first cell and direction, and every cell it covers. */
@JsExport
class WebShip internal constructor(ship: PerangKapalShip) {
    val kind: Int = ship.kind
    val bow: Int = ship.bow
    val across: Boolean = ship.horizontal
    val cells: IntArray = ship.cells.toIntArray()
}

@JsExport
class WebShot internal constructor(val cell: Int, val hit: Boolean)

/** Perang kapal's two grids and its ships, as plain JavaScript values. */
@JsExport
object WebKapalBoard {
    val size = PerangKapalGame.SIZE
    val kinds = PerangKapalGame.KINDS
    val cell: Float = PerangKapalBoard.CELL
    /** The height the ships lie on, and the one a peg on a ship is lifted by. */
    val top: Float = PerangKapalBoard.TOP
    val deck: Float = PerangKapalBoard.SHIP_H
    val radarX: Float = PerangKapalBoard.RADAR_OFFSET_X
    val miniScale: Float = PerangKapalBoard.MINI_SCALE
    val cameraEye: FloatArray get() = PerangKapalBoard.cameraEye
    val cameraTarget: FloatArray get() = PerangKapalBoard.cameraTarget
    val cameraFov = PerangKapalBoard.CAMERA_VERTICAL_FOV_DEGREES

    fun grid(radar: Boolean) = WebMesh(PerangKapalBoard.gridMesh(if (radar) radarX else 0f))
    // Built on cell 0 of the ocean; move them by the difference of two [center]s.
    fun ship(kind: Int, across: Boolean, shipsId: String) = WebMesh(PerangKapalBoard.shipMesh(kind, across, shipsId))
    fun peg(hit: Boolean) = WebMesh(PerangKapalBoard.pegMesh(0, hit))
    fun ring() = WebMesh(PerangKapalBoard.ringMesh(0))
    fun center(cell: Int): FloatArray = PerangKapalBoard.cellCenter(cell)
    /** The cell under a point at [top], or -1. */
    fun cellAt(x: Float, z: Float, radar: Boolean): Int = PerangKapalBoard.cellAt(x, z, if (radar) radarX else 0f) ?: -1

    /** Corners of the grid to play on, and of the small ocean beside or [below] the radar. */
    fun bounds(radar: Boolean): Array<FloatArray> = PerangKapalBoard.bounds(if (radar) radarX else 0f).toTypedArray()
    fun miniBounds(below: Boolean): Array<FloatArray> = PerangKapalBoard.miniBounds(below).toTypedArray()
    fun miniOffset(below: Boolean): FloatArray = PerangKapalBoard.miniOffset(below)

    // The ships from above, for the tray and the fleet lists.
    fun shipLength(kind: Int): Float = PerangKapalBoard.shipLength(kind)
    /** Points as u, v pairs, u along the ship from its bow. */
    fun shipOutline(kind: Int): FloatArray = PerangKapalBoard.shipOutline(kind)
    fun shipColor(kind: Int, shipsId: String): String = css(PerangKapalBoard.shipHullColor(kind, shipsId))
    /** Eight numbers a box: u0, u1, v0, v1, corner radius, red, green, blue. */
    fun shipParts(kind: Int): FloatArray = PerangKapalBoard.shipTopParts(kind)

    /** The fleet on the apps' menu card. */
    fun sample(): Array<WebShip> = listOf(33 to true, 54 to true, 42 to false, 7 to false, 90 to true).mapIndexed { kind, (bow, across) ->
        WebShip(PerangKapalShip(kind, PerangKapalGame.cellsFor(bow, PerangKapalGame.FLEET[kind], across)!!))
    }.toTypedArray()
}

@JsExport
class WebKapal internal constructor(link: WebLink, first: PerangKapalState) :
    WebTable<PerangKapalState, PerangKapalMove>(link, PerangKapalGame, first) {
    /** Two people share this page: who has it now. */
    private var holder = 0
    /** Ships put on the ocean here that the shown state does not have yet, oldest first. */
    private val plan = ArrayDeque<PerangKapalShip>()
    private var sending = false
    /** [moves] when the placing began, so a new game has a new clock. */
    private var placingSince = 0

    override fun rolls(state: PerangKapalState) = state.openingRolls
    override val opening: Boolean get() = shown.opening
    override val seats: Int get() = 2
    /** Both place at the same time, so while this page's fleet is not ready it is its turn. */
    override val turn: Int get() = if (placing && !link.shared && !shown.ready[link.me]) link.me else super.turn
    override fun places(): IntArray = Ranked.placesForWinner(seats, shown.winner ?: -1).toIntArray()

    /** The fleets are being placed. */
    val placing: Boolean get() = shown.placing && !shown.opening
    val hitPlaysAgain: Boolean get() = shown.hitPlaysAgain
    fun isReady(seat: Int): Boolean = shown.ready[seat]
    /** [seat] has something to do. */
    fun acting(seat: Int): Boolean = !opening && seat in PerangKapalGame.actingSeats(shown)

    // Who looks

    val viewer: Int get() = if (link.shared) holder else link.me
    /** The next person has not taken the page yet: show nobody's ships, and the clock waits. */
    val covered: Boolean get() = link.shared && idle && !opening && !finished && turn != holder
    fun take() { holder = turn }

    // The boards

    private val ships: List<PerangKapalShip> get() =
        plan.fold(shown.fleets[viewer]) { fleet, ship -> fleet.filter { it.kind != ship.kind } + ship }

    /** Ships of [seat] that the viewer may see: their own, or those they sank. */
    fun fleet(seat: Int): Array<WebShip> =
        (if (seat == viewer) ships else PerangKapalGame.viewFor(shown, viewer).fleets[seat]).map(::WebShip).toTypedArray()
    /** The shots [seat] fired. */
    fun shots(seat: Int): Array<WebShot> = shown.shots[seat].map { WebShot(it.cell, it.hit) }.toTypedArray()
    /** Kinds of [seat]'s ships that were sunk. */
    fun lost(seat: Int): IntArray = shown.shots[1 - seat].mapNotNull { it.sunk }.toIntArray()
    /** The last shot, or -1. */
    val lastSeat: Int get() = if (lastCell >= 0) shown.lastSeat ?: -1 else -1
    val lastCell: Int get() = if (shown.lastHit == null) -1 else shown.lastCell ?: -1
    val lastHit: Boolean get() = shown.lastHit == true
    /** The kind it sank, or -1. */
    val lastSunk: Int get() = shown.lastSunk ?: -1
    fun shipsLeft(seat: Int): Int = ResultFeel.perangShipsLeft(shown, seat)
    fun hitRate(seat: Int): Int = ResultFeel.perangHitRate(shown, seat)

    // Placing: ships go onto the ocean at once and to the host one after the other.

    /** The viewer may move their ships, also while an earlier one is still on its way to the host. */
    val canPlace: Boolean get() = placing && !finished && !covered && link.isLocal(viewer) && !shown.ready[viewer]
    /** Where ship [kind] goes with its middle on [cell]. */
    fun bowFor(kind: Int, cell: Int, across: Boolean): Int = PerangKapalGame.bowFor(cell, kind, across)
    /** The ship as it would lie there, or null where the rules do not let it. */
    fun fit(kind: Int, bow: Int, across: Boolean): WebShip? = legal(kind, bow, across)?.let(::WebShip)
    private fun legal(kind: Int, bow: Int, across: Boolean): PerangKapalShip? {
        val cells = PerangKapalGame.cellsFor(bow, PerangKapalGame.FLEET[kind], across) ?: return null
        val taken = PerangKapalGame.occupied(ships.filter { it.kind != kind })
        return if (cells.any { it in taken }) null else PerangKapalShip(kind, cells)
    }

    fun put(kind: Int, bow: Int, across: Boolean): Boolean {
        if (!canPlace) return false
        plan.addLast(legal(kind, bow, across) ?: return false)
        flush()
        return true
    }

    /** Turns the ship on [cell] a quarter, where it fits. */
    fun rotate(cell: Int): Boolean {
        val ship = ships.firstOrNull { cell in it.cells } ?: return false
        val bow = PerangKapalGame.turnedBow(ships, ship, cell) ?: return false
        return put(ship.kind, bow, !ship.horizontal)
    }

    /** Sends the next ship that waits. The session may call back in the middle of it, before the answer shows. */
    fun flush() {
        if (sending) return
        sending = true
        while (canAct && plan.isNotEmpty()) {
            val ship = plan.first()
            if (submit(PerangKapalMove(kind = ship.kind, cell = ship.bow, horizontal = ship.horizontal))) break
            plan.removeFirst()
        }
        sending = false
    }

    val canReady: Boolean get() = canAct && placing && plan.isEmpty() && PerangKapalGame.fleetComplete(shown.fleets[viewer])
    fun ready(): Boolean = canReady && submit(PerangKapalMove(ready = true))

    // Firing

    override val canAct: Boolean get() = super.canAct && !covered
    fun canFire(cell: Int): Boolean =
        canAct && !opening && !placing && PerangKapalGame.validate(shown, turn, PerangKapalMove(fire = cell)) == null
    fun fire(cell: Int): Boolean = !opening && !placing && submit(PerangKapalMove(fire = cell))
    override fun roll(): Boolean = opening && submit(PerangKapalMove())

    // The clock

    override val turnSeconds: Int get() = if (placing) (Krida.PLACE_FLEET_MS / 1000).toInt() else super.turnSeconds
    /** One countdown for the whole fleet, whatever the other side does meanwhile. */
    override val clockKey: String get() = if (placing) "place $placingSince $turn" else super.clockKey

    override val unhurried: Boolean get() = placing

    /** Places what is missing; the next call, once that is on the board, is ready. */
    override fun timeOut(auto: Boolean): Boolean = when {
        opening -> roll()
        !canAct -> false
        placing -> {
            val fleet = PerangKapalGame.timeoutFleet(shown.copy(fleets = shown.fleets.mapIndexed { i, it -> if (i == viewer) ships else it }), viewer, Random.Default)
            plan.clear()
            when {
                fleet == null -> false
                fleet.toSet() == shown.fleets[viewer].toSet() -> submit(PerangKapalMove(ready = true))
                else -> submit(PerangKapalMove(fleet = fleet))
            }
        }
        else -> PerangKapalGame.timeoutMove(shown, turn, Random.Default)?.let(::submit) == true
    }

    /** The computer places while the person does; in battle it lets the last shot be heard. */
    override val hostWait: Int get() = when {
        !link.hosting || !idle || finished || opening -> super.hostWait
        placing -> if (PerangKapalGame.actingSeats(shown).any(link::isBot)) 1200 else -1
        link.isBot(turn) -> 1600
        else -> -1
    }

    override fun prepare(update: Update<PerangKapalState, PerangKapalMove>) {
        if (shown.opening && !update.state.opening) placingSince = moves + 1
        if (!update.state.placing || update.state.opening) plan.clear()
    }
    override fun settled(): Boolean {
        while (plan.isNotEmpty() && plan.first() in shown.fleets[viewer]) plan.removeFirst()
        return false
    }
}
