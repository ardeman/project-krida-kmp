package com.ardeman.krida.penyusup

import android.view.TextureView
import com.ardeman.krida.congklak.GlbWriter
import com.ardeman.krida.core.games.PenyusupMarket
import com.ardeman.krida.core.games.PenyusupMarketAnimator
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_BOX
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_BUBBLE
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_CABIN
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_CARD
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_CONFETTI
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_HIGHLIGHT
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_KINDS
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_LAMPS_A
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_LAMPS_B
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_MASK
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_PAPER
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_SMOKE
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_SPOT
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_STAR
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_VILLAGER
import com.ardeman.krida.core.games.PenyusupMarketAnimator.Companion.NODE_WHEEL
import com.ardeman.krida.core.games.PenyusupPhase
import com.ardeman.krida.core.games.PenyusupState
import com.ardeman.krida.core.games.WerewolfVillage
import com.ardeman.krida.ui.VoxelStage
import com.google.android.filament.Camera
import com.google.android.filament.MaterialInstance
import java.nio.ByteBuffer
import kotlin.math.hypot

private object PenyusupGlb {
    fun build(): ByteBuffer {
        val glb = GlbWriter()
        glb.node(PenyusupMarket.GROUND_NAME, glb.mesh(PenyusupMarket.groundMesh()))
        glb.node(PenyusupMarket.WHEEL_NAME, glb.mesh(PenyusupMarket.wheelMesh()))
        glb.node(PenyusupMarket.LAMPS_A_NAME, glb.mesh(PenyusupMarket.lampsMesh(false)))
        glb.node(PenyusupMarket.LAMPS_B_NAME, glb.mesh(PenyusupMarket.lampsMesh(true)))
        glb.node(PenyusupMarket.BOX_NAME, glb.mesh(PenyusupMarket.boxMesh()))
        glb.node(PenyusupMarket.SPOT_NAME, glb.mesh(PenyusupMarket.spotMesh()))
        glb.node(PenyusupMarket.HIGHLIGHT_NAME, glb.mesh(PenyusupMarket.highlightMesh()))
        glb.node(PenyusupMarket.SMOKE_NAME, glb.mesh(PenyusupMarket.smokeMesh()))
        val card = glb.mesh(PenyusupMarket.cardMesh())
        val paper = glb.mesh(PenyusupMarket.paperMesh())
        val mask = glb.mesh(PenyusupMarket.maskMesh())
        val star = glb.mesh(PenyusupMarket.starMesh())
        val bubble = glb.mesh(WerewolfVillage.bubbleMesh())
        for (i in 0 until PenyusupMarket.MAX_SEATS) {
            glb.node(PenyusupMarket.villagerName(i), glb.mesh(WerewolfVillage.villagerMesh(i)))
            glb.node(PenyusupMarket.cardName(i), card)
            glb.node(PenyusupMarket.paperName(i), paper)
            glb.node(PenyusupMarket.maskName(i), mask)
            glb.node(PenyusupMarket.starName(i), star)
            glb.node(PenyusupMarket.bubbleName(i), bubble)
        }
        for (i in 0 until PenyusupMarket.CABINS) {
            glb.node(PenyusupMarket.cabinName(i), glb.mesh(PenyusupMarket.cabinMesh(i)))
        }
        for (i in 0 until PenyusupMarket.CONFETTI) {
            glb.node(PenyusupMarket.confettiName(i), glb.mesh(PenyusupMarket.confettiMesh(i)))
        }
        return glb.build()
    }
}

/**
 * Where a seat's name plate goes, in screen pixels: over the head, or under the feet in front.
 * [side] is −1 or 1 for the outermost seats, whose plates can move outward.
 */
data class SeatSpot(val x: Float, val y: Float, val below: Boolean, val side: Int)

/**
 * Filament night market for Penyusup. Fixed camera; every pose comes from the shared
 * [PenyusupMarketAnimator], this class copies matrices onto nodes and dims the lights.
 * Main thread only.
 */
