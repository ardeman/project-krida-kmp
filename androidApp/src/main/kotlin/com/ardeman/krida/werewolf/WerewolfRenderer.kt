package com.ardeman.krida.werewolf

import com.ardeman.krida.ui.SeatSpot
import android.view.TextureView
import com.ardeman.krida.congklak.GlbWriter
import com.ardeman.krida.core.games.WerewolfState
import com.ardeman.krida.core.games.WerewolfVillage
import com.ardeman.krida.core.games.WerewolfVillageAnimator
import com.ardeman.krida.core.games.WerewolfVillageAnimator.Companion.NODE_BADGE
import com.ardeman.krida.core.games.WerewolfVillageAnimator.Companion.NODE_BUBBLE
import com.ardeman.krida.core.games.WerewolfVillageAnimator.Companion.NODE_EYES
import com.ardeman.krida.core.games.WerewolfVillageAnimator.Companion.NODE_FLAME
import com.ardeman.krida.core.games.WerewolfVillageAnimator.Companion.NODE_GRAVE
import com.ardeman.krida.core.games.WerewolfVillageAnimator.Companion.NODE_HIGHLIGHT
import com.ardeman.krida.core.games.WerewolfVillageAnimator.Companion.NODE_MOON
import com.ardeman.krida.core.games.WerewolfVillageAnimator.Companion.NODE_STARS
import com.ardeman.krida.core.games.WerewolfVillageAnimator.Companion.NODE_VILLAGER
import com.ardeman.krida.core.games.WerewolfVillageAnimator.Companion.NODE_ZZZ
import com.ardeman.krida.ui.VoxelStage
import com.google.android.filament.Camera
import java.nio.ByteBuffer

object WerewolfGlb {
    fun build(colors: List<Int>): ByteBuffer {
        val ringId = com.ardeman.krida.cosmetics.CosmeticsStore.equipped(
            com.ardeman.krida.core.progress.Cosmetics.Slot.WEREWOLF_RING,
        )
        val glb = GlbWriter()
        glb.node(WerewolfVillage.GROUND_NAME, glb.mesh(WerewolfVillage.groundMesh()))
        glb.node(WerewolfVillage.FLAME_NAME, glb.mesh(WerewolfVillage.flameMesh(ringId)))
        glb.node(WerewolfVillage.MOON_NAME, glb.mesh(WerewolfVillage.moonMesh(ringId)))
        glb.node(WerewolfVillage.STARS_NAME, glb.mesh(WerewolfVillage.starsMesh(ringId)))
        glb.node(WerewolfVillage.EYES_NAME, glb.mesh(WerewolfVillage.eyesMesh()))
        glb.node(WerewolfVillage.HIGHLIGHT_NAME, glb.mesh(WerewolfVillage.highlightRingMesh(ringId)))
        val badge = glb.mesh(WerewolfVillage.badgeMesh())
        val grave = glb.mesh(WerewolfVillage.graveMesh())
        val zzz = glb.mesh(WerewolfVillage.zzzMesh())
        val bubble = glb.mesh(WerewolfVillage.bubbleMesh())
        for (seat in 0 until WerewolfVillage.MAX_SEATS) {
            glb.node(WerewolfVillage.villagerName(seat), glb.mesh(WerewolfVillage.villagerMesh(colors.getOrElse(seat) { seat })))
            glb.node(WerewolfVillage.badgeName(seat), badge)
            glb.node(WerewolfVillage.graveName(seat), grave)
            glb.node(WerewolfVillage.zzzName(seat), zzz)
            glb.node(WerewolfVillage.bubbleName(seat), bubble)
        }
        return glb.build()
    }
}

enum class WerewolfBeat(val id: Int) {
    Night(WerewolfVillageAnimator.BEAT_NIGHT),
    Dawn(WerewolfVillageAnimator.BEAT_DAWN),
    Lynch(WerewolfVillageAnimator.BEAT_LYNCH),
    WinTown(WerewolfVillageAnimator.BEAT_WIN_TOWN),
    WinWolves(WerewolfVillageAnimator.BEAT_WIN_WOLVES),
}

/**
 * Filament village for werewolf. Fixed camera; every pose comes from the shared
 * [WerewolfVillageAnimator], this class only copies matrices onto nodes. Main thread only.
 */
