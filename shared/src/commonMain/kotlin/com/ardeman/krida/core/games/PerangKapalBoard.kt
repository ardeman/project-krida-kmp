package com.ardeman.krida.core.games

import com.ardeman.krida.core.voxel.Sdf
import com.ardeman.krida.core.voxel.SmoothShape
import com.ardeman.krida.core.voxel.VoxelMesh
import kotlin.math.floor

/**
 * Perang kapal grids in world units (y up, camera on +z). One 10×10 ocean; in battle the
 * radar is the board you fire at and your ocean shrinks ([MINI_SCALE]). The small ocean sits
 * under the radar when the phone is upright, and to its left in landscape. Pure geometry so
 * Android and iOS match.
 *
 * Cell 0 is bottom-left (nearest the camera, column A / row 1). Rows run toward −z.
 */
object PerangKapalBoard {
    const val CELL = 1.1f
    private const val HALF = PerangKapalGame.SIZE * CELL / 2
    private const val GAP = 0.06f
    private const val RIM = 0.45f
    private const val EDGE = HALF + RIM
    private const val SHIP_MARGIN = 0.12f
    private const val FRAME = 0.4f

    const val TOP = 0.45f
    /** Height of a ship above [TOP]; a peg on a ship is lifted by this to stand on its deck. */
    const val SHIP_H = 0.5f
    private const val PEG_H = 0.35f

    val cameraEye = floatArrayOf(0f, 22f, 16f)
    val cameraTarget = floatArrayOf(0f, 0f, 0f)
    const val CAMERA_VERTICAL_FOV_DEGREES = 40f

    /** Centre of the radar grid relative to the ocean (battle layout). */
    const val RADAR_OFFSET_X = PerangKapalGame.SIZE * CELL + 1.6f

    /**
     * In battle the radar is the board to play on; your own ocean is only looked at, so the
     * ocean and everything on it is drawn at this scale (around the world origin) and then
     * moved by [miniOffset]. Upright, it sits under the radar (toward the camera). Landscape,
     * it sits left of the radar with its near edge in line with the radar's, where it may
     * tuck under the player tiles.
     */
    const val MINI_SCALE = 0.32f
    private const val MINI_GAP = 0.6f

    /** Where the scaled ocean moves in battle. [below] puts your fleet under the radar. */
    fun miniOffset(below: Boolean): FloatArray = if (below) {
        floatArrayOf(RADAR_OFFSET_X, 0f, EDGE + MINI_GAP + EDGE * MINI_SCALE)
    } else {
        floatArrayOf(RADAR_OFFSET_X - EDGE - MINI_GAP - EDGE * MINI_SCALE, 0f, EDGE * (1 - MINI_SCALE))
    }

    private val WOOD = floatArrayOf(0.64f, 0.42f, 0.24f)
    private val CREAM = floatArrayOf(0.99f, 0.95f, 0.85f)
    private val SEA = floatArrayOf(0.22f, 0.45f, 0.62f)
    private val SEA_DARK = floatArrayOf(0.14f, 0.32f, 0.48f)
    private val HULL = floatArrayOf(0.43f, 0.47f, 0.52f)
    private val DECK = floatArrayOf(0.63f, 0.66f, 0.69f)
    private val DECK_DARK = floatArrayOf(0.34f, 0.37f, 0.41f)
    private val STRUCT = floatArrayOf(0.76f, 0.78f, 0.8f)
    private val DARK = floatArrayOf(0.2f, 0.22f, 0.26f)
    private val SUB = floatArrayOf(0.25f, 0.3f, 0.36f)
    private val HIT = floatArrayOf(0.84f, 0.27f, 0.24f)
    private val MISS = floatArrayOf(0.92f, 0.90f, 0.86f)
    private val GOLD = floatArrayOf(0.95f, 0.72f, 0.29f)

    /** World centre of cell [index] on a grid whose origin is at [originX], 0, 0. */
    fun cellCenter(index: Int, originX: Float = 0f): FloatArray {
        val col = index % PerangKapalGame.SIZE
        val row = index / PerangKapalGame.SIZE
        val x = originX - HALF + col * CELL + CELL / 2
        val z = HALF - row * CELL - CELL / 2
        return floatArrayOf(x, TOP, z)
    }

