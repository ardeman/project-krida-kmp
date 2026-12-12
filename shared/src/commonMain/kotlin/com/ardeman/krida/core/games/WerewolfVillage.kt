package com.ardeman.krida.core.games

import com.ardeman.krida.core.voxel.SmoothShape
import com.ardeman.krida.core.voxel.Solid
import com.ardeman.krida.core.voxel.VoxelMesh
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Persistent werewolf village: 5–8 code-drawn chibis around a campfire in a small clearing
 * (huts, pines). Meshes, camera and every motion ([WerewolfVillageAnimator]) live here so
 * Android (Filament) and iOS (RealityKit) only place nodes. No wire fields
 * ([docs/mockups/werewolf-village.md]).
 */
object WerewolfVillage {
    const val MAX_SEATS = 8
    /** Night / Dawn / Lynch / win pose length. */
    const val BEAT_SECONDS = 2.4f
    const val RING_RADIUS = 3.0f
    /** Kept for callers of [seatPos]; the night look is now villagers lying down. */
    const val HUDDLE = 0.9f

    val cameraEye = floatArrayOf(0f, 6.6f, 9.0f)
    val cameraTarget = floatArrayOf(0f, 0.5f, -0.5f)
    const val CAMERA_VERTICAL_FOV_DEGREES = 36f

    /** Seat tint RGB (sRGB), same order as the Android seat tiles. */
    fun seatColor(seat: Int): FloatArray {
        val colors = arrayOf(
            floatArrayOf(0.30f, 0.42f, 0.62f),
            floatArrayOf(0.70f, 0.30f, 0.30f),
            floatArrayOf(0.30f, 0.52f, 0.34f),
            floatArrayOf(0.50f, 0.34f, 0.62f),
            floatArrayOf(0.78f, 0.58f, 0.24f),
            floatArrayOf(0.24f, 0.52f, 0.60f),
            floatArrayOf(0.74f, 0.42f, 0.56f),
            floatArrayOf(0.46f, 0.46f, 0.50f),
        )
        return colors[seat.coerceIn(0, MAX_SEATS - 1) % colors.size]
    }

    private val SKIN = floatArrayOf(0.98f, 0.84f, 0.70f)
    private val EYE = floatArrayOf(0.13f, 0.10f, 0.10f)
    private val CHEEK = floatArrayOf(0.96f, 0.62f, 0.58f)
    private val PANTS = floatArrayOf(0.26f, 0.22f, 0.20f)
    private val HAIR = floatArrayOf(0.30f, 0.20f, 0.14f)
    private val STRAW = floatArrayOf(0.90f, 0.76f, 0.42f)
    private val GRASS = floatArrayOf(0.36f, 0.56f, 0.30f)
    private val GRASS_DARK = floatArrayOf(0.26f, 0.42f, 0.22f)
    private val DIRT = floatArrayOf(0.62f, 0.48f, 0.34f)
    private val SOIL = floatArrayOf(0.40f, 0.30f, 0.22f)
    private val STONE = floatArrayOf(0.62f, 0.62f, 0.64f)
    private val STONE_DARK = floatArrayOf(0.44f, 0.44f, 0.47f)
    private val LOG = floatArrayOf(0.45f, 0.30f, 0.18f)
    private val WALL = floatArrayOf(0.92f, 0.84f, 0.70f)
    private val ROOF = floatArrayOf(0.66f, 0.32f, 0.22f)
    private val DOOR = floatArrayOf(0.36f, 0.24f, 0.16f)
    private val PINE = floatArrayOf(0.20f, 0.42f, 0.28f)
    private val PINE_LIGHT = floatArrayOf(0.28f, 0.52f, 0.32f)
    private val TRUNK = floatArrayOf(0.40f, 0.28f, 0.18f)
    private val FLAME_OUT = floatArrayOf(0.96f, 0.42f, 0.14f)
    private val FLAME_MID = floatArrayOf(1f, 0.68f, 0.18f)
    private val FLAME_CORE = floatArrayOf(1f, 0.92f, 0.56f)
    private val MOON = floatArrayOf(0.98f, 0.95f, 0.84f)
    private val STAR = floatArrayOf(1f, 0.97f, 0.82f)
    private val WOLF_EYE = floatArrayOf(1f, 0.86f, 0.22f)
    private val BADGE = floatArrayOf(0.98f, 0.78f, 0.22f)
    private val RING = floatArrayOf(1f, 0.82f, 0.36f)
    private val ZZZ = floatArrayOf(0.86f, 0.92f, 1f)
    private val BUBBLE = floatArrayOf(1f, 1f, 1f)
    private val BUBBLE_DOT = floatArrayOf(0.30f, 0.24f, 0.20f)
    private val FLAT = floatArrayOf(1f, 1f, 1f)

