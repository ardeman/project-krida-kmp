package com.ardeman.krida.core.games

import com.ardeman.krida.core.voxel.SmoothShape
import com.ardeman.krida.core.voxel.Solid
import com.ardeman.krida.core.voxel.VoxelMesh
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The Penyusup board: 3–8 players around a mat at an Indonesian night market. Meshes and
 * camera live here and every motion in [PenyusupMarketAnimator], so Android (Filament) and iOS
 * (RealityKit) only place nodes. The players are [WerewolfVillage.villagerMesh]. No wire fields
 * (`docs/mockups/penyusup-animation.md`).
 */
object PenyusupMarket {
    const val MAX_SEATS = 8
    const val RING_RADIUS = 3.0f

    val cameraEye = floatArrayOf(0f, 5.6f, 10.2f)
    val cameraTarget = floatArrayOf(0f, 0.9f, -0.8f)
    const val CAMERA_VERTICAL_FOV_DEGREES = 36f

    /** Hub and radius of the Ferris wheel; cabins hang on [CABINS] points of the rim. */
    val wheelCenter = floatArrayOf(0f, 1.95f, -6.4f)
    const val WHEEL_RADIUS = 1.7f
    const val CABINS = 8

    /** Where a vote paper lands (the slot of the ballot box). */
    val boxTop = floatArrayOf(0f, 0.72f, -0.3f)

    /** Confetti clusters; each falls on its own. */
    const val CONFETTI = 8

    const val GROUND_NAME = "ground"
    const val WHEEL_NAME = "wheel"
    const val LAMPS_A_NAME = "lampsA"
    const val LAMPS_B_NAME = "lampsB"
    const val BOX_NAME = "box"
    const val SPOT_NAME = "spot"
    const val HIGHLIGHT_NAME = "highlight"
    const val SMOKE_NAME = "smoke"
    fun villagerName(seat: Int) = "villager$seat"
    fun cardName(seat: Int) = "card$seat"
    fun paperName(seat: Int) = "paper$seat"
    fun maskName(seat: Int) = "mask$seat"
    fun bubbleName(seat: Int) = "bubble$seat"
    fun starName(seat: Int) = "star$seat"
    fun cabinName(index: Int) = "cabin$index"
    fun confettiName(index: Int) = "confetti$index"

    private val FLAT = floatArrayOf(1f, 1f, 1f)
    private val EARTH = floatArrayOf(0.47f, 0.34f, 0.27f)
    private val EARTH_LIGHT = floatArrayOf(0.55f, 0.41f, 0.32f)
    private val EARTH_DARK = floatArrayOf(0.34f, 0.24f, 0.20f)
    private val MAT = floatArrayOf(0.71f, 0.28f, 0.23f)
    private val MAT_DARK = floatArrayOf(0.55f, 0.18f, 0.17f)
    private val GOLD = floatArrayOf(0.95f, 0.72f, 0.29f)
    private val WOOD = floatArrayOf(0.65f, 0.42f, 0.23f)
    private val WOOD_LIGHT = floatArrayOf(0.79f, 0.54f, 0.31f)
    private val WOOD_DARK = floatArrayOf(0.40f, 0.25f, 0.15f)
    private val CREAM = floatArrayOf(0.98f, 0.94f, 0.86f)
    private val RED = floatArrayOf(0.85f, 0.28f, 0.23f)
    private val YELLOW = floatArrayOf(0.95f, 0.72f, 0.29f)
    private val GREEN = floatArrayOf(0.24f, 0.62f, 0.38f)
    private val BLUE = floatArrayOf(0.23f, 0.49f, 0.85f)
    private val PURPLE = floatArrayOf(0.23f, 0.15f, 0.32f)
    private val STEEL = floatArrayOf(0.60f, 0.45f, 0.62f)
    private val LAMP = floatArrayOf(1f, 0.86f, 0.48f)
    private val LAMP_OFF = floatArrayOf(0.62f, 0.46f, 0.26f)
    private val INK = floatArrayOf(0.12f, 0.09f, 0.16f)
    private val SMOKE = floatArrayOf(0.86f, 0.81f, 0.93f)
    private val PARTY = arrayOf(RED, BLUE, GREEN, YELLOW, floatArrayOf(0.60f, 0.42f, 0.82f))

