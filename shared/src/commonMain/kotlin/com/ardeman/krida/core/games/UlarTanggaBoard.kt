package com.ardeman.krida.core.games

import com.ardeman.krida.core.voxel.Sdf
import com.ardeman.krida.core.voxel.SmoothShape
import com.ardeman.krida.core.voxel.Tube
import com.ardeman.krida.core.voxel.VoxelMesh
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The ular tangga board as both platforms draw it, in world units (y up, the camera on +z).
 * Ten rows of ten tiles; square 1 is bottom-left, nearest the camera, and rows run
 * boustrophedon up to 100 at the far left. Pieces wait on a start pad (square 0): under
 * squares 1–2 when the phone is upright, and on the left of the board when it is landscape,
 * so the pad is not clipped by the bottom edge. Pure geometry, so the Android (Filament)
 * and iOS (RealityKit) boards match.
 */
object UlarTanggaBoard {
    const val PIECES = 4

    /** Camera, shared so both platforms frame the board the same way; the board fills the height. */
    val cameraEye = floatArrayOf(0f, 33f, 15f)
    val cameraTarget = floatArrayOf(0f, 0f, 1.2f)
    const val CAMERA_VERTICAL_FOV_DEGREES = 38f


    private const val TILE = 2f
    private const val HALF = TILE * UlarTanggaGame.SIZE / 2
    private const val RIM = 0.6f
    private const val FRAME_TOP = 0.5f
    private const val GAP = 0.06f

    /** Height of the tile tops; pieces stand on it. */
    const val TOP = 0.7f

    /**
     * Portrait: under squares 1–2, just past the near rim (toward the camera / screen bottom).
     * Landscape: the same step past the left rim, level with square 1, so it stays on screen.
     */
    private fun padCenter(landscape: Boolean): FloatArray =
        if (landscape) floatArrayOf(-(HALF + RIM + 1.7f), HALF - TILE / 2)
        else floatArrayOf(-HALF + TILE, HALF + RIM + 1.7f)

    private const val PAD_HALF = 1.3f

    private const val PIECE_SCALE = 1.25f
    private const val DIGIT_PIXEL = 0.14f
    private const val DIGIT_RISE = 0.025f

    private val WOOD = floatArrayOf(0.64f, 0.42f, 0.24f)
    private val INK = floatArrayOf(0.36f, 0.25f, 0.18f)
    private val CREAM = floatArrayOf(0.99f, 0.95f, 0.85f)
    private val TILE_COLORS = arrayOf(
        floatArrayOf(0.98f, 0.80f, 0.62f), // peach
        floatArrayOf(0.74f, 0.88f, 0.66f), // green
        floatArrayOf(0.70f, 0.84f, 0.94f), // blue
        floatArrayOf(0.99f, 0.86f, 0.48f), // yellow
    )
    private val GOLD = floatArrayOf(0.95f, 0.72f, 0.29f)
    private val RAIL = floatArrayOf(0.78f, 0.50f, 0.26f)
    private val RUNG = floatArrayOf(0.93f, 0.72f, 0.42f)
    private val SNAKE_COLORS = arrayOf(
        floatArrayOf(0.30f, 0.66f, 0.30f) to floatArrayOf(0.96f, 0.84f, 0.30f),
        floatArrayOf(0.62f, 0.36f, 0.74f) to floatArrayOf(0.98f, 0.70f, 0.80f),
        floatArrayOf(0.90f, 0.46f, 0.20f) to floatArrayOf(0.40f, 0.22f, 0.14f),
    )
    private val WHITE = floatArrayOf(1f, 1f, 1f)
    private val BLACK = floatArrayOf(0.1f, 0.08f, 0.07f)
    private val TONGUE = floatArrayOf(0.86f, 0.16f, 0.18f)
    /** The die follows the brand die (docs/brand/die.svg): Krem body, Kayu gelap pips, and the four colors on the 4. */
    internal val DIE_WHITE = floatArrayOf(1f, 0.969f, 0.925f)
    /** Milder than the default, since the die turns and its baked shading turns with it. */
    private val DIE_SHADE = floatArrayOf(1f, 0.9f, 0.94f)
    internal val PIP_WOOD = floatArrayOf(0.561f, 0.333f, 0.165f)
    /** The 4's pips, by spot in [DIE_PIPS]: red and green on one diagonal, blue and yellow on the other. */
    internal val PIP_FOUR = arrayOf(
        floatArrayOf(0.839f, 0.271f, 0.239f),
        floatArrayOf(0.184f, 0.435f, 0.820f),
        floatArrayOf(0.941f, 0.706f, 0.161f),
        floatArrayOf(0.243f, 0.604f, 0.310f),
    )
    private val SHADOW = floatArrayOf(0.85f, 0.81f, 0.73f)