    fun villagerName(seat: Int) = "villager$seat"
    fun badgeName(seat: Int) = "badge$seat"
    fun graveName(seat: Int) = "grave$seat"
    fun zzzName(seat: Int) = "zzz$seat"
    fun bubbleName(seat: Int) = "bubble$seat"
    const val GROUND_NAME = "ground"
    const val FLAME_NAME = "flame"
    const val MOON_NAME = "moon"
    const val STARS_NAME = "stars"
    const val EYES_NAME = "eyes"
    const val HIGHLIGHT_NAME = "highlight"

    /** Huts and pines on the rim, x/z; the far side so they never hide a villager. */
    private val HUTS = arrayOf(floatArrayOf(-4.3f, -3.3f), floatArrayOf(4.5f, -2.9f))
    private val PINES = arrayOf(
        floatArrayOf(-1.6f, -5.0f), floatArrayOf(1.4f, -5.2f), floatArrayOf(-5.6f, -0.6f),
        floatArrayOf(5.7f, -0.2f), floatArrayOf(-6.0f, 2.2f), floatArrayOf(6.1f, 2.4f),
        floatArrayOf(-2.9f, -4.4f), floatArrayOf(3.0f, -4.6f),
    )

    /**
     * Ring slot for [seat] among [count] players. Angle 0 is toward −Z (far side); seats go
     * clockwise seen from above. [radiusScale] < 1 pulls the ring in.
     */
    fun seatPos(seat: Int, count: Int, radiusScale: Float = 1f): FloatArray {
        val n = count.coerceIn(2, MAX_SEATS)
        val i = seat.coerceIn(0, n - 1)
        val angle = -PI.toFloat() / 2f + i * (2f * PI.toFloat() / n)
        val r = RING_RADIUS * radiusScale
        return floatArrayOf(cos(angle) * r, 0f, sin(angle) * r)
    }

    /**
     * World point just above a standing villager's head for HUD nameplates.
     * Static home slot (no idle bob / sink) so overlays do not bounce every frame.
     */
    const val LABEL_HEAD_Y = 1.45f

    fun seatLabelAnchor(seat: Int, count: Int): FloatArray {
        val p = seatPos(seat, count)
        return floatArrayOf(p[0], LABEL_HEAD_Y, p[2])
    }

    /** Voxel disc: rows of boxes [step] deep, clipped to [radius]. */
    private fun VoxelMesh.disc(radius: Float, y0: Float, y1: Float, rgb: FloatArray, step: Float = 0.4f, bottom: Boolean = false) {
        var z = -radius
        while (z < radius - 0.001f) {
            val mid = z + step / 2f
            val half = sqrt((radius * radius - mid * mid).coerceAtLeast(0f))
            if (half > 0.05f) {
                box(floatArrayOf(-half, y0, z), floatArrayOf(half, y1, z + step), rgb, bottom = bottom)
            }
            z += step
        }
    }

