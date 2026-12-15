package com.ardeman.krida.core

import com.ardeman.krida.core.progress.CosmeticsEngine
import com.ardeman.krida.core.progress.Cosmetics
import com.ardeman.krida.core.progress.CosmeticsState
import com.ardeman.krida.core.progress.ProgressState
import com.ardeman.krida.core.progress.StarOutbox
import com.ardeman.krida.core.progress.StarOutboxEngine
import com.ardeman.krida.core.progress.StarOutboxEngine.Answer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StarOutboxTest {
    private val engine = StarOutboxEngine
    private val linked = StarOutbox(account = "a", linked = true)

    @Test fun relayBalanceIsFinalButWaitingRewardsStillShow() {
        val box = engine.grant(linked, "finish:ludo:1", 25, 5)
        val shown = engine.adopt(ProgressState(stars = 900, totalXp = 50), ProgressState(stars = 100, totalXp = 25), box)
        assertEquals(105, shown.stars)
        assertEquals(50, shown.totalXp)
        assertEquals(100, engine.adopt(shown, ProgressState(stars = 100), engine.settled(box)).stars)
    }

    @Test fun waitingPurchaseIsSubtracted() {
        val box = engine.buy(engine.grant(linked, "ad:2026-12-15:1", 0, 10), "dice_gold", 60)
        assertEquals(50, engine.withRelayStars(ProgressState(), 100, box).stars)
        assertEquals(0, engine.withRelayStars(ProgressState(), 20, box).stars)
    }

    @Test fun operationsGoOutOldestFirstWithStableBodies() {
        var box = engine.buy(engine.grant(linked, "finish:ludo:1", 25, 5), "dice_gold", 60)
        assertEquals("""{"key":"finish:ludo:1","xp":25,"stars":5}""", engine.body(engine.next(box)!!))
        assertEquals("/v1/progress/grant", engine.path(engine.next(box)!!))
        box = engine.settled(engine.decode(engine.encode(box))!!)
        assertEquals("""{"itemId":"dice_gold"}""", engine.body(engine.next(box)!!))
        assertEquals("/v1/cosmetics/buy", engine.path(engine.next(box)!!))
        assertNull(engine.next(engine.settled(box)))
    }

    @Test fun emptyRewardIsNotQueued() = assertEquals(0, engine.size(engine.grant(linked, "x", 0, 0)))

    @Test fun anotherAccountStartsEmpty() {
        val box = engine.grant(linked, "finish:ludo:1", 25, 5)
        assertEquals(box, engine.open(box, "a"))
        assertEquals(StarOutbox(account = "b"), engine.open(box, "b"))
    }

    @Test fun linkingDropsOnlyWhatWasHandedOver() {
        var box = engine.grant(StarOutbox(account = "a"), "finish:ludo:1", 25, 5)
        box = engine.grant(box, "finish:ludo:2", 25, 5)
        box = engine.linked(box, 1)
        assertTrue(box.linked)
        assertEquals("finish:ludo:2", box.ops.single().key)
    }

    @Test fun onlyARealRefusalDropsAnOperation() {
        assertEquals(Answer.DONE, engine.answer(200))
        assertEquals(Answer.REFUSED, engine.answer(400))
        for (status in listOf(0, 401, 408, 429, 500, 503)) assertEquals(Answer.RETRY, engine.answer(status))
    }

    @Test fun refusedItemGoesAndItsSlotReturnsToDefault() {
        val bought = CosmeticsEngine.buy(CosmeticsState(), 100, "dice_gold")!!.cosmetics
        val box = engine.buy(linked, "dice_gold", 60)
        assertTrue("dice_gold" in engine.adoptCosmetics(bought, CosmeticsState(), box).owned)
        val gone = engine.adoptCosmetics(bought, CosmeticsState(), linked)
        assertFalse("dice_gold" in gone.owned)
        assertEquals(Cosmetics.defaultFor(Cosmetics.Slot.DICE), gone.equipped.dice)
        val refused = engine.refuse(bought, "dice_gold")
        assertFalse("dice_gold" in refused.owned)
        assertEquals(Cosmetics.defaultFor(Cosmetics.Slot.DICE), refused.equipped.dice)
    }

    @Test fun otherItemsAndARelayItemSurviveAdopting() {
        val local = CosmeticsState(owned = setOf("frame_plus"))
        val remote = CosmeticsEngine.buy(CosmeticsState(), 100, "dice_gold")!!.cosmetics
        val both = engine.adoptCosmetics(local, remote, linked)
        assertTrue(both.owned.containsAll(listOf("frame_plus", "dice_gold")))
    }

    @Test fun linkedSyncClaimsNoStars() =
        assertTrue(""""stars":0""" in engine.syncBody(ProgressState(stars = 70)))

    @Test fun readsThePurchaseAnswer() {
        val answer = engine.decodeBought("""{"cosmetics":{"owned":["dice_gold"],"equipped":{"dice":"dice_gold"}},"stars":40}""")!!
        assertEquals(40, answer.stars)
        assertEquals("dice_gold", answer.cosmetics.equipped.dice)
        assertNull(engine.decodeBought("nope"))
    }
}
