package com.ardeman.krida.core.games

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Every motion of the Penyusup market ([PenyusupMarket]), so Filament and RealityKit only copy
 * matrices onto nodes. Main thread only; no clocks (the host passes frame time to [step]).
 *
 * Give it each new state with [applyState]. It works out the motions itself: cards while
 * looking, a hop per clue, a paper per vote, and the beats for a caught impostor, an escape and
 * the match win. Each frame call [step], then read [visible] and [matrix] for every node.
 * Matrices are column-major 4×4.
 *
 * It must never give the impostor away: [PenyusupState.impostor] is read only once the round is
 * decided, and a vote's target is never read at all.
 */
class PenyusupMarketAnimator {
    companion object {
        const val BEAT_CAUGHT = 0
        const val BEAT_ESCAPED = 1
        const val BEAT_WIN = 2

        /** Indexed nodes: per seat, then cabins and confetti by index. */
        const val NODE_VILLAGER = 0
        const val NODE_CARD = 1
        const val NODE_PAPER = 2
        const val NODE_MASK = 3
        const val NODE_BUBBLE = 4
        const val NODE_STAR = 5
        const val NODE_CABIN = 6
        const val NODE_CONFETTI = 7

        /** Single nodes (index ignored). */
        const val NODE_WHEEL = 8
        const val NODE_LAMPS_A = 9
        const val NODE_LAMPS_B = 10
        const val NODE_BOX = 11
        const val NODE_SPOT = 12
        const val NODE_HIGHLIGHT = 13
        const val NODE_SMOKE = 14
        const val NODE_KINDS = 15

        /** How long a clue or quick talk keeps heads turned to the speaker. */
        const val TALK_SECONDS = 2.5f
        const val PAPER_SECONDS = 0.6f

        fun beatSeconds(kind: Int): Float = if (kind == BEAT_ESCAPED) 3f else 4f

        private const val SPOT_STOP = 2.2f
        private const val MASK_POP = 2.7f
        private const val VANISH = 1.5f
        /** Farthest a head turns from the camera, so faces stay in view. */
        private const val MAX_TURN = 1.15f
        private const val SEATS = PenyusupMarket.MAX_SEATS
        private const val PI_F = PI.toFloat()
    }

    private var state: PenyusupState? = null
    private var count = 5
    private var me = -1
    private var focus = -1
    private var skipAll = false

    private var beat = -1
    private var beatTime = 0f
    private val queue = ArrayList<Int>()

    private var time = 0f
    private var speaker = -1
    private var talkTarget = -1
    private var talkAge = 99f
    /** True when the speaker used a quick-talk chip (3D dots) and not a clue (native text). */
    private var dots = false
    private val card = FloatArray(SEATS)
    private val yaw = FloatArray(SEATS)
    private val paperAge = FloatArray(SEATS) { 99f }

    private val matrices = FloatArray(NODE_KINDS * SEATS * 16)
    private val shown = BooleanArray(NODE_KINDS * SEATS)

    /** The beat playing now, or −1. */
    val playing: Int get() = beat

    /** 0 = normal market light, 1 = darkest; the renderer dims its lights by this. */
    var gloom: Float = 0f
        private set

    /** Seat whose clue text should show in a native bubble above it, or −1. */
    val clueSeat: Int get() = if (speaker >= 0 && !dots && talkAge < TALK_SECONDS && beat < 0) speaker else -1

    /** Shows [next], this seat's own view. [focusSeat] gets the ground ring; −1 hides it. */
    fun applyState(next: PenyusupState, mySeat: Int, focusSeat: Int) {
        val before = state
        state = next
        count = next.players.coerceIn(2, SEATS)
        me = mySeat
        focus = focusSeat
        if (before == null || before.players != next.players) {
            // First board, or a rejoin: settle at once, no motion for what already happened.
            for (i in 0 until SEATS) {
                card[i] = 0f
                yaw[i] = restYaw(i)
                paperAge[i] = 99f
            }
            talkAge = 99f
            queue.clear()
            beat = -1
        } else if (before != next) {
            react(before, next)
        }
        compute(0f)
    }

