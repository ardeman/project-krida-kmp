package com.ardeman.krida.core.games

import com.ardeman.krida.core.voxel.Sdf
import com.ardeman.krida.core.voxel.SmoothShape
import com.ardeman.krida.core.voxel.VoxelMesh
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The congklak board as both platforms draw it, in world units (y up). Seat 0 sits on the
 * near side (+z), seat 1 across. As in traditional congklak, sowing runs clockwise seen from
 * above and each player's store is on their left:
 *
 * ```
 *         8  9 10 11 12 13 14          (seat 1)
 *    7                         15
 *         6  5  4  3  2  1  0          (seat 0)
 * ```
 *
 * Pure geometry, so the Android (Filament) and iOS (RealityKit) boards are identical.
 */
object CongklakBoard {
    const val SEED_COUNT = CongklakGame.HOLES * CongklakGame.SEEDS * 2
    /** One seed color per seat: white for seat 0, brown for seat 1. */
    const val SEED_VARIANTS = 2

    /** Camera, shared so both platforms frame the board the same way. */
    val cameraEye = floatArrayOf(0f, 21f, 17f)
    val cameraTarget = floatArrayOf(0f, 0f, 0.6f)
    const val CAMERA_HORIZONTAL_FOV_DEGREES = 62f


    private const val CELL = 0.5f
    private const val HALF_X = 15f
    private const val HALF_Z = 5f
    private const val BOARD_LAYERS = 3
    private const val PIT_LAYERS = 1
    private const val HOLE_RADIUS = 1.05f
    private const val STORE_RX = 1.6f
    private const val STORE_RZ = 3.8f
    private const val SEED_SIZE = 0.36f
    /** Smooth board: grid step, rounding of the top edges and the bowl rims, bowl depth. */
    private const val BOARD_CELL = 0.19f
    private const val EDGE = 0.3f
    private const val RIM = 0.18f
    private val BOWL_DEPTH = (BOARD_LAYERS - PIT_LAYERS) * CELL
    private const val RING_MAJOR = HOLE_RADIUS + 0.1f
    private const val RING_MINOR = 0.07f
    /** Grid step of the smooth seeds: about 8 cells across. */
    private const val SEED_CELL = 0.045f

    /** Store rows fill from the middle outward, so a few seeds sit in the center. */
    private val STORE_ROWS = intArrayOf(3, 4, 2, 5, 1, 6, 0, 7)

    private val SEED_COLORS = arrayOf(
        floatArrayOf(0.95f, 0.90f, 0.78f),
        floatArrayOf(0.82f, 0.62f, 0.40f),
    )
    private val WOOD = floatArrayOf(0.64f, 0.42f, 0.24f)
    private val WOOD_DARK = floatArrayOf(0.44f, 0.27f, 0.15f)
    private val GOLD = floatArrayOf(0.95f, 0.72f, 0.29f)

    /** Teak / classic wood. Cosmetics may pass another pair for ebony etc. */
    fun defaultWood(): Pair<FloatArray, FloatArray> = WOOD to WOOD_DARK

    fun defaultSeedColors(): Array<FloatArray> = arrayOf(SEED_COLORS[0].copyOf(), SEED_COLORS[1].copyOf())

    val boardTop: Float = BOARD_LAYERS * CELL

    private val centers: Array<FloatArray> = Array(CongklakGame.PITS) { pit ->
        val seat = CongklakGame.ownerOf(pit)
        val hole = pit % (CongklakGame.HOLES + 1)
        when {
            CongklakGame.isStore(pit) -> floatArrayOf(if (seat == 0) -12.5f else 12.5f, 0f)
            seat == 0 -> floatArrayOf((3 - hole) * 3f, 2f)
            else -> floatArrayOf((hole - 3) * 3f, -2f)
        }
    }

    /** Point on the board surface at the middle of [pit], for tap targets and labels: x, y, z. */
    fun pitAnchor(pit: Int): FloatArray = floatArrayOf(centers[pit][0], boardTop - 0.5f, centers[pit][1])

