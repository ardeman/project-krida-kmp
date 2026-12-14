package com.ardeman.krida.core.progress

import com.ardeman.krida.core.protocol.CosmeticsWire
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Shop catalogue, ownership and equipped loadout for phase 3. Pure; platforms draw and
 * store. See docs/mockups/cosmetics.md.
 */
object Cosmetics {
    enum class Slot {
        FRAME, TITLE, EMOTES, DICE,
        CONGKLAK_BOARD, CONGKLAK_SEEDS,
        LUDO_PAWNS, ULAR_BOARD, GAPLE_TILES, KAPAL_SHIPS, BALOK_PIECES, WEREWOLF_RING,
    }

    enum class Filter {
        ALL, CONGKLAK, LUDO, ULAR, GAPLE, KAPAL, BALOK, WEREWOLF, FRAME, TITLE, EMOTES,
    }

    /**
     * How an item is obtained. Plus rows require an active entitlement. Season rows are granted.
     * Tester rows are redeemed with tester points on the site and granted by the relay.
     */
    enum class Price {
        FREE,
        STARS,
        PLUS,
        SEASON,
        TESTER,
    }

    data class Item(
        val id: String,
        val slot: Slot,
        val price: Price,
        /** Stars cost when [price] is [Price.STARS]; 0 otherwise. */
        val stars: Int = 0,
        /** True for the free default of its slot (always owned). */
        val isDefault: Boolean = false,
    )

    /** Tester-only frame; the relay grants it (relay/src/uji-redeem.ts). */
    const val TESTER_FRAME: String = "frame_tester"

    val ALL: List<Item> = listOf(
        Item("frame_default", Slot.FRAME, Price.FREE, isDefault = true),
        Item("frame_gold", Slot.FRAME, Price.STARS, 60),
        Item("frame_seed", Slot.FRAME, Price.STARS, 80),
        Item("frame_plus", Slot.FRAME, Price.PLUS),
        Item(Season.FRAME, Slot.FRAME, Price.SEASON),
        Item(TESTER_FRAME, Slot.FRAME, Price.TESTER),

        Item("title_none", Slot.TITLE, Price.FREE, isDefault = true),
        Item(Season.TITLE, Slot.TITLE, Price.SEASON),
        /** Weekly cup champion title (earned, not sold). */
        Item("title_cup", Slot.TITLE, Price.SEASON),

        Item("emotes_default", Slot.EMOTES, Price.FREE, isDefault = true),
        Item("emotes_ramai", Slot.EMOTES, Price.STARS, 100),
        Item("emotes_plus", Slot.EMOTES, Price.PLUS),

        Item("dice_classic", Slot.DICE, Price.FREE, isDefault = true),
        Item("dice_ocean", Slot.DICE, Price.PLUS),
        Item("dice_orchid", Slot.DICE, Price.PLUS),
        Item("dice_gold", Slot.DICE, Price.STARS, 60),

        Item("congklak_board_teak", Slot.CONGKLAK_BOARD, Price.FREE, isDefault = true),
        Item("congklak_board_ebony", Slot.CONGKLAK_BOARD, Price.STARS, 120),
        Item("congklak_seeds_classic", Slot.CONGKLAK_SEEDS, Price.FREE, isDefault = true),
        Item("congklak_seeds_jade", Slot.CONGKLAK_SEEDS, Price.STARS, 80),

        Item("ludo_pawn_classic", Slot.LUDO_PAWNS, Price.FREE, isDefault = true),
        Item("ludo_pawn_clay", Slot.LUDO_PAWNS, Price.STARS, 100),

        Item("ular_board_classic", Slot.ULAR_BOARD, Price.FREE, isDefault = true),
        Item("ular_board_batik", Slot.ULAR_BOARD, Price.STARS, 120),

        Item("gaple_tile_classic", Slot.GAPLE_TILES, Price.FREE, isDefault = true),
        Item("gaple_tile_ivory", Slot.GAPLE_TILES, Price.STARS, 100),

        Item("kapal_ship_classic", Slot.KAPAL_SHIPS, Price.FREE, isDefault = true),
        Item("kapal_ship_pinisi", Slot.KAPAL_SHIPS, Price.STARS, 100),

        Item("balok_classic", Slot.BALOK_PIECES, Price.FREE, isDefault = true),
        Item("balok_candy", Slot.BALOK_PIECES, Price.STARS, 80),

        Item("werewolf_village_classic", Slot.WEREWOLF_RING, Price.FREE, isDefault = true),
        Item("werewolf_village_dusk", Slot.WEREWOLF_RING, Price.STARS, 120),
    )

