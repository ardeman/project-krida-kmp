package com.ardeman.krida.core.games

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Every motion of the werewolf village ([WerewolfVillage]) in one place, so Filament and
 * RealityKit only copy matrices onto nodes. Main thread only; no clocks (the host passes
 * frame time to [step]).
 *
 * Feed it the public board with [applyState] (alive, Kepala desa, night, open votes), claim
 * chips with [claim], and phase beats with [playBeat]. Each frame call [step], then read
 * [visible] and [matrix] for every node kind. Matrices are column-major 4×4 (Filament's
 * layout; iOS builds a `float4x4` from the columns).
 *
 * Nothing here knows a hidden role: wolves' eyes in the trees are scenery, not seats.
 */
class WerewolfVillageAnimator {
    companion object {
        const val BEAT_NIGHT = 0
        const val BEAT_DAWN = 1
        const val BEAT_LYNCH = 2
        const val BEAT_WIN_TOWN = 3
        const val BEAT_WIN_WOLVES = 4

        /** Per-seat nodes. */
        const val NODE_VILLAGER = 0
        const val NODE_BADGE = 1
        const val NODE_GRAVE = 2
        const val NODE_ZZZ = 3
        const val NODE_BUBBLE = 4

        /** Single nodes (seat argument ignored). */
        const val NODE_FLAME = 5
        const val NODE_MOON = 6
        const val NODE_STARS = 7
        const val NODE_EYES = 8
        const val NODE_HIGHLIGHT = 9
        const val NODE_KINDS = 10

        /** How long a claim keeps heads turned to the speaker. */
        const val CLAIM_SECONDS = 2.6f
        private const val BUBBLE_SECONDS = 2.2f
        private const val SEATS = WerewolfVillage.MAX_SEATS
        private const val PI_F = PI.toFloat()
    }

    private var seatCount = 5
    private val alive = BooleanArray(SEATS) { true }
    private var sheriff = -1
    private var me = -1
    private var focus = -1
    private var night = false
    private var voting = false
    private val votes = IntArray(SEATS) { -1 }

    private var beat = -1
    private var beatElapsed = 0f
    private val sinks = BooleanArray(SEATS)
    /** Finished a sink beat (or loaded already dead): stay a grave; do not revive for a later dawn. */
    private val graved = BooleanArray(SEATS)

    private var time = 0f
    private val yaw = FloatArray(SEATS)
    private val lie = FloatArray(SEATS)
    private var yawReady = false
    private var nightMix = 0f
    private var claimSeat = -1
    private var claimTarget = -1
    private var claimAge = 99f

    private val matrices = FloatArray(NODE_KINDS * SEATS * 16)
    private val shown = BooleanArray(NODE_KINDS * SEATS)

    /** True while a Night / Dawn / Lynch / win beat is playing. */
    val beating: Boolean get() = beat >= 0

    /** Syncs the ring to the public board. [focusSeat] −1 hides the ground ring. */
    fun applyState(state: WerewolfState, mySeat: Int, focusSeat: Int) {
        seatCount = state.players.coerceIn(2, SEATS)
        for (i in 0 until SEATS) {
            val nowAlive = state.alive.getOrElse(i) { false }
            if (nowAlive) {
                alive[i] = true
                graved[i] = false
            } else if (alive[i]) {
                // Newly dead: keep the body until a dawn/lynch sink beat (avoids snap→re-sink).
                alive[i] = false
            } else {
                alive[i] = false
            }
            votes[i] = state.votes.getOrNull(i)?.takeIf { it in 0 until seatCount } ?: -1
        }
        sheriff = state.sheriff ?: -1
        me = mySeat
        focus = focusSeat
        night = state.phase == WerewolfPhase.NIGHT
        voting = state.phase == WerewolfPhase.VOTE || state.phase == WerewolfPhase.SHERIFF_ELECT
        if (!yawReady) {
            // First board: start everyone settled, no turning or lying-down sweep.
            yawReady = true
            nightMix = if (night) 1f else 0f
            for (i in 0 until SEATS) {
                val home = WerewolfVillage.seatPos(i, seatCount)
                yaw[i] = if (night) sleepYaw(home[0], home[2]) else restYaw(i)
                lie[i] = if (night && alive[i]) 1f else 0f
                // Mid-match join / preview: already-dead seats are graves, not pending bodies.
                if (!alive[i]) graved[i] = true
            }
        }
        compute()
    }

    /** A claim chip from [seat] (about [target], or −1): speaker hops, others turn to them. */
    fun claim(seat: Int, target: Int) {
        if (seat !in 0 until seatCount) return
        claimSeat = seat
        claimTarget = if (target in 0 until seatCount && target != seat) target else -1
        claimAge = 0f
    }