    private fun VoxelMesh.hut(cx: Float, cz: Float) {
        box(floatArrayOf(cx - 0.7f, 0.04f, cz - 0.55f), floatArrayOf(cx + 0.7f, 0.95f, cz + 0.55f), WALL)
        box(floatArrayOf(cx - 0.2f, 0.04f, cz + 0.55f), floatArrayOf(cx + 0.2f, 0.62f, cz + 0.58f), DOOR, FLAT)
        box(floatArrayOf(cx + 0.32f, 0.5f, cz + 0.55f), floatArrayOf(cx + 0.56f, 0.72f, cz + 0.58f), floatArrayOf(0.98f, 0.86f, 0.46f), FLAT)
        // Stepped roof.
        box(floatArrayOf(cx - 0.85f, 0.95f, cz - 0.7f), floatArrayOf(cx + 0.85f, 1.15f, cz + 0.7f), ROOF)
        box(floatArrayOf(cx - 0.62f, 1.15f, cz - 0.5f), floatArrayOf(cx + 0.62f, 1.35f, cz + 0.5f), ROOF)
        box(floatArrayOf(cx - 0.36f, 1.35f, cz - 0.28f), floatArrayOf(cx + 0.36f, 1.52f, cz + 0.28f), ROOF)
    }

    private fun VoxelMesh.pine(cx: Float, cz: Float, h: Float) {
        box(floatArrayOf(cx - 0.12f, 0.04f, cz - 0.12f), floatArrayOf(cx + 0.12f, 0.45f * h, cz + 0.12f), TRUNK)
        box(floatArrayOf(cx - 0.6f, 0.4f * h, cz - 0.6f), floatArrayOf(cx + 0.6f, 0.95f * h, cz + 0.6f), PINE)
        box(floatArrayOf(cx - 0.44f, 0.95f * h, cz - 0.44f), floatArrayOf(cx + 0.44f, 1.4f * h, cz + 0.44f), PINE_LIGHT)
        box(floatArrayOf(cx - 0.26f, 1.4f * h, cz - 0.26f), floatArrayOf(cx + 0.26f, 1.8f * h, cz + 0.26f), PINE)
    }

    /** Clearing: grass disc, dirt square around the fire pit, stones, logs, huts and pines. */
    fun groundMesh(): VoxelMesh {
        val mesh = VoxelMesh()
        mesh.disc(6.6f, -0.32f, -0.04f, SOIL, step = 0.5f, bottom = true)
        mesh.disc(6.4f, -0.04f, 0f, GRASS, step = 0.4f)
        mesh.disc(1.5f, 0f, 0.03f, DIRT, step = 0.3f)
        // Grass tufts scattered off the ring.
        val tufts = arrayOf(
            floatArrayOf(-2.0f, 1.0f), floatArrayOf(2.2f, 1.2f), floatArrayOf(-0.8f, -2.2f),
            floatArrayOf(4.6f, 1.4f), floatArrayOf(-4.4f, 1.6f), floatArrayOf(0.4f, 4.4f),
            floatArrayOf(-3.6f, 3.8f), floatArrayOf(3.4f, 4.0f), floatArrayOf(1.0f, -3.7f),
        )
        for (t in tufts) {
            mesh.box(floatArrayOf(t[0] - 0.1f, 0f, t[1] - 0.05f), floatArrayOf(t[0] + 0.1f, 0.14f, t[1] + 0.05f), GRASS_DARK)
        }
        // Fire pit stones and crossed logs.
        for (k in 0 until 8) {
            val a = k * (2f * PI.toFloat() / 8f)
            val x = cos(a) * 0.62f
            val z = sin(a) * 0.62f
            mesh.box(floatArrayOf(x - 0.13f, 0f, z - 0.13f), floatArrayOf(x + 0.13f, 0.18f, z + 0.13f), if (k % 2 == 0) STONE else STONE_DARK)
        }
        mesh.box(floatArrayOf(-0.42f, 0.02f, -0.09f), floatArrayOf(0.42f, 0.16f, 0.09f), LOG)
        mesh.box(floatArrayOf(-0.09f, 0.08f, -0.42f), floatArrayOf(0.09f, 0.22f, 0.42f), LOG)
        for (h in HUTS) mesh.hut(h[0], h[1])
        PINES.forEachIndexed { i, p -> mesh.pine(p[0], p[1], if (i % 2 == 0) 1.15f else 0.95f) }
        return mesh
    }

