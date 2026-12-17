package com.ardeman.krida.core.games

import com.ardeman.krida.core.voxel.SmoothShape
import com.ardeman.krida.core.voxel.Solid
import com.ardeman.krida.core.voxel.VoxelMesh

/**
 * Balok's wood 8×8 in world units (y up). The camera looks straight down, so column 0 is on
 * the left and row 0 is at the top. Pure geometry so Android and iOS match.
 */
object BalokBoard {
    const val CELL = 1f
    private const val GAP = 0.08f
    private const val RIM = 0.32f
    private const val FRAME = 0.28f
    const val TOP = 0.36f
    const val BLOCK = 0.42f

    private val WOOD = rgb(0xC4925A)
    private val WELL = rgb(0x6B3F24)
    private val HOLE = rgb(0x5A3824)

    /**
     * Seat colours: red, blue, green, yellow. The same hues as the seat chips
     * ([com.ardeman.krida.core.games.UlarTanggaBoard.pieceColor]), so a placed block matches
     * the player instead of reading as plain wood.
     */
    val SEAT_RGB: List<FloatArray> = listOf(
        floatArrayOf(0.90f, 0.27f, 0.24f),
        floatArrayOf(0.24f, 0.50f, 0.90f),
        floatArrayOf(0.26f, 0.70f, 0.34f),
        floatArrayOf(0.98f, 0.78f, 0.18f),
    )

    private val half = BalokGame.SIZE * CELL / 2f

    /** Centre of [row], [col] on the well top. */
    fun cellCenter(row: Int, col: Int): FloatArray {
        val x = (col - (BalokGame.SIZE - 1) / 2f) * CELL
        val z = (row - (BalokGame.SIZE - 1) / 2f) * CELL
        return floatArrayOf(x, TOP, z)
    }

    /** Wood frame and an empty well in every cell. */
    fun boardMesh(): VoxelMesh {
        val mesh = VoxelMesh()
        val e = half + RIM
        mesh.box(floatArrayOf(-e, 0f, -e), floatArrayOf(e, FRAME, e), WOOD, bottom = true)
        val inset = CELL / 2f - GAP
        for (row in 0 until BalokGame.SIZE) for (col in 0 until BalokGame.SIZE) {
            val c = cellCenter(row, col)
            mesh.box(
                floatArrayOf(c[0] - inset, FRAME, c[2] - inset),
                floatArrayOf(c[0] + inset, TOP, c[2] + inset),
                if ((row + col) % 2 == 0) HOLE else WELL,
            )
        }
        return mesh
    }

    /**
     * One soft rounded cube, its base on the origin, in [base] (sRGB). Android ships one mesh
     * per seat colour so the block cannot fall back to the uncolored cube. iOS tints the white
     * mesh ([blockMesh]) with the same colours.
     */
    fun blockMesh(base: FloatArray): VoxelMesh {
        val h = CELL / 2f - GAP
        return Solid.roundedBox(
            floatArrayOf(-h, 0f, -h), floatArrayOf(h, BLOCK, h), BLOCK_ROUND, base,
            segments = 3, highlight = SmoothShape.FRONT_HIGHLIGHT, shine = 0.35f,
        )
    }

    /** White cube. iOS multiplies it by the seat colour; shatter shards start from this too. */
    fun blockMesh(): VoxelMesh = blockMesh(floatArrayOf(1f, 1f, 1f))

    private const val BLOCK_ROUND = 0.12f

    /** Half-extent of the board, including the rim, for an orthographic fit. */
    fun fitHalf(): Float = half + RIM

    private fun rgb(hex: Int) = floatArrayOf(
        ((hex shr 16) and 0xFF) / 255f,
        ((hex shr 8) and 0xFF) / 255f,
        (hex and 0xFF) / 255f,
    )
}
