package com.ardeman.krida.core.voxel

/**
 * Triangle mesh with per-vertex sRGB colors, built quad by quad (boxes) or from shared vertices
 * ([SmoothShape]). Lighting is baked into the colors (tops brightest, sides darker), so
 * platforms draw it unlit: Filament from a glTF,
 * RealityKit from a palette texture.
 */
class VoxelMesh {
    private val positions = ArrayList<Float>()
    private val colors = ArrayList<Float>()
    private val indices = ArrayList<Int>()
    private val ramp = ArrayList<Float>()
    private val rampBases = ArrayList<Float>()

    /**
     * Set on smooth meshes ([SmoothShape]) only: the base sRGB colour of their first piece.
     * Each vertex colour is then `min(1, base × light + glint)` with (light, glint) from
     * [rampArray] and the vertex's base from [rampBaseArray] (pieces of other colours may be
     * [append]ed), so a renderer that can't read vertex colours can still interpolate shading
     * smoothly (iOS maps the pair onto a small gradient texture per base). Null on box meshes.
     */
    var rampBase: FloatArray? = null
        internal set

    val vertexCount: Int get() = positions.size / 3

    /** Adds a quad (corners in order around the face) with an sRGB [rgb] color. */
    fun quad(corners: Array<FloatArray>, rgb: FloatArray) {
        val base = vertexCount
        for (c in corners) {
            positions += c[0]; positions += c[1]; positions += c[2]
            colors += rgb[0]; colors += rgb[1]; colors += rgb[2]
        }
        indices += base; indices += base + 1; indices += base + 2
        indices += base; indices += base + 2; indices += base + 3
    }

    /** Adds one shared vertex at ([x], [y], [z]) with an sRGB [rgb] color; returns its index. */
    fun vertex(x: Float, y: Float, z: Float, rgb: FloatArray): Int {
        positions += x; positions += y; positions += z
        colors += rgb[0]; colors += rgb[1]; colors += rgb[2]
        return vertexCount - 1
    }

    /** Adds a triangle over vertices from [vertex], counter-clockwise seen from the outside. */
    fun triangle(a: Int, b: Int, c: Int) {
        indices += a; indices += b; indices += c
    }

    /** Adds a smooth-mesh vertex: colour from [rampBase] lit by [light] plus a white [glint]. */
    internal fun rampVertex(x: Float, y: Float, z: Float, light: Float, glint: Float): Int {
        val base = rampBase!!
        ramp += light; ramp += glint
        rampBases += base[0]; rampBases += base[1]; rampBases += base[2]
        return vertex(x, y, z, FloatArray(3) { c -> minOf(1f, base[c] * light + glint) })
    }

    /**
     * Adds all of [other] to this mesh. Smooth meshes only join smooth meshes; their vertices
     * keep their own bases ([rampBaseArray]).
     */
    internal fun append(other: VoxelMesh) {
        require((rampBase == null) == (other.rampBase == null)) { "smooth and box meshes mixed" }
        val base = vertexCount
        positions.addAll(other.positions)
        colors.addAll(other.colors)
        ramp.addAll(other.ramp)
        rampBases.addAll(other.rampBases)
        for (i in other.indices) indices += base + i
    }

    /** Axis-aligned box from [min] to [max], each face shaded by [shade] (top, x sides, z sides). */
    fun box(min: FloatArray, max: FloatArray, rgb: FloatArray, shade: FloatArray = DEFAULT_SHADE, bottom: Boolean = false) {
        val x0 = min[0]; val y0 = min[1]; val z0 = min[2]
        val x1 = max[0]; val y1 = max[1]; val z1 = max[2]
        fun s(f: Float) = floatArrayOf(rgb[0] * f, rgb[1] * f, rgb[2] * f)
        quad(arrayOf(p(x0, y1, z0), p(x0, y1, z1), p(x1, y1, z1), p(x1, y1, z0)), s(shade[0]))
        quad(arrayOf(p(x1, y0, z0), p(x1, y1, z0), p(x1, y1, z1), p(x1, y0, z1)), s(shade[1]))
        quad(arrayOf(p(x0, y0, z1), p(x0, y1, z1), p(x0, y1, z0), p(x0, y0, z0)), s(shade[1]))
        quad(arrayOf(p(x0, y0, z1), p(x1, y0, z1), p(x1, y1, z1), p(x0, y1, z1)), s(shade[2]))
        quad(arrayOf(p(x1, y0, z0), p(x0, y0, z0), p(x0, y1, z0), p(x1, y1, z0)), s(shade[2]))
        if (bottom) quad(arrayOf(p(x0, y0, z0), p(x1, y0, z0), p(x1, y0, z1), p(x0, y0, z1)), s(shade[2]))
    }

    /** x, y, z per vertex. */
    fun positionArray(): FloatArray = positions.toFloatArray()

    /** r, g, b (sRGB, 0..1) per vertex. */
    fun colorArray(): FloatArray = colors.toFloatArray()

    /** light, glint per vertex on smooth meshes (see [rampBase]); empty on box meshes. */
    fun rampArray(): FloatArray = ramp.toFloatArray()

    /** Base r, g, b per vertex on smooth meshes (see [rampBase]); empty on box meshes. */
    fun rampBaseArray(): FloatArray = rampBases.toFloatArray()

    /** Triangles, counter-clockwise seen from the outside where it matters. */
    fun indexArray(): IntArray = indices.toIntArray()

    companion object {
        val DEFAULT_SHADE = floatArrayOf(1f, 0.78f, 0.88f)

        /** Upper bounds of [rampArray]'s light and glint. */
        const val RAMP_MAX_LIGHT = 1f
        const val RAMP_MAX_GLINT = 0.32f

        fun p(x: Float, y: Float, z: Float) = floatArrayOf(x, y, z)
    }
}