    private class Stall(val x: Float, val z: Float, val color: FloatArray)

    private val STALLS = listOf(
        Stall(-5.1f, -3.6f, RED), Stall(-2.9f, -4.7f, YELLOW), Stall(2.9f, -4.7f, GREEN), Stall(5.1f, -3.6f, BLUE),
    )

    /**
     * Ring slot for [seat] among [count]. [mySeat] sits at the front, nearest the camera
     * (seat 0 for a watcher, −1); the others follow clockwise seen from above.
     */
    fun seatPos(seat: Int, count: Int, mySeat: Int): FloatArray {
        val n = count.coerceIn(2, MAX_SEATS)
        val front = if (mySeat in 0 until n) mySeat else 0
        val angle = PI.toFloat() / 2f + (seat - front) * (2f * PI.toFloat() / n)
        return floatArrayOf(cos(angle) * RING_RADIUS, 0f, sin(angle) * RING_RADIUS)
    }

    /** World point above a standing player's head for the name plate; it does not bob. */
    fun seatLabelAnchor(seat: Int, count: Int, mySeat: Int): FloatArray {
        val p = seatPos(seat, count, mySeat)
        return floatArrayOf(p[0], WerewolfVillage.LABEL_HEAD_Y, p[2])
    }

    private fun VoxelMesh.b(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, rgb: FloatArray, flat: Boolean = false) {
        if (flat) box(floatArrayOf(x0, y0, z0), floatArrayOf(x1, y1, z1), rgb, FLAT)
        else box(floatArrayOf(x0, y0, z0), floatArrayOf(x1, y1, z1), rgb)
    }

    private fun VoxelMesh.disc(radius: Float, y0: Float, y1: Float, rgb: FloatArray, step: Float, flat: Boolean = false) {
        val rows = (2f * radius / step + 0.5f).toInt()
        for (k in 0 until rows) {
            val z = -radius + k * step
            val mid = z + step / 2f
            val half = sqrt((radius * radius - mid * mid).coerceAtLeast(0f))
            if (half > 0.05f) b(-half, y0, z, half, y1, z + step, rgb, flat)
        }
    }

    private fun VoxelMesh.stall(s: Stall) {
        val x = s.x
        val z = s.z
        for (dx in floatArrayOf(-0.86f, 0.78f)) for (dz in floatArrayOf(-0.5f, 0.42f)) {
            b(x + dx, 0f, z + dz, x + dx + 0.08f, 1.5f, z + dz + 0.08f, WOOD_DARK)
        }
        b(x - 0.9f, 0.05f, z - 0.1f, x + 0.9f, 0.62f, z + 0.5f, WOOD)
        b(x - 0.96f, 0.62f, z - 0.16f, x + 0.96f, 0.7f, z + 0.56f, WOOD_LIGHT)
        // Baskets of food on the counter.
        for (k in 0 until 4) {
            val cx = x - 0.66f + k * 0.44f
            b(cx - 0.17f, 0.7f, z + 0.06f, cx + 0.17f, 0.78f, z + 0.4f, WOOD_DARK)
            for (j in 0 until 4) {
                val gx = cx - 0.08f + (j % 2) * 0.16f
                val gz = z + 0.15f + (j / 2) * 0.16f
                b(gx - 0.065f, 0.78f, gz - 0.065f, gx + 0.065f, 0.89f, gz + 0.065f, PARTY[(k + 3) % 4])
            }
        }
        // Striped canopy, two steps, with a hanging edge.
        for (k in 0 until 6) {
            val c = if (k % 2 == 0) s.color else CREAM
            val x0 = x - 1.08f + k * 0.36f
            b(x0, 1.44f, z - 0.66f, x0 + 0.36f, 1.56f, z + 0.74f, c)
            b(x0, 1.56f, z - 0.46f, x0 + 0.36f, 1.68f, z + 0.46f, c)
            b(x0, 1.68f, z - 0.24f, x0 + 0.36f, 1.78f, z + 0.18f, c)
            b(x0 + 0.03f, 1.28f, z + 0.7f, x0 + 0.33f, 1.44f, z + 0.76f, c)
        }
    }