    private val byId: Map<String, Item> = ALL.associateBy { it.id }

    fun def(id: String): Item? = byId[id]

    fun defaults(): Set<String> = ALL.filter { it.isDefault }.map { it.id }.toSet()

    fun defaultFor(slot: Slot): String =
        ALL.first { it.slot == slot && it.isDefault }.id

    fun forFilter(filter: Filter): List<Item> = when (filter) {
        Filter.ALL -> ALL
        Filter.FRAME -> ALL.filter { it.slot == Slot.FRAME }
        Filter.TITLE -> ALL.filter { it.slot == Slot.TITLE }
        Filter.EMOTES -> ALL.filter { it.slot == Slot.EMOTES }
        Filter.CONGKLAK -> ALL.filter {
            it.slot == Slot.CONGKLAK_BOARD || it.slot == Slot.CONGKLAK_SEEDS
        }
        Filter.LUDO -> ALL.filter { it.slot == Slot.LUDO_PAWNS || it.slot == Slot.DICE }
        Filter.ULAR -> ALL.filter { it.slot == Slot.ULAR_BOARD || it.slot == Slot.DICE }
        Filter.GAPLE -> ALL.filter { it.slot == Slot.GAPLE_TILES }
        Filter.KAPAL -> ALL.filter { it.slot == Slot.KAPAL_SHIPS }
        Filter.BALOK -> ALL.filter { it.slot == Slot.BALOK_PIECES }
        Filter.WEREWOLF -> ALL.filter { it.slot == Slot.WEREWOLF_RING }
    }

    fun itemsInSlot(slot: Slot): List<Item> = ALL.filter { it.slot == slot }

    /**
     * Extra emote ids unlocked by [packId] (beyond the classic six). Unknown / default → none.
     */
    fun extraEmoteIds(packId: String): List<String> = when (packId) {
        "emotes_ramai" -> listOf("mantap", "sabar", "gas", "aduh")
        else -> emptyList()
    }

    /** Wood base + dark bowl tint for a congklak board skin (linear sRGB 0..1). */
    fun congklakWood(boardId: String): Pair<FloatArray, FloatArray> = when (boardId) {
        "congklak_board_ebony" ->
            floatArrayOf(0.22f, 0.16f, 0.12f) to floatArrayOf(0.12f, 0.08f, 0.06f)
        else ->
            floatArrayOf(0.64f, 0.42f, 0.24f) to floatArrayOf(0.44f, 0.27f, 0.15f)
    }

    /** Seed colours for seat 0 and seat 1. */
    fun congklakSeeds(seedsId: String): Array<FloatArray> = when (seedsId) {
        "congklak_seeds_jade" -> arrayOf(
            floatArrayOf(0.55f, 0.82f, 0.62f),
            floatArrayOf(0.28f, 0.55f, 0.42f),
        )
        else -> arrayOf(
            floatArrayOf(0.95f, 0.90f, 0.78f),
            floatArrayOf(0.82f, 0.62f, 0.40f),
        )
    }

