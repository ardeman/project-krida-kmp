package com.ardeman.krida.core.voxel

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * A smooth piece: a signed-distance solid (negative inside) voxelised on a fine grid and
 * meshed with surface nets, the soft vinyl-toy look of the marketing shorts. Lighting is baked
 * into the vertex colours from the surface normal, matching the box faces of [VoxelMesh]
 * (top 1.0, x sides 0.78, z sides 0.88) plus a soft highlight, so platforms keep drawing unlit.
 *
 * The whole piece has one [base] sRGB colour; [tone] darkens parts of it (1 = base, e.g. 0.75
 * for a darker foot). Vertices carry (light, glint) in [VoxelMesh.rampArray] too.
 */
internal class SmoothShape(
    private val min: FloatArray,
    private val max: FloatArray,
    private val cell: Float,
    private val distance: (Float, Float, Float) -> Float,
    private val base: FloatArray,
    private val tone: (Float, Float, Float) -> Float = { _, _, _ -> 1f },
    highlight: FloatArray = FRONT_HIGHLIGHT,
    /** Strength of the highlight: 1 for glossy toy pieces, lower for matte wood. */
    private val shine: Float = 1f,
) {
    // Unit direction the highlight faces. Pieces that spin around y use [TOP_HIGHLIGHT].
    private val hx: Float; private val hy: Float; private val hz: Float
    init {
        val l = sqrt(highlight[0] * highlight[0] + highlight[1] * highlight[1] + highlight[2] * highlight[2])
        hx = highlight[0] / l; hy = highlight[1] / l; hz = highlight[2] / l
    }

    fun mesh(): VoxelMesh {
        // Pad by a cell so the surface never touches the grid edge and the mesh is closed.
        val ox = min[0] - cell; val oy = min[1] - cell; val oz = min[2] - cell
        val nx = ((max[0] - min[0]) / cell).toInt() + 3
        val ny = ((max[1] - min[1]) / cell).toInt() + 3
        val nz = ((max[2] - min[2]) / cell).toInt() + 3
        fun at(i: Int, j: Int, k: Int) = (i * ny + j) * nz + k
        val d = FloatArray(nx * ny * nz)
        for (i in 0 until nx) for (j in 0 until ny) for (k in 0 until nz) {
            d[at(i, j, k)] = distance(ox + i * cell, oy + j * cell, oz + k * cell)
        }

        // One vertex per cell the surface crosses, at the mean of its edge crossings.
        val mesh = VoxelMesh().apply { rampBase = base.copyOf() }
        val vertexOf = IntArray(nx * ny * nz) { -1 }
        val corner = FloatArray(8)
        for (i in 0 until nx - 1) for (j in 0 until ny - 1) for (k in 0 until nz - 1) {
            var inside = 0
            for (c in 0 until 8) {
                corner[c] = d[at(i + (c and 1), j + (c shr 1 and 1), k + (c shr 2 and 1))]
                if (corner[c] < 0f) inside++
            }
            if (inside == 0 || inside == 8) continue
            var sx = 0f; var sy = 0f; var sz = 0f; var n = 0
            for ((a, b) in EDGES) {
                val da = corner[a]; val db = corner[b]
                if ((da < 0f) == (db < 0f)) continue
                val t = da / (da - db)
                sx += (a and 1) + ((b and 1) - (a and 1)) * t
                sy += (a shr 1 and 1) + ((b shr 1 and 1) - (a shr 1 and 1)) * t
                sz += (a shr 2 and 1) + ((b shr 2 and 1) - (a shr 2 and 1)) * t
                n++
            }
            var x = ox + (i + sx / n) * cell
            var y = oy + (j + sy / n) * cell
            var z = oz + (k + sz / n) * cell
            // The mean of crossings sits a little off curved surfaces, which shows as faint
            // terraces in the baked shading. Pull the vertex onto the surface along the gradient.
            repeat(2) {
                val e = cell * 0.25f
                val gx = distance(x + e, y, z) - distance(x - e, y, z)
                val gy = distance(x, y + e, z) - distance(x, y - e, z)
                val gz = distance(x, y, z + e) - distance(x, y, z - e)
                val g2 = gx * gx + gy * gy + gz * gz
                if (g2 > 1e-12f) {
                    val step = distance(x, y, z) * 2 * e / g2
                    x = (x - gx * step).coerceIn(ox + i * cell, ox + (i + 1) * cell)
                    y = (y - gy * step).coerceIn(oy + j * cell, oy + (j + 1) * cell)
                    z = (z - gz * step).coerceIn(oz + k * cell, oz + (k + 1) * cell)
                }
            }
            vertexOf[at(i, j, k)] = shade(mesh, x, y, z)
        }

        // One quad per grid edge the surface crosses, joining the four cells around it.
        fun quad(a: Int, b: Int, c: Int, e: Int, flip: Boolean) {
            if (a < 0 || b < 0 || c < 0 || e < 0) return
            if (flip) { mesh.triangle(a, e, c); mesh.triangle(a, c, b) }
            else { mesh.triangle(a, b, c); mesh.triangle(a, c, e) }
        }
        for (i in 0 until nx) for (j in 0 until ny) for (k in 0 until nz) {
            val inHere = d[at(i, j, k)] < 0f
            if (i + 1 < nx && j > 0 && k > 0 && inHere != (d[at(i + 1, j, k)] < 0f)) {
                quad(vertexOf[at(i, j - 1, k - 1)], vertexOf[at(i, j, k - 1)], vertexOf[at(i, j, k)], vertexOf[at(i, j - 1, k)], !inHere)
            }
            if (j + 1 < ny && i > 0 && k > 0 && inHere != (d[at(i, j + 1, k)] < 0f)) {
                quad(vertexOf[at(i - 1, j, k - 1)], vertexOf[at(i - 1, j, k)], vertexOf[at(i, j, k)], vertexOf[at(i, j, k - 1)], !inHere)
            }
            if (k + 1 < nz && i > 0 && j > 0 && inHere != (d[at(i, j, k + 1)] < 0f)) {
                quad(vertexOf[at(i - 1, j - 1, k)], vertexOf[at(i, j - 1, k)], vertexOf[at(i, j, k)], vertexOf[at(i - 1, j, k)], !inHere)
            }
        }
        return mesh
    }

    /** Adds the vertex lit by the surface normal (the distance gradient). */
    private fun shade(mesh: VoxelMesh, x: Float, y: Float, z: Float): Int {
        val e = cell * 0.5f
        var gx = distance(x + e, y, z) - distance(x - e, y, z)
        var gy = distance(x, y + e, z) - distance(x, y - e, z)
        var gz = distance(x, y, z + e) - distance(x, y, z - e)
        val len = sqrt(gx * gx + gy * gy + gz * gz).takeIf { it > 1e-6f } ?: 1f
        gx /= len; gy /= len; gz /= len
        return bakedVertex(mesh, x, y, z, gx, gy, gz, tone(x, y, z), hx, hy, hz, shine)
    }

    companion object {
        /**
         * Adds a smooth-mesh vertex at (x, y, z) lit from its unit normal (nx, ny, nz): the box
         * face weights blended by how much the normal faces each axis, times [tone], plus a
         * highlight toward unit (hx, hy, hz) scaled by [shine]. Shared with [Tube].
         */
        internal fun bakedVertex(
            mesh: VoxelMesh, x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float,
            tone: Float, hx: Float, hy: Float, hz: Float, shine: Float,
        ): Int {
            val lit = nx * nx * VoxelMesh.DEFAULT_SHADE[1] +
                ny * ny * (if (ny > 0f) VoxelMesh.DEFAULT_SHADE[0] else BELOW) +
                nz * nz * VoxelMesh.DEFAULT_SHADE[2]
            val light = (lit * tone).coerceIn(0f, VoxelMesh.RAMP_MAX_LIGHT)
            val glint = max(0f, nx * hx + ny * hy + nz * hz).pow(SHININESS) * VoxelMesh.RAMP_MAX_GLINT * shine
            return mesh.rampVertex(x, y, z, light, glint)
        }

        /** Cube edges as corner pairs; corner bits are x, y, z. */
        private val EDGES = arrayOf(
            0 to 1, 2 to 3, 4 to 5, 6 to 7,
            0 to 2, 1 to 3, 4 to 6, 5 to 7,
            0 to 4, 1 to 5, 2 to 6, 3 to 7,
        )
        private const val BELOW = 0.6f
        private const val SHININESS = 14f

        /** Highlight toward the camera's upper left front, where the box pawn had its glint. */
        val FRONT_HIGHLIGHT = floatArrayOf(-0.45f, 0.8f, 0.55f)

        /** Highlight straight up: looks the same however the piece is turned around y. */
        val TOP_HIGHLIGHT = floatArrayOf(0f, 1f, 0f)
    }
}