    /**
     * The cell of a grid whose origin is at [originX], 0, 0 under world point ([x], [TOP], [z]),
     * or null off the grid. A quarter cell of slack past the edge still picks the edge cell, so
     * a tap just outside the frame counts. Hosts cast the tap's ray onto y = [TOP] and call this.
     */
    fun cellAt(x: Float, z: Float, originX: Float): Int? {
        val n = PerangKapalGame.SIZE
        val u = (x - originX + HALF) / CELL
        val v = (HALF - z) / CELL
        if (u < -PICK_SLACK || v < -PICK_SLACK || u > n + PICK_SLACK || v > n + PICK_SLACK) return null
        val col = floor(u).toInt().coerceIn(0, n - 1)
        val row = floor(v).toInt().coerceIn(0, n - 1)
        return row * n + col
    }

    private const val PICK_SLACK = 0.25f

    fun bounds(originX: Float = 0f): List<FloatArray> {
        val e = HALF + RIM
        return listOf(0f, TOP + SHIP_H).flatMap { y ->
            listOf(
                floatArrayOf(originX - e, y, -e),
                floatArrayOf(originX + e, y, -e),
                floatArrayOf(originX - e, y, e),
                floatArrayOf(originX + e, y, e),
            )
        }
    }

    /** Board frame + 10×10 sea tiles. */
    fun gridMesh(originX: Float = 0f): VoxelMesh {
        val mesh = VoxelMesh()
        val e = HALF + RIM
        mesh.box(
            floatArrayOf(originX - e, 0f, -e),
            floatArrayOf(originX + e, FRAME, e),
            WOOD,
        )
        for (row in 0 until PerangKapalGame.SIZE) for (col in 0 until PerangKapalGame.SIZE) {
            val c = cellCenter(row * PerangKapalGame.SIZE + col, originX)
            val half = CELL / 2 - GAP
            val rgb = if ((row + col) % 2 == 0) SEA else SEA_DARK
            mesh.box(
                floatArrayOf(c[0] - half, FRAME, c[2] - half),
                floatArrayOf(c[0] + half, TOP, c[2] + half),
                rgb,
            )
        }
        return mesh
    }

    /** Length of ship [kind] along its cells, a little short of the cells it covers. */
    fun shipLength(kind: Int): Float = PerangKapalGame.FLEET[kind] * CELL - 2 * SHIP_MARGIN

