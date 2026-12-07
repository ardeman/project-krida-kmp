package com.ardeman.krida.balok

import android.view.TextureView
import com.ardeman.krida.congklak.GlbWriter
import com.ardeman.krida.core.games.BalokBoard
import com.ardeman.krida.core.games.BalokGame
import com.ardeman.krida.ui.VoxelStage
import com.google.android.filament.Camera
import com.google.android.filament.MaterialInstance

object BalokGlb {
    const val BOARD = "board"
    fun block(cell: Int) = "b$cell"

    fun build(): java.nio.ByteBuffer {
        val glb = GlbWriter()
        glb.node(BOARD, glb.mesh(BalokBoard.boardMesh()))
        val block = glb.mesh(BalokBoard.blockMesh())
        for (cell in 0 until BalokGame.CELLS) glb.node(block(cell), block)
        return glb.build()
    }
}

/**
 * The wood board and one white block per cell, tinted with the seat colour. Looked at straight
 * down so an 8×8 overlay on the view lines up with the cells. Main thread only.
 */
class BalokRenderer(textureView: TextureView) : VoxelStage(textureView, BalokGlb.build()) {
    private val blocks = IntArray(BalokGame.CELLS) { cell -> entity(BalokGlb.block(cell)) }
    private val paints: List<MaterialInstance>
    private var shown: List<Int>? = null

    init {
        val rm = engine.renderableManager
        val source = rm.getMaterialInstanceAt(rm.getInstance(blocks[0]), 0)
        paints = BalokBoard.SEAT_RGB.map { c ->
            source.material.createInstance().also {
                it.setParameter(
                    "baseColorFactor",
                    GlbWriter.srgbToLinear(c[0]),
                    GlbWriter.srgbToLinear(c[1]),
                    GlbWriter.srgbToLinear(c[2]),
                    1f,
                )
            }
        }
        blocks.forEach { show(it, false) }
    }

    /**
     * [board] is 64 cells, `-1` empty, otherwise the seat. [colors] maps that seat to a pawn
     * colour; empty means the seat index is the colour.
     */
    fun showBoard(board: List<Int>, colors: List<Int> = emptyList()) {
        val painted = if (colors.isEmpty()) board else board.map { seat ->
            if (seat < 0) -1 else colors.getOrElse(seat) { seat }.let { if (it >= 0) it else seat }
        }
        if (painted == shown) return
        shown = painted
        val rm = engine.renderableManager
        for (cell in 0 until BalokGame.CELLS) {
            val seat = painted.getOrElse(cell) { -1 }
            val visible = seat in paints.indices
            show(blocks[cell], visible)
            if (!visible) continue
            rm.setMaterialInstanceAt(rm.getInstance(blocks[cell]), 0, paints[seat])
            val row = cell / BalokGame.SIZE
            val col = cell % BalokGame.SIZE
            val c = BalokBoard.cellCenter(row, col)
            setTransform(blocks[cell], floatArrayOf(
                1f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f,
                0f, 0f, 1f, 0f,
                c[0], BalokBoard.TOP, c[2], 1f,
            ))
        }
        invalidate()
    }

    override fun onDestroy() {
        paints.forEach(engine::destroyMaterialInstance)
    }

    override fun onResize() {
        camera.lookAt(0.0, 24.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, -1.0)
        val half = BalokBoard.fitHalf().toDouble()
        val aspect = width.toDouble() / height.coerceAtLeast(1)
        val (w, h) = if (aspect >= 1.0) half * aspect to half else half to half / aspect
        camera.setProjection(Camera.Projection.ORTHO, -w, w, -h, h, 0.05, 40.0)
    }
}