/** Signed-distance building blocks (negative inside), y up. */
internal object Sdf {
    /** Ellipsoid centred on the origin with radii [rx], [ry], [rz]. Approximate distance. */
    fun ellipsoid(x: Float, y: Float, z: Float, rx: Float, ry: Float, rz: Float): Float {
        val k0 = sqrt((x / rx) * (x / rx) + (y / ry) * (y / ry) + (z / rz) * (z / rz))
        val k1 = sqrt((x / (rx * rx)) * (x / (rx * rx)) + (y / (ry * ry)) * (y / (ry * ry)) + (z / (rz * rz)) * (z / (rz * rz)))
        return if (k1 < 1e-9f) -min(rx, min(ry, rz)) else k0 * (k0 - 1f) / k1
    }

    fun sphere(x: Float, y: Float, z: Float, cy: Float, r: Float) = sqrt(x * x + (y - cy) * (y - cy) + z * z) - r

    /** Axis-aligned box from ([x0], [y0], [z0]) to ([x1], [y1], [z1]) with edges rounded by [round]. */
    fun roundedBox(x: Float, y: Float, z: Float, x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, round: Float): Float {
        val qx = abs(x - (x0 + x1) / 2) - ((x1 - x0) / 2 - round)
        val qy = abs(y - (y0 + y1) / 2) - ((y1 - y0) / 2 - round)
        val qz = abs(z - (z0 + z1) / 2) - ((z1 - z0) / 2 - round)
        val outside = sqrt(max(qx, 0f).pow(2) + max(qy, 0f).pow(2) + max(qz, 0f).pow(2))
        return outside + min(max(qx, max(qy, qz)), 0f) - round
    }