    /** Campfire flame, origin at its base; the animator flickers its scale. */
    fun flameMesh(): VoxelMesh = flameMesh("werewolf_village_classic")

    fun flameMesh(ringId: String): VoxelMesh {
        val palette = com.ardeman.krida.core.progress.Cosmetics.werewolfVillagePalette(ringId)
        return VoxelMesh().apply {
            box(floatArrayOf(-0.26f, 0f, -0.26f), floatArrayOf(0.26f, 0.34f, 0.26f), palette.flameOut, FLAT)
            box(floatArrayOf(-0.18f, 0.34f, -0.18f), floatArrayOf(0.18f, 0.62f, 0.18f), palette.flameMid, FLAT)
            box(floatArrayOf(-0.1f, 0.62f, -0.1f), floatArrayOf(0.1f, 0.86f, 0.1f), palette.flameCore, FLAT)
        }
    }

    /**
     * Chibi villager at the origin facing +Z: legs, tunic, arms, big head with eyes and a
     * headwear style picked by seat so neighbours differ beyond colour. Smooth: every part is
     * a rounded block ([Solid]), the straw hat a turned brim and crown.
     */
    fun villagerMesh(seat: Int, dead: Boolean = false): VoxelMesh {
        val body = if (dead) floatArrayOf(0.5f, 0.5f, 0.54f) else seatColor(seat)
        val dark = floatArrayOf(body[0] * 0.72f, body[1] * 0.72f, body[2] * 0.72f)
        val skin = if (dead) floatArrayOf(0.7f, 0.7f, 0.72f) else SKIN
        val mesh = VoxelMesh().apply { rampBase = body.copyOf() }
        fun part(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, rgb: FloatArray, round: Float? = null, segments: Int = 2) {
            val r = round ?: minOf(0.07f, minOf(x1 - x0, y1 - y0, z1 - z0) * 0.4f)
            mesh.append(Solid.roundedBox(floatArrayOf(x0, y0, z0), floatArrayOf(x1, y1, z1), r, rgb, segments, SmoothShape.FRONT_HIGHLIGHT, VILLAGER_SHINE))
        }
        // Legs and boots.
        part(-0.2f, 0f, -0.1f, -0.04f, 0.32f, 0.1f, PANTS)
        part(0.04f, 0f, -0.1f, 0.2f, 0.32f, 0.1f, PANTS)
        // Tunic, belt.
        part(-0.27f, 0.26f, -0.18f, 0.27f, 0.84f, 0.18f, body, 0.1f, 3)
        part(-0.28f, 0.44f, -0.19f, 0.28f, 0.5f, 0.19f, dark, 0.03f)
        // Arms with round hands.
        part(-0.4f, 0.44f, -0.1f, -0.25f, 0.8f, 0.1f, dark)
        part(0.25f, 0.44f, -0.1f, 0.4f, 0.8f, 0.1f, dark)
        part(-0.4f, 0.33f, -0.08f, -0.26f, 0.48f, 0.08f, skin, 0.065f)
        part(0.26f, 0.33f, -0.08f, 0.4f, 0.48f, 0.08f, skin, 0.065f)
        // Head: a big soft block.
        part(-0.32f, 0.8f, -0.28f, 0.32f, 1.38f, 0.28f, skin, 0.12f, 3)
        // Eyes and cheeks set into the flat of the face.
        part(-0.17f, 1.03f, 0.24f, -0.07f, 1.18f, 0.3f, EYE, 0.028f, 1)
        part(0.07f, 1.03f, 0.24f, 0.17f, 1.18f, 0.3f, EYE, 0.028f, 1)
        part(-0.25f, 0.95f, 0.24f, -0.16f, 1.01f, 0.293f, CHEEK, 0.025f, 1)
        part(0.16f, 0.95f, 0.24f, 0.25f, 1.01f, 0.293f, CHEEK, 0.025f, 1)
        when (seat % 4) {
            0 -> { // Straw hat: a round brim, a crown and a band.
                mesh.append(hatPart(floatArrayOf(0f, 0.46f, 0.47f, 0.44f, 0f), floatArrayOf(1.34f, 1.35f, 1.38f, 1.42f, 1.42f), STRAW))
                mesh.append(hatPart(floatArrayOf(0f, 0.27f, 0.27f, 0.25f, 0.2f, 0f), floatArrayOf(1.38f, 1.38f, 1.55f, 1.6f, 1.62f, 1.62f), STRAW))
                mesh.append(hatPart(floatArrayOf(0f, 0.285f, 0.285f, 0f), floatArrayOf(1.41f, 1.41f, 1.47f, 1.47f), dark))
            }
            1 -> { // Hair with fringe.
                part(-0.35f, 1.26f, -0.31f, 0.35f, 1.48f, 0.3f, HAIR, 0.1f, 3)
                part(-0.35f, 0.9f, -0.31f, 0.35f, 1.32f, -0.12f, HAIR, 0.09f)
                part(-0.3f, 1.2f, 0.22f, 0.08f, 1.33f, 0.32f, HAIR, 0.05f)
            }
            2 -> { // Hood in the seat colour.
                part(-0.37f, 0.84f, -0.33f, 0.37f, 1.47f, 0.2f, body, 0.14f, 3)
            }
            else -> { // Headband and a top tuft.
                part(-0.35f, 1.26f, -0.31f, 0.35f, 1.46f, 0.3f, HAIR, 0.1f, 3)
                part(-0.345f, 1.2f, -0.305f, 0.345f, 1.29f, 0.305f, dark, 0.04f)
                part(-0.09f, 1.4f, -0.1f, 0.1f, 1.58f, 0.09f, HAIR, 0.07f)
            }
        }
        return mesh
    }