    private fun react(before: PenyusupState, next: PenyusupState) {
        if (next.round != before.round) {
            talkAge = 99f
            queue.clear()
            beat = -1
        } else if (next.clues.size > before.clues.size) {
            say(next.clues.last().seat, -1, false)
        }
        val voting = before.phase == PenyusupPhase.VOTE || before.phase == PenyusupPhase.REVOTE
        if (voting && next.round == before.round) {
            // The last vote may already have opened the next phase, which clears a tied vote.
            val closed = next.phase != before.phase
            for (i in 0 until count) if (!before.hasVoted(i) && (closed || next.hasVoted(i))) paperAge[i] = 0f
        }
        if (before.caught == null && next.caught != null) start(if (next.caught) BEAT_CAUGHT else BEAT_ESCAPED)
        if (before.phase != PenyusupPhase.FINISHED && next.phase == PenyusupPhase.FINISHED) start(BEAT_WIN)
    }

    /** A quick-talk chip from [seat] (about [target], or −1): they hop, others turn to them. */
    fun claim(seat: Int, target: Int) {
        if (seat in 0 until count) say(seat, target, true)
    }

    private fun say(seat: Int, target: Int, quick: Boolean) {
        speaker = seat
        talkTarget = if (target in 0 until count && target != seat) target else -1
        talkAge = 0f
        dots = quick
    }

    private fun start(kind: Int) {
        if (skipAll) return
        if (beat < 0) {
            beat = kind
            beatTime = 0f
        } else {
            queue.add(kind)
        }
    }

    /**
     * Ends the beat now and leaves out later ones this match (one tap, as in Werewolf). Call it
     * at the start for the system's reduced-motion setting. Returns true if one was playing.
     */
    fun skipBeat(): Boolean {
        skipAll = true
        queue.clear()
        if (beat < 0) return false
        beat = -1
        compute(0f)
        return true
    }

    /** Advances [dt] seconds. Returns true when the last waiting beat finished on this frame. */
    fun step(dt: Float): Boolean {
        val d = dt.coerceIn(0f, 0.05f)
        time += d
        talkAge += d
        for (i in 0 until SEATS) paperAge[i] += d
        var ended = false
        if (beat >= 0) {
            beatTime += d
            if (beatTime >= beatSeconds(beat)) {
                beat = if (queue.isEmpty()) -1 else queue.removeAt(0)
                beatTime = 0f
                ended = beat < 0
            }
        }
        compute(d)
        return ended
    }

    fun visible(node: Int, index: Int): Boolean = shown[slot(node, index)]

    /** Column-major 4×4 for [node] (and [index] for indexed nodes). */
    fun matrix(node: Int, index: Int): FloatArray {
        val base = slot(node, index) * 16
        return matrices.copyOfRange(base, base + 16)
    }

    private fun slot(node: Int, index: Int): Int =
        node.coerceIn(0, NODE_KINDS - 1) * SEATS + if (node < NODE_WHEEL) index.coerceIn(0, SEATS - 1) else 0

    private fun cardUp(s: PenyusupState, seat: Int) = s.phase == PenyusupPhase.LOOK && !s.isReady(seat)

    private fun decided(s: PenyusupState) =
        s.phase == PenyusupPhase.GUESS || s.phase == PenyusupPhase.RESULT || s.phase == PenyusupPhase.FINISHED

    private fun compute(dt: Float) {
        val s = state ?: return
        shown.fill(false)
        // The one place that reads the impostor.
        val impostor = if (decided(s)) s.impostor else -1
        val t = beatTime
        val leaders = if (beat == BEAT_WIN) s.leaders() else emptyList()
        for (i in 0 until count) player(i, s, impostor, t, i in leaders, dt)
        papers()
        lights(impostor, t)
        scenery(t)
    }

