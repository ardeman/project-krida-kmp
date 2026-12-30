import com.ardeman.krida.core.games.PenyusupMarket
import com.ardeman.krida.core.games.PenyusupMarketAnimator
import com.ardeman.krida.core.games.WerewolfVillage
import com.ardeman.krida.core.games.WerewolfVillageAnimator
import com.ardeman.krida.core.voxel.VoxelMesh
import kotlin.math.hypot

/** One kind of node in a [WebCast] and the mesh of each. */
@JsExport
class WebPart internal constructor(val node: Int, meshes: List<VoxelMesh>) {
    val meshes: Array<WebMesh> = meshes.map(::WebMesh).toTypedArray()
}

/** Where a seat's name plate goes: over the head, or [below] the feet in the front row. */
@JsExport
class WebSpot internal constructor(val at: FloatArray, val below: Boolean, /** -1 or 1 for the outermost seats. */ val side: Int)

/** The villagers around their fire or mat: the shared animators work out every pose, the page draws them. */
@JsExport
abstract class WebCast internal constructor() {
    abstract val eye: FloatArray
    abstract val target: FloatArray
    abstract val fov: Float
    abstract fun ground(): WebMesh
    abstract fun parts(): Array<WebPart>
    abstract fun visible(node: Int, index: Int): Boolean
    /** Column-major 4 x 4. */
    abstract fun matrix(node: Int, index: Int): FloatArray
    /** Moves on by [seconds]. True when a scene ended. */
    abstract fun step(seconds: Float): Boolean
    /** A scene is playing. */
    abstract val beating: Boolean
    abstract fun skip(): Boolean
    /** [seat] speaks about [target], or -1. */
    abstract fun claim(seat: Int, target: Int)
    abstract fun spots(): Array<WebSpot>

    /** How dark it is while the spotlight runs, 0 to 1. */
    open val gloom: Float get() = 0f
    /** The seat in the spotlight, or -1. */
    open fun litSeat(): Int = -1
    /** Lamps keep their color in the dark. */
    open fun glows(node: Int): Boolean = false
    /** A villager, or what they wear. */
    open fun worn(node: Int): Boolean = false

    internal fun spot(at: FloatArray, head: FloatArray, radius: Float): WebSpot {
        val below = at[2] > radius * 0.4f
        val edge = radius * 0.8f
        return WebSpot(if (below) at else head, below, if (below) 0 else if (at[0] < -edge) -1 else if (at[0] > edge) 1 else 0)
    }
}

/** Penyusup's night market. [still]: scenes end at once. */
@JsExport
class WebMarket(still: Boolean) : WebCast() {
    private val market = PenyusupMarket
    private var animator = PenyusupMarketAnimator().also { if (still) it.skipBeat() }
    private var count = 0
    private var me = -1

    override val eye: FloatArray get() = market.cameraEye
    override val target: FloatArray get() = market.cameraTarget
    override val fov: Float get() = PenyusupMarket.CAMERA_VERTICAL_FOV_DEGREES
    override fun ground() = WebMesh(market.groundMesh())
    override fun parts(): Array<WebPart> {
        val seats = List(PenyusupMarket.MAX_SEATS) { it }
        val all = PenyusupMarketAnimator
        fun each(node: Int, mesh: VoxelMesh) = WebPart(node, seats.map { mesh })
        return arrayOf(
            WebPart(all.NODE_WHEEL, listOf(market.wheelMesh())),
            WebPart(all.NODE_LAMPS_A, listOf(market.lampsMesh(false))),
            WebPart(all.NODE_LAMPS_B, listOf(market.lampsMesh(true))),
            WebPart(all.NODE_BOX, listOf(market.boxMesh())),
            WebPart(all.NODE_SPOT, listOf(market.spotMesh())),
            WebPart(all.NODE_HIGHLIGHT, listOf(market.highlightMesh())),
            WebPart(all.NODE_SMOKE, listOf(market.smokeMesh())),
            each(all.NODE_CARD, market.cardMesh()),
            each(all.NODE_PAPER, market.paperMesh()),
            each(all.NODE_MASK, market.maskMesh()),
            each(all.NODE_STAR, market.starMesh()),
            each(all.NODE_BUBBLE, WerewolfVillage.bubbleMesh()),
            WebPart(all.NODE_VILLAGER, seats.map { WerewolfVillage.villagerMesh(it) }),
            WebPart(all.NODE_CABIN, List(PenyusupMarket.CABINS) { market.cabinMesh(it) }),
            WebPart(all.NODE_CONFETTI, List(PenyusupMarket.CONFETTI) { market.confettiMesh(it) }),
        )
    }
    override fun visible(node: Int, index: Int) = animator.visible(node, index)
    override fun matrix(node: Int, index: Int) = animator.matrix(node, index)
    override fun step(seconds: Float) = animator.step(seconds)
    override val beating: Boolean get() = animator.playing >= 0
    override fun skip() = animator.skipBeat()
    override fun claim(seat: Int, target: Int) = animator.claim(seat, target)
    override fun spots() = Array(count) { spot(market.seatPos(it, count, me), market.seatLabelAnchor(it, count, me), PenyusupMarket.RING_RADIUS) }