    private fun hatPart(radius: FloatArray, y: FloatArray, rgb: FloatArray): VoxelMesh =
        Solid.lathe(0f, 0f, radius, y, rgb, sides = 16, highlight = SmoothShape.FRONT_HIGHLIGHT, shine = VILLAGER_SHINE)

    /** Soft vinyl-toy gloss on the villagers and graves. */
    private const val VILLAGER_SHINE = 0.7f

    /** Gold Kepala desa star floating above the head (in villager space). */
    fun badgeMesh(): VoxelMesh = VoxelMesh().apply {
        box(floatArrayOf(-0.2f, 1.78f, -0.05f), floatArrayOf(0.2f, 1.88f, 0.05f), BADGE, FLAT)
        box(floatArrayOf(-0.06f, 1.68f, -0.05f), floatArrayOf(0.06f, 2.0f, 0.05f), BADGE, FLAT)
        box(floatArrayOf(-0.13f, 1.7f, -0.05f), floatArrayOf(-0.04f, 1.76f, 0.05f), BADGE, FLAT)
        box(floatArrayOf(0.04f, 1.7f, -0.05f), floatArrayOf(0.13f, 1.76f, 0.05f), BADGE, FLAT)
    }

    /** Gravestone on a soil mound, origin at the ground, facing +Z. Smooth, like the villagers. */
    fun graveMesh(): VoxelMesh {
        val mesh = VoxelMesh().apply { rampBase = STONE.copyOf() }
        fun part(min: FloatArray, max: FloatArray, round: Float, rgb: FloatArray, segments: Int = 2) {
            mesh.append(Solid.roundedBox(min, max, round, rgb, segments, SmoothShape.FRONT_HIGHLIGHT, VILLAGER_SHINE))
        }
        part(floatArrayOf(-0.36f, -0.06f, -0.3f), floatArrayOf(0.36f, 0.12f, 0.46f), 0.08f, SOIL)
        // A slab with a well-rounded top and a plain name plate set into its face; no religious
        // sign (owner, 2026-12-08).
        part(floatArrayOf(-0.24f, 0.04f, -0.2f), floatArrayOf(0.24f, 0.84f, -0.06f), 0.065f, STONE, 3)
        part(floatArrayOf(-0.14f, 0.4f, -0.09f), floatArrayOf(0.14f, 0.62f, -0.035f), 0.02f, STONE_DARK, 1)
        return mesh
    }