    /** Starts a beat; [sinkSeats] fall and become graves during it. No-op while one runs. */
    fun playBeat(kind: Int, sinkSeats: List<Int>) {
        if (beat >= 0) return
        beat = kind
        beatElapsed = 0f
        sinks.fill(false)
        for (s in sinkSeats) {
            if (s in 0 until SEATS && !graved[s]) sinks[s] = true
        }
        compute()
    }

    /** Ends the beat now. Returns true if one was playing (the host then fires its own callback). */
    fun skipBeat(): Boolean {
        if (beat < 0) return false
        finishBeat()
        compute()
        return true
    }

    private fun finishBeat() {
        beat = -1
        beatElapsed = 0f
        for (i in 0 until SEATS) {
            if (sinks[i]) {
                lie[i] = 1f
                graved[i] = true
            }
            sinks[i] = false
        }
    }

    /** Advances [dt] seconds. Returns true when a beat finished on this frame. */
    fun step(dt: Float): Boolean {
        val d = dt.coerceIn(0f, 0.05f)
        time += d
        claimAge += d
        var ended = false
        if (beat >= 0) {
            beatElapsed += d
            if (beatElapsed >= WerewolfVillage.BEAT_SECONDS) {
                finishBeat()
                ended = true
            }
        }
        nightMix = approach(nightMix, if (night && beat != BEAT_LYNCH) 1f else 0f, d, 2.2f)
        compute(d)
        return ended
    }

    fun visible(node: Int, seat: Int): Boolean = shown[slot(node, seat)]

    /** Column-major 4×4 for [node] (and [seat] for per-seat nodes). */
    fun matrix(node: Int, seat: Int): FloatArray {
        val base = slot(node, seat) * 16
        return matrices.copyOfRange(base, base + 16)
    }

    private fun slot(node: Int, seat: Int): Int =
        node.coerceIn(0, NODE_KINDS - 1) * SEATS + if (node < NODE_FLAME) seat.coerceIn(0, SEATS - 1) else 0

    private fun beatT(): Float =
        if (beat >= 0) (beatElapsed / WerewolfVillage.BEAT_SECONDS).coerceIn(0f, 1f) else 1f

