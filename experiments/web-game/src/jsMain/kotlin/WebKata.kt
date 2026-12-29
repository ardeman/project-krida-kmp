import com.ardeman.krida.core.games.KataBot
import com.ardeman.krida.core.games.KataCues
import com.ardeman.krida.core.games.KataMove
import com.ardeman.krida.core.games.KataOptions
import com.ardeman.krida.core.games.KataPhase
import com.ardeman.krida.core.games.KataRules
import com.ardeman.krida.core.games.KataState
import com.ardeman.krida.core.games.KataTimedCue
import com.ardeman.krida.core.games.KataWords
import com.ardeman.krida.core.protocol.Krida
import kotlin.random.Random

internal val kata = Game<KataState, KataMove>(
    KataRules(),
    rules = { KataRules(KataOptions(it.text("lang", KataOptions().lang))) },
    bot = { KataBot(KataBot.Level.valueOf(it)) },
    table = ::WebKata,
)

/** [cue], a `KataCue` name, plays [at] milliseconds after the snapshot is shown. */
@JsExport
class WebKataCue internal constructor(val cue: String, val at: Int)

/** Kata Berantai. Only words are shown, so there is no board. */
@JsExport
class WebKata internal constructor(link: WebLink, first: KataState) :
    WebTable<KataState, KataMove>(link, KataRules(), first) {
    /** What the snapshot being shown sounds like, in time order. */
    var cues: Array<WebKataCue> = wire(KataCues.opening(first))
        private set
    private var takenFor = ""
    private var botKey = ""
    private var botWait = 0

    override fun rolls(state: KataState) = emptyList<List<Int>>()
    override val opening: Boolean get() = false
    override fun roll(): Boolean = false
    override val seats: Int get() = shown.players
    override fun places(): IntArray = shown.places().toIntArray()

    /** A [KataPhase]. */
    val phase: String get() = shown.phase
    val round: Int get() = shown.round
    /** Accepted words, a `KataLang`. */
    val lang: String get() = shown.lang
    val category: String get() = shown.category
    fun categoryTitle(language: String): String = KataWords.byId(shown.category)?.title?.forLanguage(language).orEmpty()
    val opener: String get() = shown.opener
    /** The word to continue from. */
    val word: String get() = shown.word
    /** What the next word starts with. */
    val letter: String get() = shown.letter
    /** This round's words, the opening one first. */
    fun words(): Array<String> = (listOf(shown.opener) + shown.chain.map { it.word }).toTypedArray()
    /** How the last round ended, a `KataEnd`, or "". */
    val ended: String get() = shown.ended.orEmpty()
    val endedSeat: Int get() = shown.endedSeat ?: -1
    val example: String get() = shown.example.orEmpty()
    fun lives(seat: Int): Int = shown.lives[seat]
    val startLives: Int get() = KataRules.startLives(shown.players)
    val maxLength = KataWords.MAX_WORD_LENGTH

    /** Changes with every accepted word and every round, not while a player is thinking. */
    private val turnKey: String get() = "${shown.round}-${shown.chain.size}-${shown.phase}-${shown.lives.joinToString("")}"

    /** Several people share this page and the next one has not taken over yet: the clock waits. */
    val covered: Boolean get() = link.shared && idle && phase == KataPhase.PLAY && !link.isBot(turn) && takenFor != turnKey
    fun take() { takenFor = turnKey }

    override val canAct: Boolean get() = super.canAct && phase == KataPhase.PLAY && !covered
    override val ticks: Boolean get() = !finished && !covered
    override val autopilot: Boolean get() = false
    override val clockKey: String get() = "$turnKey-${link.isHere(turn)}-${link.isBot(turn)}"
    override val turnSeconds: Int get() =
        ((if (phase == KataPhase.PLAY) Krida.KATA_TURN_MS else Krida.KATA_INTRO_MS) / 1000).toInt()

    /**
     * Sends [word]. "" when it is on its way, else why it is refused, a `KataRefusal`. A guest's word is
     * always sent: the host's list decides.
     */
    fun play(word: String): String? {
        if (!canAct) return null
        val move = KataMove.play(word)
        if (link.hosting) rules.validate(shown, turn, move)?.let { return it }
        link.send(turn, move)
        return ""
    }

    fun giveUp(): Boolean = submit(KataMove.giveUp())
    override fun timeOut(auto: Boolean): Boolean = giveUp()

    /** The host also opens rounds, and ends the turn of a player whose page stays silent. */
    override val hostWait: Int get() = when {
        !link.hosting || !idle || finished -> -1
        phase == KataPhase.INTRO -> Krida.KATA_INTRO_MS.toInt()
        link.isBot(turn) -> thinking()
        link.isLocal(turn) || !link.isHere(turn) -> -1
        else -> (Krida.KATA_TURN_MS + Krida.KATA_LATE_MS).toInt()
    }

    /** As in the apps, a computer takes a while to think of a word. */
    private fun thinking(): Int {
        if (botKey != turnKey) {
            botKey = turnKey
            botWait = Random.nextInt(1800, 5501)
        }
        return botWait
    }

    override fun hostAct() {
        when {
            hostWait < 0 -> Unit
            phase == KataPhase.INTRO -> link.send(0, KataMove.open())
            link.isBot(turn) -> super.hostAct()
            else -> link.send(0, KataMove.giveUp())
        }
    }

    override fun prepare(update: Update<KataState, KataMove>) {
        cues = wire(KataCues.between(shown, update.state, if (link.shared) -1 else link.me))
    }

    private fun wire(cues: List<KataTimedCue>) = cues.map { WebKataCue(it.cue.name, it.atMs.toInt()) }.toTypedArray()
}
