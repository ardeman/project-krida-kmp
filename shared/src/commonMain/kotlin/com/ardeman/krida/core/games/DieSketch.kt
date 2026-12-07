package com.ardeman.krida.core.games

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** One filled quad of the sketched die: four corners as x, y pairs (y up, die half-edge 1) and its color. */
class DieQuad(val points: FloatArray, val r: Float, val g: Float, val b: Float)

/**
 * The snakes-and-ladders die drawn flat, for the dice-off card: the faces, pips and colors of
 * [UlarTanggaBoard.dieMesh], seen from above at the logo's isometric angle. A thrown die comes to
 * rest with its value facing the viewer. Pure math; the card fills the quads in order. Rotations
 * are unit quaternions x, y, z, w.
 */
object DieSketch {
    /** How far a drawn corner reaches from the center, in die half-edges, so a view can size it. */
    const val REACH = 1.75f

    /** A slow tumble about a tilted axis while the die waits to be thrown, [seconds] in. */
    fun idle(seconds: Float): FloatArray = axisAngle(IDLE_AXIS, seconds * 1.1f)

    /**
     * The throw at [t], 0 to 1: it leaves the pose [from], spins fast about an axis picked by
     * [seed] and slows until, at t = 1, it rests with [value] facing the viewer.
     */
    fun thrown(from: FloatArray, value: Int, seed: Int, t: Float): FloatArray {
        val e = 1 - (1 - t.coerceIn(0f, 1f)).pow(3)
        val axis = SPIN_AXES[abs(seed) % SPIN_AXES.size]
        // Whole turns, so the spin adds nothing at either end.
        val spin = axisAngle(axis, (1 - e) * TURNS * 2 * PI.toFloat())
        return mul(spin, slerp(from, rest(value), e))
    }

    /**
     * The pose that turns [value]'s face toward the viewer, tipped a little so the cube reads,
     * with the face's edges square to the screen.
     */
    fun rest(value: Int): FloatArray {
        val n = UlarTanggaBoard.DIE_FACES[value - 1]
        // The face's own axes, as the mesh lays its pips: a across, b = a × n.
        val a = if (n[0] != 0f) floatArrayOf(0f, 0f, 1f) else floatArrayOf(1f, 0f, 0f)
        val b = cross(a, n)
        // Where they go, in view space: n at the viewer, a to the screen's right.
        val right = normalize(cross(floatArrayOf(0f, 1f, 0f), FACING))
        val fn = unview(FACING)
        val fa = unview(right)
        val fb = cross(fa, fn)
        // M = [fn fa fb] · [n a b]ᵀ, a rotation since both frames are right-handed alike.
        val m = Array(3) { r -> FloatArray(3) { c -> fn[r] * n[c] + fa[r] * a[c] + fb[r] * b[c] } }
        return fromMatrix(m)
    }

    /** How high the die hops at [t] of a throw, in die half-edges: bounces that die away. */
    fun hop(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return abs(sin(c * 2.5f * PI.toFloat())) * (1 - c) * 0.6f
    }

    /** The faces turned toward the viewer under [rotation], each followed by its pips. */
    fun quads(rotation: FloatArray): List<DieQuad> {
        val out = ArrayList<DieQuad>()
        UlarTanggaBoard.DIE_FACES.forEachIndexed { i, n ->
            val nv = view(rotate(rotation, n))
            if (nv[2] <= 0.001f) return@forEachIndexed
            val light = 0.8f + 0.2f * maxOf(0f, nv[0] * LIGHT[0] + nv[1] * LIGHT[1] + nv[2] * LIGHT[2])
            val value = i + 1
            val a = if (n[0] != 0f) floatArrayOf(0f, 0f, 1f) else floatArrayOf(1f, 0f, 0f)
            val b = cross(a, n)
            fun quad(cu: Float, cv: Float, s: Float, lift: Float, rgb: FloatArray) {
                val pts = FloatArray(8)
                listOf(-1f to -1f, -1f to 1f, 1f to 1f, 1f to -1f).forEachIndexed { k, (du, dv) ->
                    val p = FloatArray(3) { n[it] * lift + a[it] * (cu + du * s) + b[it] * (cv + dv * s) }
                    val v = view(rotate(rotation, p))
                    pts[2 * k] = v[0]
                    pts[2 * k + 1] = v[1]
                }
                out += DieQuad(pts, rgb[0] * light, rgb[1] * light, rgb[2] * light)
            }
            quad(0f, 0f, 1f, 1f, UlarTanggaBoard.DIE_WHITE)
            // As the mesh: a big single pip, bigger pips on the 4, the 4 in the brand colors.
            val size = when (value) { 1 -> PIP * 2.1f; 4 -> PIP * 1.3f; else -> PIP }
            UlarTanggaBoard.DIE_PIPS[i].forEachIndexed { k, (u, v) ->
                val rgb = if (value == 4) UlarTanggaBoard.PIP_FOUR[k] else UlarTanggaBoard.PIP_WOOD
                quad(u * SPREAD, v * SPREAD, size / 2, 1.001f, rgb)
            }
        }
        return out
    }

