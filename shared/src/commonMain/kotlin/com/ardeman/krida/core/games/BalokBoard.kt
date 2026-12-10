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

    /** Seat colours: red, blue, green, yellow. The pawn hues, softened to sit calmly on the wood. */
    val SEAT_RGB: List<FloatArray> = listOf(rgb(0xCF6159), rgb(0x5788C7), rgb(0x4EA65D), rgb(0xDFAD49))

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
     * One white block, its base on the origin. The renderer tints it with the seat colour, so
     * one mesh covers every seat instead of a copy per colour.
     */
    /**
     * One white block, a soft rounded cube (smooth like the other pieces); platforms tint it
     * with the seat colour.
     */
    fun blockMesh(): VoxelMesh {
        val h = CELL / 2f - GAP
        return Solid.roundedBox(
            floatArrayOf(-h, 0f, -h), floatArrayOf(h, BLOCK, h), BLOCK_ROUND, rgb(0xFFFFFF),
            segments = 3, highlight = SmoothShape.FRONT_HIGHLIGHT, shine = 0.35f,
        )
    }

    private const val BLOCK_ROUND = 0.12f

    /** Half-extent of the board, including the rim, for an orthographic fit. */
    fun fitHalf(): Float = half + RIM

    private fun rgb(hex: Int) = floatArrayOf(
        ((hex shr 16) and 0xFF) / 255f,
        ((hex shr 8) and 0xFF) / 255f,
        (hex and 0xFF) / 255f,
    )
}