class PenyusupRenderer(textureView: TextureView, private val reduceMotion: Boolean) :
    VoxelStage(textureView, PenyusupGlb.build()) {

    private var animator = newAnimator()
    private val nodes: Array<IntArray>
    private val ground = entity(PenyusupMarket.GROUND_NAME)

    /** Everything the market lamps light; darkens while the spotlight runs. */
    private val lit: MaterialInstance
    /** Lamps and light pools keep their own colour. */
    private val glow: MaterialInstance
    /** Whoever stands in the spotlight. */
    private val warm: MaterialInstance
    private var warmSeat = -1
    private var shade = -1f

    private var state: PenyusupState? = null
    private var me = -1

    /** True while the caught, escaped or win motion plays. */
    val beating: Boolean get() = animator.playing >= 0

    /** The last queued motion ended (or was skipped). */
    var onBeatEnded: (() -> Unit)? = null

    var onSpots: ((List<SeatSpot>) -> Unit)? = null

    init {
        fun each(name: (Int) -> String) = IntArray(PenyusupMarket.MAX_SEATS) { entity(name(it)) }
        nodes = Array(NODE_KINDS) { node ->
            when (node) {
                NODE_VILLAGER -> each(PenyusupMarket::villagerName)
                NODE_CARD -> each(PenyusupMarket::cardName)
                NODE_PAPER -> each(PenyusupMarket::paperName)
                NODE_MASK -> each(PenyusupMarket::maskName)
                NODE_BUBBLE -> each(PenyusupMarket::bubbleName)
                NODE_STAR -> each(PenyusupMarket::starName)
                NODE_CABIN -> each(PenyusupMarket::cabinName)
                NODE_CONFETTI -> each(PenyusupMarket::confettiName)
                NODE_WHEEL -> intArrayOf(entity(PenyusupMarket.WHEEL_NAME))
                NODE_LAMPS_A -> intArrayOf(entity(PenyusupMarket.LAMPS_A_NAME))
                NODE_LAMPS_B -> intArrayOf(entity(PenyusupMarket.LAMPS_B_NAME))
                NODE_BOX -> intArrayOf(entity(PenyusupMarket.BOX_NAME))
                NODE_SPOT -> intArrayOf(entity(PenyusupMarket.SPOT_NAME))
                NODE_HIGHLIGHT -> intArrayOf(entity(PenyusupMarket.HIGHLIGHT_NAME))
                NODE_SMOKE -> intArrayOf(entity(PenyusupMarket.SMOKE_NAME))
                else -> IntArray(0)
            }
        }
        val rm = engine.renderableManager
        val source = rm.getMaterialInstanceAt(rm.getInstance(ground), 0)
        lit = MaterialInstance.duplicate(source, "lit")
        glow = MaterialInstance.duplicate(source, "glow").also { tint(it, 1f, 1f, 1f) }
        warm = MaterialInstance.duplicate(source, "warm").also { tint(it, 1f, 0.9f, 0.74f) }
        paint(ground, lit)
        nodes.forEachIndexed { node, entities ->
            val own = node == NODE_LAMPS_A || node == NODE_LAMPS_B || node == NODE_SPOT || node == NODE_HIGHLIGHT
            entities.forEach { paint(it, if (own) glow else lit) }
        }
        setTransform(ground, IDENTITY)
        place()
    }

    private fun newAnimator() = PenyusupMarketAnimator().also { if (reduceMotion) it.skipBeat() }

    private fun tint(paint: MaterialInstance, r: Float, g: Float, b: Float) =
        paint.setParameter("baseColorFactor", r, g, b, 1f)

    private fun paint(entity: Int, paint: MaterialInstance) {
        val rm = engine.renderableManager
        rm.setMaterialInstanceAt(rm.getInstance(entity), 0, paint)
    }

    /** Shows this player's view of the game; [focusSeat] gets a ground ring. */
    fun applyBoard(next: PenyusupState, mySeat: Int, focusSeat: Int?) {
        // A new match starts clean, so a skip only lasts for the match it was tapped in.
        if (state?.phase == PenyusupPhase.FINISHED && next.phase != PenyusupPhase.FINISHED) animator = newAnimator()
        state = next
        me = mySeat
        animator.applyState(next, mySeat, focusSeat ?: -1)
        place()
        projectSpots()
        invalidate()
    }

    /** A quick-talk line: the speaker hops, everyone turns to look. */
    fun claim(seat: Int, target: Int?) {
        animator.claim(seat, target ?: -1)
        invalidate()
    }

    fun skipBeat() {
        if (!animator.skipBeat()) return
        place()
        invalidate()
        onBeatEnded?.invoke()
    }

    fun projectSpots() {
        val n = state?.players ?: return
        onSpots?.invoke(
            List(n) { seat ->
                val p = PenyusupMarket.seatPos(seat, n, me)
                // Plates over the front row would hide the faces behind it.
                val below = p[2] > PenyusupMarket.RING_RADIUS * 0.4f
                val at = if (below) p else PenyusupMarket.seatLabelAnchor(seat, n, me)
                val s = project(at[0], at[1], at[2])
                val edge = PenyusupMarket.RING_RADIUS * 0.8f
                SeatSpot(s[0], s[1], below, if (below) 0 else if (p[0] < -edge) -1 else if (p[0] > edge) 1 else 0)
            },
        )
    }

    override fun step(dt: Float): Boolean {
        val ended = animator.step(dt)
        place()
        if (ended) onBeatEnded?.invoke()
        // The wheel, the lamps and the idle bob never stop.
        return true
    }

    private fun place() {
        nodes.forEachIndexed { node, entities ->
            entities.forEachIndexed { i, entity ->
                val on = animator.visible(node, i)
                show(entity, on)
                if (on) setTransform(entity, animator.matrix(node, i))
            }
        }
        light()
    }

    private fun light() {
        if (animator.gloom != shade) {
            shade = animator.gloom
            val k = 1f - 0.8f * shade
            tint(lit, k, k, k)
        }
        // Whoever the light is on glows, whether or not it will stop there.
        val n = state?.players ?: 0
        val spot = if (animator.visible(NODE_SPOT, 0)) animator.matrix(NODE_SPOT, 0) else null
        val seat = if (spot == null) -1 else (0 until n).firstOrNull {
            val p = PenyusupMarket.seatPos(it, n, me)
            hypot(p[0] - spot[12], p[2] - spot[14]) < 0.6f
        } ?: -1
        if (seat == warmSeat) return
        if (warmSeat >= 0) for (node in WORN) paint(nodes[node][warmSeat], lit)
        if (seat >= 0) for (node in WORN) paint(nodes[node][seat], warm)
        warmSeat = seat
    }

    override fun onResize() {
        val eye = PenyusupMarket.cameraEye
        val target = PenyusupMarket.cameraTarget
        camera.lookAt(
            eye[0].toDouble(), eye[1].toDouble(), eye[2].toDouble(),
            target[0].toDouble(), target[1].toDouble(), target[2].toDouble(),
            0.0, 1.0, 0.0,
        )
        val aspect = width.toDouble() / height.coerceAtLeast(1)
        camera.setShift(0.0, 0.0)
        // Narrow panels keep the whole ring: widen the vertical FOV so the ring's width fits.
        val fov = PenyusupMarket.CAMERA_VERTICAL_FOV_DEGREES.toDouble() * if (aspect < 1.25) 1.25 / aspect else 1.0
        camera.setProjection(fov.coerceAtMost(70.0), aspect, 0.5, 80.0, Camera.Fov.VERTICAL)
        projectSpots()
    }

    override fun onDestroy() {
        listOf(lit, glow, warm).forEach(engine::destroyMaterialInstance)
    }

    private companion object {
        val WORN = intArrayOf(NODE_VILLAGER, NODE_MASK)
        val IDENTITY = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f,
        )
    }
}
