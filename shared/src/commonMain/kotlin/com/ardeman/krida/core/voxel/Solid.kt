package com.ardeman.krida.core.voxel

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Smooth solids built directly instead of through [SmoothShape]'s grid: far fewer triangles for
 * simple shapes with big flat faces (domino tiles) or round studs (pips), with the same baked
 * lighting, so they sit next to grid-built pieces without a seam in style.
 */
internal object Solid {
    /**
     * Box from [min] to [max] with every edge and corner rounded by [round], [segments] steps
     * per quarter round, in one [base] colour. Closed, counter-clockwise from outside.
     */
    fun roundedBox(
        min: FloatArray,
        max: FloatArray,
        round: Float,
        base: FloatArray,
        segments: Int = 4,
        highlight: FloatArray = SmoothShape.TOP_HIGHLIGHT,
        shine: Float = 1f,
    ): VoxelMesh {
        val h = unit(highlight)
        val mesh = VoxelMesh().apply { rampBase = base.copyOf() }
        val centre = FloatArray(3) { (min[it] + max[it]) / 2 }
        val half = FloatArray(3) { (max[it] - min[it]) / 2 }
        require((0 until 3).all { half[it] - round > -1e-4f }) { "rounding wider than the box" }
        val inner = FloatArray(3) { (half[it] - round).let { d -> if (d < 1e-4f) 0f else d } }
        // Cube-space coordinates along each axis: the flat middle plus a band of rounding steps
        // at each end, spaced so each step turns the normal by the same angle.
        val coords = Array(3) { axis ->
            val c = ArrayList<Float>()
            // The last step lands exactly on the face of the next axis, so edges weld.
            fun step(k: Int) = if (k == segments) round else round * tan(PI.toFloat() / 4 * k / segments)
            for (k in segments downTo 1) c += -inner[axis] - step(k)
            c += -inner[axis]
            if (inner[axis] > 0f) c += inner[axis]
            for (k in 1..segments) c += inner[axis] + step(k)
            c
        }
        val welded = HashMap<Long, Int>()
        fun vertex(p: FloatArray): Int {
            var nx = 0f; var ny = 0f; var nz = 0f
            val q = FloatArray(3) { p[it].coerceIn(-inner[it], inner[it]) }
            nx = p[0] - q[0]; ny = p[1] - q[1]; nz = p[2] - q[2]
            val l = sqrt(nx * nx + ny * ny + nz * nz)
            nx /= l; ny /= l; nz /= l
            val x = centre[0] + q[0] + nx * round
            val y = centre[1] + q[1] + ny * round
            val z = centre[2] + q[2] + nz * round
            val key = (x * 4096).toLong() * 1_000_003L * 1_000_003L + (y * 4096).toLong() * 1_000_003L + (z * 4096).toLong()
            return welded.getOrPut(key) {
                SmoothShape.bakedVertex(mesh, x, y, z, nx, ny, nz, 1f, h[0], h[1], h[2], shine)
            }
        }
        for (axis in 0 until 3) for (sign in listOf(-1f, 1f)) {
            val b = (axis + 1) % 3
            val c = (axis + 2) % 3
            val cb = coords[b]; val cc = coords[c]
            val grid = Array(cb.size) { i ->
                IntArray(cc.size) { j ->
                    val p = FloatArray(3)
                    p[axis] = sign * (inner[axis] + round); p[b] = cb[i]; p[c] = cc[j]
                    vertex(p)
                }
            }
            for (i in 0 until cb.size - 1) for (j in 0 until cc.size - 1) {
                // b × c points along +axis, so this order faces out on the + side.
                if (sign > 0) {
                    mesh.triangle(grid[i][j], grid[i + 1][j], grid[i + 1][j + 1])
                    mesh.triangle(grid[i][j], grid[i + 1][j + 1], grid[i][j + 1])
                } else {
                    mesh.triangle(grid[i][j], grid[i + 1][j + 1], grid[i + 1][j])
                    mesh.triangle(grid[i][j], grid[i][j + 1], grid[i + 1][j + 1])
                }
            }
        }
        return mesh
    }

    /**
     * A solid turned around the vertical line through ([cx], [cz]): [radius] and [y] give its
     * profile from the bottom pole (radius 0) to the top pole (radius 0). Closed.
     */
    fun lathe(
        cx: Float,
        cz: Float,
        radius: FloatArray,
        y: FloatArray,
        base: FloatArray,
        sides: Int = 12,
        highlight: FloatArray = SmoothShape.TOP_HIGHLIGHT,
        shine: Float = 1f,
    ): VoxelMesh {
        val n = radius.size
        require(n >= 3 && y.size == n && radius[0] == 0f && radius[n - 1] == 0f)
        val h = unit(highlight)
        val mesh = VoxelMesh().apply { rampBase = base.copyOf() }
        // Profile normal (outward in r, y) at each point, from its neighbours.
        fun normal(i: Int): FloatArray {
            val a = maxOf(i - 1, 0); val b = minOf(i + 1, n - 1)
            val dr = radius[b] - radius[a]; val dy = y[b] - y[a]
            val l = sqrt(dr * dr + dy * dy).coerceAtLeast(1e-6f)
            return floatArrayOf(dy / l, -dr / l)
        }
        val bottom = SmoothShape.bakedVertex(mesh, cx, y[0], cz, 0f, -1f, 0f, 1f, h[0], h[1], h[2], shine)
        val rings = IntArray(n)
        for (i in 1 until n - 1) {
            val nr = normal(i)
            rings[i] = mesh.vertexCount
            for (k in 0 until sides) {
                val a = k * 2 * PI.toFloat() / sides
                val ca = cos(a); val sa = sin(a)
                SmoothShape.bakedVertex(
                    mesh, cx + ca * radius[i], y[i], cz + sa * radius[i],
                    ca * nr[0], nr[1], sa * nr[0], 1f, h[0], h[1], h[2], shine,
                )
            }
        }
        val top = SmoothShape.bakedVertex(mesh, cx, y[n - 1], cz, 0f, 1f, 0f, 1f, h[0], h[1], h[2], shine)
        // Angle runs from +x toward +z, which seen from above (+y) is clockwise.
        for (k in 0 until sides) {
            val k1 = (k + 1) % sides
            mesh.triangle(bottom, rings[1] + k, rings[1] + k1)
            mesh.triangle(top, rings[n - 2] + k1, rings[n - 2] + k)
        }
        for (i in 1 until n - 2) for (k in 0 until sides) {
            val k1 = (k + 1) % sides
            val a = rings[i] + k; val b = rings[i] + k1
            val c = rings[i + 1] + k1; val d = rings[i + 1] + k
            mesh.triangle(a, c, b); mesh.triangle(a, d, c)
        }
        return mesh
    }

    private fun unit(v: FloatArray): FloatArray {
        val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
        return floatArrayOf(v[0] / l, v[1] / l, v[2] / l)
    }

}