    /**
     * Pawn colors, sRGB (see [UlarTanggaState.colors]): the four logo colors rooms offer, then four
     * more for seats on one phone. The UI of the other board games uses them too.
     */
    private val PIECE_COLORS = arrayOf(
        floatArrayOf(0.90f, 0.27f, 0.24f),
        floatArrayOf(0.24f, 0.50f, 0.90f),
        floatArrayOf(0.26f, 0.70f, 0.34f),
        floatArrayOf(0.98f, 0.78f, 0.18f),
        floatArrayOf(0.55f, 0.36f, 0.80f),
        floatArrayOf(0.13f, 0.64f, 0.68f),
        floatArrayOf(0.93f, 0.45f, 0.66f),
        floatArrayOf(0.52f, 0.55f, 0.60f),
    )

    /** Every pawn color there is: red, blue, green, yellow, purple, teal, pink, gray. */
    const val PALETTE = 8

    fun pieceColor(color: Int): FloatArray = PIECE_COLORS[color % PIECE_COLORS.size]

    /**
     * Boxes around everything drawn, each as its eight corners (x, y, z): the board with its
     * frame first, then the start pad, both up to a pawn's height. Platforms size the room to
     * the board (like ludo) and only require that hull to clear the HUD; the pad may sit in the
     * gap below the board toward the die without widening the fit.
     */
    /** [bounds] for the upright pad. Landscape passes true so the pad hull sits on the left. */
    fun bounds(): List<List<FloatArray>> = bounds(false)

    fun bounds(landscape: Boolean): List<List<FloatArray>> {
        val e = HALF + RIM
        val p = PAD_HALF + 0.2f
        val pad = padCenter(landscape)
        fun box(x0: Float, z0: Float, x1: Float, z1: Float) = listOf(0f, TOP + 1.3f * PIECE_SCALE).flatMap { y ->
            listOf(floatArrayOf(x0, y, z0), floatArrayOf(x1, y, z0), floatArrayOf(x0, y, z1), floatArrayOf(x1, y, z1))
        }
        return listOf(
            box(-e, -e, e, e),
            box(pad[0] - p, pad[1] - p, pad[0] + p, pad[1] + p),
        )
    }

    /** Center of [square]'s tile top (1..100). Square 0 is the upright start pad. */
    private fun center(square: Int): FloatArray =
        if (square == 0) padCenter(false)
        else floatArrayOf(
            (UlarTanggaGame.column(square) - 4.5f) * TILE,
            (4.5f - UlarTanggaGame.row(square)) * TILE,
        )

    /** Point on the tile top at the middle of [square], for labels: x, y, z. */
    fun squareAnchor(square: Int): FloatArray = center(square).let { floatArrayOf(it[0], TOP, it[1]) }

    /**
     * Where [seat]'s piece stands on [square]: x, y, z. Pieces on a shared square (and always
     * on the start pad) step aside into a 2×2 grid so none hides another.
     * The three-argument form uses the upright pad; [landscape] true uses the left-hand pad.
     */
    fun pieceSpot(square: Int, seat: Int, shared: Boolean): FloatArray =
        pieceSpot(square, seat, shared, false)

    fun pieceSpot(square: Int, seat: Int, shared: Boolean, landscape: Boolean): FloatArray {
        val c = if (square == 0) padCenter(landscape) else center(square)
        if (!shared && square != 0) return floatArrayOf(c[0], TOP, c[1])
        val d = if (square == 0) 0.62f else 0.5f
        val dx = if (seat % 2 == 0) -d else d
        val dz = if (seat < 2) d else -d
        return floatArrayOf(c[0] + dx, TOP, c[1] + dz)
    }

