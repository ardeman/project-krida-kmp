package com.ardeman.krida.cosmetics

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ardeman.krida.core.progress.Cosmetics
import com.ardeman.krida.core.progress.CosmeticsEngine
import com.ardeman.krida.core.progress.CosmeticsState
import com.ardeman.krida.core.protocol.CosmeticsWire
import com.ardeman.krida.progress.Progress
import com.ardeman.krida.progress.StarSync

/**
 * Owned / equipped cosmetics. Guests stay on device; signed-in players sync through
 * [StarSync]. Buys spend stars through [Progress].
 */
object CosmeticsStore {
    private const val PREFS = "cosmetics"
    private const val KEY = "snapshot"

    private lateinit var app: Context

    var state by mutableStateOf(CosmeticsState())
        private set

    fun init(context: Context) {
        app = context.applicationContext
        val raw = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        state = raw?.let { CosmeticsEngine.decode(it) } ?: CosmeticsState()
    }

    fun resolved() = com.ardeman.krida.core.progress.CosmeticsLoadout(
        frame = equipped(Cosmetics.Slot.FRAME),
        title = equipped(Cosmetics.Slot.TITLE),
        emotes = equipped(Cosmetics.Slot.EMOTES),
        dice = equipped(Cosmetics.Slot.DICE),
        congklakBoard = equipped(Cosmetics.Slot.CONGKLAK_BOARD),
        congklakSeeds = equipped(Cosmetics.Slot.CONGKLAK_SEEDS),
        ludoPawns = equipped(Cosmetics.Slot.LUDO_PAWNS),
        ularBoard = equipped(Cosmetics.Slot.ULAR_BOARD),
        gapleTiles = equipped(Cosmetics.Slot.GAPLE_TILES),
        kapalShips = equipped(Cosmetics.Slot.KAPAL_SHIPS),
        balokPieces = equipped(Cosmetics.Slot.BALOK_PIECES),
        werewolfRing = equipped(Cosmetics.Slot.WEREWOLF_RING),
    )

    fun wire(): CosmeticsWire? = resolved().forWire()

    fun owns(id: String): Boolean {
        val item = Cosmetics.def(id)
        if (item?.price == Cosmetics.Price.PLUS) {
            return com.ardeman.krida.progress.PlusStore.benefits
        }
        return CosmeticsEngine.owns(state, id)
    }

    fun equipped(slot: Cosmetics.Slot): String {
        val raw = state.equipped.idFor(slot)
        return if (owns(raw) && Cosmetics.def(raw)?.slot == slot) raw else Cosmetics.defaultFor(slot)
    }

    fun buy(itemId: String): Boolean {
        val purchase = CosmeticsEngine.buy(state, Progress.state.stars, itemId) ?: return false
        if (!Progress.spendStars(purchase.spent)) return false
        commit(purchase.cosmetics)
        StarSync.buy(itemId, purchase.spent)
        return true
    }

    fun equip(itemId: String) {
        commit(CosmeticsEngine.equipWithPlus(state, itemId, com.ardeman.krida.progress.PlusStore.benefits))
        StarSync.syncCosmetics()
    }

    /** [StarSync] took in the relay's items. */
    internal fun replace(next: CosmeticsState) = commit(next)

    private fun commit(next: CosmeticsState) {
        state = next
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, CosmeticsEngine.encode(state))
            .apply()
    }
}
