package com.ardeman.krida.core.games

import com.ardeman.krida.core.voxel.VoxelMesh
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Persistent werewolf village ring: 5–8 code-drawn chibis, shared camera and beat timing so
 * Android (Filament) and iOS (RealityKit) match. Motions are short local animations; no wire
 * fields ([docs/mockups/werewolf-village.md]).
 */
object WerewolfVillage {
    const val MAX_SEATS = 8
    /** Night / Dawn / Lynch / win pose length. */
    const val BEAT_SECONDS = 2f
    const val RING_RADIUS = 3.4f
    /** Night huddle multiplies radius (< 1 pulls inward). */
    const val HUDDLE = 0.78f

    val cameraEye = floatArrayOf(0f, 9.5f, 11.5f)
    val cameraTarget = floatArrayOf(0f, 1.2f, 0f)
    const val CAMERA_VERTICAL_FOV_DEGREES = 38f

    /** Seat tint RGB (sRGB), same order as the Android seat tiles. */
    fun seatColor(seat: Int): FloatArray {
        val colors = arrayOf(
            floatArrayOf(0.29f, 0.36f, 0.47f),
            floatArrayOf(0.42f, 0.31f, 0.24f),
            floatArrayOf(0.24f, 0.35f, 0.27f),
            floatArrayOf(0.35f, 0.27f, 0.41f),
            floatArrayOf(0.42f, 0.35f, 0.24f),
            floatArrayOf(0.24f, 0.33f, 0.41f),
            floatArrayOf(0.41f, 0.27f, 0.27f),
            floatArrayOf(0.27f, 0.38f, 0.41f),
        )
        return colors[seat.coerceIn(0, MAX_SEATS - 1) % colors.size]
    }

    private val SKIN = floatArrayOf(0.96f, 0.92f, 0.86f)
    private val GROUND = floatArrayOf(0.18f, 0.14f, 0.12f)
    private val GROUND_RIM = floatArrayOf(0.12f, 0.10f, 0.09f)
    private val MOON = floatArrayOf(0.96f, 0.92f, 0.86f)
    private val BADGE = floatArrayOf(0.92f, 0.72f, 0.22f)
    private val RING = floatArrayOf(0.95f, 0.78f, 0.35f)
    private val DEAD = floatArrayOf(0.28f, 0.30f, 0.34f)

    fun villagerName(seat: Int) = "villager$seat"
    fun badgeName(seat: Int) = "badge$seat"
    const val GROUND_NAME = "ground"
    const val MOON_NAME = "moon"
    const val HIGHLIGHT_NAME = "highlight"

    /**
     * Ring slot for [seat] among [count] players. Angle 0 is toward −Z (camera-front);
     * seats go clockwise. [radiusScale] < 1 pulls the ring in (night huddle).
     */
    fun seatPos(seat: Int, count: Int, radiusScale: Float = 1f): FloatArray {
        val n = count.coerceIn(2, MAX_SEATS)
        val i = seat.coerceIn(0, n - 1)
        val angle = -PI.toFloat() / 2f + i * (2f * PI.toFloat() / n)
        val r = RING_RADIUS * radiusScale
        return floatArrayOf(cos(angle) * r, 0f, sin(angle) * r)
    }

    fun groundMesh(): VoxelMesh {
        val mesh = VoxelMesh()
        val r0 = RING_RADIUS + 1.6f
        val r1 = r0 + 0.35f
        // Flat oval pad (approximated as stacked boxes).
        mesh.box(
            floatArrayOf(-r0, -0.08f, -r0 * 0.55f),
            floatArrayOf(r0, 0.02f, r0 * 0.55f),
            GROUND,
            bottom = true,
        )
        mesh.box(
            floatArrayOf(-r1, -0.12f, -r1 * 0.58f),
            floatArrayOf(r1, -0.08f, r1 * 0.58f),
            GROUND_RIM,
            bottom = true,
        )
        // Soft centre mound so the ring reads as a clearing.
        mesh.box(
            floatArrayOf(-1.2f, 0.02f, -0.7f),
            floatArrayOf(1.2f, 0.08f, 0.7f),
            floatArrayOf(GROUND[0] * 1.15f, GROUND[1] * 1.15f, GROUND[2] * 1.15f),
        )
        return mesh
    }

    /** Tiny chibi at the origin: base, body, head, face glint. */
    fun villagerMesh(seat: Int, dead: Boolean = false): VoxelMesh {
        val body = if (dead) DEAD else seatColor(seat)
        val dark = floatArrayOf(body[0] * 0.72f, body[1] * 0.72f, body[2] * 0.72f)
        val skin = if (dead) floatArrayOf(0.55f, 0.55f, 0.58f) else SKIN
        return VoxelMesh().apply {
            box(floatArrayOf(-0.32f, 0f, -0.28f), floatArrayOf(0.32f, 0.18f, 0.28f), dark, bottom = true)
            box(floatArrayOf(-0.26f, 0.18f, -0.22f), floatArrayOf(0.26f, 0.85f, 0.22f), body)
            box(floatArrayOf(-0.30f, 0.85f, -0.28f), floatArrayOf(0.30f, 1.28f, 0.28f), skin)
            box(floatArrayOf(-0.18f, 1.10f, 0.22f), floatArrayOf(-0.06f, 1.20f, 0.32f), floatArrayOf(1f, 1f, 1f))
        }
    }

    /** Gold Kepala desa badge above a villager (parented by transform). */
    fun badgeMesh(): VoxelMesh = VoxelMesh().apply {
        box(floatArrayOf(-0.14f, 1.32f, -0.08f), floatArrayOf(0.14f, 1.48f, 0.08f), BADGE)
        box(floatArrayOf(-0.06f, 1.48f, -0.06f), floatArrayOf(0.06f, 1.62f, 0.06f), BADGE)
    }

    fun moonMesh(): VoxelMesh = VoxelMesh().apply {
        box(floatArrayOf(-0.55f, -0.55f, -0.2f), floatArrayOf(0.55f, 0.55f, 0.2f), MOON)
        // Crescent bite (darker inset).
        box(
            floatArrayOf(0.05f, -0.35f, 0.12f),
            floatArrayOf(0.55f, 0.35f, 0.28f),
            floatArrayOf(0.12f, 0.14f, 0.18f),
        )
    }

    fun highlightRingMesh(): VoxelMesh {
        val mesh = VoxelMesh()
        val t = 0.04f
        val o = 0.55f
        val i = 0.38f
        // Square ring on the ground plane.
        mesh.box(floatArrayOf(-o, 0f, -o), floatArrayOf(o, t, -i), RING)
        mesh.box(floatArrayOf(-o, 0f, i), floatArrayOf(o, t, o), RING)
        mesh.box(floatArrayOf(-o, 0f, -i), floatArrayOf(-i, t, i), RING)
        mesh.box(floatArrayOf(i, 0f, -i), floatArrayOf(o, t, i), RING)
        return mesh
    }
}
