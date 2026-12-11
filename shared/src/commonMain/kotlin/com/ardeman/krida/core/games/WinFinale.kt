package com.ardeman.krida.core.games

import com.ardeman.krida.core.voxel.VoxelMesh
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * The end-of-game finale shared by every game (docs/mockups/celebration.md): the board breaks
 * into voxel cubes that rush to the centre and assemble a trophy (two players) or a podium
 * (three or more), with firework sparks. Filament and RealityKit draw one unit cube per slot
 * and only copy [matrix] and [paint]; the flash, banner and labels are 2D on top, timed with
 * the constants below. No clocks: the host passes frame time to [step].
 *
 * World units, y up, the camera in front ([EYE] looking at [TARGET]). Matrices are
 * column-major 4×4 (Filament's layout; iOS builds a `float4x4` from the columns).
 */
class WinFinale(places: Int) {
    companion object {
        /** Hit-stop: freeze, flash and cinema bars. */
        const val FLASH_END = 0.2f
        /** The camera pushes in on the board. */
        const val PUSH_END = 1.0f
        /** The banner slams in with the gong; the board breaks right after. */
        const val SLAM_END = 1.5f
        /** The rubble has reached the centre and takes the trophy colours. */
        const val BREAK_END = 2.2f
        /** The trophy or podium stands. */
        const val BUILD_END = 3.0f
        /** The result card replaces the finale. */
        const val DURATION = 3.6f

        /** Edge of one cube in world units. */
        const val UNIT = 0.5f

        const val GOLD = 0
        const val GOLD_DARK = 1
        const val WOOD = 2
        const val WOOD_DARK = 3
        const val SEED = 4
        const val WHITE = 5
        /** First place's colour; place `n` is `PLAYER + n`. */
        const val PLAYER = 6
        const val PAINTS = PLAYER + 4

        /** sRGB of the fixed paints, [GOLD] to [WHITE]; the platform adds the four player colours. */
        val PAINT_RGB: List<FloatArray> = listOf(
            rgb(0xF2B84B), rgb(0xC98A22), rgb(0x8A5A2E), rgb(0x6B4320), rgb(0xF3E3C8), rgb(0xFFFFFF),
        )

        val EYE = floatArrayOf(0f, 5.5f, 17f)
        val TARGET = floatArrayOf(0f, 3.2f, 0f)
        /** Half the width the camera must fit (the podium, the rubble spills past it). */
        const val FIT_HALF_WIDTH = 4.4f
        /** Half the height the camera must fit around [TARGET]. */
        const val FIT_HALF_HEIGHT = 4.6f

        const val SPARKS_PER_BURST = 22
        private const val SPARK_LIFE = 1.0f
        private const val SPARK_SCALE = 0.16f
        private const val GRAVITY = 2.6f
        private const val SPIN = 1.1f
        private const val PI_F = PI.toFloat()

        /** Burst time, x, y, z. The first three go off with the banner, the rest around the trophy. */
        private val BURSTS = listOf(
            floatArrayOf(1.0f, -4.6f, 6.2f, -1f),
            floatArrayOf(1.15f, 4.8f, 6.6f, -1f),
            floatArrayOf(1.4f, 3.2f, 1.6f, -1f),
            floatArrayOf(2.6f, -4.2f, 6.4f, -2f),
            floatArrayOf(2.85f, 4.3f, 5.8f, -2f),
            floatArrayOf(3.1f, 0f, 8.4f, -3f),
        )
        val SPARK_COUNT = BURSTS.size * SPARKS_PER_BURST

        /**
         * The trophy seen from the front, top row first: G gold, D dark gold, B the winner's
         * colour, W wood, w dark wood. Two cubes deep.
         */
        private val TROPHY = listOf(
            "..GGGGGGGGG..",
            "DGGGGGGGGGGGD",
            "D.GGGGGGGGG.D",
            "D.GGGGGGGGG.D",
            ".DGGGGGGGGGD.",
            "...GGGGGGG...",
            "....GGGGG....",
            ".....GGG.....",
            ".....DGD.....",
            "....GGGGG....",
            "...BBBBBBB...",
            "..WWWWWWWWW..",
            "..wwwwwwwww..",
        )

        /** Podium cubes tall for places 1–4. */
        private val STEP_HEIGHT = intArrayOf(5, 4, 3, 2)
        private const val STEP_WIDTH = 3
        private const val STEP_GAP = 1

        /** One white unit cube centred on the origin; every slot draws it, tinted by its paint. */
        fun cubeMesh(): VoxelMesh = VoxelMesh().apply {
            box(
                VoxelMesh.p(-0.5f, -0.5f, -0.5f), VoxelMesh.p(0.5f, 0.5f, 0.5f),
                floatArrayOf(1f, 1f, 1f), VoxelMesh.DEFAULT_SHADE, bottom = true,
            )
        }

        private fun rgb(hex: Int) = floatArrayOf(
            ((hex shr 16) and 0xFF) / 255f,
            ((hex shr 8) and 0xFF) / 255f,
            (hex and 0xFF) / 255f,
        )

        private fun easeOutBack(x: Float): Float {
            val c1 = 1.70158f
            val c3 = c1 + 1f
            val u = x - 1f
            return 1f + c3 * u * u * u + c1 * u * u
        }
    }

    /** 1–4 places; three or more stand on a podium, fewer get the trophy. */
    val places: Int = places.coerceIn(1, 4)
    val podium: Boolean get() = places >= 3

    private val targets = ArrayList<FloatArray>()
    private val finalPaints = ArrayList<Int>()
    /** 0 at the bottom of the shape, 1 at the top: lower cubes land first. */
    private val heights = ArrayList<Float>()
    private val labels = ArrayList<FloatArray>()

    init {
        if (podium) buildPodium() else buildTrophy()
    }

    /** Cubes in the trophy or podium. */
    val cubeCount: Int = targets.size
    /** Every slot: the cubes, then [SPARK_COUNT] sparks. */
    val slotCount: Int = cubeCount + SPARK_COUNT

    private val rubble = Array(cubeCount) { i ->
        val r = Random(i * 7919 + 17)
        // A slab around the camera target, where the board sits on screen.
        floatArrayOf(r.nextFloat() * 14f - 7f, TARGET[1] + r.nextFloat() * 3f - 1.5f, r.nextFloat() * 1.5f - 0.75f)
    }
    private val rubblePaints = IntArray(cubeCount) { i ->
        when (Random(i * 104729 + 3).nextInt(6)) {
            0 -> SEED
            1, 2 -> WOOD_DARK
            else -> WOOD
        }
    }
    private val sparkDirs = Array(SPARK_COUNT) { i ->
        val k = i % SPARKS_PER_BURST
        val r = Random(i * 31 + 5)
        val a = 2f * PI_F * k / SPARKS_PER_BURST + (r.nextFloat() - 0.5f) * 0.2f
        val speed = 2.6f + r.nextFloat() * 1.4f
        floatArrayOf(cos(a) * speed, sin(a) * speed)
    }

    private val matrices = FloatArray(slotCount * 16)
    private val shown = BooleanArray(slotCount)
    private val paints = IntArray(slotCount)

    /** Seconds since the finale started. */
    var time = 0f
        private set

    /** True until [DURATION]. */
    val active: Boolean get() = time < DURATION

    init {
        compute()
    }

    /** Advances by [dt] seconds. Returns true while the finale is still running. */
    fun step(dt: Float): Boolean {
        time = (time + dt).coerceAtMost(DURATION)
        compute()
        return active
    }

    /** Jumps to [t] seconds (reduce motion shows [BUILD_END] still; a tap skips to [DURATION]). */
    fun seek(t: Float) {
        time = t.coerceIn(0f, DURATION)
        compute()
    }

    fun visible(slot: Int): Boolean = slot in 0 until slotCount && shown[slot]

    /** Paint of [slot] right now: rubble wears wood until [BREAK_END], then its final colour. */
    fun paint(slot: Int): Int = paints[slot.coerceIn(0, slotCount - 1)]

    /** Column-major 4×4 for [slot], copied into [out] (16 floats). */
    fun matrix(slot: Int, out: FloatArray) {
        matrices.copyInto(out, 0, slot.coerceIn(0, slotCount - 1) * 16, slot.coerceIn(0, slotCount - 1) * 16 + 16)
    }

    /**
     * World point for [place]'s name: under the trophy for first place, over the pawn's head on
     * the podium. Null for a place with no spot.
     */
    fun labelAnchor(place: Int): FloatArray? = labels.getOrNull(place)

    private fun buildTrophy() {
        val rows = TROPHY.size
        val cols = TROPHY[0].length
        for ((j, row) in TROPHY.withIndex()) {
            for ((i, ch) in row.withIndex()) {
                val paint = when (ch) {
                    'G' -> GOLD
                    'D' -> GOLD_DARK
                    'B' -> PLAYER
                    'W' -> WOOD
                    'w' -> WOOD_DARK
                    else -> continue
                }
                for (k in 0..1) {
                    add(
                        (i - (cols - 1) / 2f) * UNIT,
                        (rows - 1 - j) * UNIT + UNIT / 2f,
                        (k - 0.5f) * UNIT,
                        paint,
                        (rows - 1 - j) / (rows - 1f),
                    )
                }
            }
        }
        labels += floatArrayOf(0f, -0.35f, 0f)
    }

    private fun buildPodium() {
        val order = listOf(1, 0, 2, 3).filter { it < places }
        val total = order.size * STEP_WIDTH + (order.size - 1) * STEP_GAP
        val tallest = STEP_HEIGHT[0] + 4
        repeat(places) { labels += floatArrayOf(0f, 0f, 0f) }
        for ((slot, place) in order.withIndex()) {
            val left = slot * (STEP_WIDTH + STEP_GAP) - (total - 1) / 2f
            val h = STEP_HEIGHT[place]
            for (y in 0 until h) for (x in 0 until STEP_WIDTH) for (k in 0..1) {
                add(
                    (left + x) * UNIT, y * UNIT + UNIT / 2f, (k - 0.5f) * UNIT,
                    if (y == h - 1) WOOD else WOOD_DARK, y / tallest.toFloat(),
                )
            }
            val cx = (left + 1) * UNIT
            val pawn = PLAYER + place
            // Body two cubes tall and a head.
            for (y in 0..2) add(cx, (h + y) * UNIT + UNIT / 2f, 0f, pawn, (h + y) / tallest.toFloat())
            if (place == 0) {
                for (x in -1..1) add(cx + x * UNIT, (h + 3) * UNIT + UNIT / 2f, 0f, GOLD, 1f)
            }
            labels[place] = floatArrayOf(cx, (h + if (place == 0) 4.6f else 3.6f) * UNIT, 0f)
        }
    }

    private fun add(x: Float, y: Float, z: Float, paint: Int, height: Float) {
        targets += floatArrayOf(x, y, z)
        finalPaints += paint
        heights += height
    }

    private fun compute() {
        shown.fill(false)
        val t = time
        // Zero at BUILD_END, so the trophy faces the camera as it lands.
        val spin = if (podium) sin((t - BUILD_END) * 1.4f) * 0.12f else (t - BUILD_END) * SPIN
        val cs = cos(spin)
        val sn = sin(spin)
        for (i in 0 until cubeCount) {
            if (t < SLAM_END) continue
            val start = rubble[i]
            val target = targets[i]
            val swirlA = i * 2.399f + t * 3f
            val swirl = floatArrayOf(cos(swirlA) * 1.1f, TARGET[1] + sin(swirlA * 0.7f) * 0.8f, sin(swirlA) * 0.6f)
            var x: Float
            var y: Float
            var z: Float
            var yaw: Float
            var pitch: Float
            var scale = UNIT * 0.94f
            if (t < BREAK_END) {
                val crack = SLAM_END + 0.15f
                if (t < crack) {
                    x = start[0]; y = start[1]; z = start[2]
                    yaw = 0f; pitch = 0f
                    scale *= ((t - SLAM_END) / 0.15f).coerceIn(0.3f, 1f)
                } else {
                    val u = ((t - crack) / (BREAK_END - crack)).coerceIn(0f, 1f)
                    val e = u * u
                    x = start[0] + (swirl[0] - start[0]) * e
                    y = start[1] + (swirl[1] - start[1]) * e + sin(u * PI_F) * 2.2f
                    z = start[2] + (swirl[2] - start[2]) * e
                    yaw = u * 4f + i
                    pitch = u * 3f
                }
                paints[i] = rubblePaints[i]
            } else {
                val delay = heights[i] * 0.3f
                val u = ((t - BREAK_END - delay) / (BUILD_END - BREAK_END - 0.3f)).coerceIn(0f, 1f)
                val e = easeOutBack(u)
                // The spin turns the finished shape around y; the cubes fly to their turned spot.
                val tx = target[0] * cs + target[2] * sn
                val tz = -target[0] * sn + target[2] * cs
                x = swirl[0] + (tx - swirl[0]) * e
                y = swirl[1] + (target[1] - swirl[1]) * e
                z = swirl[2] + (tz - swirl[2]) * e
                yaw = spin + (1f - u) * (4f + i)
                pitch = (1f - u) * 3f
                paints[i] = finalPaints[i]
            }
            put(i, x, y, z, yaw, pitch, scale)
        }
        for (s in 0 until SPARK_COUNT) {
            val burst = BURSTS[s / SPARKS_PER_BURST]
            val age = t - burst[0]
            if (age < 0f || age > SPARK_LIFE) continue
            val dir = sparkDirs[s]
            val x = burst[1] + dir[0] * age
            val y = burst[2] + dir[1] * age - GRAVITY * age * age
            val life = 1f - age / SPARK_LIFE
            val slot = cubeCount + s
            paints[slot] = when (s % 3) {
                0 -> PLAYER
                1 -> GOLD
                else -> WHITE
            }
            put(slot, x, y, burst[3], age * 6f + s, age * 4f, SPARK_SCALE * (0.3f + 0.7f * life))
        }
    }

    /** Writes T · Ry(yaw) · Rx(pitch) · S into [slot]. */
    private fun put(slot: Int, x: Float, y: Float, z: Float, yaw: Float, pitch: Float, s: Float) {
        shown[slot] = true
        val m = slot * 16
        val c = cos(yaw)
        val sn = sin(yaw)
        val cp = cos(pitch)
        val sp = sin(pitch)
        matrices[m] = c * s; matrices[m + 1] = 0f; matrices[m + 2] = -sn * s; matrices[m + 3] = 0f
        matrices[m + 4] = sn * sp * s; matrices[m + 5] = cp * s; matrices[m + 6] = c * sp * s; matrices[m + 7] = 0f
        matrices[m + 8] = sn * cp * s; matrices[m + 9] = -sp * s; matrices[m + 10] = c * cp * s; matrices[m + 11] = 0f
        matrices[m + 12] = x; matrices[m + 13] = y; matrices[m + 14] = z; matrices[m + 15] = 1f
    }
}