class WerewolfRenderer(textureView: TextureView, colors: List<Int> = emptyList()) :
    VoxelStage(textureView, WerewolfGlb.build(colors)) {

    private val animator = WerewolfVillageAnimator()
    private val seats = WerewolfVillage.MAX_SEATS
    private val perSeat = Array(NODE_BUBBLE + 1) { IntArray(seats) }
    private val single = IntArray(WerewolfVillageAnimator.NODE_KINDS)

    /** True while a Night / Dawn / Lynch / win motion is playing. */
    val beating: Boolean get() = animator.beating

    var onBeatEnded: (() -> Unit)? = null

    /** Screen pixels (origin top-left) for each seat's HUD nameplate anchor. */
    var onLabelsProjected: ((List<SeatSpot>) -> Unit)? = null

    private var labelSeatCount = 0

    init {
        for (seat in 0 until seats) {
            perSeat[NODE_VILLAGER][seat] = entity(WerewolfVillage.villagerName(seat))
            perSeat[NODE_BADGE][seat] = entity(WerewolfVillage.badgeName(seat))
            perSeat[NODE_GRAVE][seat] = entity(WerewolfVillage.graveName(seat))
            perSeat[NODE_ZZZ][seat] = entity(WerewolfVillage.zzzName(seat))
            perSeat[NODE_BUBBLE][seat] = entity(WerewolfVillage.bubbleName(seat))
        }
        single[NODE_FLAME] = entity(WerewolfVillage.FLAME_NAME)
        single[NODE_MOON] = entity(WerewolfVillage.MOON_NAME)
        single[NODE_STARS] = entity(WerewolfVillage.STARS_NAME)
        single[NODE_EYES] = entity(WerewolfVillage.EYES_NAME)
        single[NODE_HIGHLIGHT] = entity(WerewolfVillage.HIGHLIGHT_NAME)
        setTransform(entity(WerewolfVillage.GROUND_NAME), IDENTITY)
        place()
    }

    /** Syncs the village to the public board; [focusSeat] gets a ground ring. */
    fun applyBoard(state: WerewolfState, me: Int, focusSeat: Int?) {
        labelSeatCount = state.players.coerceIn(2, seats)
        animator.applyState(state, me, focusSeat ?: -1)
        place()
        projectLabels()
        invalidate()
    }

    /** World seat heads → screen pixels for the Compose nameplate overlay. */
    fun projectLabels() {
        val n = labelSeatCount
        if (n < 2) {
            onLabelsProjected?.invoke(emptyList())
            return
        }
        onLabelsProjected?.invoke(
            List(n) { seat ->
                val p = WerewolfVillage.seatPos(seat, n)
                // Plates over the front row would hide the villagers behind it.
                val below = p[2] > WerewolfVillage.RING_RADIUS * 0.4f
                val at = if (below) p else WerewolfVillage.seatLabelAnchor(seat, n)
                val s = project(at[0], at[1], at[2])
                val edge = WerewolfVillage.RING_RADIUS * 0.8f
                SeatSpot(s[0], s[1], below, if (below) 0 else if (p[0] < -edge) -1 else if (p[0] > edge) 1 else 0)
            },
        )
    }

    /** A claim chip: the speaker hops with a bubble, everyone turns to look. */
    fun claim(seat: Int, target: Int?) {
        animator.claim(seat, target ?: -1)
        invalidate()
    }

    /** Starts a beat, or no-ops if one is already running. */
    fun playBeat(kind: WerewolfBeat, sinkSeats: Collection<Int> = emptyList()) {
        animator.playBeat(kind.id, sinkSeats.toList())
        place()
        invalidate()
    }

    fun skipBeat() {
        if (animator.skipBeat()) {
            place()
            invalidate()
            onBeatEnded?.invoke()
        }
    }

    override fun step(dt: Float): Boolean {
        val ended = animator.step(dt)
        place()
        if (ended) onBeatEnded?.invoke()
        // Fire flicker, idle bob and Zzz keep the village alive every frame.
        return true
    }

    private fun place() {
        for (node in NODE_VILLAGER..NODE_BUBBLE) {
            for (seat in 0 until seats) put(perSeat[node][seat], node, seat)
        }
        for (node in NODE_FLAME..NODE_HIGHLIGHT) put(single[node], node, 0)
    }

    private fun put(entity: Int, node: Int, seat: Int) {
        val on = animator.visible(node, seat)
        show(entity, on)
        if (on) setTransform(entity, animator.matrix(node, seat))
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
        // Narrow panels keep the whole ring: widen the vertical FOV so the ring's width fits.
        val fov = WerewolfVillage.CAMERA_VERTICAL_FOV_DEGREES.toDouble() * if (aspect < 1.25) 1.25 / aspect else 1.0
        camera.setProjection(fov.coerceAtMost(70.0), aspect, 0.5, 80.0, Camera.Fov.VERTICAL)
        projectLabels()
    }

    private companion object {
        val IDENTITY = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f,
        )
    }
}