    /** Waypoints a piece follows down the snake whose head is on [head], head to tail: x, y, z each. */
    fun snakePath(head: Int): List<FloatArray> {
        val tail = requireNotNull(UlarTanggaGame.SNAKES[head]) { "no snake at $head" }
        val curve = SnakeCurve(center(head), center(tail))
        val n = max(4, (curve.length / 0.5f).roundToInt())
        return List(n + 1) { i -> curve.at(i.toFloat() / n).let { floatArrayOf(it[0], TOP, it[1]) } }
    }

    /** Waypoints a piece follows up the ladder whose foot is on [foot]: x, y, z each. */
    fun ladderPath(foot: Int): List<FloatArray> {
        val top = requireNotNull(UlarTanggaGame.LADDERS[foot]) { "no ladder at $foot" }
        return listOf(squareAnchor(foot), squareAnchor(top))
    }

    /** Smooth pawn ([SmoothPawn]) in pawn color [color] (0 until [PALETTE]), standing on the origin. Built once per colour. */
    fun pieceMesh(color: Int): VoxelMesh {
        val index = color % PIECE_COLORS.size
        return pieceMeshes[index] ?: SmoothPawn.mesh(pieceColor(index), PIECE_SCALE).also { pieceMeshes[index] = it }
    }

    private val pieceMeshes = arrayOfNulls<VoxelMesh>(PIECE_COLORS.size)

    /** Edge of the die, in world units. */
    const val DIE = 1.8f

    /**
     * Where a thrown die may come to rest on the board: the range its center keeps to, min x,
     * min z, max x, max z, a tile in from the frame. It rests with its center at [DIE_REST_Y].
     */
    val dieLanding: FloatArray = floatArrayOf(-HALF + TILE, -HALF + TILE, HALF - TILE, HALF - TILE)

    /** Height of a resting die's center on the tiles. */
    const val DIE_REST_Y = TOP + DIE / 2

    /**
     * The face normal of each value, by value - 1: 1 up, 6 down, 2 and 5 front and back, 3 and
     * 4 right and left, so opposite faces add up to seven.
     */
    internal val DIE_FACES = arrayOf(
        floatArrayOf(0f, 1f, 0f),
        floatArrayOf(0f, 0f, 1f),
        floatArrayOf(1f, 0f, 0f),
        floatArrayOf(-1f, 0f, 0f),
        floatArrayOf(0f, 0f, -1f),
        floatArrayOf(0f, -1f, 0f),
    )

    /**
     * The die's rotation (a unit quaternion x, y, z, w) that turns [value]'s face up. Platforms
     * end a roll on it, after any turn about the vertical axis.
     */
    fun dieRest(value: Int): FloatArray {
        val h = sqrt(0.5f)
        return when (value) {
            1 -> floatArrayOf(0f, 0f, 0f, 1f)
            2 -> floatArrayOf(-h, 0f, 0f, h) // -90° about x: front to top
            3 -> floatArrayOf(0f, 0f, h, h) // +90° about z: right to top
            4 -> floatArrayOf(0f, 0f, -h, h)
            5 -> floatArrayOf(h, 0f, 0f, h)
            6 -> floatArrayOf(1f, 0f, 0f, 0f)
            else -> throw IllegalArgumentException("no face $value")
        }
    }

    /** Classic brand die (cream body, kayu pips). Prefer [dieMesh] with a cosmetics id. */
    fun dieMesh(): VoxelMesh = dieMesh(com.ardeman.krida.core.progress.Cosmetics.defaultFor(
        com.ardeman.krida.core.progress.Cosmetics.Slot.DICE,
    ))