    /**
     * Color of [seed]: the seat whose holes it starts in. [CongklakSeeds.reset] deals seeds in
     * pit order, so the first half starts on seat 0's side and the rest on seat 1's.
     */
    fun seedVariant(seed: Int) = if (seed < SEED_COUNT / 2) 0 else 1

    /** Stable yaw per seed, in radians. */
    fun yaw(seed: Int): Float = jitter(seed * 7 + 3) * 0.6f

    /** Resting position of the [k]-th seed in [pit], with a small stable jitter: x, y, z. */
    fun slot(pit: Int, k: Int): FloatArray {
        val cx = centers[pit][0]
        val cz = centers[pit][1]
        val j = jitter(pit * 131 + k)
        return if (CongklakGame.isStore(pit)) {
            val layer = k / 24
            val i = k % 24
            floatArrayOf(
                cx + (i % 3 - 1) * 0.5f + j * 0.08f,
                restY(pit, cx + (i % 3 - 1) * 0.5f, cz + (STORE_ROWS[i / 3] - 3.5f) * 0.5f) + layer * (SEED_SIZE - 0.02f),
                cz + (STORE_ROWS[i / 3] - 3.5f) * 0.5f - j * 0.06f,
            )
        } else {
            val layer = k / 7
            val i = k % 7
            val r = if (i == 0) 0f else 0.48f
            val a = (i * 60 + layer * 30) * PI.toFloat() / 180f
            floatArrayOf(
                cx + r * cos(a) + j * 0.06f,
                restY(pit, cx + r * cos(a), cz + r * sin(a)) + layer * (SEED_SIZE - 0.02f),
                cz + r * sin(a) - j * 0.05f,
            )
        }
    }

    /**
     * Height of a seed's centre resting at (x, z) in [pit]: on the bowl's curve, sunk a little so
     * the round seed touches it. The bowl is an ellipsoid from [boardTop] down to the old pit floor.
     */
    private fun restY(pit: Int, x: Float, z: Float): Float {
        val (rx, rz) = bowlRadii(pit)
        val dx = (x - centers[pit][0]) / rx
        val dz = (z - centers[pit][1]) / rz
        val e = (dx * dx + dz * dz).coerceAtMost(0.9f)
        return boardTop - BOWL_DEPTH * sqrt(1f - e) + SEED_SIZE / 2 - 0.03f
    }

    private fun bowlRadii(pit: Int): Pair<Float, Float> =
        if (CongklakGame.isStore(pit)) STORE_RX to STORE_RZ else HOLE_RADIUS to HOLE_RADIUS

    /** Where the [k]-th seed in the sowing hand floats, above [pit]: x, y, z. */
    fun handSlot(pit: Int, k: Int): FloatArray {
        val a = k * 2.4f
        val r = 0.25f + (k % 5) * 0.08f
        return floatArrayOf(centers[pit][0] + r * cos(a), boardTop + 1.6f + (k / 5) * 0.3f, centers[pit][1] + r * sin(a))
    }

    /** Where to place [ringMesh] to circle [pit]: x, y, z. */
    fun ringOrigin(pit: Int): FloatArray = floatArrayOf(centers[pit][0], boardTop, centers[pit][1])

    /**
     * A smooth gold ring lying on a hole's rim, centered on the origin at y = 0. Marks the holes
     * the player may start from; place it with [ringOrigin]. Thin enough that rings on
     * neighboring holes stay apart. Built once.
     */
    fun ringMesh(): VoxelMesh = ring ?: SmoothShape(
        min = floatArrayOf(-RING_MAJOR - RING_MINOR, -RING_MINOR, -RING_MAJOR - RING_MINOR),
        max = floatArrayOf(RING_MAJOR + RING_MINOR, RING_MINOR, RING_MAJOR + RING_MINOR),
        cell = 0.04f,
        distance = { x, y, z -> Sdf.torus(x, y, z, RING_MAJOR, RING_MINOR) },
        base = GOLD,
    ).mesh().also { ring = it }

    private var ring: VoxelMesh? = null

