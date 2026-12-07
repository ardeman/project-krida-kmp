package com.ardeman.krida.balok

import android.view.TextureView
import com.ardeman.krida.congklak.GlbWriter
import com.ardeman.krida.core.games.BalokBoard
import com.ardeman.krida.core.games.BalokGame
import com.ardeman.krida.ui.VoxelStage
import com.google.android.filament.Camera

object BalokGlb {
    const val BOARD = "board"
    fun block(seat: Int, cell: Int) = "b${seat}_$cell"

    fun build(): java.nio.ByteBuffer {
        val glb = GlbWriter()
        glb.node(BOARD, glb.mesh(BalokBoard.boardMesh()))
        val blocks = (0 until BalokBoard.SEAT_RGB.size).map { glb.mesh(BalokBoard.blockMesh(it)) }
        for (seat in blocks.indices) for (cell in 0 until BalokGame.CELLS) {
            glb.node(block(seat, cell), blocks[seat])
        }
        return glb.build()
    }
}

/**
 * The wood board and one block node per cell per seat colour. Looked at straight down so an
 * 8×8 overlay on the view lines up with the cells. Main thread only.
 */
class BalokRenderer(textureView: TextureView) : VoxelStage(textureView, BalokGlb.build()) {
    private val blocks = Array(BalokBoard.SEAT_RGB.size) { seat ->
        IntArray(BalokGame.CELLS) { cell -> entity(BalokGlb.block(seat, cell)) }
    }
    private var shown: List<Int>? = null

    init {
        blocks.forEach { row -> row.forEach { show(it, false) } }
    }

    /** [board] is 64 cells, `-1` empty, otherwise the seat colour. */
    fun showBoard(board: List<Int>) {
        if (board == shown) return
        shown = board
        for (cell in 0 until BalokGame.CELLS) {
            val seat = board.getOrElse(cell) { -1 }
            for (color in blocks.indices) show(blocks[color][cell], color == seat)
            if (seat in blocks.indices) {
                val row = cell / BalokGame.SIZE
                val col = cell % BalokGame.SIZE
                val c = BalokBoard.cellCenter(row, col)
                setTransform(blocks[seat][cell], floatArrayOf(
                    1f, 0f, 0f, 0f,
                    0f, 1f, 0f, 0f,
                    0f, 0f, 1f, 0f,
                    c[0], BalokBoard.TOP, c[2], 1f,
                ))
            }
        }
        invalidate()
    }

    override fun onResize() {
        camera.lookAt(0.0, 24.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, -1.0)
        val half = BalokBoard.fitHalf().toDouble()
        val aspect = width.toDouble() / height.coerceAtLeast(1)
        val (w, h) = if (aspect >= 1.0) half * aspect to half else half to half / aspect
        camera.setProjection(Camera.Projection.ORTHO, -w, w, -h, h, 0.05, 40.0)
    }
}