    /** [v] turned by the unit quaternion [q]. */
    internal fun rotate(q: FloatArray, v: FloatArray): FloatArray {
        val (x, y, z, w) = q
        // t = 2 (q.xyz × v); v' = v + w t + q.xyz × t
        val tx = 2 * (y * v[2] - z * v[1])
        val ty = 2 * (z * v[0] - x * v[2])
        val tz = 2 * (x * v[1] - y * v[0])
        return floatArrayOf(
            v[0] + w * tx + (y * tz - z * ty),
            v[1] + w * ty + (z * tx - x * tz),
            v[2] + w * tz + (x * ty - y * tx),
        )
    }

    // Mesh units over half the die's edge: the pips of [UlarTanggaBoard.dieMesh] at half-edge 1.
    private const val PIP = 0.16f * 2
    private const val SPREAD = 0.27f * 2
    private const val TURNS = 3
    /** The logo's view: turned 45 degrees and seen from 35.26 degrees above. */
    private const val TILT = 0.6155f
    private val IDLE_AXIS = normalize(floatArrayOf(0.55f, 1f, 0.3f))
    private val SPIN_AXES = listOf(
        floatArrayOf(1f, 0.35f, 0.2f), floatArrayOf(0.2f, 0.4f, 1f),
        floatArrayOf(-1f, 0.3f, 0.5f), floatArrayOf(0.6f, 1f, -0.5f),
    ).map(::normalize)
    private val LIGHT = normalize(floatArrayOf(-0.35f, 0.75f, 0.55f))

    /**
     * Where a resting die's value points, in view space: at the viewer, tipped down and left a
     * little, so a sliver of the top and the right side shows.
     */
    internal val FACING = normalize(floatArrayOf(-0.22f, -0.28f, 1f))

    internal fun view(p: FloatArray): FloatArray {
        val yaw = -PI.toFloat() / 4
        val c = cos(yaw)
        val s = sin(yaw)
        val x = p[0] * c + p[2] * s
        val z = -p[0] * s + p[2] * c
        val ct = cos(TILT)
        val st = sin(TILT)
        return floatArrayOf(x, p[1] * ct - z * st, p[1] * st + z * ct)
    }

    /** [view] undone: a view-space direction back in the die's space. */
    private fun unview(v: FloatArray): FloatArray {
        val ct = cos(TILT)
        val st = sin(TILT)
        val y = v[1] * ct + v[2] * st
        val z = -v[1] * st + v[2] * ct
        val yaw = -PI.toFloat() / 4
        val c = cos(yaw)
        val s = sin(yaw)
        return floatArrayOf(v[0] * c - z * s, y, v[0] * s + z * c)
    }

    /** The unit quaternion of rotation matrix [m] (rows). */
    private fun fromMatrix(m: Array<FloatArray>): FloatArray {
        val trace = m[0][0] + m[1][1] + m[2][2]
        val q = when {
            trace > 0 -> {
                val s = sqrt(trace + 1) * 2
                floatArrayOf((m[2][1] - m[1][2]) / s, (m[0][2] - m[2][0]) / s, (m[1][0] - m[0][1]) / s, s / 4)
            }
            m[0][0] > m[1][1] && m[0][0] > m[2][2] -> {
                val s = sqrt(1 + m[0][0] - m[1][1] - m[2][2]) * 2
                floatArrayOf(s / 4, (m[0][1] + m[1][0]) / s, (m[0][2] + m[2][0]) / s, (m[2][1] - m[1][2]) / s)
            }
            m[1][1] > m[2][2] -> {
                val s = sqrt(1 + m[1][1] - m[0][0] - m[2][2]) * 2
                floatArrayOf((m[0][1] + m[1][0]) / s, s / 4, (m[1][2] + m[2][1]) / s, (m[0][2] - m[2][0]) / s)
            }
            else -> {
                val s = sqrt(1 + m[2][2] - m[0][0] - m[1][1]) * 2
                floatArrayOf((m[0][2] + m[2][0]) / s, (m[1][2] + m[2][1]) / s, s / 4, (m[1][0] - m[0][1]) / s)
            }
        }
        return normalize(q)
    }

    private fun axisAngle(axis: FloatArray, angle: Float): FloatArray {
        val s = sin(angle / 2)
        return floatArrayOf(axis[0] * s, axis[1] * s, axis[2] * s, cos(angle / 2))
    }

    private fun mul(a: FloatArray, b: FloatArray): FloatArray = floatArrayOf(
        a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
        a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
        a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
        a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2],
    )

    private fun slerp(a: FloatArray, b0: FloatArray, t: Float): FloatArray {
        var dot = a[0] * b0[0] + a[1] * b0[1] + a[2] * b0[2] + a[3] * b0[3]
        val b = if (dot < 0) FloatArray(4) { -b0[it] }.also { dot = -dot } else b0
        if (dot > 0.9995f) return normalize(FloatArray(4) { a[it] + (b[it] - a[it]) * t })
        val theta = acos(dot.coerceAtMost(1f))
        val wa = sin((1 - t) * theta) / sin(theta)
        val wb = sin(t * theta) / sin(theta)
        return FloatArray(4) { a[it] * wa + b[it] * wb }
    }

    private fun cross(a: FloatArray, b: FloatArray) =
        floatArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])

    private fun normalize(v: FloatArray): FloatArray {
        val l = sqrt(v.fold(0f) { s, x -> s + x * x })
        return FloatArray(v.size) { v[it] / l }
    }
}