    private fun compute(dt: Float = 0f) {
        val t = beatT()
        val victim = (0 until seatCount).firstOrNull { beat >= 0 && sinks[it] } ?: -1
        for (i in 0 until SEATS) {
            for (node in NODE_VILLAGER..NODE_BUBBLE) shown[slot(node, i)] = false
            if (i >= seatCount) continue
            val home = WerewolfVillage.seatPos(i, seatCount)
            val sinking = beat >= 0 && sinks[i]
            // Pending death: still draw the body until the sink beat; graved stays a stone.
            val living = alive[i] || sinking || (!graved[i] && !alive[i])

            if (!living) {
                put(NODE_GRAVE, i, home[0], 0f, home[2], graveYaw(home), 0f, 1f, 1f, 1f)
                continue
            }

            // Lying down: asleep at night, or falling when eliminated.
            val sinkStart = if (beat == BEAT_LYNCH) 0.62f else 0.35f
            val lieTarget = when {
                sinking && beat == BEAT_LYNCH -> if (t > 0.42f) 1f else 0f
                sinking -> 1f
                beat == BEAT_LYNCH -> 0f
                beat == BEAT_WIN_TOWN || beat == BEAT_WIN_WOLVES -> 0f
                night -> 1f
                else -> 0f
            }
            val lieRate = when {
                sinking -> 7f
                lieTarget > lie[i] -> 2.6f
                else -> 3.4f
            }
            lie[i] = approach(lie[i], lieTarget, dt, lieRate)
            val sinkP = if (sinking) ease(((t - sinkStart) / (1f - sinkStart)).coerceIn(0f, 1f)) else 0f

            var x = home[0]
            var z = home[2]
            if (sinking && beat == BEAT_LYNCH) {
                val walk = ease((t / 0.4f).coerceIn(0f, 1f))
                x *= 1f - 0.42f * walk
                z *= 1f - 0.42f * walk
            }

            // Facing.
            val target = faceTarget(i, x, z, victim)
            if (lie[i] < 0.55f || sinking) {
                yaw[i] = approachAngle(yaw[i], target, dt, if (sinking) 9f else 7f)
            }
            var outYaw = yaw[i]
            var lean = 0f
            var y = 0.3f * lie[i] - 1.3f * sinkP
            var scale = if (i == me) 1.08f else 1f
            var squash = 1f
            val standing = lie[i] < 0.1f && !sinking

            if (standing && beat != BEAT_WIN_TOWN && beat != BEAT_WIN_WOLVES) {
                y += sin(time * 2.4f + i * 1.7f) * 0.035f
                squash = 1f + sin(time * 2.4f + i * 1.7f + 1.2f) * 0.02f
            }
            if (voting && votes[i] >= 0 && standing) lean = 0.22f
            if (i == claimSeat && claimAge < 0.7f && standing) {
                y += abs(sin(claimAge / 0.35f * PI_F)) * 0.32f
            }
            if (beat == BEAT_WIN_TOWN && !sinking) {
                y += abs(sin(t * 2f * PI_F)) * 0.7f
                outYaw += ease(t) * 2f * PI_F
            }
            if (beat == BEAT_WIN_WOLVES && !sinking) {
                lean = -0.42f * sin(t * PI_F)
                outYaw += sin(time * 40f + i) * 0.06f
                scale *= 1f - 0.08f * sin(t * PI_F)
            }
            if (beat == BEAT_LYNCH && !sinking && standing) {
                // Gasp as the victim falls.
                lean = -0.12f * sin(((t - 0.4f) / 0.4f).coerceIn(0f, 1f) * PI_F)
            }

            val pitch = -PI_F / 2f * lie[i] + lean
            if (sinkP < 0.98f) {
                put(NODE_VILLAGER, i, x, y, z, outYaw, pitch, scale, scale * squash, scale)
                if (sheriff == i && !sinking) {
                    put(NODE_BADGE, i, x, y, z, outYaw, pitch, scale, scale * squash, scale)
                }
            }
            if (sinking && sinkP > 0.02f) {
                put(NODE_GRAVE, i, home[0], 0f, home[2], graveYaw(home), 0f, 1f, sinkP, 1f)
            }

            // Sleep Zzz over the head.
            if (night && !sinking && lie[i] > 0.85f && beat != BEAT_LYNCH) {
                val head = transformPoint(x, y, z, yaw[i], pitch, 0f, 1.1f, 0f)
                val f = ((time * 0.45f + i * 0.37f) % 1f)
                val fade = if (f > 0.8f) (1f - f) / 0.2f else 1f
                val s = (0.5f + 0.7f * f) * fade
                put(
                    NODE_ZZZ, i,
                    head[0] + sin(f * 6f + i) * 0.1f, head[1] + 0.3f + f * 0.8f, head[2],
                    0f, 0f, s, s, s,
                )
            }

            // Claim bubble.
            if (i == claimSeat && claimAge < BUBBLE_SECONDS && lie[i] < 0.5f && !sinking) {
                val a = claimAge
                var s = when {
                    a < 0.18f -> a / 0.18f * 1.15f
                    a < 0.3f -> 1.15f - 0.15f * (a - 0.18f) / 0.12f
                    else -> 1f
                }
                if (a > BUBBLE_SECONDS - 0.2f) s *= (BUBBLE_SECONDS - a) / 0.2f
                put(NODE_BUBBLE, i, x + 0.25f, y + 1.72f * scale, z, graveYaw(home) * 0.5f, 0f, s, s, s)
            }
        }

        // Campfire.
        val wolvesWin = beat == BEAT_WIN_WOLVES
        var fire = 1f - 0.3f * nightMix
        if (wolvesWin) fire *= 1f - 0.55f * sin(beatT() * PI_F)
        val fy = fire * (1f + 0.14f * sin(time * 11f) + 0.07f * sin(time * 17.3f))
        val fx = fire * (1f + 0.06f * sin(time * 13.7f))
        put(NODE_FLAME, 0, 0f, 0.1f, 0f, time * 0.7f, 0f, fx, fy, fx)

        // Sky.
        val rise = ease(nightMix)
        put(NODE_MOON, 0, 4.6f, 0.4f + 0.7f * rise, -9.2f, 0f, 0f, 0.8f * rise, 0.8f * rise, 1f, show = nightMix > 0.05f)
        put(NODE_STARS, 0, 0f, 0f, 0f, 0f, 0f, 1f, 1f, 1f, show = nightMix > 0.5f)
        val blink = (time + 0.4f) % 3.7f < 0.14f
        put(NODE_EYES, 0, 0f, 0f, 0f, 0f, 0f, 1f, 1f, 1f, show = (nightMix > 0.6f || wolvesWin) && !blink)

        // Ground ring under the focus seat.
        val f = focus
        val ringOn = f in 0 until seatCount && alive[f] && lie[f] < 0.5f && beat < 0
        if (ringOn) {
            val p = WerewolfVillage.seatPos(f, seatCount)
            val s = 1f + 0.08f * sin(time * 5f)
            put(NODE_HIGHLIGHT, 0, p[0], 0f, p[2], 0f, 0f, s, 1f, s)
        } else {
            shown[slot(NODE_HIGHLIGHT, 0)] = false
        }
    }

