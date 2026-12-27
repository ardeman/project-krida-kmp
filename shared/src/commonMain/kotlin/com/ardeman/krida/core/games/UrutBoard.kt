package com.ardeman.krida.core.games

import com.ardeman.krida.core.voxel.SmoothShape
import com.ardeman.krida.core.voxel.Solid
import com.ardeman.krida.core.voxel.VoxelMesh
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Columns and rows of the cards on the table. */
data class UrutGrid(val cols: Int, val rows: Int) {
    val width: Float get() = cols * UrutBoard.PITCH + 2 * UrutBoard.RIM
    val depth: Float get() = rows * UrutBoard.PITCH + 2 * UrutBoard.RIM

    /** The table's width over its height, for the view that shows it. */
    val aspect: Float get() = width / depth

    /** Left, top, width and height of the card at [place], as shares of a view the table fills. */
    fun rect(place: Int): FloatArray = floatArrayOf(
        (UrutBoard.RIM + place % cols * UrutBoard.PITCH) / width,
        (UrutBoard.RIM + place / cols * UrutBoard.PITCH) / depth,
        UrutBoard.PITCH / width,
        UrutBoard.PITCH / depth,
    )
}

/**
 * Urut Angka's wood table and black cards in world units (y up), seen straight from above: place
 * 0 is the top left. Pure geometry so Android and iOS match.
 */
object UrutBoard {
    const val PITCH = 1.1f
    const val RIM = 0.16f
    /** Top of the wood, where a card's underside rests. */
    const val TOP = 0.2f
    private const val HALF = 0.46f
    private const val THICK = 0.2f
    private const val ROUND = 0.07f
    private const val DIGIT = 0.015f

    private val WOOD = listOf(rgb(0xB9824C), rgb(0xB27B46), rgb(0xBF8852))
    private val WOOD_EDGE = rgb(0x8F552A)
    private val CARD = rgb(0x26211D)
    private val BACK = rgb(0x5A514A)
    private val WHITE = rgb(0xFFFFFF)
    private val GOLD = rgb(0xF2B84B)
    private val RED = rgb(0xE5484D)

    /**
     * The grid for [cards]. Twelve is four across on a wide screen and three on a tall one; pick
     * once when a game opens and keep it, or every remembered place would move.
     */
    fun grid(cards: Int, wide: Boolean): UrutGrid = when (cards) {
        9 -> UrutGrid(3, 3)
        16 -> UrutGrid(4, 4)
        else -> if (wide) UrutGrid(4, 3) else UrutGrid(3, 4)
    }

    /** Centre of the card at [place], resting on the wood. */
    fun center(grid: UrutGrid, place: Int): FloatArray = floatArrayOf(
        (place % grid.cols - (grid.cols - 1) / 2f) * PITCH,
        TOP + THICK / 2,
        (place / grid.cols - (grid.rows - 1) / 2f) * PITCH,
    )

    /** Cards lie slightly crooked, always the same way for the same place. Radians. */
    fun tilt(place: Int): Float = TILTS[place % TILTS.size] * PI.toFloat() / 180f

    private val TILTS = floatArrayOf(-2.5f, 1.8f, 0.6f, 3f, 2.2f, -1.4f, -3f, 1.2f, -0.8f, 2.6f, -2f)

    /** Planks with a darker frame. */
    fun tableMesh(grid: UrutGrid): VoxelMesh {
        val mesh = VoxelMesh()
        val x = grid.width / 2
        val z = grid.depth / 2
        mesh.box(floatArrayOf(-x, 0f, -z), floatArrayOf(x, TOP - 0.03f, z), WOOD_EDGE)
        val edge = 0.05f
        val planks = grid.rows * 2
        val step = 2 * (z - edge) / planks
        for (i in 0 until planks) {
            val from = -z + edge + i * step
            mesh.box(
                floatArrayOf(-x + edge, TOP - 0.03f, from + 0.012f),
                floatArrayOf(x - edge, TOP, from + step - 0.012f),
                WOOD[i % WOOD.size],
            )
        }
        return mesh
    }