    private fun player(i: Int, s: PenyusupState, impostor: Int, t: Float, winner: Boolean, dt: Float) {
        val home = PenyusupMarket.seatPos(i, count, me)
        val hidden = i == impostor
        val caught = beat == BEAT_CAUGHT
        val escaped = beat == BEAT_ESCAPED

        card[i] = approach(card[i], if (cardUp(s, i)) 1f else 0f, dt, 7f)
        yaw[i] = approachAngle(yaw[i], faceTarget(i, home, impostor, t), dt, 7f)

        val phase = time * 2.4f + i * 1.7f
        var y = sin(phase) * 0.03f
        var lean = 0f
        var turn = 0f
        var scale = if (i == me) 1.06f else 1f
        var squash = 1f + sin(phase + 1.2f) * 0.02f
        if (i == speaker && talkAge < 0.7f && beat < 0) y += abs(sin(talkAge / 0.35f * PI_F)) * 0.32f
        // A small bow while the paper leaves the hand.
        if (paperAge[i] < PAPER_SECONDS) lean = 0.2f * sin(paperAge[i] / PAPER_SECONDS * PI_F)
        if (caught) {
            if (hidden) {
                if (t in SPOT_STOP..MASK_POP) turn = sin(t * 50f) * 0.06f
                if (t > 3.2f) lean = 0.3f * ease((t - 3.2f) / 0.5f)
            } else if (t > MASK_POP) {
                val gasp = sin(((t - MASK_POP) / 0.8f).coerceIn(0f, 1f) * PI_F)
                lean = -0.16f * gasp
                if (t > 3.4f) y += abs(sin((t - 3.4f) * 6f + i)) * 0.2f
            }
        }
        if (escaped) {
            if (hidden) {
                if (t in 0.9f..VANISH) y += abs(sin((t - 0.9f) / 0.3f * PI_F)) * 0.25f
                scale *= 1f - ease((t - VANISH) / 0.2f)
            } else if (t > VANISH) {
                lean = -0.16f * sin(((t - VANISH) / 0.9f).coerceIn(0f, 1f) * PI_F)
            }
        }
        if (beat == BEAT_WIN) {
            if (winner) {
                y += abs(sin(t * 5f + i * 0.6f)) * 0.6f
                squash = 1f
            } else {
                lean = 0.07f * sin(t * 8f + i)
            }
        }

        // An escaped impostor stays away until the next round is dealt.
        val gone = hidden && s.phase == PenyusupPhase.RESULT && s.caught == false && !escaped
        if (gone || scale < 0.02f) return

        val look = yaw[i] + turn
        put(NODE_VILLAGER, i, home[0], y, home[2], look, lean, 0f, scale, scale * squash, scale)
        if (card[i] > 0.02f) {
            val u = ease(card[i])
            val p = transform(home[0], y, home[2], look, lean, 0f, 0.4f + 0.36f * u, 0.4f)
            put(NODE_CARD, i, p[0], p[1], p[2], look, -0.12f, 0f, u, u, u)
        }
        if (hidden) mask(i, home, y, look, lean, scale, t)
        if (i == speaker && dots && talkAge < TALK_SECONDS && beat < 0) {
            val k = pop(talkAge, TALK_SECONDS)
            put(NODE_BUBBLE, i, home[0] + 0.25f, y + 1.72f, home[2], 0f, 0f, 0f, k, k, k)
        }
        if (winner) {
            val k = pop(t, beatSeconds(BEAT_WIN))
            put(NODE_STAR, i, home[0], y + 1.95f, home[2], sin(t * 3f) * 0.5f, 0f, 0f, k, k, k)
        }
    }

    private fun mask(i: Int, home: FloatArray, y: Float, look: Float, lean: Float, scale: Float, t: Float) {
        val on = PenyusupMarket.maskOnFace
        if (beat == BEAT_CAUGHT && t > SPOT_STOP + 0.1f) {
            val off = ((t - MASK_POP) / 0.9f).coerceIn(0f, 1f)
            if (off >= 1f) return
            val p = transform(home[0], y, home[2], look, lean, 0f, on[1] * scale, on[2] * scale)
            val k = pop(t - SPOT_STOP - 0.1f, 99f) * (1f - off * off)
            put(NODE_MASK, i, p[0] + off * 0.5f, p[1] + sin(off * PI_F * 0.6f) * 1.5f, p[2], look, 0f, off * 7f, k, k, k)
        }
        if (beat == BEAT_ESCAPED && t > 0.35f) {
            val u = ease((t - 0.35f) / 0.35f)
            val p = transform(home[0], y, home[2], look, lean, 0f, (on[1] - 0.6f * (1f - u)) * scale, on[2] * scale)
            put(NODE_MASK, i, p[0], p[1], p[2], look, lean, 0f, scale * u, scale * u, scale * u)
        }
    }

    private fun papers() {
        val top = PenyusupMarket.boxTop
        for (i in 0 until count) {
            val v = paperAge[i] / PAPER_SECONDS
            if (v >= 1f) continue
            val home = PenyusupMarket.seatPos(i, count, me)
            val e = ease(v)
            put(
                NODE_PAPER, i,
                home[0] + (top[0] - home[0]) * e,
                0.85f + (top[1] - 0.85f) * e + sin(e * PI_F) * 1.1f,
                home[2] + (top[2] - home[2]) * e,
                e * 4f, e * 6f, 0f, 1f, 1f, 1f,
            )
        }
    }