    /** Yaw the figure should turn to this frame. */
    private fun faceTarget(i: Int, x: Float, z: Float, victim: Int): Float {
        if (beat == BEAT_LYNCH && sinks[i]) return yawTo(x, z, 0f, 0f)
        if (beat == BEAT_LYNCH && victim >= 0) {
            val v = WerewolfVillage.seatPos(victim, seatCount)
            return yawTo(x, z, v[0] * 0.7f, v[2] * 0.7f)
        }
        if (beat == BEAT_WIN_WOLVES) return yawTo(0f, 0f, x, z)
        // Asleep along the ring (tangent), so every sleeper reads side-on from the camera.
        if (night && beat != BEAT_WIN_TOWN) return sleepYaw(x, z)
        if (voting && votes[i] >= 0 && votes[i] != i) return yawToSeat(x, z, votes[i])
        if (claimSeat >= 0 && claimAge < CLAIM_SECONDS && alive[claimSeat]) {
            if (i != claimSeat) return yawToSeat(x, z, claimSeat)
            if (claimTarget >= 0) return yawToSeat(x, z, claimTarget)
        }
        return restYaw(i)
    }

    /** Along the ring (tangent), feet clockwise. */
    private fun sleepYaw(x: Float, z: Float): Float = atan2(-z, x)

    /** Mostly toward the camera, a little toward the fire. */
    private fun restYaw(i: Int): Float {
        val p = WerewolfVillage.seatPos(i, seatCount)
        val eye = WerewolfVillage.cameraEye
        var cx = eye[0] - p[0]
        var cz = eye[2] - p[2]
        val cl = sqrt(cx * cx + cz * cz).coerceAtLeast(0.001f)
        cx /= cl; cz /= cl
        var fx = -p[0]
        var fz = -p[2]
        val fl = sqrt(fx * fx + fz * fz).coerceAtLeast(0.001f)
        fx /= fl; fz /= fl
        return atan2(cx * 0.7f + fx * 0.3f, cz * 0.7f + fz * 0.3f)
    }

    private fun graveYaw(home: FloatArray): Float {
        val eye = WerewolfVillage.cameraEye
        return atan2(eye[0] - home[0], eye[2] - home[2]) * 0.6f
    }

    private fun yawToSeat(x: Float, z: Float, seat: Int): Float {
        val p = WerewolfVillage.seatPos(seat, seatCount)
        return yawTo(x, z, p[0], p[2])
    }

    private fun yawTo(x: Float, z: Float, tx: Float, tz: Float): Float = atan2(tx - x, tz - z)

    /** Writes T · Ry(yaw) · Rx(pitch) · S into [node]/[seat]. */
    private fun put(
        node: Int, seat: Int,
        x: Float, y: Float, z: Float,
        yawRad: Float, pitch: Float,
        sx: Float, sy: Float, sz: Float,
        show: Boolean = true,
    ) {
        val s = slot(node, seat)
        shown[s] = show
        if (!show) return
        val m = s * 16
        val c = cos(yawRad); val sn = sin(yawRad)
        val cp = cos(pitch); val sp = sin(pitch)
        // Column 0 = R[:,0]·sx, column 1 = R[:,1]·sy, column 2 = R[:,2]·sz, R = Ry·Rx.
        matrices[m] = c * sx; matrices[m + 1] = 0f; matrices[m + 2] = -sn * sx; matrices[m + 3] = 0f
        matrices[m + 4] = sn * sp * sy; matrices[m + 5] = cp * sy; matrices[m + 6] = c * sp * sy; matrices[m + 7] = 0f
        matrices[m + 8] = sn * cp * sz; matrices[m + 9] = -sp * sz; matrices[m + 10] = c * cp * sz; matrices[m + 11] = 0f
        matrices[m + 12] = x; matrices[m + 13] = y; matrices[m + 14] = z; matrices[m + 15] = 1f
    }

    private fun transformPoint(x: Float, y: Float, z: Float, yawRad: Float, pitch: Float, px: Float, py: Float, pz: Float): FloatArray {
        val c = cos(yawRad); val sn = sin(yawRad)
        val cp = cos(pitch); val sp = sin(pitch)
        // Rx then Ry.
        val ry = py * cp - pz * sp
        val rz = py * sp + pz * cp
        return floatArrayOf(x + c * px + sn * rz, y + ry, z - sn * px + c * rz)
    }

    private fun approach(v: Float, target: Float, dt: Float, rate: Float): Float {
        val d = target - v
        if (abs(d) < 0.001f) return target
        return v + d * (1f - exp(-dt * rate))
    }

    private fun approachAngle(v: Float, target: Float, dt: Float, rate: Float): Float {
        var d = target - v
        while (d > PI_F) d -= 2f * PI_F
        while (d < -PI_F) d += 2f * PI_F
        if (abs(d) < 0.001f) return target
        return v + d * (1f - exp(-dt * rate))
    }

    private fun ease(t: Float): Float = t * t * (3f - 2f * t)
}
