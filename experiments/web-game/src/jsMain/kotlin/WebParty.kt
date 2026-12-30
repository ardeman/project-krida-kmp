import com.ardeman.krida.core.protocol.ClaimCatalog
import com.ardeman.krida.core.session.GameRules
import com.ardeman.krida.core.session.HostSession

/** Something the host's clock does [ms] after it first had to, unless [key] is gone by then. */
internal class Chore(val key: String, val ms: Int, val act: () -> Unit)

/**
 * Penyusup and Werewolf: people talk in ready-made lines and act at the same time, so the host has
 * several clocks. Roles and words are secret, so the page only reads what its own seat may see.
 */
@JsExport
abstract class WebParty<S : Any, M : Any> internal constructor(link: WebLink, rules: GameRules<S, M>, first: S) :
    WebTable<S, M>(link, rules, first) {
    internal abstract val claims: ClaimCatalog
    private val clock = HostSession.defaultClock()
    private val due = mutableMapOf<String, Long>()
    private var acts = 0
    /** Games at this table, so a new one has new clocks. */
    internal var deals = 0
        private set
    private var talkedIn = ""

    override fun rolls(state: S) = emptyList<List<Int>>()
    override val opening: Boolean get() = false
    override fun roll(): Boolean = false

    /** This page's seat, -1 when several people share it. */
    val viewer: Int get() = if (link.shared) -1 else link.me
    val canClaim: Boolean get() = !link.shared && !finished
    fun needsTarget(claim: String): Boolean = claims.needsTarget(claim)

    override fun prepare(update: Update<S, M>) {
        if (finished && !rules.isFinished(update.state)) {
            deals++
            due.clear()
            redealt()
        }
    }
    internal open fun redealt() = Unit

    // The host's clocks

    internal abstract fun chores(): List<Chore>

    /** A computer's quick talk while [phase] lasts: the first line after [first], then one every [next]. */
    internal fun talk(phase: String, first: Int, next: Int, pick: (seat: Int) -> Pair<String, Int?>?) =
        Chore("talk $phase", if (talkedIn == phase) next else first) {
            talkedIn = phase
            link.botTalk(pick)
        }

    private fun waiting(): List<Pair<Chore, Long>> {
        if (!link.hosting || !idle || finished) return emptyList()
        val now = clock()
        val chores = chores()
        due.keys.retainAll(chores.map { it.key }.toSet())
        return chores.map { it to due.getOrPut(it.key) { now + it.ms } }
    }

    override val hostWait: Int get() = waiting().minOfOrNull { it.second }?.let { (it - clock()).coerceAtLeast(0).toInt() } ?: -1
    override val hostKey: String get() = "$moves $acts"
    override val hostGoesOn: Boolean get() = true
    override fun hostAct() {
        val chore = waiting().minByOrNull { it.second }?.first ?: return
        due.remove(chore.key)
        acts++
        chore.act()
    }
}
