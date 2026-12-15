package com.ardeman.krida.core.progress

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** One reward or purchase the relay has not confirmed yet. */
@Serializable
data class StarOp(
    /** Grant key, or empty for a purchase. The same key is sent on every try, so it pays once. */
    val key: String = "",
    val xp: Int = 0,
    /** Stars gained; negative for a purchase. */
    val stars: Int = 0,
    /** Bought item id, or empty for a grant. */
    val item: String = "",
)

/**
 * What a signed-in phone still has to tell the relay, kept on the device so it survives
 * being offline. Until [linked], the phone's own balance has not been handed over yet.
 */
@Serializable
data class StarOutbox(
    val account: String = "",
    val linked: Boolean = false,
    val ops: List<StarOp> = emptyList(),
)

/**
 * Rules for a signed-in player's stars: the relay's balance is the final number, and the
 * phone shows it plus the [StarOutbox] (docs/protocol.md, "Progress"). Pure; each platform
 * stores the outbox and sends the requests one at a time, oldest first.
 */
object StarOutboxEngine {
    /** What to do with an operation after the relay answered [status] (0: not reached). */
    enum class Answer { DONE, REFUSED, RETRY }

    fun empty(): StarOutbox = StarOutbox()

    /** The outbox for [account]; another account's is dropped, never sent on its behalf. */
    fun open(box: StarOutbox, account: String): StarOutbox =
        if (box.account == account) box else StarOutbox(account = account)

    fun grant(box: StarOutbox, key: String, xp: Int, stars: Int): StarOutbox =
        if (xp <= 0 && stars <= 0) box else box.copy(ops = box.ops + StarOp(key = key, xp = xp, stars = stars))

    fun buy(box: StarOutbox, itemId: String, price: Int): StarOutbox =
        box.copy(ops = box.ops + StarOp(stars = -price, item = itemId))

    fun size(box: StarOutbox): Int = box.ops.size

    fun next(box: StarOutbox): StarOp? = box.ops.firstOrNull()

    /** Drops the oldest operation, once it is done or refused. */
    fun settled(box: StarOutbox): StarOutbox = box.copy(ops = box.ops.drop(1))

    /**
     * The relay took over the phone's balance and items. The first [included] operations
     * were already part of what the phone handed over.
     */
    fun linked(box: StarOutbox, included: Int): StarOutbox =
        box.copy(linked = true, ops = box.ops.drop(included))

    fun answer(status: Int): Answer = when (status) {
        in 200..299 -> Answer.DONE
        // Signed out, too slow or too many: the operation itself is fine.
        401, 403, 408, 429 -> Answer.RETRY
        in 400..499 -> Answer.REFUSED
        else -> Answer.RETRY
    }

    fun path(op: StarOp): String = if (op.item.isEmpty()) "/v1/progress/grant" else "/v1/cosmetics/buy"

    fun body(op: StarOp): String =
        if (op.item.isEmpty()) """{"key":"${op.key}","xp":${op.xp},"stars":${op.stars}}"""
        else """{"itemId":"${op.item}"}"""

    /** Sync body of a linked phone: counters only. 0 stars claims none; the relay keeps its own. */
    fun syncBody(state: ProgressState): String = ProgressEngine.encode(state.copy(stars = 0))

    /** The balance to show: the relay's [stars] plus everything it has not seen. */
    fun withRelayStars(state: ProgressState, stars: Int, box: StarOutbox): ProgressState =
        ProgressEngine.withStars(state, stars + box.ops.sumOf { it.stars })

    /** Takes in a progress snapshot from the relay: counters by max, stars from the relay. */
    fun adopt(local: ProgressState, remote: ProgressState, box: StarOutbox): ProgressState =
        withRelayStars(ProgressEngine.merge(local, remote), remote.stars, box)

    /**
     * Takes in a cosmetics snapshot from the relay. A star item stays only when the relay
     * has it or its purchase is still waiting; an equipped item that goes returns to default.
     */
    fun adoptCosmetics(local: CosmeticsState, remote: CosmeticsState, box: StarOutbox): CosmeticsState {
        val waiting = box.ops.mapNotNull { it.item.ifEmpty { null } }
        val kept = local.owned.filterTo(mutableSetOf()) { id ->
            Cosmetics.def(id)?.price != Cosmetics.Price.STARS || id in remote.owned || id in waiting
        }
        return CosmeticsEngine.merge(local.copy(owned = kept), remote)
    }

    /** Takes back an item whose purchase the relay refused. */
    fun refuse(state: CosmeticsState, itemId: String): CosmeticsState {
        val next = state.copy(owned = state.owned - itemId)
        return next.copy(equipped = CosmeticsEngine.resolved(next))
    }

    /** Answer to a purchase. */
    @Serializable
    data class Bought(val cosmetics: CosmeticsState, val stars: Int)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun decodeBought(raw: String): Bought? = try {
        json.decodeFromString(Bought.serializer(), raw)
    } catch (_: Exception) {
        null
    }

    fun encode(box: StarOutbox): String = json.encodeToString(box)

    fun decode(raw: String): StarOutbox? = try {
        json.decodeFromString(StarOutbox.serializer(), raw)
    } catch (_: Exception) {
        null
    }
}