    /**
     * Smooth seed in [variant] centred on the origin, inside the old [SEED_SIZE] cube so pits
     * stack the same: a cream oval pebble (0) or a rounder brown seed (1). A few hundred
     * triangles each, built once. Seeds spin around y, so the highlight sits on top.
     */
    fun seedMesh(variant: Int): VoxelMesh = seedMesh(variant, SEED_COLORS[variant])

    fun seedMesh(variant: Int, color: FloatArray): VoxelMesh {
        val cacheKey = variant
        if (color.contentEquals(SEED_COLORS[variant])) {
            return seedMeshes[cacheKey] ?: buildSeed(variant, color).also { seedMeshes[cacheKey] = it }
        }
        return buildSeed(variant, color)
    }

    private val seedMeshes = arrayOfNulls<VoxelMesh>(SEED_VARIANTS)

    private fun buildSeed(variant: Int, color: FloatArray): VoxelMesh {
        val h = SEED_SIZE / 2
        val r = if (variant == 0) floatArrayOf(h, h * 0.9f, h * 0.76f) else floatArrayOf(h * 0.92f, h * 0.94f, h * 0.92f)
        return SmoothShape(
            min = floatArrayOf(-h, -h, -h),
            max = floatArrayOf(h, h, h),
            cell = SEED_CELL,
            distance = { x, y, z -> Sdf.ellipsoid(x, y, z, r[0], r[1], r[2]) },
            base = color,
            highlight = SmoothShape.TOP_HIGHLIGHT,
        ).mesh()
    }

    /**
     * The carved wooden boat: rounded top edges, the holes and stores as soft-rimmed bowls in
     * darker wood, a faint grain along its length. Smooth ([SmoothShape]), about 45k triangles,
     * built once for the default teak colours.
     */
    fun boardMesh(): VoxelMesh = boardMesh(WOOD, WOOD_DARK)

    fun boardMesh(wood: FloatArray, woodDark: FloatArray): VoxelMesh {
        if (wood.contentEquals(WOOD) && woodDark.contentEquals(WOOD_DARK)) {
            return board ?: buildBoard(wood, woodDark).also { board = it }
        }
        return buildBoard(wood, woodDark)
    }

    private var board: VoxelMesh? = null

    private fun buildBoard(wood: FloatArray, woodDark: FloatArray): VoxelMesh = SmoothShape(
        min = floatArrayOf(-HALF_X, 0f, -HALF_Z),
        max = floatArrayOf(HALF_X, boardTop, HALF_Z),
        cell = BOARD_CELL,
        distance = ::boardDistance,
        base = wood,
        tone = { x, y, z -> boardTone(x, y, z, wood, woodDark) },
        shine = 0.2f,
    ).mesh()

    /** Signed distance to the board solid (approximate, which surface nets tolerate). */
    private fun boardDistance(x: Float, y: Float, z: Float): Float {
        // Boat outline in plan: straight sides, elliptical ends (4 long, HALF_Z wide).
        val ax = max(abs(x) - (HALF_X - 4f), 0f) * HALF_Z / 4f
        val plan = sqrt(ax * ax + z * z) - HALF_Z
        // Pushed up from 0 to boardTop with the top edges rounded by EDGE.
        val half = boardTop / 2
        val qx = plan + EDGE
        val qy = abs(y - half) - half + EDGE
        val body = min(max(qx, qy), 0f) + sqrt(max(qx, 0f) * max(qx, 0f) + max(qy, 0f) * max(qy, 0f)) - EDGE
        return Sdf.smoothSubtract(body, bowls(x, y, z), RIM)
    }

    /** Distance to the nearest bowl (negative inside one). */
    private fun bowls(x: Float, y: Float, z: Float): Float {
        var d = Float.MAX_VALUE
        for (p in centers.indices) {
            val (rx, rz) = bowlRadii(p)
            if (abs(x - centers[p][0]) > rx + 1f) continue
            d = min(d, Sdf.ellipsoid(x - centers[p][0], y - boardTop, z - centers[p][1], rx, BOWL_DEPTH, rz))
        }
        return d
    }

