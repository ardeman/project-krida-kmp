import com.ardeman.krida.core.games.PenyusupBot
import com.ardeman.krida.core.games.PenyusupCues
import com.ardeman.krida.core.games.PenyusupMove
import com.ardeman.krida.core.games.PenyusupPacks
import com.ardeman.krida.core.games.PenyusupPass
import com.ardeman.krida.core.games.PenyusupPhase
import com.ardeman.krida.core.games.PenyusupRules
import com.ardeman.krida.core.games.PenyusupState
import com.ardeman.krida.core.games.PenyusupTimedCue
import com.ardeman.krida.core.progress.Ranked
import com.ardeman.krida.core.protocol.Krida
import com.ardeman.krida.core.protocol.PenyusupClaims
import kotlin.random.Random

internal val penyusup = Game<PenyusupState, PenyusupMove>(
    PenyusupRules(),
    // People who share a page say their clues out loud.
    rules = { PenyusupRules(spoken = it.flag("shared", false)) },
    bot = { PenyusupBot(PenyusupBot.Level.valueOf(it)) },
    table = ::WebPenyusup,
)

/** [cue], a `PenyusupCue` name, plays [at] milliseconds after the snapshot is shown. */
@JsExport
class WebPenyusupCue internal constructor(val cue: String, val at: Int)

/** Penyusup. Words, clues and seats are numbers; -1 stands for nobody, nothing or "not known". */
@JsExport
class WebPenyusup internal constructor(link: WebLink, first: PenyusupState) :
    WebParty<PenyusupState, PenyusupMove>(link, PenyusupRules(first.spoken), first) {
    private val game = PenyusupRules(first.spoken)
    override val claims get() = PenyusupClaims
    fun claimIds(): Array<String> = PenyusupClaims.ALL.map { it.id }.toTypedArray()

    /** What this page may know: the board anyone sees when several people share it. */
    internal val view: PenyusupState get() = see(shown)
    private fun see(state: PenyusupState) = if (link.shared) PenyusupPass.board(state) else game.viewFor(state, link.me)

    /** Scenes are skipped, so the reveal is heard at once. */
    var still = false
    /** What the snapshot being shown sounds like, in time order. */
    var cues: Array<WebPenyusupCue> = wire(PenyusupCues.opening(first))
        private set

    private val pack get() = PenyusupPacks.byId(shown.pack) ?: PenyusupPacks.ALL.first()
    override val seats: Int get() = shown.players
    val phase: String get() = shown.phase
    val round: Int get() = shown.round
    val lastRound = PenyusupRules.ROUNDS
    /** Clues are said out loud: one page for everyone. */
    val spoken: Boolean get() = shown.spoken
    fun title(language: String): String = pack.title.forLanguage(language)
    fun words(language: String): Array<String> = pack.words.map { it.forLanguage(language) }.toTypedArray()
    fun clues(language: String): Array<String> = pack.clues.map { it.text.forLanguage(language) }.toTypedArray()

    val word: Int get() = view.word
    val impostor: Int get() = view.impostor
    val starter: Int get() = shown.starter
    /** The seat that gave [clue], or -1. */
    fun giver(clue: Int): Int = shown.clues.firstOrNull { it.clue == clue }?.seat ?: -1
    fun cluesOf(seat: Int): IntArray = shown.cluesOf(seat).toIntArray()
    val given: Int get() = shown.clues.size
    fun isReady(seat: Int): Boolean = shown.isReady(seat)
    fun hasVoted(seat: Int): Boolean = shown.hasVoted(seat)
    val voting: Boolean get() = phase == PenyusupPhase.VOTE || phase == PenyusupPhase.REVOTE
    /** Everyone looks or reads; the host may close these phases for all. */
    private val reading: Boolean get() = phase == PenyusupPhase.LOOK || phase == PenyusupPhase.RESULT
    /** The impostor was caught this round; only once [decided]. */
    val caught: Boolean get() = shown.caught == true
    val decided: Boolean get() = shown.caught != null
    /** The word the caught impostor named. */
    val guess: Int get() = shown.guess ?: -1
    fun score(seat: Int): Int = shown.scores[seat]
    fun gained(seat: Int): Int = shown.gained.getOrElse(seat) { 0 }
    fun leaders(): IntArray = shown.leaders().toIntArray()
    override fun places(): IntArray = Ranked.placesForTeam(seats, shown.leaders()).toIntArray()

    /** [seat] has something to do. */
    fun acting(seat: Int): Boolean = seat in game.actingSeats(shown)
    /** Everyone acts at once, so while this page has something to do it is its turn. */
    override val turn: Int get() = if (viewer >= 0 && acting(viewer)) viewer else super.turn

    /** Seats this page can pick now, to vote for or accuse. */
    fun targets(): IntArray = when {
        phase == PenyusupPhase.TALK -> IntArray(seats) { it }
        voting && viewer >= 0 && !hasVoted(viewer) -> game.voteTargets(shown, viewer).toIntArray()
        else -> IntArray(0)
    }

    /** On a shared page: the word [seat] may see, or -1 for the impostor. */
    fun peek(seat: Int): Int = game.viewFor(shown, seat).word

    fun done(): Boolean = submit(PenyusupMove(done = true))
    fun giveClue(clue: Int): Boolean = submit(PenyusupMove(clue = clue))
    fun vote(seat: Int): Boolean = submit(PenyusupMove(vote = seat))
    fun accuse(seat: Int): Boolean = submit(PenyusupMove(accuse = seat))
    fun guessWord(word: Int): Boolean = submit(PenyusupMove(guess = word))
    /** Ends the result for everyone. */
    fun advance(): Boolean {
        if (!canAct || !link.hosting) return false
        link.send(0, PenyusupMove(advance = true))
        return true
    }

    override val clockKey: String get() = "$deals-$phase-$round-$given"
    /** Around one page nothing is timed. */
    override val turnSeconds: Int get() = if (link.shared) 0 else (when (phase) {
        PenyusupPhase.LOOK, PenyusupPhase.RESULT -> Krida.PENYUSUP_LOOK_MS
        PenyusupPhase.CLUE -> Krida.PENYUSUP_CLUE_MS
        PenyusupPhase.VOTE -> Krida.PENYUSUP_VOTE_MS
        else -> Krida.PENYUSUP_SHORT_MS
    } / 1000).toInt()
    override val autopilot: Boolean get() = !reading
    override val unhurried: Boolean get() = reading
    override fun timeOut(auto: Boolean): Boolean = when {
        reading && link.hosting -> advance()
        link.shared -> false
        else -> game.timeoutMove(view, turn, Random.Default)?.let(::submit) == true
    }

    override fun chores(): List<Chore> = buildList {
        val acting = game.actingSeats(shown)
        if (acting.any(link::isBot)) {
            add(Chore("bot $moves", when (phase) {
                PenyusupPhase.CLUE -> 2400
                PenyusupPhase.VOTE -> if (viewer < 0 || hasVoted(viewer)) 900 else 3000
                PenyusupPhase.GUESS -> 2000
                else -> 700
            }) { link.botPlay() })
        }
        if (phase == PenyusupPhase.VOTE && !spoken) {
            add(talk(clockKey, 1500, 4200) { PenyusupBot().chooseClaim(shown, it, Random.Default) })
        }
    }

    override fun prepare(update: Update<PenyusupState, PenyusupMove>) {
        super.prepare(update)
        cues = wire(PenyusupCues.between(view, see(update.state), viewer, still))
    }

    private fun wire(cues: List<PenyusupTimedCue>) = cues.map { WebPenyusupCue(it.cue.name, it.atMs.toInt()) }.toTypedArray()
}