    /**
     * The boxes ship [kind] is built from, nine floats each: u0, u1 (along the ship, 0 at the
     * bow), v0, v1 (across, 0 on the centre line), y0, y1 (above the sea), then r, g, b.
     * Lowest tops first, so a top-down drawing (the placement tray) can paint them in order.
     */
    fun shipParts(kind: Int): FloatArray {
        val parts = ArrayList<FloatArray>()
        fun add(u0: Float, u1: Float, v0: Float, v1: Float, y0: Float, y1: Float, rgb: FloatArray) {
            parts.add(floatArrayOf(u0, u1, v0, v1, y0, y1, rgb[0], rgb[1], rgb[2]))
        }
        fun sym(u0: Float, u1: Float, half: Float, y0: Float, y1: Float, rgb: FloatArray) = add(u0, u1, -half, half, y0, y1, rgb)
        val l = shipLength(kind)
        fun hull(half: Float, h: Float, rgb: FloatArray) {
            sym(0f, 0.18f, half * 0.4f, 0f, h * 0.8f, rgb)
            sym(0.18f, 0.42f, half * 0.72f, 0f, h, rgb)
            sym(0.42f, l - 0.22f, half, 0f, h, rgb)
            sym(l - 0.22f, l, half * 0.75f, 0f, h, rgb)
        }
        when (kind) {
            0 -> { // Kapal induk: a flight deck with a centre line and an island on one side.
                hull(0.36f, 0.22f, HULL)
                sym(0.25f, l - 0.05f, 0.42f, 0.22f, 0.3f, DECK_DARK)
                for (i in 0 until 5) sym(0.6f + i * 0.9f, 1.05f + i * 0.9f, 0.03f, 0.3f, 0.315f, MISS)
                add(3f, 3.9f, 0.2f, 0.42f, 0.3f, 0.5f, STRUCT)
                add(3.25f, 3.55f, 0.26f, 0.36f, 0.5f, 0.62f, DARK)
            }
            1 -> { // Kapal perang: gun turrets fore and aft of a stepped bridge.
                hull(0.36f, 0.24f, HULL)
                sym(0.42f, l - 0.22f, 0.3f, 0.24f, 0.28f, DECK)
                sym(0.4f, 0.8f, 0.05f, 0.31f, 0.37f, DARK)
                sym(0.8f, 1.25f, 0.2f, 0.28f, 0.4f, STRUCT)
                sym(1.5f, 2.7f, 0.24f, 0.28f, 0.44f, STRUCT)
                sym(1.75f, 2.3f, 0.16f, 0.44f, 0.5f, DECK)
                sym(2.4f, 2.65f, 0.1f, 0.44f, 0.56f, DARK)
                sym(2.95f, 3.4f, 0.2f, 0.28f, 0.4f, STRUCT)
                sym(3.4f, 3.8f, 0.05f, 0.31f, 0.37f, DARK)
            }
            2 -> { // Kapal penjelajah: one gun, a bridge and a funnel.
                hull(0.32f, 0.22f, HULL)
                sym(0.42f, l - 0.22f, 0.26f, 0.22f, 0.26f, DECK)
                sym(0.3f, 0.6f, 0.045f, 0.29f, 0.34f, DARK)
                sym(0.6f, 0.95f, 0.17f, 0.26f, 0.36f, STRUCT)
                sym(1.1f, 1.8f, 0.2f, 0.26f, 0.44f, STRUCT)
                sym(1.25f, 1.6f, 0.13f, 0.44f, 0.5f, DECK)
                sym(1.95f, 2.2f, 0.09f, 0.26f, 0.5f, DARK)
                sym(2.4f, 2.7f, 0.14f, 0.26f, 0.34f, STRUCT)
            }
            3 -> { // Kapal selam: a low dark hull with a conning tower.
                sym(0f, 0.25f, 0.08f, 0f, 0.14f, SUB)
                sym(0.25f, 0.55f, 0.17f, 0f, 0.2f, SUB)
                sym(0.55f, l - 0.6f, 0.24f, 0f, 0.2f, SUB)
                sym(l - 0.6f, l - 0.25f, 0.17f, 0f, 0.2f, SUB)
                sym(l - 0.25f, l, 0.08f, 0f, 0.14f, SUB)
                sym(0.55f, l - 0.6f, 0.14f, 0.2f, 0.25f, DARK)
                sym(1.2f, 1.85f, 0.11f, 0.25f, 0.46f, SUB)
                sym(1.4f, 1.48f, 0.03f, 0.46f, 0.6f, DECK)
            }
            else -> { // Kapal perusak: small, one gun.
                hull(0.28f, 0.2f, HULL)
                sym(0.42f, l - 0.22f, 0.22f, 0.2f, 0.24f, DECK)
                sym(0.25f, 0.5f, 0.04f, 0.26f, 0.3f, DARK)
                sym(0.5f, 0.75f, 0.13f, 0.24f, 0.32f, STRUCT)
                sym(0.85f, 1.3f, 0.17f, 0.24f, 0.42f, STRUCT)
                sym(1.4f, 1.58f, 0.08f, 0.24f, 0.44f, DARK)
            }
        }
        return parts.sortedBy { it[5] }.flatMap { it.asList() }.toFloatArray()
    }

    /**
     * Smooth ship [kind] with its bow on ocean cell 0, running across (toward +x) or up the
     * grid (toward −z). Platforms move it to the ship's first cell. Built from [shipParts]:
     * the hull boxes melt into one rounded hull, the rest are rounded blocks, and each part's
     * colour becomes a shade ([SmoothShape] tone) of one base colour per ship. Paper-thin
     * parts (deck lines) are paint only.
     */
    fun shipMesh(kind: Int, horizontal: Boolean): VoxelMesh =
        shipMesh(kind, horizontal, "kapal_ship_classic")

