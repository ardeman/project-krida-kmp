package com.ardeman.krida.balok

import android.view.TextureView
import com.ardeman.krida.congklak.GlbWriter
import com.ardeman.krida.core.games.BalokBoard
import com.ardeman.krida.core.games.BalokGame
import com.ardeman.krida.core.games.BalokShatter
import com.ardeman.krida.ui.VoxelStage
import com.google.android.filament.Camera
import com.google.android.filament.MaterialInstance

object BalokGlb {
    const val BOARD = "board"
    fun block(cell: Int) = "b$cell"
    fun shard(index: Int) = "s$index"

    fun build(): java.nio.ByteBuffer {
        val glb = GlbWriter()
        glb.node(BOARD, glb.mesh(BalokBoard.boardMesh()))
        val block = glb.mesh(BalokBoard.blockMesh())
        for (cell in 0 until BalokGame.CELLS) glb.node(block(cell), block)
        // Same mesh, smaller via the shatter matrices. Enough for a full-board clear.
        for (i in 0 until BalokShatter.MAX_SHARDS) glb.node(shard(i), block)
        return glb.build()
    }
}

/**
 * The wood board and one white block per cell, tinted with the seat colour. Looked at straight
 * down so an 8×8 overlay on the view lines up with the cells. Line clears drive [BalokShatter]
 * onto the shard nodes. Main thread only.
 */
class BalokRenderer(textureView: TextureView) : VoxelStage(textureView, BalokGlb.build()) {
    private val blocks = IntArray(BalokGame.CELLS) { cell -> entity(BalokGlb.block(cell)) }
    private val shards = IntArray(BalokShatter.MAX_SHARDS) { i -> entity(BalokGlb.shard(i)) }
    private val paints: List<MaterialInstance>
    private val shatter = BalokShatter()
    private var shown: List<Int>? = null
    /** Menu-card window in world units: centre x, centre z, half width, half height. Null fits the whole board. */
    private var focus: FloatArray? = null

    init {
        val rm = engine.renderableManager
        val source = rm.getMaterialInstanceAt(rm.getInstance(blocks[0]), 0)
        val piecesId = com.ardeman.krida.cosmetics.CosmeticsStore.equipped(
            com.ardeman.krida.core.progress.Cosmetics.Slot.BALOK_PIECES,
        )
        paints = BalokBoard.SEAT_RGB.map { seat ->
            val c = com.ardeman.krida.core.progress.Cosmetics.balokSeatTint(seat, piecesId)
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
        shards.forEach { show(it, false) }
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

    /**
     * Starts the 3D line blast for [rows] and [cols], tinted with the placer's [seatColor]
     * (pawn colour index). The board cells should already be empty so the shards stand alone.
     */
    fun playShatter(rows: List<Int>, cols: List<Int>, seatColor: Int) {
        val paint = paints.getOrElse(seatColor.coerceIn(0, paints.lastIndex)) { paints[0] }
        val rm = engine.renderableManager
        for (entity in shards) {
            rm.setMaterialInstanceAt(rm.getInstance(entity), 0, paint)
        }
        shatter.play(rows, cols)
        placeShards()
        invalidate()
    }

    fun stopShatter() {
        if (!shatter.active) return
        shatter.stop()
        placeShards()
        invalidate()
    }

    val shattering: Boolean get() = shatter.active

    /** Menu card: frame [cells] so they fill the view, the way the other boards zoom a corner. */
    fun focus(cells: List<Int>) {
        if (cells.isEmpty()) return
        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        for (cell in cells) {
            val c = BalokBoard.cellCenter(cell / BalokGame.SIZE, cell % BalokGame.SIZE)
            minX = minOf(minX, c[0]); maxX = maxOf(maxX, c[0])
            minZ = minOf(minZ, c[2]); maxZ = maxOf(maxZ, c[2])
        }
        val pad = 0.9f
        focus = floatArrayOf((minX + maxX) / 2f, (minZ + maxZ) / 2f, (maxX - minX) / 2f + pad, (maxZ - minZ) / 2f + pad)
        if (width > 1) onResize()
    }

    override fun step(dt: Float): Boolean {
        if (!shatter.active) return false
        shatter.step(dt)
        placeShards()
        return shatter.active
    }

    private fun placeShards() {
        for (i in 0 until BalokShatter.MAX_SHARDS) {
            val on = shatter.visible(i)
            show(shards[i], on)
            if (on) setTransform(shards[i], shatter.matrix(i))
        }
    }

    override fun onDestroy() {
        paints.forEach(engine::destroyMaterialInstance)
    }

    override fun onResize() {
        val fit = BalokBoard.fitHalf().toDouble()
        val aspect = width.toDouble() / height.coerceAtLeast(1)
        val framed = focus
        val cx: Double
        val cz: Double
        val hx: Double
        val hz: Double
        if (framed == null) {
            cx = 0.0; cz = 0.0
            if (aspect >= 1.0) { hx = fit * aspect; hz = fit } else { hx = fit; hz = fit / aspect }
        } else {
            var x = framed[2].toDouble()
            var z = framed[3].toDouble()
            if (x / z < aspect) x = z * aspect else z = x / aspect
            if (x > fit || z > fit) {
                val scale = minOf(fit / x, fit / z)
                x *= scale
                z *= scale
            }
            hx = x; hz = z
            cx = framed[0].toDouble().coerceIn(-fit + hx, fit - hx)
            cz = framed[1].toDouble().coerceIn(-fit + hz, fit - hz)
        }
        camera.lookAt(cx, 24.0, cz, cx, 0.0, cz, 0.0, 0.0, -1.0)
        camera.setProjection(Camera.Projection.ORTHO, -hx, hx, -hz, hz, 0.05, 40.0)
    }
}