    /** A small "Z", origin at its centre, facing +Z. */
    fun zzzMesh(): VoxelMesh = VoxelMesh().apply {
        box(floatArrayOf(-0.14f, 0.1f, -0.03f), floatArrayOf(0.14f, 0.15f, 0.03f), ZZZ, FLAT)
        box(floatArrayOf(-0.14f, -0.15f, -0.03f), floatArrayOf(0.14f, -0.1f, 0.03f), ZZZ, FLAT)
        box(floatArrayOf(-0.05f, -0.06f, -0.03f), floatArrayOf(0.05f, 0.06f, 0.03f), ZZZ, FLAT)
        box(floatArrayOf(0.03f, 0.04f, -0.03f), floatArrayOf(0.11f, 0.1f, 0.03f), ZZZ, FLAT)
        box(floatArrayOf(-0.11f, -0.1f, -0.03f), floatArrayOf(-0.03f, -0.04f, 0.03f), ZZZ, FLAT)
    }

    /** Speech bubble with three dots, origin at the tail tip, facing +Z. */
    fun bubbleMesh(): VoxelMesh = VoxelMesh().apply {
        box(floatArrayOf(-0.36f, 0.12f, -0.05f), floatArrayOf(0.36f, 0.5f, 0.05f), BUBBLE, FLAT)
        box(floatArrayOf(-0.3f, 0.08f, -0.05f), floatArrayOf(0.3f, 0.54f, 0.05f), BUBBLE, FLAT)
        box(floatArrayOf(-0.1f, 0f, -0.05f), floatArrayOf(0.04f, 0.12f, 0.05f), BUBBLE, FLAT)
        for (k in -1..1) {
            val x = k * 0.17f
            box(floatArrayOf(x - 0.05f, 0.26f, 0.05f), floatArrayOf(x + 0.05f, 0.36f, 0.07f), BUBBLE_DOT, FLAT)
        }
    }

    fun moonMesh(): VoxelMesh = moonMesh("werewolf_village_classic")

    fun moonMesh(ringId: String): VoxelMesh {
        val moon = com.ardeman.krida.core.progress.Cosmetics.werewolfVillagePalette(ringId).moon
        val crater = floatArrayOf(
            moon[0] * 0.88f,
            moon[1] * 0.88f,
            moon[2] * 0.88f,
        )
        return VoxelMesh().apply {
            box(floatArrayOf(-0.5f, -0.5f, -0.1f), floatArrayOf(0.5f, 0.5f, 0.1f), moon, FLAT)
            box(floatArrayOf(-0.62f, -0.3f, -0.1f), floatArrayOf(0.62f, 0.3f, 0.1f), moon, FLAT)
            box(floatArrayOf(-0.3f, -0.62f, -0.1f), floatArrayOf(0.3f, 0.62f, 0.1f), moon, FLAT)
            box(floatArrayOf(0.08f, 0.1f, 0.1f), floatArrayOf(0.26f, 0.26f, 0.12f), crater, FLAT)
            box(floatArrayOf(-0.3f, -0.24f, 0.1f), floatArrayOf(-0.16f, -0.1f, 0.12f), crater, FLAT)
        }
    }