    /** One blank card, centred on the origin. Every number uses it, with [digitsMesh] on top. */
    fun cardMesh(): VoxelMesh = Solid.roundedBox(
        floatArrayOf(-HALF, -THICK / 2, -HALF), floatArrayOf(HALF, THICK / 2, HALF), ROUND, CARD,
        segments = 3, highlight = SmoothShape.FRONT_HIGHLIGHT, shine = 0.2f,
    )

    /**
     * The back's pattern, a frame and a diamond, on the card's upper side. A face-down card is
     * [cardMesh] with this; a card with a number carries it underneath ([underside]).
     */
    fun backMesh(underside: Boolean): VoxelMesh {
        val mesh = VoxelMesh()
        val y0 = if (underside) -THICK / 2 - DIGIT else THICK / 2
        val y1 = y0 + DIGIT
        val o = 0.35f
        val i = 0.325f
        fun bar(x0: Float, z0: Float, x1: Float, z1: Float) =
            mesh.box(floatArrayOf(x0, y0, z0), floatArrayOf(x1, y1, z1), BACK, FLAT, bottom = true)
        bar(-o, -o, o, -i)
        bar(-o, i, o, o)
        bar(-o, -i, -i, i)
        bar(i, -i, o, i)
        // A stepped diamond.
        for (row in -3..3) {
            val half = (3.5f - (if (row < 0) -row else row)) * 0.035f
            bar(-half, (row - 0.5f) * 0.035f, half, (row + 0.5f) * 0.035f)
        }
        return mesh
    }

    /** [number] in white blocks on the card's upper side. */
    fun digitsMesh(number: Int): VoxelMesh {
        val mesh = VoxelMesh()
        val text = number.toString()
        val dot = if (text.length > 1) 0.054f else 0.074f
        val gap = 1
        val cols = text.length * GLYPH_W + (text.length - 1) * gap
        val left = -cols * dot / 2
        val top = -GLYPH_H * dot / 2
        fun bar(c0: Int, r: Int, c1: Int) = mesh.box(
            floatArrayOf(left + c0 * dot, THICK / 2, top + r * dot),
            floatArrayOf(left + c1 * dot, THICK / 2 + DIGIT, top + (r + 1) * dot),
            WHITE, FLAT,
        )
        text.forEachIndexed { at, digit ->
            GLYPHS[digit - '0'].forEachIndexed { r, line ->
                var c = 0
                while (c < GLYPH_W) {
                    if (line[c] != '#') { c++; continue }
                    val from = c
                    while (c < GLYPH_W && line[c] == '#') c++
                    bar(at * (GLYPH_W + gap) + from, r, at * (GLYPH_W + gap) + c)
                }
            }
        }
        return mesh
    }

    /** A rim around a card, resting on the wood: gold for the newest right card, red for a wrong one. */
    fun haloMesh(wrong: Boolean): VoxelMesh {
        val mesh = VoxelMesh()
        val h = HALF + 0.045f
        mesh.box(floatArrayOf(-h, -THICK / 2 + 0.002f, -h), floatArrayOf(h, 0f, h), if (wrong) RED else GOLD, FLAT)
        return mesh
    }

    /** The cross on a wrong card's corner, so red is not the only sign. */
    fun crossMesh(): VoxelMesh {
        val mesh = VoxelMesh()
        val c = HALF - 0.09f
        val b = 0.13f
        val y = THICK / 2 + 0.02f
        mesh.box(floatArrayOf(c - b, y, -c - b), floatArrayOf(c + b, y + 0.03f, -c + b), RED, FLAT)
        val dot = 0.032f
        for (i in -2..2) for (s in listOf(-1, 1)) {
            val x = c + i * dot
            val z = -c + s * i * dot
            val r = dot * 0.75f
            mesh.box(floatArrayOf(x - r, y + 0.03f, z - r), floatArrayOf(x + r, y + 0.045f, z + r), WHITE, FLAT)
        }
        return mesh
    }

    private const val GLYPH_W = 6
    private const val GLYPH_H = 8
    private val FLAT = floatArrayOf(1f, 0.85f, 0.92f)