    /** Lamp centres: a string over the stalls and one down each side. */
    private fun lampSpots(): List<FloatArray> {
        val out = ArrayList<FloatArray>()
        fun string(ax: Float, az: Float, bx: Float, bz: Float, y: Float, dip: Float, n: Int) {
            for (k in 0 until n) {
                val t = k / (n - 1f)
                out.add(floatArrayOf(ax + (bx - ax) * t, y - dip * 4f * t * (1f - t), az + (bz - az) * t))
            }
        }
        string(-6.2f, -3.0f, 0f, -4.4f, 2.75f, 0.45f, 11)
        string(0f, -4.4f, 6.2f, -3.0f, 2.75f, 0.45f, 11)
        string(-6.2f, -2.4f, -6.2f, 2.2f, 2.65f, 0.4f, 7)
        string(6.2f, -2.4f, 6.2f, 2.2f, 2.65f, 0.4f, 7)
        return out
    }

    /** Everything that never moves: ground, mat, stalls, lamp poles, unlit lamps, wheel legs. */
    fun groundMesh(): VoxelMesh = VoxelMesh().apply {
        disc(7.4f, -0.34f, -0.05f, EARTH_DARK, 0.5f)
        disc(7.2f, -0.05f, 0f, EARTH, 0.4f)
        // Worn patches.
        val patches = arrayOf(
            floatArrayOf(-4.6f, 1.2f), floatArrayOf(4.4f, 1.6f), floatArrayOf(-2.6f, -2.9f),
            floatArrayOf(2.4f, -3.0f), floatArrayOf(-1.8f, 4.6f), floatArrayOf(2.6f, 4.3f), floatArrayOf(5.4f, -0.8f),
        )
        for (p in patches) b(p[0] - 0.5f, 0f, p[1] - 0.2f, p[0] + 0.5f, 0.012f, p[1] + 0.2f, EARTH_LIGHT)
        // Woven mat with a dashed gold line.
        disc(2.3f, 0f, 0.03f, MAT_DARK, 0.2f)
        disc(2.1f, 0.03f, 0.05f, MAT, 0.2f)
        for (k in 0 until 20) {
            val a = k * (2f * PI.toFloat() / 20f)
            val x = cos(a) * 1.78f
            val z = sin(a) * 1.78f
            b(x - 0.09f, 0.05f, z - 0.06f, x + 0.09f, 0.065f, z + 0.06f, GOLD, flat = true)
        }
        for (s in STALLS) stall(s)
        for (p in arrayOf(floatArrayOf(-6.2f, -2.7f), floatArrayOf(6.2f, -2.7f))) {
            b(p[0] - 0.05f, 0f, p[1] - 0.05f, p[0] + 0.05f, 2.85f, p[1] + 0.05f, WOOD_DARK)
        }
        for (l in lampSpots()) b(l[0] - 0.05f, l[1] - 0.06f, l[2] - 0.05f, l[0] + 0.05f, l[1] + 0.06f, l[2] + 0.05f, LAMP_OFF, flat = true)
        // Wheel legs, stepped outward to the ground.
        val c = wheelCenter
        for (side in floatArrayOf(-1f, 1f)) for (k in 0 until 8) {
            val x = side * (0.08f + k * 0.13f)
            val y1 = c[1] - k * c[1] / 8f
            b(x - 0.08f, y1 - c[1] / 8f - 0.02f, c[2] - 0.3f, x + 0.08f, y1, c[2] - 0.18f, WOOD_DARK)
        }
    }

    /** Lit lamps; [odd] picks every other one, so the two sets can twinkle in turn. */
    fun lampsMesh(odd: Boolean): VoxelMesh = VoxelMesh().apply {
        lampSpots().forEachIndexed { i, l ->
            if ((i % 2 == 1) == odd) {
                b(l[0] - 0.075f, l[1] - 0.09f, l[2] - 0.075f, l[0] + 0.075f, l[1] + 0.08f, l[2] + 0.075f, LAMP, flat = true)
            }
        }
    }