    /** Stars across the back sky (world space). */
    fun starsMesh(): VoxelMesh = starsMesh("werewolf_village_classic")

    fun starsMesh(ringId: String): VoxelMesh {
        val star = com.ardeman.krida.core.progress.Cosmetics.werewolfVillagePalette(ringId).star
        return VoxelMesh().apply {
            // Kept low: the camera looks down, so the sky band is just above the far tree line.
            val spots = arrayOf(
                floatArrayOf(-6.5f, 1.2f), floatArrayOf(-4.2f, 1.9f), floatArrayOf(-2.4f, 1.0f),
                floatArrayOf(-0.6f, 2.1f), floatArrayOf(1.2f, 1.4f), floatArrayOf(2.9f, 2.2f),
                floatArrayOf(6.4f, 1.6f), floatArrayOf(-5.4f, 2.3f), floatArrayOf(0.4f, 0.8f),
                floatArrayOf(-3.3f, 2.4f), floatArrayOf(3.6f, 0.9f), floatArrayOf(7.2f, 2.3f),
            )
            spots.forEachIndexed { i, s ->
                val r = if (i % 3 == 0) 0.09f else 0.06f
                val y = s[1] * 0.7f
                box(floatArrayOf(s[0] - r, y - r, -9f), floatArrayOf(s[0] + r, y + r, -8.9f), star, FLAT)
            }
        }
    }

    /** Pairs of glowing eyes peeking from the tree line (no seat, never a role reveal). */
    fun eyesMesh(): VoxelMesh = VoxelMesh().apply {
        // In the gaps between pines and huts, just off the grass.
        val pairs = arrayOf(
            floatArrayOf(-0.2f, 0.6f, -4.7f), floatArrayOf(5.0f, 0.55f, 1.0f),
            floatArrayOf(-5.0f, 0.6f, 0.9f), floatArrayOf(3.2f, 0.65f, -3.7f),
        )
        for (p in pairs) {
            for (dx in floatArrayOf(-0.12f, 0.12f)) {
                box(
                    floatArrayOf(p[0] + dx - 0.06f, p[1] - 0.04f, p[2]),
                    floatArrayOf(p[0] + dx + 0.06f, p[1] + 0.04f, p[2] + 0.06f),
                    WOLF_EYE,
                    FLAT,
                )
            }
        }
    }

    /**
     * Menu card picture: a daytime discussion with six villagers, the Kepala desa, one
     * gravestone and a suspect ring on seat 2 (pass seat 2 as the focus). Roles are blank.
     */
    fun previewState(): WerewolfState = WerewolfState(
        players = 6,
        roles = List(6) { "" },
        alive = listOf(true, true, true, true, false, true),
        phase = WerewolfPhase.DISCUSS,
        day = 2,
        sheriff = 0,
    )

    const val PREVIEW_FOCUS = 2

    fun highlightRingMesh(): VoxelMesh = highlightRingMesh("werewolf_village_classic")

    fun highlightRingMesh(ringId: String): VoxelMesh {
        val ring = com.ardeman.krida.core.progress.Cosmetics.werewolfVillagePalette(ringId).ring
        val mesh = VoxelMesh()
        val t = 0.05f
        val o = 0.6f
        val i = 0.44f
        mesh.box(floatArrayOf(-o, 0.01f, -o), floatArrayOf(o, t, -i), ring, FLAT)
        mesh.box(floatArrayOf(-o, 0.01f, i), floatArrayOf(o, t, o), ring, FLAT)
        mesh.box(floatArrayOf(-o, 0.01f, -i), floatArrayOf(-i, t, i), ring, FLAT)
        mesh.box(floatArrayOf(i, 0.01f, -i), floatArrayOf(o, t, i), ring, FLAT)
        return mesh
    }
}
