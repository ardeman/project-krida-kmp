package com.ardeman.krida.werewolf

import android.view.TextureView
import com.ardeman.krida.congklak.GlbWriter
import com.ardeman.krida.core.games.WerewolfVillage
import com.ardeman.krida.ui.VoxelStage
import com.google.android.filament.Camera
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

object WerewolfGlb {
    fun villager(seat: Int) = WerewolfVillage.villagerName(seat)
    fun dead(seat: Int) = "dead$seat"
    fun badge(seat: Int) = WerewolfVillage.badgeName(seat)

    fun build(): ByteBuffer {
        val glb = GlbWriter()
        glb.node(WerewolfVillage.GROUND_NAME, glb.mesh(WerewolfVillage.groundMesh()))
        glb.node(WerewolfVillage.MOON_NAME, glb.mesh(WerewolfVillage.moonMesh()))
        glb.node(WerewolfVillage.HIGHLIGHT_NAME, glb.mesh(WerewolfVillage.highlightRingMesh()))
        val deadMesh = glb.mesh(WerewolfVillage.villagerMesh(0, dead = true))
        val badgeMesh = glb.mesh(WerewolfVillage.badgeMesh())
        for (seat in 0 until WerewolfVillage.MAX_SEATS) {
            glb.node(villager(seat), glb.mesh(WerewolfVillage.villagerMesh(seat)))
            glb.node(dead(seat), deadMesh)
            glb.node(badge(seat), badgeMesh)
        }
        return glb.build()
    }
}

enum class WerewolfBeat {
    Night, Dawn, Lynch, WinTown, WinWolves
}

/**
 * Filament village ring for werewolf. Fixed wide camera; short phase beats on the same cast.
 * Main thread only.
 */
class WerewolfRenderer(textureView: TextureView) : VoxelStage(textureView, WerewolfGlb.build()) {

    private val ground = entity(WerewolfVillage.GROUND_NAME)
    private val moon = entity(WerewolfVillage.MOON_NAME)
    private val highlight = entity(WerewolfVillage.HIGHLIGHT_NAME)
    private val alive = IntArray(WerewolfVillage.MAX_SEATS) { entity(WerewolfGlb.villager(it)) }
    private val dead = IntArray(WerewolfVillage.MAX_SEATS) { entity(WerewolfGlb.dead(it)) }
    private val badges = IntArray(WerewolfVillage.MAX_SEATS) { entity(WerewolfGlb.badge(it)) }

    private var seatCount = 5
    private var aliveFlags = BooleanArray(WerewolfVillage.MAX_SEATS) { true }
    private var sheriff: Int? = null
    private var mySeat = 0
    private var highlightSeat: Int? = null
    private var night = false

    private var beat: WerewolfBeat? = null
    private var beatElapsed = 0f
    private var beatSinks = emptySet<Int>()
    private var time = 0f
    private var huddle = 1f
    private var targetHuddle = 1f
    private var moonY = 14f
    private var targetMoonY = -4f

    /** True while a Night / Dawn / Lynch / win motion is playing. */
    val beating: Boolean get() = beat != null

    var onBeatEnded: (() -> Unit)? = null

    init {
        setTransform(ground, identity())
        show(moon, false)
        show(highlight, false)
        for (i in alive.indices) {
            show(alive[i], false)
            show(dead[i], false)
            show(badges[i], false)
        }
        placeMoon()
    }

    /**
     * Syncs the ring to the public board: who is alive, Kepala desa, night lighting, and an
     * optional ground ring under [focusSeat] (vote target / self).
     */
    fun applyBoard(
        players: Int,
        alive: List<Boolean>,
        sheriffSeat: Int?,
        me: Int,
        isNight: Boolean,
        focusSeat: Int?,
    ) {
        seatCount = players.coerceIn(2, WerewolfVillage.MAX_SEATS)
        for (i in 0 until WerewolfVillage.MAX_SEATS) {
            // Seats mid-sink stay upright until the beat finishes.
            aliveFlags[i] = if (beat != null && i in beatSinks) {
                true
            } else {
                alive.getOrElse(i) { false }
            }
        }
        sheriff = sheriffSeat
        mySeat = me
        highlightSeat = focusSeat
        night = isNight
        if (beat == null) {
            targetHuddle = if (isNight) WerewolfVillage.HUDDLE else 1f
            targetMoonY = if (isNight) 7.2f else -4f
            huddle = targetHuddle
            moonY = targetMoonY
        }
        layout()
        invalidate()
    }

    /** Starts a ~2 s beat, or no-ops if one is already running. */
    fun playBeat(kind: WerewolfBeat, sinkSeats: Collection<Int> = emptyList()) {
        if (beat != null) return
        beat = kind
        beatElapsed = 0f
        beatSinks = sinkSeats.toSet()
        for (seat in beatSinks) {
            if (seat in aliveFlags.indices) aliveFlags[seat] = true
        }
        when (kind) {
            WerewolfBeat.Night -> {
                night = true
                targetHuddle = WerewolfVillage.HUDDLE
                targetMoonY = 7.2f
            }
            WerewolfBeat.Dawn -> {
                night = false
                targetHuddle = 1f
                targetMoonY = -4f
            }
            WerewolfBeat.Lynch -> Unit
            WerewolfBeat.WinTown, WerewolfBeat.WinWolves -> {
                night = false
                targetHuddle = 1f
                targetMoonY = -4f
            }
        }
        layout(beatProgress = 0f)
        invalidate()
    }