    /** Soft rim colour for an avatar frame (null = no extra ring). */
    fun frameRgb(frameId: String): FloatArray? = when (frameId) {
        "frame_gold" -> floatArrayOf(0.95f, 0.78f, 0.28f)
        Season.FRAME -> floatArrayOf(0.98f, 0.72f, 0.18f)
        "frame_seed" -> floatArrayOf(0.72f, 0.52f, 0.28f)
        TESTER_FRAME -> floatArrayOf(0.18f, 0.60f, 0.56f)
        else -> null
    }

    /**
     * Die body / shade / pip colours for [diceId]. Gold keeps the cream body and paints
     * every pip gold (including the classic four-colour face).
     */
    data class DiceColors(
        val body: FloatArray,
        val shade: FloatArray,
        val pip: FloatArray,
        val pipFour: Array<FloatArray>,
    )

    fun diceColors(diceId: String): DiceColors = when (diceId) {
        "dice_ocean", "dice_orchid" -> {
            val ocean = diceId == "dice_ocean"
            val pip = if (ocean) floatArrayOf(0.55f, 1f, 0.90f) else floatArrayOf(1f, 0.89f, 0.55f)
            DiceColors(
                body = if (ocean) floatArrayOf(0.06f, 0.29f, 0.45f) else floatArrayOf(0.49f, 0.16f, 0.52f),
                shade = if (ocean) floatArrayOf(0.04f, 0.18f, 0.33f) else floatArrayOf(0.32f, 0.09f, 0.37f),
                pip = pip, pipFour = Array(4) { pip.copyOf() },
            )
        }
        "dice_gold" -> {
            val gold = floatArrayOf(0.95f, 0.78f, 0.28f)
            DiceColors(
                body = floatArrayOf(1f, 0.969f, 0.925f),
                shade = floatArrayOf(1f, 0.9f, 0.94f),
                pip = gold,
                pipFour = Array(4) { gold.copyOf() },
            )
        }
        else -> DiceColors(
            body = floatArrayOf(1f, 0.969f, 0.925f),
            shade = floatArrayOf(1f, 0.9f, 0.94f),
            pip = floatArrayOf(0.561f, 0.333f, 0.165f),
            pipFour = arrayOf(
                floatArrayOf(0.839f, 0.271f, 0.239f),
                floatArrayOf(0.184f, 0.435f, 0.820f),
                floatArrayOf(0.941f, 0.706f, 0.161f),
                floatArrayOf(0.243f, 0.604f, 0.310f),
            ),
        )
    }

    /** Face-up tile base for gaple (classic ivory cream vs warmer ivory skin). */
    fun gapleTileBase(tilesId: String): FloatArray = when (tilesId) {
        "gaple_tile_ivory" -> floatArrayOf(0.94f, 0.90f, 0.82f)
        else -> floatArrayOf(0.98f, 0.95f, 0.88f)
    }

    /**
     * Softens a balok seat colour toward pastel candy when [piecesId] is `balok_candy`;
     * otherwise returns a copy of [seatRgb].
     */
    fun balokSeatTint(seatRgb: FloatArray, piecesId: String): FloatArray = when (piecesId) {
        "balok_candy" -> floatArrayOf(
            seatRgb[0] * 0.45f + 1.00f * 0.55f,
            seatRgb[1] * 0.45f + 0.82f * 0.55f,
            seatRgb[2] * 0.45f + 0.88f * 0.55f,
        )
        else -> seatRgb.copyOf()
    }

    /**
     * Mixes a ludo team colour toward terracotta clay when [pawnsId] is `ludo_pawn_clay`.
     */
    fun ludoPawnTint(seatRgb: FloatArray, pawnsId: String): FloatArray = when (pawnsId) {
        "ludo_pawn_clay" -> floatArrayOf(
            seatRgb[0] * 0.40f + 0.85f * 0.60f,
            seatRgb[1] * 0.40f + 0.55f * 0.60f,
            seatRgb[2] * 0.40f + 0.40f * 0.60f,
        )
        else -> seatRgb.copyOf()
    }

