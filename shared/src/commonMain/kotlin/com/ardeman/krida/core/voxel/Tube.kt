package com.ardeman.krida.core.voxel

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A smooth tube swept along a spine: a ring of [SIDES] vertices per spine point, closed with a
 * cap at each end. Far cheaper than [SmoothShape] for long thin shapes (snakes), with the same
 * baked lighting, so the two match. The spine should run roughly level (rings are built around
 * world up).
 */
internal object Tube {
    private const val SIDES = 12

    /**
     * Tube through points ([x], [y], [z]) with radius [r] at each, in one [base] colour. The
     * highlight faces the camera's upper left front, like [SmoothShape]'s default.
     */
    fun mesh(x: FloatArray, y: FloatArray, z: FloatArray, r: FloatArray, base: FloatArray): VoxelMesh {
        val n = x.size
        require(n >= 2 && y.size == n && z.size == n && r.size == n)
        val h = SmoothShape.FRONT_HIGHLIGHT
        val hl = sqrt(h[0] * h[0] + h[1] * h[1] + h[2] * h[2])
        val hx = h[0] / hl; val hy = h[1] / hl; val hz = h[2] / hl
        val mesh = VoxelMesh().apply { rampBase = base.copyOf() }

        val rings = IntArray(n)
        val tx = FloatArray(n); val ty = FloatArray(n); val tz = FloatArray(n)
        for (i in 0 until n) {
            val a = maxOf(i - 1, 0); val b = minOf(i + 1, n - 1)
            var dx = x[b] - x[a]; var dy = y[b] - y[a]; var dz = z[b] - z[a]
            val l = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-6f)
            dx /= l; dy /= l; dz /= l
            tx[i] = dx; ty[i] = dy; tz[i] = dz
            // Side = tangent × up, then up' = side × tangent: a frame around the spine.
            var sx = -dz; val sy = 0f; var sz = dx
            val sl = sqrt(sx * sx + sz * sz).coerceAtLeast(1e-6f)
            sx /= sl; sz /= sl
            val ux = sy * dz - sz * dy; val uy = sz * dx - sx * dz; val uz = sx * dy - sy * dx
            rings[i] = mesh.vertexCount
            for (k in 0 until SIDES) {
                val a2 = k * 2 * PI.toFloat() / SIDES
                val c = cos(a2); val s = sin(a2)
                val nx = sx * c + ux * s; val ny = sy * c + uy * s; val nz = sz * c + uz * s
                SmoothShape.bakedVertex(mesh, x[i] + nx * r[i], y[i] + ny * r[i], z[i] + nz * r[i], nx, ny, nz, 1f, hx, hy, hz, 1f)
            }
        }
        for (i in 0 until n - 1) for (k in 0 until SIDES) {
            val a = rings[i] + k; val b = rings[i] + (k + 1) % SIDES
            val c = rings[i + 1] + (k + 1) % SIDES; val d = rings[i + 1] + k
            mesh.triangle(a, d, c); mesh.triangle(a, c, b)
        }
        // End caps: a centre vertex facing out along the spine, fanned to the ring.
        fun cap(i: Int, out: Float) {
            val centre = SmoothShape.bakedVertex(mesh, x[i], y[i], z[i], tx[i] * out, ty[i] * out, tz[i] * out, 1f, hx, hy, hz, 1f)
            for (k in 0 until SIDES) {
                val a = rings[i] + k; val b = rings[i] + (k + 1) % SIDES
                if (out > 0f) mesh.triangle(centre, b, a) else mesh.triangle(centre, a, b)
            }
        }
        cap(0, -1f)
        cap(n - 1, 1f)
        return mesh
    }
}