    fun skipBeat() {
        if (beat == null) return
        finishBeat()
    }

    private fun finishBeat() {
        beat = null
        beatElapsed = 0f
        huddle = targetHuddle
        moonY = targetMoonY
        for (seat in beatSinks) {
            if (seat in aliveFlags.indices) aliveFlags[seat] = false
        }
        beatSinks = emptySet()
        layout()
        invalidate()
        onBeatEnded?.invoke()
    }

    override fun step(dt: Float): Boolean {
        time += dt
        var moving = false

        val dh = targetHuddle - huddle
        if (kotlin.math.abs(dh) > 0.001f) {
            huddle += dh * (1f - kotlin.math.exp(-dt * 4f))
            moving = true
        } else {
            huddle = targetHuddle
        }
        val dm = targetMoonY - moonY
        if (kotlin.math.abs(dm) > 0.01f) {
            moonY += dm * (1f - kotlin.math.exp(-dt * 3f))
            moving = true
        } else {
            moonY = targetMoonY
        }
        placeMoon()

        val b = beat
        if (b != null) {
            beatElapsed += dt
            moving = true
            if (beatElapsed >= WerewolfVillage.BEAT_SECONDS) {
                finishBeat()
            } else {
                layout(beatProgress = (beatElapsed / WerewolfVillage.BEAT_SECONDS).coerceIn(0f, 1f))
            }
        } else {
            layout()
            // Idle sway keeps a light redraw while anyone is alive.
            if (aliveFlags.any { it }) moving = true
        }
        return moving
    }

    private fun layout(beatProgress: Float = 1f) {
        val t = beatProgress
        for (seat in 0 until WerewolfVillage.MAX_SEATS) {
            val inGame = seat < seatCount
            if (!inGame) {
                show(alive[seat], false)
                show(dead[seat], false)
                show(badges[seat], false)
                continue
            }
            val pos = WerewolfVillage.seatPos(seat, seatCount, huddle)
            val living = aliveFlags[seat]
            val sinking = seat in beatSinks
            val sink = when {
                sinking -> easeIn(t)
                !living -> 1f
                else -> 0f
            }
            val sway = if (living && sink < 0.5f && beat == null) {
                sin(time * 2.2f + seat * 1.7f) * 0.04f
            } else 0f
            val winLift = when (beat) {
                WerewolfBeat.WinTown, WerewolfBeat.WinWolves ->
                    if (living) sin(t * PI.toFloat()) * 0.55f else 0f
                else -> 0f
            }
            val y = -1.05f * sink + sway + winLift
            val scaleY = 1f - 0.55f * sink
            val scaleXZ = 1f + when (beat) {
                WerewolfBeat.Lynch -> if (sinking) 0.15f * (1f - t) else -0.05f * sin(t * PI.toFloat())
                WerewolfBeat.WinTown, WerewolfBeat.WinWolves -> if (living) 0.12f * sin(t * PI.toFloat()) else 0f
                else -> 0f
            }
            val selfBump = if (seat == mySeat && living) 1.06f else 1f
            val sx = (1f + scaleXZ) * selfBump
            val sy = scaleY * selfBump
            val sz = (1f + scaleXZ) * selfBump
            val matrix = scaledAt(pos[0], y, pos[2], sx, sy, sz)
            val showDead = sink > 0.55f
            show(alive[seat], !showDead)
            show(dead[seat], showDead)
            setTransform(if (showDead) dead[seat] else alive[seat], matrix)
            val showBadge = sheriff == seat && living && sink < 0.55f
            show(badges[seat], showBadge)
            if (showBadge) setTransform(badges[seat], matrix)
        }

        val focus = highlightSeat
        if (focus != null && focus < seatCount && aliveFlags.getOrElse(focus) { false }) {
            val p = WerewolfVillage.seatPos(focus, seatCount, huddle)
            setTransform(highlight, translation(p[0], 0.03f, p[2]))
            show(highlight, true)
        } else {
            show(highlight, false)
        }
    }

    private fun placeMoon() {
        val visible = moonY > 0f
        show(moon, visible)
        if (visible) setTransform(moon, translation(3.8f, moonY, -2.2f))
    }

    override fun onResize() {
        val eye = WerewolfVillage.cameraEye
        val target = WerewolfVillage.cameraTarget
        camera.lookAt(
            eye[0].toDouble(), eye[1].toDouble(), eye[2].toDouble(),
            target[0].toDouble(), target[1].toDouble(), target[2].toDouble(),
            0.0, 1.0, 0.0,
        )
        val aspect = width.toDouble() / height.coerceAtLeast(1)
        camera.setShift(0.0, 0.0)
        camera.setProjection(
            WerewolfVillage.CAMERA_VERTICAL_FOV_DEGREES.toDouble(),
            aspect,
            0.5,
            80.0,
            Camera.Fov.VERTICAL,
        )
    }

    private fun easeIn(t: Float): Float = t * t

    private fun identity() = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 0f, 0f, 1f,
    )

    private fun translation(x: Float, y: Float, z: Float) = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        x, y, z, 1f,
    )

    private fun scaledAt(x: Float, y: Float, z: Float, sx: Float, sy: Float, sz: Float) = floatArrayOf(
        sx, 0f, 0f, 0f,
        0f, sy, 0f, 0f,
        0f, 0f, sz, 0f,
        x, y, z, 1f,
    )
}