    /** Cream / wood / gold / checker tile colours for an ular tangga board skin. */
    data class UlarBoardPalette(
        val cream: FloatArray,
        val wood: FloatArray,
        val gold: FloatArray,
        val tiles: Array<FloatArray>,
    )

    fun ularBoardPalette(boardId: String): UlarBoardPalette = when (boardId) {
        "ular_board_batik" -> UlarBoardPalette(
            cream = floatArrayOf(0.94f, 0.88f, 0.96f),
            wood = floatArrayOf(0.42f, 0.26f, 0.36f),
            gold = floatArrayOf(0.88f, 0.62f, 0.32f),
            tiles = arrayOf(
                floatArrayOf(0.72f, 0.42f, 0.62f),
                floatArrayOf(0.55f, 0.35f, 0.55f),
                floatArrayOf(0.48f, 0.40f, 0.62f),
                floatArrayOf(0.68f, 0.48f, 0.40f),
            ),
        )
        else -> UlarBoardPalette(
            cream = floatArrayOf(0.99f, 0.95f, 0.85f),
            wood = floatArrayOf(0.64f, 0.42f, 0.24f),
            gold = floatArrayOf(0.95f, 0.72f, 0.29f),
            tiles = arrayOf(
                floatArrayOf(0.98f, 0.80f, 0.62f),
                floatArrayOf(0.74f, 0.88f, 0.66f),
                floatArrayOf(0.70f, 0.84f, 0.94f),
                floatArrayOf(0.99f, 0.86f, 0.48f),
            ),
        )
    }

    /**
     * SmoothShape base colour for perang kapal ships. Pinisi uses warm wood so the
     * shaded hull/deck parts read as timber instead of grey steel.
     */
    fun kapalShipBase(shipsId: String, submarine: Boolean): FloatArray = when (shipsId) {
        "kapal_ship_pinisi" ->
            if (submarine) floatArrayOf(0.28f, 0.18f, 0.12f)
            else floatArrayOf(0.55f, 0.38f, 0.22f)
        else ->
            // Match PerangKapalBoard STRUCT / SUB_BASE.
            if (submarine) floatArrayOf(0.48f, 0.575f, 0.69f)
            else floatArrayOf(0.76f, 0.78f, 0.80f)
    }

    /** Hull swatch for the 2D fleet tray (same wood shift as [kapalShipBase]). */
    fun kapalHullTint(hullRgb: FloatArray, shipsId: String): FloatArray = when (shipsId) {
        "kapal_ship_pinisi" -> floatArrayOf(
            hullRgb[0] * 0.35f + 0.45f * 0.65f,
            hullRgb[1] * 0.35f + 0.28f * 0.65f,
            hullRgb[2] * 0.35f + 0.16f * 0.65f,
        )
        else -> hullRgb.copyOf()
    }

    /** Campfire / moon / ring colours for the werewolf village skin. */
    data class WerewolfVillagePalette(
        val flameOut: FloatArray,
        val flameMid: FloatArray,
        val flameCore: FloatArray,
        val moon: FloatArray,
        val star: FloatArray,
        val ring: FloatArray,
    )

    fun werewolfVillagePalette(ringId: String): WerewolfVillagePalette = when (ringId) {
        "werewolf_village_dusk" -> WerewolfVillagePalette(
            flameOut = floatArrayOf(0.78f, 0.28f, 0.42f),
            flameMid = floatArrayOf(0.98f, 0.55f, 0.28f),
            flameCore = floatArrayOf(1f, 0.88f, 0.62f),
            moon = floatArrayOf(0.98f, 0.78f, 0.55f),
            star = floatArrayOf(0.86f, 0.82f, 1f),
            ring = floatArrayOf(0.55f, 0.40f, 0.85f),
        )
        else -> WerewolfVillagePalette(
            flameOut = floatArrayOf(0.96f, 0.42f, 0.14f),
            flameMid = floatArrayOf(1f, 0.68f, 0.18f),
            flameCore = floatArrayOf(1f, 0.92f, 0.56f),
            moon = floatArrayOf(0.98f, 0.95f, 0.84f),
            star = floatArrayOf(1f, 0.97f, 0.82f),
            ring = floatArrayOf(1f, 0.82f, 0.36f),
        )
    }