    /** Darker inside the bowls, with a faint grain running along the board. */
    private fun boardTone(x: Float, y: Float, z: Float, wood: FloatArray, woodDark: FloatArray): Float {
        // Wide, soft fades: a narrow one darkens single vertex rows on the rim into thin lines.
        val nearBowl = 1f - smooth(0.1f, 0.5f, abs(bowls(x, y, z)))
        val below = 1f - smooth(boardTop - 0.6f, boardTop - 0.1f, y)
        val ratio = if (wood[0] <= 0.001f) 0.5f else woodDark[0] / wood[0]
        val dark = 1f - (1f - ratio) * nearBowl * below
        val grain = 1f + 0.035f * sin(z * 7f + sin(x * 0.8f) * 1.6f)
        return dark * grain
    }

    private fun smooth(a: Float, b: Float, v: Float): Float {
        val t = ((v - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** Deterministic value in -1..1. */
    private fun jitter(n: Int): Float {
        var h = n * 374761393 + 668265263
        h = (h xor (h ushr 13)) * 1274126177
        return ((h xor (h ushr 16)) and 0xffff) / 32767.5f - 1f
    }
}

/** One animation step of a move: lift every seed out of [pit], or drop one seed into it. */
data class SowStep(val pickUp: Boolean, val pit: Int)

/**
 * Which seed sits where, so seeds keep their identity while they move. Drive it with
 * [steps], then [settle] to the rules' final board (captures, end-of-game sweep).
 */
class CongklakSeeds(pits: List<Int>) {
    private val piles = Array(CongklakGame.PITS) { ArrayList<Int>() }
    private val hand = ArrayList<Int>()
    private var handPit = 0

    init { reset(pits) }

    fun reset(pits: List<Int>) {
        piles.forEach { it.clear() }
        hand.clear()
        var next = 0
        pits.forEachIndexed { pit, n -> repeat(n) { piles[pit] += next++ } }
    }

    fun counts(): List<Int> = piles.map { it.size }

    /** Seeds in the sowing hand right now. */
    fun handCount(): Int = hand.size

    fun apply(step: SowStep) {
        handPit = step.pit
        if (step.pickUp) {
            hand += piles[step.pit]
            piles[step.pit].clear()
        } else {
            piles[step.pit] += hand.removeAt(hand.lastIndex)
        }
    }

    /** Moves surplus seeds (and anything left in hand) to pits that are short. */
    fun settle(pits: List<Int>) {
        val loose = ArrayList(hand).also { hand.clear() }
        piles.forEachIndexed { pit, pile -> while (pile.size > pits[pit]) loose += pile.removeAt(pile.lastIndex) }
        piles.forEachIndexed { pit, pile -> while (pile.size < pits[pit] && loose.isNotEmpty()) pile += loose.removeAt(loose.lastIndex) }
    }

    /** Target position of every seed, flattened: x, y, z for seed 0, then seed 1, … */
    fun targets(): FloatArray {
        val out = FloatArray(CongklakBoard.SEED_COUNT * 3)
        fun put(seed: Int, xyz: FloatArray) = xyz.copyInto(out, seed * 3)
        piles.forEachIndexed { pit, pile -> pile.forEachIndexed { k, seed -> put(seed, CongklakBoard.slot(pit, k)) } }
        hand.forEachIndexed { k, seed -> put(seed, CongklakBoard.handSlot(handPit, k)) }
        return out
    }

    companion object {
        /**
         * The pick-ups and drops that make up a move from [startPit] along [path], replayed
         * on the board [before] the move. A relay pick-up happens whenever the hand runs out.
         */
        fun steps(before: List<Int>, startPit: Int, path: List<Int>): List<SowStep> {
            val counts = before.toMutableList()
            val out = ArrayList<SowStep>()
            var hand = counts[startPit].also { counts[startPit] = 0 }
            out += SowStep(pickUp = true, pit = startPit)
            path.forEachIndexed { i, pit ->
                if (hand == 0) {
                    val from = path[i - 1]
                    hand = counts[from].also { counts[from] = 0 }
                    out += SowStep(pickUp = true, pit = from)
                }
                counts[pit]++
                hand--
                out += SowStep(pickUp = false, pit = pit)
            }
            return out
        }
    }
}
