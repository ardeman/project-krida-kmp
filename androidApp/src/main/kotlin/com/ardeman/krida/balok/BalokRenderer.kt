package com.ardeman.krida.balok

import android.view.TextureView
import com.ardeman.krida.congklak.GlbWriter
import com.ardeman.krida.core.games.BalokBoard
import com.ardeman.krida.core.games.BalokGame
import com.ardeman.krida.core.games.BalokShatter
import com.ardeman.krida.core.progress.Cosmetics
import com.ardeman.krida.ui.VoxelStage
import com.google.android.filament.Camera
import com.google.android.filament.MaterialInstance

object BalokGlb {
    const val BOARD = "board"
    val COLORS = BalokBoard.SEAT_RGB.size
    /** Classic, then candy. The colour is in the mesh, not a material tint. */
    const val SKINS = 2

    fun block(cell: Int, skin: Int, color: Int) = "b${cell}_${skin}_$color"
    fun shard(index: Int) = "s$index"

    fun build(): java.nio.ByteBuffer {
        val glb = GlbWriter()
        glb.node(BOARD, glb.mesh(BalokBoard.boardMesh()))
        val meshes = Array(SKINS) { skin ->
            val piecesId = if (skin == 1) "balok_candy" else "balok_classic"
            Array(COLORS) { color ->
                glb.mesh(BalokBoard.blockMesh(Cosmetics.balokSeatTint(BalokBoard.SEAT_RGB[color], piecesId)))
            }
        }
        for (cell in 0 until BalokGame.CELLS) {
            for (skin in 0 until SKINS) for (color in 0 until COLORS) {
                glb.node(block(cell, skin, color), meshes[skin][color])
            }
        }
        // Shards share the white cube and take the placer's colour from a material instance.
        val white = glb.mesh(BalokBoard.blockMesh())
        for (i in 0 until BalokShatter.MAX_SHARDS) glb.node(shard(i), white)
        return glb.build()
    }
}

/**
 * The wood board and one block per cell. Each cell has a mesh already painted in the seat
 * colour (classic and candy), so a drop cannot fall back to the uncolored cube. Looked at
 * straight down so an 8×8 overlay on the view lines up with the cells. Line clears drive
 * [BalokShatter] onto the shard nodes. Main thread only.
 */
class BalokRenderer(textureView: TextureView) : VoxelStage(textureView, BalokGlb.build()) {
    private val blocks = Array(BalokGame.CELLS) { cell ->
        Array(BalokGlb.SKINS) { skin ->
            IntArray(BalokGlb.COLORS) { color -> entity(BalokGlb.block(cell, skin, color)) }
        }
    }
    private val blockSkin = IntArray(BalokGame.CELLS) { -1 }
    private val blockColor = IntArray(BalokGame.CELLS) { -1 }
    private val shards = IntArray(BalokShatter.MAX_SHARDS) { i -> entity(BalokGlb.shard(i)) }
    private val paintsClassic: List<MaterialInstance>
    private val paintsCandy: List<MaterialInstance>
    private val shatter = BalokShatter()
    private var shownBoard: List<Int>? = null
    private var shownColors: List<Int> = emptyList()
    private var shownPieces: List<String> = emptyList()
    /** Menu-card window in world units: centre x, centre z, half width, half height. Null fits the whole board. */
    private var focus: FloatArray? = null

    init {
        val rm = engine.renderableManager
        val source = rm.getMaterialInstanceAt(rm.getInstance(blocks[0][0][0]), 0)
        fun paint(piecesId: String) = BalokBoard.SEAT_RGB.map { seat ->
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
        paintsClassic = paint("balok_classic")
        paintsCandy = paint("balok_candy")
        for (cell in blocks) for (skin in cell) for (id in skin) show(id, false)
        shards.forEach { show(it, false) }
    }

    private fun paintsFor(piecesId: String): List<MaterialInstance> =
        if (piecesId == "balok_candy") paintsCandy else paintsClassic

    /**
     * [board] is 64 cells, `-1` empty, otherwise the seat. [colors] maps that seat to a pawn
     * colour; empty means the seat index is the colour. [piecesBySeat] is each seat's balok
     * pieces cosmetic (`balok_classic` / `balok_candy`); missing seats stay classic.
     */
    fun showBoard(
        board: List<Int>,
        colors: List<Int> = emptyList(),
        piecesBySeat: List<String> = emptyList(),
    ) {
        if (board == shownBoard && colors == shownColors && piecesBySeat == shownPieces) return
        shownBoard = board
        shownColors = colors
        shownPieces = piecesBySeat
        for (cell in 0 until BalokGame.CELLS) {
            val sessionSeat = board.getOrElse(cell) { -1 }
            val color = if (sessionSeat < 0) -1 else {
                val mapped = if (colors.isEmpty()) sessionSeat else colors.getOrElse(sessionSeat) { sessionSeat }
                val index = if (mapped >= 0) mapped else sessionSeat
                index.mod(BalokGlb.COLORS)
            }
            val skin = if (piecesBySeat.getOrElse(sessionSeat) { "balok_classic" } == "balok_candy") 1 else 0
            val nextSkin = if (color < 0) -1 else skin
            val nextColor = if (color < 0) -1 else color
            if (blockSkin[cell] == nextSkin && blockColor[cell] == nextColor) continue
            if (blockSkin[cell] >= 0) show(blocks[cell][blockSkin[cell]][blockColor[cell]], false)
            blockSkin[cell] = nextSkin
            blockColor[cell] = nextColor
            if (nextSkin < 0) continue
            val entity = blocks[cell][nextSkin][nextColor]
            show(entity, true)
            val row = cell / BalokGame.SIZE
            val col = cell % BalokGame.SIZE
            val c = BalokBoard.cellCenter(row, col)
            setTransform(entity, floatArrayOf(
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
     * (pawn colour index) and [piecesId] cosmetic. The board cells should already be empty so
     * the shards stand alone.
     */
    fun playShatter(
        rows: List<Int>,
        cols: List<Int>,
        seatColor: Int,
        piecesId: String = "balok_classic",
    ) {
        val paints = paintsFor(piecesId)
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
        paintsClassic.forEach(engine::destroyMaterialInstance)
        paintsCandy.forEach(engine::destroyMaterialInstance)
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