    fun shipMesh(kind: Int, horizontal: Boolean, shipsId: String): VoxelMesh {
        val c = cellCenter(0)
        val start = -CELL / 2 + SHIP_MARGIN
        val p = shipParts(kind)
        val n = p.size / 9
        val base = com.ardeman.krida.core.progress.Cosmetics.kapalShipBase(shipsId, submarine = kind == 3)
        val baseLum = lum(base[0], base[1], base[2])
        // Per part: box (u0, u1, v0, v1, y0, y1), rounding, and the tone of its colour.
        val box = FloatArray(n * 6)
        val round = FloatArray(n)
        val tone = FloatArray(n)
        val hull = BooleanArray(n)
        val paint = BooleanArray(n)
        for (k in 0 until n) {
            val i = k * 9
            for (j in 0 until 6) box[k * 6 + j] = p[i + j]
            hull[k] = p[i + 4] == 0f
            // Hulls reach just under the sea top so their rounded keel stays out of sight.
            if (hull[k]) box[k * 6 + 4] = -0.04f
            paint[k] = p[i + 5] - p[i + 4] < 0.03f
            val half = minOf(p[i + 1] - p[i], p[i + 3] - p[i + 2], p[i + 5] - p[i + 4]) / 2
            round[k] = minOf(SHIP_ROUND, half * 0.8f)
            tone[k] = (lum(p[i + 6], p[i + 7], p[i + 8]) / baseLum).coerceAtMost(1f)
        }
        fun partDistance(k: Int, u: Float, v: Float, y: Float): Float {
            val b = k * 6
            return Sdf.roundedBox(u, y, v, box[b], box[b + 4], box[b + 2], box[b + 1], box[b + 5], box[b + 3], round[k])
        }
        fun toLocal(x: Float, z: Float): FloatArray = if (horizontal) {
            floatArrayOf(x - c[0] - start, z - c[2])
        } else {
            floatArrayOf(c[2] - z - start, x - c[0])
        }
        val outline = hullOutline(p)
        val distance = { x: Float, y: Float, z: Float ->
            val l = toLocal(x, z)
            var restD = Float.MAX_VALUE
            for (k in 0 until n) {
                if (paint[k] || hull[k]) continue
                val d = partDistance(k, l[0], l[1], y - TOP)
                restD = if (restD == Float.MAX_VALUE) d else Sdf.smoothUnion(restD, d, PART_BLEND)
            }
            val hullD = hullDistance(outline, shipLength(kind), l[0], l[1], y - TOP)
            if (restD == Float.MAX_VALUE) hullD else Sdf.smoothUnion(hullD, restD, PART_BLEND)
        }
        // A surface point takes the colour of the part it lies on; paint wins where it is.
        val shade = { x: Float, y: Float, z: Float ->
            val l = toLocal(x, z)
            var best = 0
            var bestD = Float.MAX_VALUE
            for (k in 0 until n) {
                val d = partDistance(k, l[0], l[1], y - TOP) - if (paint[k]) PAINT_REACH else 0f
                if (d < bestD) { bestD = d; best = k }
            }
            tone[best]
        }
        val l = shipLength(kind)
        val lo = start - 0.1f
        val hi = start + l + 0.1f
        val min = if (horizontal) floatArrayOf(c[0] + lo, TOP - 0.1f, c[2] - CELL / 2) else floatArrayOf(c[0] - CELL / 2, TOP - 0.1f, c[2] - hi)
        val max = if (horizontal) floatArrayOf(c[0] + hi, TOP + 0.75f, c[2] + CELL / 2) else floatArrayOf(c[0] + CELL / 2, TOP + 0.75f, c[2] - lo)
        return SmoothShape(min, max, SHIP_CELL, distance, base, shade, shine = SHIP_SHINE).mesh()
    }