    /**
     * Shop / locker swatch for [id], or null when the row uses a default tan tile.
     * Keeps Android and iOS on the same RGB as the in-game helpers.
     */
    fun previewRgb(id: String): FloatArray? = when (id) {
        "frame_gold", "frame_seed", Season.FRAME, TESTER_FRAME -> frameRgb(id)
        "congklak_board_ebony", "congklak_board_teak" -> congklakWood(id).first
        "congklak_seeds_jade", "congklak_seeds_classic" -> congklakSeeds(id)[0]
        "dice_ocean", "dice_orchid" -> diceColors(id).body
        "dice_gold" -> diceColors(id).pip
        "ludo_pawn_clay" -> floatArrayOf(0.85f, 0.55f, 0.40f)
        "ular_board_batik" -> ularBoardPalette(id).tiles[1]
        "gaple_tile_ivory" -> gapleTileBase(id)
        "kapal_ship_pinisi" -> kapalShipBase(id, submarine = false)
        "balok_candy" -> floatArrayOf(0.95f, 0.55f, 0.65f)
        "werewolf_village_dusk" -> werewolfVillagePalette(id).ring
        else -> null
    }
}

/**
 * Equipped ids per slot. Omitted / unknown fields resolve to the free default when read
 * through [CosmeticsEngine.resolved].
 */
