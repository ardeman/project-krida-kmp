package com.ardeman.krida.core

import com.ardeman.krida.core.progress.Cosmetics
import com.ardeman.krida.core.progress.CosmeticsEngine
import com.ardeman.krida.core.progress.CosmeticsState
import com.ardeman.krida.core.progress.ProgressEngine
import com.ardeman.krida.core.progress.ProgressState
import com.ardeman.krida.core.protocol.CosmeticsWire
import com.ardeman.krida.core.protocol.Emotes
import com.ardeman.krida.core.protocol.Message
import com.ardeman.krida.core.protocol.Platform
import com.ardeman.krida.core.protocol.PlayerInfo
import com.ardeman.krida.core.protocol.Codec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CosmeticsTest {
    @Test
    fun defaultsAreOwnedAndFree() {
        val s = CosmeticsEngine.empty()
        assertTrue(CosmeticsEngine.owns(s, "frame_default"))
        assertTrue(CosmeticsEngine.owns(s, "congklak_board_teak"))
        assertEquals("frame_default", CosmeticsEngine.equippedId(s, Cosmetics.Slot.FRAME))
        assertFalse(CosmeticsEngine.canBuy(s, 1000, "frame_default"))
        assertFalse(CosmeticsEngine.canBuy(s, 1000, "frame_plus"))
    }

    @Test
    fun buySpendsStarsAndAutoEquips() {
        val s = CosmeticsEngine.empty()
        assertTrue(CosmeticsEngine.canBuy(s, 80, "frame_gold"))
        assertEquals(0, CosmeticsEngine.starsShort(s, 80, "frame_gold"))
        assertEquals(20, CosmeticsEngine.starsShort(s, 40, "frame_gold"))
        val bought = CosmeticsEngine.buy(s, 100, "frame_gold")
        assertNotNull(bought)
        assertEquals(40, bought.stars)
        assertEquals(60, bought.spent)
        assertTrue(CosmeticsEngine.owns(bought.cosmetics, "frame_gold"))
        assertEquals("frame_gold", CosmeticsEngine.equippedId(bought.cosmetics, Cosmetics.Slot.FRAME))
        assertNull(CosmeticsEngine.buy(bought.cosmetics, 1000, "frame_gold"))
        assertNull(CosmeticsEngine.buy(s, 50, "frame_gold"))
    }

    @Test
    fun equipIgnoresUnowned() {
        val s = CosmeticsEngine.empty()
        val next = CosmeticsEngine.equip(s, "frame_gold")
        assertEquals("frame_default", CosmeticsEngine.equippedId(next, Cosmetics.Slot.FRAME))
        val owned = CosmeticsState(owned = Cosmetics.defaults() + "frame_gold")
        assertEquals(
            "frame_gold",
            CosmeticsEngine.equippedId(CosmeticsEngine.equip(owned, "frame_gold"), Cosmetics.Slot.FRAME),
        )
    }

    @Test
    fun progressSpendStars() {
        val p = ProgressState(stars = 100)
        assertEquals(40, ProgressEngine.spendStars(p, 60)?.stars)
        assertNull(ProgressEngine.spendStars(p, 101))
    }

    @Test
    fun peerUnknownFallsBack() {
        val wire = CosmeticsWire(frame = "frame_nope", congklakBoard = "congklak_board_ebony")
        val resolved = CosmeticsEngine.resolvePeer(wire)
        assertEquals("frame_default", resolved.frame)
        assertEquals("congklak_board_ebony", resolved.congklakBoard)
    }

    @Test
    fun peerLudoAndBalokSkins() {
        val wire = CosmeticsWire(ludoPawns = "ludo_pawn_clay", balokPieces = "balok_candy")
        val resolved = CosmeticsEngine.resolvePeer(wire)
        assertEquals("ludo_pawn_clay", resolved.ludoPawns)
        assertEquals("balok_candy", resolved.balokPieces)
        val bad = CosmeticsEngine.resolvePeer(CosmeticsWire(ludoPawns = "ludo_pawn_nope"))
        assertEquals("ludo_pawn_classic", bad.ludoPawns)
    }

    @Test
    fun wireOmitsDefaults() {
        val full = CosmeticsEngine.resolved(
            CosmeticsEngine.buy(CosmeticsEngine.empty(), 200, "frame_gold")!!.cosmetics,
        )
        val wire = full.forWire()
        assertNotNull(wire)
        assertEquals("frame_gold", wire.frame)
        assertNull(wire.emotes)
        assertNull(CosmeticsLoadoutDefaults().forWire())
    }

    @Test
    fun helloAndPlayersCarryCosmetics() {
        val cosmetics = CosmeticsWire(frame = "frame_gold")
        val hello = Message.Hello(1, "Ayu", Platform.IOS, cosmetics = cosmetics)
        assertEquals(hello, Codec.decode(Codec.encode(hello)))
        val text = Codec.encode(hello).decodeToString()
        assertTrue(text.contains("\"cosmetics\""))
        assertTrue(text.contains("\"frame\":\"frame_gold\""))
        val players = listOf(
            PlayerInfo(0, "Ayu", Platform.IOS, cosmetics = cosmetics),
        )
        val lobby = Message.Lobby(players, you = 0)
        assertEquals(lobby, Codec.decode(Codec.encode(lobby)))
    }

    @Test
    fun emotePacks() {
        assertEquals(6, Emotes.forPack("emotes_default").size)
        assertEquals(10, Emotes.forPack("emotes_ramai").size)
        assertTrue(Emotes.valid("mantap"))
    }

    @Test
    fun testerFrameIsGrantedNotBought() {
        val s = CosmeticsEngine.empty()
        assertFalse(CosmeticsEngine.canBuy(s, 1000, Cosmetics.TESTER_FRAME))
        assertNull(CosmeticsEngine.buy(s, 1000, Cosmetics.TESTER_FRAME))
        assertEquals(s, CosmeticsEngine.equip(s, Cosmetics.TESTER_FRAME))
        // The relay adds it to owned; a sync keeps it and it can be equipped.
        val granted = CosmeticsState(owned = Cosmetics.defaults() + Cosmetics.TESTER_FRAME)
        val merged = CosmeticsEngine.merge(s, granted)
        assertTrue(CosmeticsEngine.owns(merged, Cosmetics.TESTER_FRAME))
        assertEquals(
            Cosmetics.TESTER_FRAME,
            CosmeticsEngine.equippedId(CosmeticsEngine.equip(merged, Cosmetics.TESTER_FRAME), Cosmetics.Slot.FRAME),
        )
        assertNotNull(Cosmetics.frameRgb(Cosmetics.TESTER_FRAME))
    }

    @Test
    fun mergeUnionsOwned() {
        val a = CosmeticsEngine.buy(CosmeticsEngine.empty(), 200, "frame_gold")!!.cosmetics
        val b = CosmeticsEngine.buy(CosmeticsEngine.empty(), 200, "congklak_seeds_jade")!!.cosmetics
        val m = CosmeticsEngine.merge(a, b)
        assertTrue(CosmeticsEngine.owns(m, "frame_gold"))
        assertTrue(CosmeticsEngine.owns(m, "congklak_seeds_jade"))
    }

    @Test
    fun diceGoldPips() {
        val gold = Cosmetics.diceColors("dice_gold")
        assertEquals(0.95f, gold.pip[0], 0.001f)
        assertEquals(0.78f, gold.pip[1], 0.001f)
        assertEquals(0.28f, gold.pip[2], 0.001f)
        gold.pipFour.forEach { pip ->
            assertEquals(gold.pip[0], pip[0], 0.001f)
        }
        val classic = Cosmetics.diceColors("dice_classic")
        assertEquals(0.561f, classic.pip[0], 0.001f)
    }

    @Test
    fun gapleIvoryAndBalokCandy() {
        val ivory = Cosmetics.gapleTileBase("gaple_tile_ivory")
        assertEquals(0.94f, ivory[0], 0.001f)
        val classic = Cosmetics.gapleTileBase("gaple_tile_classic")
        assertEquals(0.98f, classic[0], 0.001f)
        val seat = floatArrayOf(0.81f, 0.38f, 0.35f)
        val candy = Cosmetics.balokSeatTint(seat, "balok_candy")
        assertTrue(candy[0] > seat[0])
        assertTrue(candy[1] > seat[1])
        val plain = Cosmetics.balokSeatTint(seat, "balok_classic")
        assertEquals(seat[0], plain[0], 0.001f)
    }

    @Test
    fun previewRgbMatchesHelpers() {
        assertNotNull(Cosmetics.previewRgb("dice_gold"))
        assertEquals(
            Cosmetics.gapleTileBase("gaple_tile_ivory")[0],
            Cosmetics.previewRgb("gaple_tile_ivory")!![0],
            0.001f,
        )
        assertNull(Cosmetics.previewRgb("dice_classic"))
    }

    @Test
    fun remainingMeshSkins() {
        val seat = floatArrayOf(0.90f, 0.27f, 0.24f)
        val clay = Cosmetics.ludoPawnTint(seat, "ludo_pawn_clay")
        assertTrue(clay[0] < seat[0] || clay[1] > seat[1])
        assertEquals(seat[0], Cosmetics.ludoPawnTint(seat, "ludo_pawn_classic")[0], 0.001f)

        val batik = Cosmetics.ularBoardPalette("ular_board_batik")
        assertEquals(0.55f, batik.tiles[1][0], 0.001f)
        val classicBoard = Cosmetics.ularBoardPalette("ular_board_classic")
        assertEquals(0.64f, classicBoard.wood[0], 0.001f)

        val pinisi = Cosmetics.kapalShipBase("kapal_ship_pinisi", submarine = false)
        assertEquals(0.55f, pinisi[0], 0.001f)
        val steel = Cosmetics.kapalShipBase("kapal_ship_classic", submarine = false)
        assertEquals(0.76f, steel[0], 0.001f)

        val dusk = Cosmetics.werewolfVillagePalette("werewolf_village_dusk")
        assertEquals(0.55f, dusk.ring[0], 0.001f)
        val village = Cosmetics.werewolfVillagePalette("werewolf_village_classic")
        assertEquals(1f, village.ring[0], 0.001f)

        assertEquals(batik.tiles[1][0], Cosmetics.previewRgb("ular_board_batik")!![0], 0.001f)
        assertEquals(dusk.ring[0], Cosmetics.previewRgb("werewolf_village_dusk")!![0], 0.001f)
    }

    private fun CosmeticsLoadoutDefaults() =
        com.ardeman.krida.core.progress.CosmeticsLoadout()
}
