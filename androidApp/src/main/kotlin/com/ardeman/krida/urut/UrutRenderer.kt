package com.ardeman.krida.urut

import android.view.TextureView
import com.ardeman.krida.congklak.GlbWriter
import com.ardeman.krida.core.games.UrutBoard
import com.ardeman.krida.core.games.UrutFlips
import com.ardeman.krida.core.games.UrutGrid
import com.ardeman.krida.ui.VoxelStage
import com.google.android.filament.Camera

private object UrutGlb {
    const val TABLE = "table"
    const val GOLD = "gold"
    const val RED = "red"
    const val CROSS = "cross"

    fun card(place: Int) = "c$place"
    fun back(place: Int) = "k$place"
    fun under(place: Int) = "u$place"
    fun digits(number: Int) = "d$number"

    fun build(grid: UrutGrid): java.nio.ByteBuffer {
        val glb = GlbWriter()
        glb.node(TABLE, glb.mesh(UrutBoard.tableMesh(grid)))
        val card = glb.mesh(UrutBoard.cardMesh())
        val back = glb.mesh(UrutBoard.backMesh(underside = false))
        val under = glb.mesh(UrutBoard.backMesh(underside = true))
        for (i in 0 until grid.cols * grid.rows) {
            glb.node(card(i), card)
            glb.node(back(i), back)
            glb.node(under(i), under)
            glb.node(digits(i + 1), glb.mesh(UrutBoard.digitsMesh(i + 1)))
        }
        glb.node(GOLD, glb.mesh(UrutBoard.haloMesh(wrong = false)))
        glb.node(RED, glb.mesh(UrutBoard.haloMesh(wrong = true)))
        glb.node(CROSS, glb.mesh(UrutBoard.crossMesh()))
        return glb.build()
    }
}

/**
 * The wood table and its cards, seen straight from above so a tap area laid over the view lines
 * up with each card. [UrutFlips] turns the cards. [cover] fills the view and crops the table (the
 * menu card); otherwise the whole table fits. Main thread only.
 */
class UrutRenderer(
    textureView: TextureView,
    private val grid: UrutGrid,
    private val cover: Boolean = false,
) : VoxelStage(textureView, UrutGlb.build(grid)) {
    private val count = grid.cols * grid.rows
    private val cards = IntArray(count) { entity(UrutGlb.card(it)) }
    private val backs = IntArray(count) { entity(UrutGlb.back(it)) }
    private val unders = IntArray(count) { entity(UrutGlb.under(it)) }
    private val digits = IntArray(count) { entity(UrutGlb.digits(it + 1)) }
    private val gold = entity(UrutGlb.GOLD)
    private val red = entity(UrutGlb.RED)
    private val cross = entity(UrutGlb.CROSS)
    private val flips = UrutFlips(grid)
    /** The number drawn on each place's card now; -1 before the first pass. */
    private val drawn = IntArray(count) { -1 }
    private var marked: Int? = null
    private var wrong = false

    init {
        unders.forEach { show(it, false) }
        digits.forEach { show(it, false) }
        listOf(gold, red, cross).forEach { show(it, false) }
        place()
    }

    /** [faces] is the number per place, 0 face down. [marked] gets the gold rim, or red with a cross when [wrong]. */
    fun showCards(faces: List<Int>, marked: Int?, wrong: Boolean, snap: Boolean) {
        flips.show(faces, snap)
        this.marked = marked
        this.wrong = wrong
        place()
        invalidate()
    }

    override fun step(dt: Float): Boolean {
        if (!flips.step(dt)) return false
        place()
        return true
    }

    private fun place() {
        for (i in 0 until count) {
            val number = flips.number(i)
            if (number != drawn[i]) {
                if (drawn[i] > 0) show(digits[drawn[i] - 1], false)
                show(backs[i], number == 0)
                show(unders[i], number > 0)
                if (number > 0) show(digits[number - 1], true)
                drawn[i] = number
            }
            val m = flips.matrix(i)
            setTransform(cards[i], m)
            setTransform(if (number == 0) backs[i] else unders[i], m)
            if (number > 0) setTransform(digits[number - 1], m)
        }
        val at = marked?.takeIf { flips.settled(it) }
        show(gold, at != null && !wrong)
        show(red, at != null && wrong)
        show(cross, at != null && wrong)
        if (at != null) flips.flat(at).let { m -> listOf(gold, red, cross).forEach { setTransform(it, m) } }
    }

    override fun onResize() {
        val aspect = width.toDouble() / height.coerceAtLeast(1)
        var hx = grid.width / 2.0
        var hz = grid.depth / 2.0
        if ((aspect > hx / hz) != cover) hx = hz * aspect else hz = hx / aspect
        // The menu card's button covers the bottom, so a cropped table shows its first row on top.
        val z = if (cover) hz - grid.depth / 2.0 else 0.0
        camera.lookAt(0.0, 24.0, z, 0.0, 0.0, z, 0.0, 0.0, -1.0)
        camera.setProjection(Camera.Projection.ORTHO, -hx, hx, -hz, hz, 0.05, 40.0)
    }
}