@Serializable
data class CosmeticsLoadout(
    val frame: String = Cosmetics.defaultFor(Cosmetics.Slot.FRAME),
    val title: String = Cosmetics.defaultFor(Cosmetics.Slot.TITLE),
    val emotes: String = Cosmetics.defaultFor(Cosmetics.Slot.EMOTES),
    val dice: String = Cosmetics.defaultFor(Cosmetics.Slot.DICE),
    val congklakBoard: String = Cosmetics.defaultFor(Cosmetics.Slot.CONGKLAK_BOARD),
    val congklakSeeds: String = Cosmetics.defaultFor(Cosmetics.Slot.CONGKLAK_SEEDS),
    val ludoPawns: String = Cosmetics.defaultFor(Cosmetics.Slot.LUDO_PAWNS),
    val ularBoard: String = Cosmetics.defaultFor(Cosmetics.Slot.ULAR_BOARD),
    val gapleTiles: String = Cosmetics.defaultFor(Cosmetics.Slot.GAPLE_TILES),
    val kapalShips: String = Cosmetics.defaultFor(Cosmetics.Slot.KAPAL_SHIPS),
    val balokPieces: String = Cosmetics.defaultFor(Cosmetics.Slot.BALOK_PIECES),
    val werewolfRing: String = Cosmetics.defaultFor(Cosmetics.Slot.WEREWOLF_RING),
) {
    fun idFor(slot: Cosmetics.Slot): String = when (slot) {
        Cosmetics.Slot.FRAME -> frame
        Cosmetics.Slot.TITLE -> title
        Cosmetics.Slot.EMOTES -> emotes
        Cosmetics.Slot.DICE -> dice
        Cosmetics.Slot.CONGKLAK_BOARD -> congklakBoard
        Cosmetics.Slot.CONGKLAK_SEEDS -> congklakSeeds
        Cosmetics.Slot.LUDO_PAWNS -> ludoPawns
        Cosmetics.Slot.ULAR_BOARD -> ularBoard
        Cosmetics.Slot.GAPLE_TILES -> gapleTiles
        Cosmetics.Slot.KAPAL_SHIPS -> kapalShips
        Cosmetics.Slot.BALOK_PIECES -> balokPieces
        Cosmetics.Slot.WEREWOLF_RING -> werewolfRing
    }

    fun withEquipped(slot: Cosmetics.Slot, id: String): CosmeticsLoadout = when (slot) {
        Cosmetics.Slot.FRAME -> copy(frame = id)
        Cosmetics.Slot.TITLE -> copy(title = id)
        Cosmetics.Slot.EMOTES -> copy(emotes = id)
        Cosmetics.Slot.DICE -> copy(dice = id)
        Cosmetics.Slot.CONGKLAK_BOARD -> copy(congklakBoard = id)
        Cosmetics.Slot.CONGKLAK_SEEDS -> copy(congklakSeeds = id)
        Cosmetics.Slot.LUDO_PAWNS -> copy(ludoPawns = id)
        Cosmetics.Slot.ULAR_BOARD -> copy(ularBoard = id)
        Cosmetics.Slot.GAPLE_TILES -> copy(gapleTiles = id)
        Cosmetics.Slot.KAPAL_SHIPS -> copy(kapalShips = id)
        Cosmetics.Slot.BALOK_PIECES -> copy(balokPieces = id)
        Cosmetics.Slot.WEREWOLF_RING -> copy(werewolfRing = id)
    }

    /** Optional wire form: fields at their free default are omitted (null). */
    fun forWire(): CosmeticsWire? {
        fun nonDefault(id: String, slot: Cosmetics.Slot): String? =
            id.takeUnless { it == Cosmetics.defaultFor(slot) }
        val wire = CosmeticsWire(
            frame = nonDefault(frame, Cosmetics.Slot.FRAME),
            title = nonDefault(title, Cosmetics.Slot.TITLE),
            emotes = nonDefault(emotes, Cosmetics.Slot.EMOTES),
            dice = nonDefault(dice, Cosmetics.Slot.DICE),
            congklakBoard = nonDefault(congklakBoard, Cosmetics.Slot.CONGKLAK_BOARD),
            congklakSeeds = nonDefault(congklakSeeds, Cosmetics.Slot.CONGKLAK_SEEDS),
            ludoPawns = nonDefault(ludoPawns, Cosmetics.Slot.LUDO_PAWNS),
            ularBoard = nonDefault(ularBoard, Cosmetics.Slot.ULAR_BOARD),
            gapleTiles = nonDefault(gapleTiles, Cosmetics.Slot.GAPLE_TILES),
            kapalShips = nonDefault(kapalShips, Cosmetics.Slot.KAPAL_SHIPS),
            balokPieces = nonDefault(balokPieces, Cosmetics.Slot.BALOK_PIECES),
            werewolfRing = nonDefault(werewolfRing, Cosmetics.Slot.WEREWOLF_RING),
        )
        return if (wire.isEmpty()) null else wire
    }
}

@Serializable
data class CosmeticsState(
    val owned: Set<String> = Cosmetics.defaults(),
    val equipped: CosmeticsLoadout = CosmeticsLoadout(),
)

data class CosmeticsPurchase(
    val cosmetics: CosmeticsState,
    val stars: Int,
    val spent: Int,
)

/**
 * Buy / equip / merge / wire helpers. Stars never go negative; Plus items cannot be bought.
 */
object CosmeticsEngine {
    fun empty(): CosmeticsState = CosmeticsState()

    fun owned(state: CosmeticsState): Set<String> = state.owned + Cosmetics.defaults()

    fun owns(state: CosmeticsState, id: String): Boolean = id in owned(state)

    fun equippedId(state: CosmeticsState, slot: Cosmetics.Slot): String {
        val raw = state.equipped.idFor(slot)
        return if (owns(state, raw) && Cosmetics.def(raw)?.slot == slot) {
            raw
        } else {
            Cosmetics.defaultFor(slot)
        }
    }