    /**
     * The hull's half-width and height along the ship, as (u, half, height) points: the
     * stepped hull boxes of [shipParts] turned into a taper. The bow and stern boxes give the tips,
     * long boxes a point near each end, so the full width holds between them.
     */
    private fun hullOutline(p: FloatArray): FloatArray {
        val out = ArrayList<Float>()
        fun point(u: Float, half: Float, h: Float) { out += u; out += half; out += h }
        val hulls = (p.indices step 9).filter { p[it + 4] == 0f }.sortedBy { p[it] }
        for ((j, i) in hulls.withIndex()) {
            val u0 = p[i]; val u1 = p[i + 1]; val half = p[i + 3]; val h = p[i + 5]
            when {
                j == 0 -> point(u0, half, h)
                j == hulls.lastIndex -> point(u1, half, h)
                u1 - u0 > 0.5f -> { point(u0 + 0.12f, half, h); point(u1 - 0.12f, half, h) }
                else -> point((u0 + u1) / 2, half, h)
            }
        }
        return out.toFloatArray()
    }

    /** Distance to the rounded, tapered hull of [outline] (see [hullOutline]), [l] long. */
    private fun hullDistance(outline: FloatArray, l: Float, u: Float, v: Float, y: Float): Float {
        val at = hullAt(outline, u.coerceIn(0f, l))
        val half = at[0]
        val h = at[1]
        // The side leans with the taper; divide by its slope to keep a true-ish distance.
        val slope = at[2]
        val r = SHIP_ROUND
        val qv = (kotlin.math.abs(v) - half) / kotlin.math.sqrt(1 + slope * slope) + r
        val qy = kotlin.math.abs(y - (h - 0.04f) / 2) - (h + 0.04f) / 2 + r
        val qu = kotlin.math.abs(u - l / 2) - l / 2 + r
        val outside = kotlin.math.sqrt(maxOf(qv, 0f).let { it * it } + maxOf(qy, 0f).let { it * it } + maxOf(qu, 0f).let { it * it })
        return outside + minOf(maxOf(qv, maxOf(qy, qu)), 0f) - r
    }

    /**
     * Top view of ship [kind]'s hull for flat pictures (tray, fleet lists): a closed outline of
     * (u, v) pairs, u along the ship from the bow, v across, matching the smooth [shipMesh].
     */
    fun shipOutline(kind: Int): FloatArray {
        val outline = hullOutline(shipParts(kind))
        val l = shipLength(kind)
        val r = SHIP_ROUND
        val us = ArrayList<Float>()
        for (i in 0..8) us += r * i / 8
        var u = r + 0.05f
        while (u < l - r) { us += u; u += 0.05f }
        for (i in 8 downTo 0) us += l - r * i / 8
        fun half(u: Float): Float {
            val d = minOf(u, l - u)
            val inset = if (d < r) r - kotlin.math.sqrt((r * r - (r - d) * (r - d)).coerceAtLeast(0f)) else 0f
            return hullAt(outline, u)[0] - inset
        }
        val out = FloatArray(us.size * 4)
        for ((i, x) in us.withIndex()) {
            val h = half(x)
            out[i * 2] = x; out[i * 2 + 1] = -h
            val j = us.size * 2 - 1 - i
            out[j * 2] = x; out[j * 2 + 1] = h
        }
        return out
    }

    /** Colour of ship [kind]'s hull, for [shipOutline]. */
    fun shipHullColor(kind: Int): FloatArray = shipHullColor(kind, "kapal_ship_classic")

    fun shipHullColor(kind: Int, shipsId: String): FloatArray {
        val p = shipParts(kind)
        val i = (p.indices step 9).first { p[it + 4] == 0f }
        return com.ardeman.krida.core.progress.Cosmetics.kapalHullTint(
            floatArrayOf(p[i + 6], p[i + 7], p[i + 8]),
            shipsId,
        )
    }

    /**
     * The rest of ship [kind] seen from above, as rounded boxes of eight floats: u0, u1, v0, v1
     * (as in [shipParts]), corner radius, then r, g, b. Lowest tops first; the hull is
     * [shipOutline].
     */
    fun shipTopParts(kind: Int): FloatArray {
        val p = shipParts(kind)
        val out = ArrayList<Float>()
        for (i in p.indices step 9) {
            if (p[i + 4] == 0f) continue
            val thin = p[i + 5] - p[i + 4] < 0.03f
            val half = minOf(p[i + 1] - p[i], p[i + 3] - p[i + 2]) / 2
            val corner = if (thin) half * 0.5f else minOf(SHIP_ROUND, half * 0.8f)
            out += p[i]; out += p[i + 1]; out += p[i + 2]; out += p[i + 3]; out += corner
            out += p[i + 6]; out += p[i + 7]; out += p[i + 8]
        }
        return out.toFloatArray()
    }