    /** Spotlight, smoke, ground ring and [gloom]. */
    private fun lights(impostor: Int, t: Float) {
        gloom = 0f
        if (beat == BEAT_CAUGHT && impostor >= 0) {
            gloom = ease(t / 0.4f) * (1f - ease((t - 3.4f) / 0.5f))
            // Two and a half laps whoever it is, so the path's length says nothing.
            val left = 1f - ease(t / SPOT_STOP)
            val angle = seatAngle(impostor) - left * 5f * PI_F
            val r = PenyusupMarket.RING_RADIUS
            put(NODE_SPOT, 0, cos(angle) * r, 0f, sin(angle) * r, 0f, 0f, 0f, 1f, 1f, 1f, gloom > 0.05f)
        }
        if (beat == BEAT_ESCAPED && impostor >= 0) {
            gloom = 0.35f * ease(t / 0.5f) * (1f - ease((t - 2.4f) / 0.5f))
            val v = (t - VANISH + 0.1f) / 1.1f
            if (v > 0f && v < 1f) {
                val p = PenyusupMarket.seatPos(impostor, count, me)
                val k = if (v < 0.3f) ease(v / 0.3f) * 1.35f else 1.35f * (1f - ease((v - 0.3f) / 0.7f))
                put(NODE_SMOKE, 0, p[0], 0.75f + v * 0.9f, p[2], 0f, 0f, v * 1.2f, k, k, k, k > 0.02f)
            }
        }
        val ring = when {
            beat >= 0 -> -1
            state?.phase == PenyusupPhase.GUESS -> impostor
            else -> focus
        }
        if (ring in 0 until count) {
            val p = PenyusupMarket.seatPos(ring, count, me)
            val k = 1f + 0.08f * sin(time * 5f)
            put(NODE_HIGHLIGHT, 0, p[0], 0f, p[2], 0f, 0f, 0f, k, 1f, k)
        }
    }

    private fun scenery(t: Float) {
        val spin = time * 0.18f
        val c = PenyusupMarket.wheelCenter
        put(NODE_WHEEL, 0, c[0], c[1], c[2], 0f, 0f, spin, 1f, 1f, 1f)
        for (k in 0 until PenyusupMarket.CABINS) {
            val a = spin + k * 2f * PI_F / PenyusupMarket.CABINS
            val r = PenyusupMarket.WHEEL_RADIUS
            put(NODE_CABIN, k, c[0] + cos(a) * r, c[1] + sin(a) * r, c[2], 0f, 0f, sin(time * 1.3f + k) * 0.08f, 1f, 1f, 1f)
        }
        // The two sets take short turns off, never both at once.
        val cycle = time % 3.2f
        put(NODE_LAMPS_A, 0, 0f, 0f, 0f, 0f, 0f, 0f, 1f, 1f, 1f, cycle !in 1.0f..1.25f)
        put(NODE_LAMPS_B, 0, 0f, 0f, 0f, 0f, 0f, 0f, 1f, 1f, 1f, cycle !in 2.5f..2.75f)
        var bump = 0f
        for (i in 0 until count) {
            val b = (paperAge[i] - PAPER_SECONDS + 0.05f) / 0.3f
            if (b in 0f..1f) bump = maxOf(bump, sin(b * PI_F))
        }
        val top = PenyusupMarket.boxTop
        put(NODE_BOX, 0, top[0], 0f, top[2], 0f, 0f, 0f, 1f + 0.05f * bump, 1f - 0.1f * bump, 1f + 0.05f * bump)
        if (beat == BEAT_WIN) {
            for (k in 0 until PenyusupMarket.CONFETTI) {
                val fall = t * 0.42f + k / PenyusupMarket.CONFETTI.toFloat()
                val f = fall - floor(fall)
                // Grow in and out at the ends of the fall, so nothing pops.
                val size = minOf(1f, f * 8f, (1f - f) * 8f) * minOf(1f, t * 4f, (beatSeconds(BEAT_WIN) - t) * 4f).coerceAtLeast(0f)
                put(
                    NODE_CONFETTI, k,
                    (k % 3 - 1) * 1.6f + sin(t * 2f + k) * 0.2f, 4.2f - 4.2f * f, (k % 2) * 2f - 1f,
                    t * 0.6f + k, 0.3f * sin(t * 2f + k), 0f, size, size, size, size > 0.02f,
                )
            }
        }
    }