    /**
     * Voxel die centered on the origin. [diceId] selects cream + kayu pips or gold pips
     * (`dice_gold`); unknown ids fall back to classic.
     */
    fun dieMesh(diceId: String): VoxelMesh {
        val colors = com.ardeman.krida.core.progress.Cosmetics.diceColors(diceId)
        val mesh = VoxelMesh()
        val half = DIE / 2
        mesh.box(floatArrayOf(-half, -half, -half), floatArrayOf(half, half, half), colors.body, colors.shade, bottom = true)
        val pip = DIE * 0.16f
        val spread = DIE * 0.27f
        DIE_FACES.forEachIndexed { i, n ->
            val value = i + 1
            // Two axes across the face, with a × b = -n so the quad winds outward like box().
            val a = if (n[0] != 0f) floatArrayOf(0f, 0f, 1f) else floatArrayOf(1f, 0f, 0f)
            val b = cross(a, n)
            // As on the brand die: a big single pip, and bigger pips on the 4.
            val size = when (value) { 1 -> pip * 2.1f; 4 -> pip * 1.3f; else -> pip }
            DIE_PIPS[i].forEachIndexed { k, (u, v) ->
                val rgb = if (value == 4) colors.pipFour[k] else colors.pip
                val c = FloatArray(3) { n[it] * (half + 0.01f) + a[it] * u * spread + b[it] * v * spread }
                val s = size / 2
                fun corner(du: Float, dv: Float) = FloatArray(3) { c[it] + a[it] * du + b[it] * dv }
                mesh.quad(arrayOf(corner(-s, -s), corner(-s, s), corner(s, s), corner(s, -s)), rgb)
            }
        }
        return mesh
    }

    /** The die's shadow: a flat square on the floor, a little darker than the background. */
    fun dieShadowMesh(): VoxelMesh {
        val s = DIE * 0.55f
        val y = 0.01f
        return VoxelMesh().apply {
            quad(arrayOf(VoxelMesh.p(-s, y, -s), VoxelMesh.p(-s, y, s), VoxelMesh.p(s, y, s), VoxelMesh.p(s, y, -s)), SHADOW)
        }
    }