    /** The hull's (half-width, height) at [u] along [outline] (see [hullOutline]). */
    private fun hullAt(outline: FloatArray, u: Float): FloatArray {
        var j = 0
        while (j + 3 < outline.size - 3 && outline[j + 3] < u) j += 3
        val span = (outline[j + 3] - outline[j]).coerceAtLeast(1e-4f)
        val t = ((u - outline[j]) / span).coerceIn(0f, 1f)
        val s = t * t * (3 - 2 * t)
        return floatArrayOf(
            outline[j + 1] + (outline[j + 4] - outline[j + 1]) * s,
            outline[j + 2] + (outline[j + 5] - outline[j + 2]) * s,
            (outline[j + 4] - outline[j + 1]) * 6 * t * (1 - t) / span,
        )
    }

    private fun lum(r: Float, g: Float, b: Float) = 0.3f * r + 0.59f * g + 0.11f * b

    private const val SHIP_CELL = 0.05f
    private const val SHIP_ROUND = 0.06f
    /** Painted steel: a softer highlight than the glossy toy pieces. */
    private const val SHIP_SHINE = 0.45f
    private const val PART_BLEND = 0.03f
    private const val PAINT_REACH = 0.02f
    /** The submarine's base: its hull colour, lifted so the lighter parts are shades of it. */
    private val SUB_BASE = floatArrayOf(0.48f, 0.575f, 0.69f)

    /** Battle: the corners of the small ocean, which must stay on screen. */
    fun miniBounds(below: Boolean): List<FloatArray> {
        val o = miniOffset(below)
        return bounds(0f).map {
            floatArrayOf(it[0] * MINI_SCALE + o[0], it[1] * MINI_SCALE, it[2] * MINI_SCALE + o[2])
        }
    }

    /** Smooth round peg on [cell]: a red hit, or a lower, slimmer cream miss. */
    fun pegMesh(cell: Int, hit: Boolean, originX: Float = 0f): VoxelMesh {
        val c = cellCenter(cell, originX)
        val r = if (hit) 0.28f else 0.22f
        val h = if (hit) PEG_H else PEG_H * 0.6f
        return SmoothShape(
            floatArrayOf(c[0] - r - 0.05f, TOP - 0.12f, c[2] - r - 0.05f),
            floatArrayOf(c[0] + r + 0.05f, TOP + h + 0.05f, c[2] + r + 0.05f),
            PEG_CELL,
            { x, y, z -> Sdf.roundedCylinder(x - c[0], y, z - c[2], r, TOP - 0.06f, TOP + h, r * 0.45f) },
            if (hit) HIT else MISS,
            highlight = SmoothShape.TOP_HIGHLIGHT,
        ).mesh()
    }

    private const val PEG_CELL = 0.06f

    fun ringMesh(cell: Int, originX: Float = 0f): VoxelMesh {
        val mesh = VoxelMesh()
        val c = cellCenter(cell, originX)
        val half = CELL / 2 - GAP * 0.5f
        val t = 0.08f
        val y0 = TOP + 0.02f
        val y1 = y0 + 0.1f
        // Four sides of a square ring.
        mesh.box(floatArrayOf(c[0] - half, y0, c[2] - half), floatArrayOf(c[0] + half, y1, c[2] - half + t), GOLD)
        mesh.box(floatArrayOf(c[0] - half, y0, c[2] + half - t), floatArrayOf(c[0] + half, y1, c[2] + half), GOLD)
        mesh.box(floatArrayOf(c[0] - half, y0, c[2] - half), floatArrayOf(c[0] - half + t, y1, c[2] + half), GOLD)
        mesh.box(floatArrayOf(c[0] + half - t, y0, c[2] - half), floatArrayOf(c[0] + half, y1, c[2] + half), GOLD)
        return mesh
    }

    /** Cream label strip colour for platforms that draw A–J / 1–10 themselves. */
    fun cream(): FloatArray = CREAM.copyOf()
}
