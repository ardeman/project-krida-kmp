package com.ardeman.krida.core.games

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Line-clear blast for Balok: each cleared cell cracks into four small cubes that fly out,
 * spin and fade. Filament and RealityKit only copy [matrix] onto shard nodes. No clocks —
 * the host passes frame time to [step].
 *
 * Matrices are column-major 4×4 (Filament's layout; iOS builds a `float4x4` from the columns).
 */
class BalokShatter {
    companion object {
        const val DURATION = 0.52f
        const val SHARDS_PER_CELL = 4
        const val MAX_SHARDS = BalokGame.CELLS * SHARDS_PER_CELL

        /** Fraction of the block size each shard keeps at rest. */
        private const val SHARD_SCALE = 0.48f
        private const val HOLD = 0.10f
        private const val PI_F = PI.toFloat()
    }

    private var elapsed = 0f
    private var playing = false
    private var count = 0
    private val cells = IntArray(BalokGame.CELLS)
    private val matrices = FloatArray(MAX_SHARDS * 16)
    private val shown = BooleanArray(MAX_SHARDS)

    /** True while a blast is still moving. */
    val active: Boolean get() = playing

    /** How many shard slots are in use for the current blast (`cells × 4`). */
    val shardCount: Int get() = count * SHARDS_PER_CELL

    /**
     * Starts a blast for the lines in [rows] and [cols]. Replaces any blast already running.
     * Empty lines are a no-op.
     */
    fun play(rows: List<Int>, cols: List<Int>) {
        stop()
        val packed = LinkedHashSet<Int>()
        for (row in rows) if (row in 0 until BalokGame.SIZE) {
            for (col in 0 until BalokGame.SIZE) packed += row * BalokGame.SIZE + col
        }
        for (col in cols) if (col in 0 until BalokGame.SIZE) {
            for (row in 0 until BalokGame.SIZE) packed += row * BalokGame.SIZE + col
        }
        count = 0
        for (cell in packed) cells[count++] = cell
        if (count == 0) return
        elapsed = 0f
        playing = true
        compute()
    }

    /** Hides every shard and ends the blast. */
    fun stop() {
        playing = false
        elapsed = 0f
        count = 0
        shown.fill(false)
    }

    /**
     * Advances by [dt] seconds. Returns true the frame the blast finishes (so the host can
     * clear the board holes).
     */
    fun step(dt: Float): Boolean {
        if (!playing) return false
        elapsed += dt
        if (elapsed >= DURATION) {
            stop()
            return true
        }
        compute()
        return false
    }

    fun visible(shard: Int): Boolean =
        shard in 0 until MAX_SHARDS && shown[shard]

    /** Column-major 4×4 for [shard] (0 until [shardCount] while playing). */
    fun matrix(shard: Int): FloatArray {
        val i = shard.coerceIn(0, MAX_SHARDS - 1) * 16
        return matrices.copyOfRange(i, i + 16)
    }

    private fun compute() {
        shown.fill(false)
        if (!playing || count == 0) return
        val t = (elapsed / DURATION).coerceIn(0f, 1f)
        val fly = ((t - HOLD) / (1f - HOLD)).coerceIn(0f, 1f)
        val travel = fly * fly
        for (i in 0 until count) {
            val cell = cells[i]
            val row = cell / BalokGame.SIZE
            val col = cell % BalokGame.SIZE
            val center = BalokBoard.cellCenter(row, col)
            for (corner in 0 until SHARDS_PER_CELL) {
                val shard = i * SHARDS_PER_CELL + corner
                val qx = corner % 2
                val qy = corner / 2
                val dirX = if (qx == 0) -1f else 1f
                val dirZ = if (qy == 0) -1f else 1f
                val kick = ((cell * 13 + corner * 5) % 5 - 2) * 0.22f
                // Rest position: centre of each quadrant of the block footprint.
                val localX = (-0.24f + qx * 0.48f) * BalokBoard.CELL
                val localZ = (-0.24f + qy * 0.48f) * BalokBoard.CELL
                // Ortho top-down: push farther out and tumble hard so the blast still reads.
                val x = center[0] + localX + (dirX * 1.35f + kick) * travel * BalokBoard.CELL
                val z = center[2] + localZ + (dirZ * 1.35f - kick) * travel * BalokBoard.CELL
                val loft = sin(fly * PI_F)
                val y = BalokBoard.TOP + loft * BalokBoard.BLOCK * 1.6f
                val yaw = travel * dirX * dirZ * (110f * PI_F / 180f) + loft * dirX * 0.7f
                val pitch = travel * dirX * (95f * PI_F / 180f) + loft * dirZ * 0.9f
                // Fake "nearer camera" while lofted — ortho has no perspective.
                val pop = 1f + loft * 0.55f
                val fade = (1f - fly * fly).coerceIn(0f, 1f)
                val scale = SHARD_SCALE * pop * (1f - fly * 0.55f) * (0.4f + 0.6f * fade)
                if (scale < 0.05f) continue
                put(shard, x, y, z, yaw, pitch, scale, scale, scale)
            }
        }
    }

    /** Writes T · Ry(yaw) · Rx(pitch) · S into [shard]. */
    private fun put(
        shard: Int,
        x: Float, y: Float, z: Float,
        yawRad: Float, pitch: Float,
        sx: Float, sy: Float, sz: Float,
    ) {
        shown[shard] = true
        val m = shard * 16
        val c = cos(yawRad)
        val sn = sin(yawRad)
        val cp = cos(pitch)
        val sp = sin(pitch)
        matrices[m] = c * sx; matrices[m + 1] = 0f; matrices[m + 2] = -sn * sx; matrices[m + 3] = 0f
        matrices[m + 4] = sn * sp * sy; matrices[m + 5] = cp * sy; matrices[m + 6] = c * sp * sy; matrices[m + 7] = 0f
        matrices[m + 8] = sn * cp * sz; matrices[m + 9] = -sp * sz; matrices[m + 10] = c * cp * sz; matrices[m + 11] = 0f
        matrices[m + 12] = x; matrices[m + 13] = y; matrices[m + 14] = z; matrices[m + 15] = 1f
    }
}