    /** Vertical cylinder from [y0] to [y1] with edges rounded by [round]. */
    fun roundedCylinder(x: Float, y: Float, z: Float, r: Float, y0: Float, y1: Float, round: Float): Float {
        val dr = sqrt(x * x + z * z) - (r - round)
        val half = (y1 - y0) / 2
        val dy = abs(y - (y0 + y1) / 2) - (half - round)
        val outside = sqrt(max(dr, 0f).pow(2) + max(dy, 0f).pow(2))
        return min(max(dr, dy), 0f) + outside - round
    }

    /** Vertical cone frustum: radius [r0] at [y0] to [r1] at [y1]. Approximate distance. */
    fun cone(x: Float, y: Float, z: Float, r0: Float, y0: Float, r1: Float, y1: Float): Float {
        val t = ((y - y0) / (y1 - y0)).coerceIn(0f, 1f)
        val slope = (r0 - r1) / (y1 - y0)
        val side = (sqrt(x * x + z * z) - (r0 + (r1 - r0) * t)) / sqrt(1f + slope * slope)
        val caps = max(y0 - y, y - y1)
        return max(side, caps)
    }

    /** Ring lying flat (axis y) with centre-line radius [major] and tube radius [minor]. */
    fun torus(x: Float, y: Float, z: Float, major: Float, minor: Float): Float {
        val q = sqrt(x * x + z * z) - major
        return sqrt(q * q + y * y) - minor
    }

    /** [a] with [b] carved out of it, the cut edge rounded by [k]. */
    fun smoothSubtract(a: Float, b: Float, k: Float): Float {
        val h = (0.5f - 0.5f * (a + b) / k).coerceIn(0f, 1f)
        return a + (-b - a) * h + k * h * (1f - h)
    }

    /** Union with a fillet of size [k] where the two meet. */
    fun smoothUnion(a: Float, b: Float, k: Float): Float {
        val h = (0.5f + 0.5f * (b - a) / k).coerceIn(0f, 1f)
        return b + (a - b) * h - k * h * (1f - h)
    }
}
