import com.ardeman.krida.core.games.WinFinale

/** What every winner finale looks like and when its parts come, in seconds. */
@JsExport
object WebFinaleScene {
    val flashEnd = WinFinale.FLASH_END
    val pushEnd = WinFinale.PUSH_END
    val slamEnd = WinFinale.SLAM_END
    val breakEnd = WinFinale.BREAK_END
    val buildEnd = WinFinale.BUILD_END
    val duration = WinFinale.DURATION
    val eye: FloatArray get() = WinFinale.EYE
    val target: FloatArray get() = WinFinale.TARGET
    val halfWidth = WinFinale.FIT_HALF_WIDTH
    val halfHeight = WinFinale.FIT_HALF_HEIGHT
    /** The first paints, as red, green and blue from 0 to 1; the players' colors come after them. */
    val paints: Array<FloatArray> get() = WinFinale.PAINT_RGB.toTypedArray()

    /** The white cube every slot draws. */
    fun cube() = WebMesh(WinFinale.cubeMesh())
}

/** The apps' winner finale for [places] players: the board breaks and its cubes build a trophy or podium. */
@JsExport
class WebFinale(places: Int) {
    private val finale = WinFinale(places)
    private val matrix = FloatArray(16)
    val slots = finale.slotCount
    /** Players stand on a podium; otherwise there is a trophy for the first. */
    val podium = finale.podium
    /** One 4×4 matrix per slot, all zero for a hidden one. */
    val matrices = FloatArray(slots * 16)
    /** The paint of each slot. */
    val paints = IntArray(slots)

    fun seek(time: Float) {
        finale.seek(time)
        for (slot in 0 until slots) {
            if (finale.visible(slot)) finale.matrix(slot, matrix) else matrix.fill(0f)
            matrix.copyInto(matrices, slot * 16)
            paints[slot] = finale.paint(slot)
        }
    }

    /** Where the name of [place] (0 first) goes, or null. */
    fun label(place: Int): FloatArray? = finale.labelAnchor(place)
}
