package com.ardeman.krida.balok

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.core.games.BalokBot
import com.ardeman.krida.core.games.BalokMove
import com.ardeman.krida.core.games.BalokState
import com.ardeman.krida.core.games.StandardRules
import com.ardeman.krida.core.protocol.Platform
import com.ardeman.krida.core.protocol.PlayerInfo
import com.ardeman.krida.core.session.HostSession
import com.ardeman.krida.core.session.LocalSeat
import com.ardeman.krida.core.transport.LocalTransport
import com.ardeman.krida.core.transport.Transport

class BalokUpdate(val state: BalokState, val fresh: Boolean)

/**
 * Balok on this phone. Session callbacks arrive on the main thread.
 * Several people pass the phone with the board in view; computers play on it.
 */
abstract class BalokTable {
    /** This device's seat, or null when more than one person shares the phone. */
    abstract val mySeat: Int?
    abstract val canRestart: Boolean

    var players by mutableStateOf<List<PlayerInfo>>(emptyList())
        protected set

    lateinit var latest: BalokState
        private set

    var onUpdate: ((BalokUpdate) -> Unit)? = null

    private var seq = 0

    val botSeats: Set<Int> get() = players.filter { it.bot }.map { it.seat }.toSet()

    protected fun first(state: BalokState, seq: Int) {
        latest = state
        this.seq = seq
    }

    protected var active = true
        private set

    protected fun deliver(state: BalokState, seq: Int) {
        if (!active) return
        val fresh = seq == this.seq + 1
        this.seq = seq
        latest = state
        onUpdate?.invoke(BalokUpdate(state, fresh))
    }

    fun name(seat: Int) = players.firstOrNull { it.seat == seat }?.name ?: "${seat + 1}"

    fun isLocal(seat: Int) = seat !in botSeats && (mySeat == null || mySeat == seat)

    abstract fun place(seat: Int, slot: Int, row: Int, col: Int): Boolean
    open fun stepBot() = Unit
    abstract fun restart()
    open fun leave() {
        active = false
        onUpdate = null
    }
}

class BalokHostTable(
    private val session: HostSession<BalokState, BalokMove>,
    override val mySeat: Int?,
    private val transport: Transport,
) : BalokTable() {
    override val canRestart = true

    init {
        players = session.players
        first(checkNotNull(session.state), session.seq)
        session.onPlayersChanged = { players = it }
        session.onStateChanged = { state ->
            players = session.players
            deliver(state, session.seq)
        }
    }

    override fun place(seat: Int, slot: Int, row: Int, col: Int) =
        active && isLocal(seat) && session.submitLocal(seat, BalokMove(slot, row, col)) == null

    override fun stepBot() {
        if (active) session.stepBot()
    }

    override fun restart() {
        if (active && latest.finished) session.restart()
    }

    override fun leave() {
        if (!active) return
        super.leave()
        transport.close()
    }

    companion object {
        /**
         * This phone with [seats] from the play card. People are named by [personName] (1..),
         * computers by [computerName] (1..), at [level].
         */
        fun onPhone(
            seats: List<LocalSeat>,
            personName: (Int) -> String,
            computerName: (Int) -> String,
            level: BalokBot.Level,
        ): BalokTable {
            val transport = LocalTransport()
            val session = HostSession(StandardRules.balok, transport, roomCode = "LOCAL")
            var person = 0
            var computer = 0
            var seat = 0
            var onlyPerson: Int? = null
            for (kind in seats) when (kind) {
                LocalSeat.PERSON -> {
                    session.addLocalPlayer(personName(++person), Platform.ANDROID)
                    if (person == 1) onlyPerson = seat
                    seat++
                }
                LocalSeat.COMPUTER -> {
                    session.addBot(computerName(++computer), Platform.ANDROID, BalokBot(level))
                    seat++
                }
                LocalSeat.EMPTY -> Unit
            }
            session.start()
            val mine = if (person == 1) onlyPerson else null
            return BalokHostTable(session, mySeat = mine, transport = transport)
        }
    }
}
