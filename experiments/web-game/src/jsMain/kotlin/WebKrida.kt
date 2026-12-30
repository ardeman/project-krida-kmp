import com.ardeman.krida.core.account.Avatar
import com.ardeman.krida.core.games.DieSketch
import com.ardeman.krida.core.progress.Plus
import com.ardeman.krida.core.progress.Progression
import com.ardeman.krida.core.protocol.Emotes
import com.ardeman.krida.core.protocol.Krida
import com.ardeman.krida.core.qr.QrCode
import com.ardeman.krida.core.session.RoomCode
import com.ardeman.krida.core.voxel.VoxelMesh

/** A mesh as typed arrays, ready for a WebGL buffer. */
@JsExport
class WebMesh internal constructor(mesh: VoxelMesh) {
    val positions: FloatArray = mesh.positionArray()
    val colors: FloatArray = mesh.colorArray()
    val indices: IntArray = mesh.indexArray()
}

/** An avatar to draw: [picture] on [color], or both empty for the neutral person. */
@JsExport
class WebFace internal constructor(val picture: String, val color: String)

/** A QR code's modules, row by row. */
@JsExport
class WebQr internal constructor(code: QrCode) {
    val size: Int = code.size
    val dark: BooleanArray = BooleanArray(size * size) { code.isDark(it / size, it % size) }
}

/** What every game on the page needs from the shared code. */
@JsExport
object WebKrida {
    /** The room code in a share link or typed text, or null. */
    fun parseRoom(text: String): String? = RoomCode.parseOnline(text)
    val relayUrl: String = Krida.RELAY_URL
    /** Whether a `/v1/plus` status has the benefits of Krida Plus. */
    fun hasPlus(status: String?): Boolean = Plus.Status.parse(status).benefits
    val plusStars = Plus.MONTHLY_STARS
    val missionStars = Progression.MISSION_STARS
    val achievementStars = Progression.ACHIEVEMENT_STARS
    fun newRoom(): String = RoomCode.generateOnline()
    fun shareUrl(code: String): String = RoomCode.shareUrl(code)
    fun qr(text: String) = WebQr(QrCode.encode(text))

    /** Ids of the reactions everyone has. */
    fun emotes(): Array<String> = Emotes.CLASSIC.map { it.id }.toTypedArray()
    fun emoteGlyph(id: String): String = Emotes.glyph(id).orEmpty()

    /** What an account's avatar is called in a `hello`. */
    fun wireAvatar(avatar: String?, accountId: String, picture: String?): String? =
        when (val shown = Avatar.resolve(avatar, accountId, picture)) {
            is Avatar.Resolved.Picture -> shown.emoji.encode()
            is Avatar.Resolved.Google -> shown.url
            Avatar.Resolved.Neutral -> null
        }

    fun face(avatar: String?): WebFace = when (val shown = Avatar.resolve(avatar)) {
        is Avatar.Resolved.Picture -> WebFace(
            Avatar.MOTION_URL + shown.emoji.stillFile + (if (shown.emoji.animated) "-anim" else "") + ".webp",
            "#" + (shown.emoji.backgroundArgb and 0xffffff).toString(16).padStart(6, '0'),
        )
        is Avatar.Resolved.Google -> WebFace(shown.url, "")
        Avatar.Resolved.Neutral -> WebFace("", "")
    }
}

/** The apps' dice-off die ([DieSketch]): poses to pass around, and the quads to paint. */
@JsExport
object WebDie {
    val reach: Float = DieSketch.REACH
    fun idle(seconds: Float): FloatArray = DieSketch.idle(seconds)
    fun rest(face: Int): FloatArray = DieSketch.rest(face)
    fun thrown(from: FloatArray, face: Int, seed: Int, t: Float): FloatArray = DieSketch.thrown(from, face, seed, t)
    fun hop(t: Float): Float = DieSketch.hop(t)

    /** Back to front, 11 numbers each: four x, y corners, then red, green, blue. */
    fun quads(pose: FloatArray): FloatArray =
        DieSketch.quads(pose).flatMap { q -> q.points.toList() + listOf(q.r, q.g, q.b) }.toFloatArray()
}