    override val gloom: Float get() = animator.gloom
    override fun litSeat(): Int {
        if (!visible(PenyusupMarketAnimator.NODE_SPOT, 0)) return -1
        val at = matrix(PenyusupMarketAnimator.NODE_SPOT, 0)
        return (0 until count).firstOrNull { seat ->
            val p = market.seatPos(seat, count, me)
            hypot(p[0] - at[12], p[2] - at[14]) < 0.6f
        } ?: -1
    }
    override fun glows(node: Int) = node == PenyusupMarketAnimator.NODE_LAMPS_A || node == PenyusupMarketAnimator.NODE_LAMPS_B ||
        node == PenyusupMarketAnimator.NODE_SPOT || node == PenyusupMarketAnimator.NODE_HIGHLIGHT
    override fun worn(node: Int) = node == PenyusupMarketAnimator.NODE_VILLAGER || node == PenyusupMarketAnimator.NODE_MASK

    /** What [table] shows this page; [focus] gets a ring, -1 for nobody. */
    fun show(table: WebPenyusup, focus: Int) {
        count = table.seats
        me = table.viewer
        animator.applyState(table.view, me, focus)
    }
    /** The picture on the apps' menu card. */
    fun preview() {
        val state = market.previewState()
        count = state.players
        animator.applyState(state, 0, -1)
    }
}

/** Werewolf's village, with the look [ringId]. */
@JsExport
class WebVillage(private val ringId: String) : WebCast() {
    private val village = WerewolfVillage
    private val animator = WerewolfVillageAnimator()
    private var count = 0

    override val eye: FloatArray get() = village.cameraEye
    override val target: FloatArray get() = village.cameraTarget
    override val fov: Float get() = WerewolfVillage.CAMERA_VERTICAL_FOV_DEGREES
    override fun ground() = WebMesh(village.groundMesh())
    override fun parts(): Array<WebPart> {
        val seats = List(WerewolfVillage.MAX_SEATS) { it }
        val all = WerewolfVillageAnimator
        fun each(node: Int, mesh: VoxelMesh) = WebPart(node, seats.map { mesh })
        return arrayOf(
            WebPart(all.NODE_FLAME, listOf(village.flameMesh(ringId))),
            WebPart(all.NODE_MOON, listOf(village.moonMesh(ringId))),
            WebPart(all.NODE_STARS, listOf(village.starsMesh(ringId))),
            WebPart(all.NODE_EYES, listOf(village.eyesMesh())),
            WebPart(all.NODE_HIGHLIGHT, listOf(village.highlightRingMesh(ringId))),
            each(all.NODE_BADGE, village.badgeMesh()),
            each(all.NODE_GRAVE, village.graveMesh()),
            each(all.NODE_ZZZ, village.zzzMesh()),
            each(all.NODE_BUBBLE, village.bubbleMesh()),
            WebPart(all.NODE_VILLAGER, seats.map { village.villagerMesh(it) }),
        )
    }
    override fun visible(node: Int, index: Int) = animator.visible(node, index)
    override fun matrix(node: Int, index: Int) = animator.matrix(node, index)
    override fun step(seconds: Float) = animator.step(seconds)
    override val beating: Boolean get() = animator.beating
    override fun skip() = animator.skipBeat()
    override fun claim(seat: Int, target: Int) = animator.claim(seat, target)
    override fun spots() = Array(count) { spot(village.seatPos(it, count), village.seatLabelAnchor(it, count), WerewolfVillage.RING_RADIUS) }

    /** What [table] shows this page; [focus] gets a ring, -1 for nobody. */
    fun show(table: WebWerewolf, focus: Int) {
        count = table.seats
        animator.applyState(table.view, table.viewer, focus)
    }
    fun play(beat: WebBeat) = animator.playBeat(beat.kind, beat.sinks.toList())
    /** The picture on the apps' menu card. */
    fun preview() {
        val state = village.previewState()
        count = state.players
        animator.applyState(state, 0, WerewolfVillage.PREVIEW_FOCUS)
    }
}