    /** Rim and spokes, origin at the hub; turns around Z. */
    fun wheelMesh(): VoxelMesh = VoxelMesh().apply {
        for (k in 0 until 40) {
            val a = k * (2f * PI.toFloat() / 40f)
            val x = cos(a) * WHEEL_RADIUS
            val y = sin(a) * WHEEL_RADIUS
            b(x - 0.1f, y - 0.1f, -0.06f, x + 0.1f, y + 0.1f, 0.06f, STEEL)
        }
        for (k in 0 until CABINS) {
            val a = k * (2f * PI.toFloat() / CABINS)
            for (j in 1..11) {
                val r = j * 0.14f
                b(cos(a) * r - 0.045f, sin(a) * r - 0.045f, -0.03f, cos(a) * r + 0.045f, sin(a) * r + 0.045f, 0.03f, STEEL)
            }
        }
        b(-0.18f, -0.18f, -0.12f, 0.18f, 0.18f, 0.14f, GOLD)
    }

    /** One cabin, origin at its hook. */
    fun cabinMesh(index: Int): VoxelMesh = VoxelMesh().apply {
        val color = PARTY[index % 4]
        b(-0.03f, -0.12f, 0.06f, 0.03f, 0.02f, 0.12f, WOOD_DARK)
        b(-0.24f, -0.2f, -0.06f, 0.24f, -0.12f, 0.28f, CREAM)
        b(-0.2f, -0.48f, -0.04f, 0.2f, -0.32f, 0.26f, color)
        for (x in floatArrayOf(-0.2f, 0.16f)) b(x, -0.32f, -0.04f, x + 0.04f, -0.2f, 0.26f, color)
    }

    /** Pixel question mark, 3 × 5 cells of [cell], centred, on the plane [z]. */
    private fun VoxelMesh.questionMark(cy: Float, z: Float, cell: Float, rgb: FloatArray) {
        val rows = listOf("XX.", "..X", ".X.", "...", ".X.")
        rows.forEachIndexed { r, row ->
            row.forEachIndexed { c, on ->
                if (on == 'X') {
                    val x = (c - 1.5f) * cell
                    val y = cy + (1.5f - r) * cell
                    b(x, y, z, x + cell, y + cell, z + 0.02f, rgb, flat = true)
                }
            }
        }
    }

    /** Ballot box, origin on the mat under it. */
    fun boxMesh(): VoxelMesh = VoxelMesh().apply {
        b(-0.42f, 0.05f, -0.3f, 0.42f, 0.6f, 0.3f, WOOD)
        b(-0.47f, 0.6f, -0.35f, 0.47f, 0.7f, 0.35f, WOOD_LIGHT)
        b(-0.2f, 0.7f, -0.05f, 0.2f, 0.71f, 0.05f, INK, flat = true)
        questionMark(0.33f, 0.3f, 0.09f, GOLD)
    }

    /** Word card held up while looking: its back, the same for every seat. */
    fun cardMesh(): VoxelMesh = VoxelMesh().apply {
        b(-0.19f, -0.26f, -0.015f, 0.19f, 0.26f, 0.015f, CREAM)
        b(-0.15f, -0.22f, 0.015f, 0.15f, 0.22f, 0.025f, PURPLE, flat = true)
        questionMark(0f, 0.025f, 0.075f, GOLD)
    }

    fun paperMesh(): VoxelMesh = VoxelMesh().apply {
        b(-0.15f, -0.015f, -0.1f, 0.15f, 0.015f, 0.1f, CREAM)
    }