    fun resolved(state: CosmeticsState): CosmeticsLoadout = CosmeticsLoadout(
        frame = equippedId(state, Cosmetics.Slot.FRAME),
        title = equippedId(state, Cosmetics.Slot.TITLE),
        emotes = equippedId(state, Cosmetics.Slot.EMOTES),
        dice = equippedId(state, Cosmetics.Slot.DICE),
        congklakBoard = equippedId(state, Cosmetics.Slot.CONGKLAK_BOARD),
        congklakSeeds = equippedId(state, Cosmetics.Slot.CONGKLAK_SEEDS),
        ludoPawns = equippedId(state, Cosmetics.Slot.LUDO_PAWNS),
        ularBoard = equippedId(state, Cosmetics.Slot.ULAR_BOARD),
        gapleTiles = equippedId(state, Cosmetics.Slot.GAPLE_TILES),
        kapalShips = equippedId(state, Cosmetics.Slot.KAPAL_SHIPS),
        balokPieces = equippedId(state, Cosmetics.Slot.BALOK_PIECES),
        werewolfRing = equippedId(state, Cosmetics.Slot.WEREWOLF_RING),
    )

    /** Resolve a peer (or wire) loadout: unknown ids → default. */
    fun resolvePeer(wire: CosmeticsWire?): CosmeticsLoadout {
        if (wire == null) return CosmeticsLoadout()
        fun pick(raw: String?, slot: Cosmetics.Slot): String {
            val id = raw?.takeIf { it.isNotEmpty() } ?: return Cosmetics.defaultFor(slot)
            val def = Cosmetics.def(id)
            return if (def != null && def.slot == slot) id else Cosmetics.defaultFor(slot)
        }
        return CosmeticsLoadout(
            frame = pick(wire.frame, Cosmetics.Slot.FRAME),
            title = pick(wire.title, Cosmetics.Slot.TITLE),
            emotes = pick(wire.emotes, Cosmetics.Slot.EMOTES),
            dice = pick(wire.dice, Cosmetics.Slot.DICE),
            congklakBoard = pick(wire.congklakBoard, Cosmetics.Slot.CONGKLAK_BOARD),
            congklakSeeds = pick(wire.congklakSeeds, Cosmetics.Slot.CONGKLAK_SEEDS),
            ludoPawns = pick(wire.ludoPawns, Cosmetics.Slot.LUDO_PAWNS),
            ularBoard = pick(wire.ularBoard, Cosmetics.Slot.ULAR_BOARD),
            gapleTiles = pick(wire.gapleTiles, Cosmetics.Slot.GAPLE_TILES),
            kapalShips = pick(wire.kapalShips, Cosmetics.Slot.KAPAL_SHIPS),
            balokPieces = pick(wire.balokPieces, Cosmetics.Slot.BALOK_PIECES),
            werewolfRing = pick(wire.werewolfRing, Cosmetics.Slot.WEREWOLF_RING),
        )
    }

    fun canBuy(state: CosmeticsState, stars: Int, itemId: String): Boolean {
        val item = Cosmetics.def(itemId) ?: return false
        if (item.price != Cosmetics.Price.STARS) return false
        if (owns(state, itemId)) return false
        return stars >= item.stars
    }

    fun starsShort(state: CosmeticsState, stars: Int, itemId: String): Int {
        val item = Cosmetics.def(itemId) ?: return 0
        if (item.price != Cosmetics.Price.STARS || owns(state, itemId)) return 0
        return (item.stars - stars).coerceAtLeast(0)
    }

    /**
     * Spends stars and owns + auto-equips [itemId]. Returns null when the buy is refused
     * (unknown, Plus, already owned, or not enough stars).
     */
    fun buy(state: CosmeticsState, stars: Int, itemId: String): CosmeticsPurchase? {
        val item = Cosmetics.def(itemId) ?: return null
        if (item.price != Cosmetics.Price.STARS) return null
        if (owns(state, itemId)) return null
        if (stars < item.stars) return null
        val next = CosmeticsState(
            owned = owned(state) + itemId,
            equipped = resolved(state).withEquipped(item.slot, itemId),
        )
        return CosmeticsPurchase(next, stars - item.stars, item.stars)
    }