    private fun faceTarget(i: Int, home: FloatArray, impostor: Int, t: Float): Float {
        val reveal = (beat == BEAT_CAUGHT && t > SPOT_STOP) || (beat == BEAT_ESCAPED && t > 0.5f)
        if (reveal && impostor in 0 until count && i != impostor) return yawToSeat(home, impostor)
        if (beat < 0 && speaker in 0 until count && talkAge < TALK_SECONDS) {
            if (i != speaker) return yawToSeat(home, speaker)
            if (talkTarget >= 0) return yawToSeat(home, talkTarget)
        }
        return restYaw(i)
    }

    private fun seatAngle(seat: Int): Float {
        val p = PenyusupMarket.seatPos(seat, count, me)
        return atan2(p[2], p[0])
    }

    /** Mostly toward the camera, a little toward the box. */
    private fun restYaw(i: Int): Float {
        val p = PenyusupMarket.seatPos(i, count, me)
        val eye = PenyusupMarket.cameraEye
        val cx = eye[0] - p[0]
        val cz = eye[2] - p[2]
        val cl = sqrt(cx * cx + cz * cz)
        val r = PenyusupMarket.RING_RADIUS
        return atan2(cx / cl * 0.72f - p[0] / r * 0.28f, cz / cl * 0.72f - p[2] / r * 0.28f)
    }

    /** Toward [seat], up to [MAX_TURN]. */
    private fun yawToSeat(home: FloatArray, seat: Int): Float {
        val p = PenyusupMarket.seatPos(seat, count, me)
        return atan2(p[0] - home[0], p[2] - home[2]).coerceIn(-MAX_TURN, MAX_TURN)
    }

    /** 0 → 1 with a small overshoot, and back to 0 in the last 0.2 s of [length]. */
    private fun pop(age: Float, length: Float): Float {
        val open = when {
            age < 0.18f -> age / 0.18f * 1.15f
            age < 0.3f -> 1.15f - 0.15f * (age - 0.18f) / 0.12f
            else -> 1f
        }
        return (open * ((length - age) / 0.2f).coerceIn(0f, 1f)).coerceAtLeast(0f)
    }

    /** Writes T · Ry · Rx · Rz · S into [node]/[index]. */
    private fun put(
        node: Int, index: Int,
        x: Float, y: Float, z: Float,
        ry: Float, rx: Float, rz: Float,
        sx: Float, sy: Float, sz: Float,
        show: Boolean = true,
    ) {
        val s = slot(node, index)
        shown[s] = show
        if (!show) return
        val m = s * 16
        val cy = cos(ry); val ny = sin(ry)
        val cx = cos(rx); val nx = sin(rx)
        val cz = cos(rz); val nz = sin(rz)
        matrices[m] = (cy * cz + ny * nx * nz) * sx
        matrices[m + 1] = cx * nz * sx
        matrices[m + 2] = (-ny * cz + cy * nx * nz) * sx
        matrices[m + 3] = 0f
        matrices[m + 4] = (-cy * nz + ny * nx * cz) * sy
        matrices[m + 5] = cx * cz * sy
        matrices[m + 6] = (ny * nz + cy * nx * cz) * sy
        matrices[m + 7] = 0f
        matrices[m + 8] = ny * cx * sz
        matrices[m + 9] = -nx * sz
        matrices[m + 10] = cy * cx * sz
        matrices[m + 11] = 0f
        matrices[m + 12] = x; matrices[m + 13] = y; matrices[m + 14] = z; matrices[m + 15] = 1f
    }

    /** A point in a player's space to the world, for props on the face or in the hands. */
    private fun transform(x: Float, y: Float, z: Float, ry: Float, rx: Float, px: Float, py: Float, pz: Float): FloatArray {
        val h = py * cos(rx) - pz * sin(rx)
        val d = py * sin(rx) + pz * cos(rx)
        return floatArrayOf(x + cos(ry) * px + sin(ry) * d, y + h, z - sin(ry) * px + cos(ry) * d)
    }

    private fun approach(v: Float, target: Float, dt: Float, rate: Float): Float {
        val d = target - v
        return if (abs(d) < 0.001f) target else v + d * (1f - exp(-dt * rate))
    }

    private fun approachAngle(v: Float, target: Float, dt: Float, rate: Float): Float =
        v + PenyusupMarket.wrapAngle(target - v) * (1f - exp(-dt * rate))

    private fun ease(t: Float): Float {
        val v = t.coerceIn(0f, 1f)
        return v * v * (3f - 2f * v)
    }
}