    private fun cross(a: FloatArray, b: FloatArray) =
        floatArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])

    /** Pip spots per face, by value - 1, in face units (-1..1). */
    internal val DIE_PIPS: List<List<Pair<Float, Float>>> = listOf(
        listOf(0f to 0f),
        listOf(-1f to -1f, 1f to 1f),
        listOf(-1f to -1f, 0f to 0f, 1f to 1f),
        listOf(-1f to -1f, 1f to -1f, -1f to 1f, 1f to 1f),
        listOf(-1f to -1f, 1f to -1f, 0f to 0f, -1f to 1f, 1f to 1f),
        listOf(-1f to -1f, 1f to -1f, -1f to 0f, 1f to 0f, -1f to 1f, 1f to 1f),
    )

    /**
     * The start pad and the short bridge that joins it to the frame. [landscape] puts it on
     * the left rim; otherwise it hangs off the near rim under squares 1–2. A separate mesh so
     * a rotation can swap it without rebuilding the board.
     */
    fun startPadMesh(landscape: Boolean): VoxelMesh = startPadMesh(landscape, "ular_board_classic")

    fun startPadMesh(landscape: Boolean, boardId: String): VoxelMesh {
        val palette = com.ardeman.krida.core.progress.Cosmetics.ularBoardPalette(boardId)
        val mesh = VoxelMesh()
        val e = HALF + RIM
        val p = padCenter(landscape)
        mesh.box(
            floatArrayOf(p[0] - PAD_HALF - 0.2f, 0f, p[1] - PAD_HALF - 0.2f),
            floatArrayOf(p[0] + PAD_HALF + 0.2f, FRAME_TOP, p[1] + PAD_HALF + 0.2f),
            palette.wood,
        )
        if (landscape) {
            mesh.box(
                floatArrayOf(p[0] + PAD_HALF, 0f, p[1] - 0.5f),
                floatArrayOf(-e, FRAME_TOP, p[1] + 0.5f),
                palette.wood,
            )
        } else {
            mesh.box(
                floatArrayOf(p[0] - 0.5f, 0f, e),
                floatArrayOf(p[0] + 0.5f, FRAME_TOP, p[1] - PAD_HALF),
                palette.wood,
            )
        }
        mesh.box(
            floatArrayOf(p[0] - PAD_HALF, FRAME_TOP, p[1] - PAD_HALF),
            floatArrayOf(p[0] + PAD_HALF, TOP, p[1] + PAD_HALF),
            palette.cream,
        )
        return mesh
    }

    /** Frame, tiles, numbers, ladders and snakes. The start pad is [startPadMesh]. */
    fun boardMesh(): VoxelMesh = boardMesh("ular_board_classic")

    fun boardMesh(boardId: String): VoxelMesh {
        val palette = com.ardeman.krida.core.progress.Cosmetics.ularBoardPalette(boardId)
        val mesh = VoxelMesh()
        val e = HALF + RIM
        mesh.box(floatArrayOf(-e, 0f, -e), floatArrayOf(e, FRAME_TOP, e), palette.wood)

        for (square in 1..UlarTanggaGame.LAST) {
            val c = center(square)
            val h = TILE / 2 - GAP / 2
            val col = UlarTanggaGame.column(square)
            val row = UlarTanggaGame.row(square)
            val rgb = when {
                square == UlarTanggaGame.LAST -> palette.gold
                (col + row) % 2 == 0 -> palette.cream
                else -> palette.tiles[(col / 2 + row) % palette.tiles.size]
            }
            mesh.box(floatArrayOf(c[0] - h, FRAME_TOP, c[1] - h), floatArrayOf(c[0] + h, TOP, c[1] + h), rgb)
            number(mesh, square, c[0] - h + 0.16f, c[1] - h + 0.16f)
        }

        UlarTanggaGame.LADDERS.forEach { (foot, top) -> ladder(mesh, center(foot), center(top)) }
        return mesh
    }

    /**
     * The snakes, smooth: a tapering glossy tube ([Tube]) with raised bands in the second
     * colour, a round head, eyes and a forked tongue ([SmoothShape]). One mesh per colour (a smooth mesh has one
     * base colour), each in board coordinates: place them all at the origin. Built once.
     */
    fun snakeMeshes(): List<VoxelMesh> = snakes ?: buildSnakes().also { snakes = it }

    private var snakes: List<VoxelMesh>? = null

    private fun buildSnakes(): List<VoxelMesh> {
        val byColor = LinkedHashMap<List<Float>, VoxelMesh>()
        fun add(m: VoxelMesh) {
            val key = m.rampBase!!.toList()
            val into = byColor[key]
            if (into == null) byColor[key] = m else into.append(m)
        }
        UlarTanggaGame.SNAKES.keys.sorted().forEachIndexed { i, head ->
            val curve = SnakeCurve(center(head), center(UlarTanggaGame.SNAKES.getValue(head)))
            smoothSnake(curve, SNAKE_COLORS[i % SNAKE_COLORS.size]).forEach(::add)
        }
        return byColor.values.toList()
    }

    /** A snake's spine: points from head (0) to tail with radius and centre height. */
    private class Spine(val x: FloatArray, val z: FloatArray, val y: FloatArray, val r: FloatArray, val t: FloatArray)

    private fun spine(curve: SnakeCurve): Spine {
        val n = max(12, (curve.length / 0.15f).roundToInt())
        val x = FloatArray(n + 1); val z = FloatArray(n + 1); val y = FloatArray(n + 1)
        val r = FloatArray(n + 1); val t = FloatArray(n + 1)
        for (i in 0..n) {
            t[i] = i.toFloat() / n
            val c = curve.at(t[i])
            x[i] = c[0]; z[i] = c[1]
            r[i] = 0.27f - 0.19f * t[i]
            // Resting on the board, a little sunk so it reads as heavy.
            y[i] = TOP + r[i] * 0.8f
        }
        return Spine(x, z, y, r, t)
    }

    private fun smoothSnake(curve: SnakeCurve, colors: Pair<FloatArray, FloatArray>): List<VoxelMesh> {
        val (bodyColor, bandColor) = colors
        val s = spine(curve)
        val last = s.x.size - 1

        // Head frame: forward away from the body, side across it.
        val h = curve.at(0f)
        val back = curve.at(0.06f)
        var fx = h[0] - back[0]
        var fz = h[1] - back[1]
        val fl = sqrt(fx * fx + fz * fz).coerceAtLeast(1e-4f)
        fx /= fl; fz /= fl
        val sx = -fz
        val sz = fx
        val hx = h[0] + fx * 0.15f
        val hz = h[1] + fz * 0.15f
        val headY = TOP + 0.22f
        fun head(px: Float, py: Float, pz: Float): Float {
            val lx = px - hx; val lz = pz - hz
            // Into the head's own frame: f along its nose, s across.
            val f = lx * fx + lz * fz
            val c = lx * sx + lz * sz
            return Sdf.ellipsoid(f, py - headY, c, 0.5f, 0.3f, 0.42f)
        }

        val headLo = floatArrayOf(hx - 0.6f, TOP - 0.1f, hz - 0.6f)
        val headHi = floatArrayOf(hx + 0.6f, TOP + 0.55f, hz + 0.6f)
        val headMesh = SmoothShape(headLo, headHi, 0.06f, distance = ::head, base = bodyColor).mesh()
        val body = Tube.mesh(s.x, s.y, s.z, s.r, bodyColor).apply { append(headMesh) }

        // Bands: every other 0.7 of length in the second colour, a little proud of the body in
        // the middle and flush at both ends, so they sink softly into it. The neck stays plain.
        val band = VoxelMesh().apply { rampBase = bandColor.copyOf() }
        var i = 0
        while (i < last) {
            val start = i
            val stripe = ((s.t[i] * curve.length) / 0.7f).toInt() % 2 == 1
            while (i < last && (((s.t[i] * curve.length) / 0.7f).toInt() % 2 == 1) == stripe) i++
            if (!stripe || s.t[start] <= 0.08f || i - start < 2) continue
            val idx = (start..i).toList()
            val r = FloatArray(idx.size) { k ->
                val edge = minOf(k, idx.size - 1 - k)
                s.r[idx[k]] * if (edge == 0) 0.98f else 1.08f
            }
            band.append(Tube.mesh(
                FloatArray(idx.size) { s.x[idx[it]] }, FloatArray(idx.size) { s.y[idx[it]] },
                FloatArray(idx.size) { s.z[idx[it]] }, r, bandColor,
            ))
        }

        // Eyes on top of the head, pupils looking forward, a forked tongue in front.
        val eyes = ArrayList<FloatArray>()
        for (side in listOf(-1f, 1f)) eyes += floatArrayOf(hx + fx * 0.16f + sx * side * 0.22f, headY + 0.22f, hz + fz * 0.16f + sz * side * 0.22f)
        fun near(p: FloatArray, r: Float) = Pair(floatArrayOf(p[0] - r, p[1] - r, p[2] - r), floatArrayOf(p[0] + r, p[1] + r, p[2] + r))
        val white = eyes.map { e ->
            val (a, b) = near(e, 0.13f)
            SmoothShape(a, b, 0.04f, distance = { x, y, z -> Sdf.sphere(x - e[0], y, z - e[2], e[1], 0.11f) }, base = WHITE).mesh()
        }
        val pupils = eyes.map { e ->
            val p = floatArrayOf(e[0] + fx * 0.06f, e[1] + 0.05f, e[2] + fz * 0.06f)
            val (a, b) = near(p, 0.07f)
            SmoothShape(a, b, 0.03f, distance = { x, y, z -> Sdf.sphere(x - p[0], y, z - p[2], p[1], 0.055f) }, base = BLACK).mesh()
        }
        val tongueRoot = floatArrayOf(hx + fx * 0.48f, TOP + 0.06f, hz + fz * 0.48f)
        val tongueFork = floatArrayOf(hx + fx * 0.72f, TOP + 0.05f, hz + fz * 0.72f)
        val tips = listOf(-1f, 1f).map { side -> floatArrayOf(tongueFork[0] + fx * 0.12f + sx * side * 0.08f, TOP + 0.05f, tongueFork[2] + fz * 0.12f + sz * side * 0.08f) }
        fun stick(a: FloatArray, b: FloatArray, r: Float) =
            Tube.mesh(floatArrayOf(a[0], b[0]), floatArrayOf(a[1], b[1]), floatArrayOf(a[2], b[2]), floatArrayOf(r, r), TONGUE)
        val tongue = stick(tongueRoot, tongueFork, 0.035f).apply {
            tips.forEach { append(stick(tongueFork, it, 0.03f)) }
        }

        return listOf(body, band) + white + pupils + tongue
    }

    /** [n] in 3×5 voxel-pixel digits, its top-left corner at ([x], [z]). */
    private fun number(mesh: VoxelMesh, n: Int, x: Float, z: Float) {
        val y = TOP + DIGIT_RISE
        val px = DIGIT_PIXEL
        n.toString().forEachIndexed { i, ch ->
            val rows = DIGITS[ch - '0']
            val x0 = x + i * 4 * px
            rows.forEachIndexed { r, bits ->
                for (b in 0 until 3) {
                    if (bits and (4 shr b) == 0) continue
                    val a = x0 + b * px
                    val c = z + r * px
                    mesh.quad(arrayOf(VoxelMesh.p(a, y, c), VoxelMesh.p(a, y, c + px), VoxelMesh.p(a + px, y, c + px), VoxelMesh.p(a + px, y, c)), INK)
                }
            }
        }
    }

    private fun ladder(mesh: VoxelMesh, from: FloatArray, to: FloatArray) {
        val dx = to[0] - from[0]
        val dz = to[1] - from[1]
        val len = sqrt(dx * dx + dz * dz)
        val ux = dx / len
        val uz = dz / len
        val nx = -uz
        val nz = ux
        val w = 0.44f
        fun cube(x: Float, z: Float, s: Float, h: Float, rgb: FloatArray) =
            mesh.box(floatArrayOf(x - s / 2, TOP, z - s / 2), floatArrayOf(x + s / 2, TOP + h, z + s / 2), rgb)
        val start = -0.4f
        val end = len + 0.4f
        var s = start
        while (s <= end) {
            val x = from[0] + ux * s
            val z = from[1] + uz * s
            cube(x + nx * w, z + nz * w, 0.2f, 0.26f, RAIL)
            cube(x - nx * w, z - nz * w, 0.2f, 0.26f, RAIL)
            s += 0.16f
        }
        var r = start + 0.3f
        while (r <= end - 0.2f) {
            var k = -w + 0.12f
            while (k <= w - 0.12f) {
                cube(from[0] + ux * r + nx * k, from[1] + uz * r + nz * k, 0.16f, 0.18f, RUNG)
                k += 0.12f
            }
            r += 0.6f
        }
    }

    /** A snake's body line: a straight run from head to tail with a sine wiggle that is still at both ends. */
    private class SnakeCurve(private val head: FloatArray, private val tail: FloatArray) {
        private val dx = tail[0] - head[0]
        private val dz = tail[1] - head[1]
        private val straight = sqrt(dx * dx + dz * dz)
        private val nx = -dz / straight
        private val nz = dx / straight
        private val waves = max(1, (straight / 4.5f).roundToInt())

        /** Rough arc length, enough for spacing cubes and waypoints. */
        val length = straight * 1.15f

        /** x, z at [t] (0 = head, 1 = tail). */
        fun at(t: Float): FloatArray {
            val wiggle = 0.75f * sin(t * waves * 2 * PI.toFloat()) * sin(t * PI.toFloat())
            return floatArrayOf(head[0] + dx * t + nx * wiggle, head[1] + dz * t + nz * wiggle)
        }
    }

    /** 3×5 digits, one row per entry from the top, bit 4 = left pixel. */
    private val DIGITS = arrayOf(
        intArrayOf(7, 5, 5, 5, 7),
        intArrayOf(2, 6, 2, 2, 7),
        intArrayOf(7, 1, 7, 4, 7),
        intArrayOf(7, 1, 3, 1, 7),
        intArrayOf(5, 5, 7, 1, 1),
        intArrayOf(7, 4, 7, 1, 7),
        intArrayOf(7, 4, 7, 5, 7),
        intArrayOf(7, 1, 1, 2, 2),
        intArrayOf(7, 5, 7, 5, 7),
        intArrayOf(7, 5, 7, 1, 7),
    )
}