    /** Equip an owned item; unowned / wrong slot is ignored. */
    fun equipWithPlus(state: CosmeticsState, itemId: String, benefits: Boolean): CosmeticsState {
        if (Cosmetics.def(itemId)?.price != Cosmetics.Price.PLUS) return equip(state, itemId)
        if (!benefits) return state
        return equip(state.copy(owned = state.owned + itemId), itemId)
    }

    fun equip(state: CosmeticsState, itemId: String): CosmeticsState {
        val item = Cosmetics.def(itemId) ?: return state
        if (!owns(state, itemId)) return state
        return state.copy(equipped = resolved(state).withEquipped(item.slot, itemId))
    }

    /** Union owned; keep equipped from the side that owns more paid items, else [local]. */
    fun merge(local: CosmeticsState, remote: CosmeticsState): CosmeticsState {
        val owned = owned(local) + owned(remote)
        val localPaid = owned(local).count { Cosmetics.def(it)?.price == Cosmetics.Price.STARS }
        val remotePaid = owned(remote).count { Cosmetics.def(it)?.price == Cosmetics.Price.STARS }
        val base = if (remotePaid > localPaid) remote else local
        val equipped = CosmeticsLoadout(
            frame = pickOwned(base.equipped.frame, owned, Cosmetics.Slot.FRAME),
            title = pickOwned(base.equipped.title, owned, Cosmetics.Slot.TITLE),
            emotes = pickOwned(base.equipped.emotes, owned, Cosmetics.Slot.EMOTES),
            dice = pickOwned(base.equipped.dice, owned, Cosmetics.Slot.DICE),
            congklakBoard = pickOwned(base.equipped.congklakBoard, owned, Cosmetics.Slot.CONGKLAK_BOARD),
            congklakSeeds = pickOwned(base.equipped.congklakSeeds, owned, Cosmetics.Slot.CONGKLAK_SEEDS),
            ludoPawns = pickOwned(base.equipped.ludoPawns, owned, Cosmetics.Slot.LUDO_PAWNS),
            ularBoard = pickOwned(base.equipped.ularBoard, owned, Cosmetics.Slot.ULAR_BOARD),
            gapleTiles = pickOwned(base.equipped.gapleTiles, owned, Cosmetics.Slot.GAPLE_TILES),
            kapalShips = pickOwned(base.equipped.kapalShips, owned, Cosmetics.Slot.KAPAL_SHIPS),
            balokPieces = pickOwned(base.equipped.balokPieces, owned, Cosmetics.Slot.BALOK_PIECES),
            werewolfRing = pickOwned(base.equipped.werewolfRing, owned, Cosmetics.Slot.WEREWOLF_RING),
        )
        return CosmeticsState(owned = owned, equipped = equipped)
    }

    private fun pickOwned(id: String, owned: Set<String>, slot: Cosmetics.Slot): String {
        val def = Cosmetics.def(id)
        return if (def != null && def.slot == slot && id in owned) id else Cosmetics.defaultFor(slot)
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encode(state: CosmeticsState): String = json.encodeToString(state)

    fun decode(raw: String): CosmeticsState? = try {
        json.decodeFromString(CosmeticsState.serializer(), raw)
    } catch (_: Exception) {
        null
    }

    fun encodeLoadout(loadout: CosmeticsLoadout): String = json.encodeToString(loadout)

    fun decodeLoadout(raw: String): CosmeticsLoadout? = try {
        json.decodeFromString(CosmeticsLoadout.serializer(), raw)
    } catch (_: Exception) {
        null
    }

    /** Swift-friendly owned list. */
    fun ownedIds(state: CosmeticsState): List<String> = owned(state).sorted()

    fun itemIds(): List<String> = Cosmetics.ALL.map { it.id }

    fun filterIds(): List<String> = Cosmetics.Filter.entries.map { it.name.lowercase() }
}