    /** Eye mask facing +Z, origin at its centre; it sits at [maskOnFace]. */
    fun maskMesh(): VoxelMesh = VoxelMesh().apply {
        b(-0.33f, 0.09f, 0f, 0.33f, 0.13f, 0.05f, INK)
        b(-0.31f, -0.05f, 0f, 0.31f, 0.09f, 0.05f, INK)
        b(-0.27f, -0.11f, 0f, -0.06f, -0.05f, 0.05f, INK)
        b(0.06f, -0.11f, 0f, 0.27f, -0.05f, 0.05f, INK)
        for (x in floatArrayOf(-0.13f, 0.13f)) {
            b(x - 0.08f, -0.04f, 0.05f, x + 0.08f, 0.06f, 0.06f, CREAM, flat = true)
            b(x - 0.03f, -0.03f, 0.06f, x + 0.03f, 0.05f, 0.066f, INK, flat = true)
        }
    }

    /** Where [maskMesh] sits on the face, in villager space. */
    val maskOnFace = floatArrayOf(0f, 1.11f, 0.31f)

    /** Gold star over a winner, origin at its centre. */
    fun starMesh(): VoxelMesh = VoxelMesh().apply {
        b(-0.22f, 0f, -0.05f, 0.22f, 0.1f, 0.05f, GOLD, flat = true)
        b(-0.07f, -0.06f, -0.05f, 0.07f, 0.22f, 0.05f, GOLD, flat = true)
        b(-0.16f, -0.12f, -0.05f, -0.04f, 0f, 0.05f, GOLD, flat = true)
        b(0.04f, -0.12f, -0.05f, 0.16f, 0f, 0.05f, GOLD, flat = true)
    }

    /** Warm pool of light on the ground, moved by the animator. */
    fun spotMesh(): VoxelMesh = VoxelMesh().apply {
        disc(0.85f, 0.07f, 0.08f, floatArrayOf(1f, 0.84f, 0.52f), 0.1f, flat = true)
        disc(0.6f, 0.08f, 0.09f, floatArrayOf(1f, 0.93f, 0.70f), 0.1f, flat = true)
    }

    fun highlightMesh(): VoxelMesh = WerewolfVillage.highlightRingMesh()

    /** A puff of round lumps, origin at its centre. */
    fun smokeMesh(): VoxelMesh {
        val mesh = VoxelMesh().apply { rampBase = SMOKE.copyOf() }
        fun puff(x: Float, y: Float, z: Float, r: Float) = mesh.append(
            Solid.roundedBox(floatArrayOf(x - r, y - r, z - r), floatArrayOf(x + r, y + r, z + r), r * 0.7f, SMOKE, 3, SmoothShape.FRONT_HIGHLIGHT, 0.2f),
        )
        puff(0f, 0f, 0f, 0.46f)
        for (k in 0 until 8) {
            val a = k * (2f * PI.toFloat() / 8f)
            puff(cos(a) * 0.5f, sin(a) * 0.5f, 0.1f * (k % 2), 0.26f + 0.06f * (k % 3))
        }
        return mesh
    }

    /** One loose cluster of paper bits, about 5 wide, origin at its centre. */
    fun confettiMesh(index: Int): VoxelMesh = VoxelMesh().apply {
        for (k in 0 until 12) {
            val s = index * 12 + k
            val x = ((s * 37) % 100) / 100f * 5f - 2.5f
            val y = ((s * 53) % 100) / 100f * 1.6f - 0.8f
            val z = ((s * 71) % 100) / 100f * 3f - 1.5f
            b(x - 0.07f, y - 0.045f, z - 0.015f, x + 0.07f, y + 0.045f, z + 0.015f, PARTY[s % PARTY.size], flat = true)
        }
    }

    /** Menu card picture: five players mid-talk, nothing secret in it. */
    fun previewState(): PenyusupState = PenyusupState(
        players = 5,
        pack = PenyusupPacks.ALL.first().id,
        word = PenyusupState.HIDDEN,
        impostor = PenyusupState.HIDDEN,
        starter = 0,
        phase = PenyusupPhase.CLUE,
        ready = List(5) { true },
        votes = List(5) { null },
        scores = List(5) { 0 },
        gained = List(5) { 0 },
    )

    internal fun wrapAngle(a: Float): Float {
        var d = a
        while (d > PI.toFloat()) d -= 2f * PI.toFloat()
        while (d < -PI.toFloat()) d += 2f * PI.toFloat()
        return if (abs(d) < 0.0001f) 0f else d
    }
}
