import com.ardeman.krida.core.games.LudoBoard
import com.ardeman.krida.core.games.UlarTanggaBoard
import com.ardeman.krida.core.games.UlarTanggaDiceAnimation

/** The 3D die of ular tangga and ludo, which waits on the screen and is thrown onto the board. */
@JsExport
object WebDice {
    val size: Float = UlarTanggaBoard.DIE
    fun die(diceId: String) = WebMesh(UlarTanggaBoard.dieMesh(diceId))
    fun shadow() = WebMesh(UlarTanggaBoard.dieShadowMesh())
    /** The rotation that turns [value] up: x, y, z, w. */
    fun rest(value: Int): FloatArray = UlarTanggaBoard.dieRest(value)

    /** Where [seat]'s throw of [value] comes to rest and how it is turned, the same for every player: x, z, yaw. */
    fun landing(seat: Int, value: Int, long: Boolean, ludo: Boolean): FloatArray {
        val area = if (ludo) LudoBoard.dieLanding else UlarTanggaBoard.dieLanding
        val throwing = UlarTanggaDiceAnimation.compute(seat, value, long, area)
        return floatArrayOf(throwing.landX, throwing.landZ, throwing.spinYaw)
    }
}
