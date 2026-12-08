package com.ardeman.krida.core.games

import com.ardeman.krida.core.voxel.Sdf
import com.ardeman.krida.core.voxel.SmoothShape
import com.ardeman.krida.core.voxel.VoxelMesh

/**
 * The smooth pawn shared by Ludo and Ular Tangga: a rounded darker base, a tapered body and a
 * round head, filleted together (see [SmoothShape]). Standing on the origin, 0.76 × [scale]
 * wide and 1.3 × [scale] tall, the footprint of the old box pawn. The grid scales with the
 * pawn, so every size has about 3.2k triangles.
 */
internal object SmoothPawn {
    /** Grid step per unit of scale: about 16 cells across. */
    private const val CELL = 0.045f / 0.95f

    fun mesh(color: FloatArray, scale: Float): VoxelMesh {
        val k = scale
        val baseTop = 0.2f * k
        return SmoothShape(
            min = floatArrayOf(-0.38f * k, 0f, -0.38f * k),
            max = floatArrayOf(0.38f * k, 1.3f * k, 0.38f * k),
            cell = CELL * k,
            distance = { x, y, z ->
                val base = Sdf.roundedCylinder(x, y, z, 0.38f * k, 0f, baseTop, 0.07f * k)
                val body = Sdf.cone(x, y, z, 0.27f * k, 0.1f * k, 0.13f * k, 0.9f * k)
                val head = Sdf.sphere(x, y, z, 1.02f * k, 0.28f * k)
                Sdf.smoothUnion(Sdf.smoothUnion(base, body, 0.08f * k), head, 0.1f * k)
            },
            base = color,
            // Darker foot fading into the body across the fillet, so the seam has no steps.
            tone = { _, y, _ ->
                val t = ((y - (baseTop - 0.03f * k)) / (0.14f * k)).coerceIn(0f, 1f)
                0.75f + 0.25f * t * t * (3f - 2f * t)
            },
        ).mesh()
    }
}