    private val GLYPHS: List<List<String>> = listOf(
        listOf(".####.", "##..##", "##..##", "##..##", "##..##", "##..##", "##..##", ".####."),
        listOf("..##..", ".###..", "####..", "..##..", "..##..", "..##..", "..##..", "######"),
        listOf(".####.", "##..##", "....##", "...##.", "..##..", ".##...", "##....", "######"),
        listOf(".####.", "##..##", "....##", "..###.", "....##", "....##", "##..##", ".####."),
        listOf("...##.", "..###.", ".####.", "##.##.", "##.##.", "######", "...##.", "...##."),
        listOf("######", "##....", "#####.", "....##", "....##", "....##", "##..##", ".####."),
        listOf(".####.", "##..##", "##....", "#####.", "##..##", "##..##", "##..##", ".####."),
        listOf("######", "....##", "....##", "...##.", "..##..", "..##..", "..##..", "..##.."),
        listOf(".####.", "##..##", "##..##", ".####.", "##..##", "##..##", "##..##", ".####."),
        listOf(".####.", "##..##", "##..##", "##..##", ".#####", "....##", "##..##", ".####."),
    )

    private fun rgb(hex: Int) = floatArrayOf(
        ((hex shr 16) and 0xFF) / 255f,
        ((hex shr 8) and 0xFF) / 255f,
        (hex and 0xFF) / 255f,
    )
}

/**
 * Turns the cards over. Feed it each state's face-up numbers with [show] and call [step] every
 * frame; read [number] and [matrix] for the place's card. Same motion on Android and iOS.
 */
class UrutFlips(val grid: UrutGrid) {
    private val count = grid.cols * grid.rows
    private val number = IntArray(count)
    private val open = FloatArray(count)
    private val want = IntArray(count)

    /** [faces] is the number per place, 0 face down. [snap] skips the motion. */
    fun show(faces: List<Int>, snap: Boolean) {
        for (i in 0 until count) {
            want[i] = faces.getOrElse(i) { 0 }
            if (snap) {
                number[i] = want[i]
                open[i] = if (want[i] > 0) 1f else 0f
            } else if (want[i] > 0 && number[i] != want[i]) {
                number[i] = want[i]
                open[i] = 0f
            }
        }
    }

    /** Advances by [dt] seconds. True while a card is still turning. */
    fun step(dt: Float): Boolean {
        var moving = false
        for (i in 0 until count) {
            val goal = if (want[i] > 0) 1f else 0f
            if (open[i] == goal) continue
            val by = dt / SECONDS
            open[i] = if (goal > open[i]) minOf(goal, open[i] + by) else maxOf(goal, open[i] - by)
            if (open[i] == goal) {
                if (goal == 0f) number[i] = 0
            }
            moving = true
        }
        return moving
    }

    /** The number on the card at [place], or 0 when it lies face down and shows its back. */
    fun number(place: Int): Int = number[place]

    /** Face up and at rest. */
    fun settled(place: Int): Boolean = number[place] > 0 && open[place] == 1f

    /** Column-major transform of the card at [place]. */
    fun matrix(place: Int): FloatArray {
        val c = UrutBoard.center(grid, place)
        val t = open[place]
        val eased = t * t * (3 - 2 * t)
        val turn = if (number[place] == 0) 0f else (1 - eased) * PI.toFloat()
        val lift = if (number[place] == 0) 0f else sin(t * PI.toFloat()) * LIFT
        return matrix(c, turn, lift, UrutBoard.tilt(place))
    }

    /** Transform of something lying flat with the card at [place]: its rim or its cross. */
    fun flat(place: Int): FloatArray = matrix(UrutBoard.center(grid, place), 0f, 0f, UrutBoard.tilt(place))

    private fun matrix(at: FloatArray, turn: Float, lift: Float, tilt: Float): FloatArray {
        val c = cos(turn)
        val s = sin(turn)
        val ct = cos(tilt)
        val st = sin(tilt)
        return floatArrayOf(
            ct * c, s, -st * c, 0f,
            -ct * s, c, st * s, 0f,
            st, 0f, ct, 0f,
            at[0], at[1] + lift, at[2], 1f,
        )
    }

    companion object {
        const val SECONDS = 0.32f
        private const val LIFT = 0.55f
    }
}
