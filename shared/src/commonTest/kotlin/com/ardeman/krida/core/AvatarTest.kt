package com.ardeman.krida.core

import com.ardeman.krida.core.account.Avatar
import com.ardeman.krida.core.account.AvatarMotion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AvatarTest {
    @Test
    fun mixRoundTrip() {
        val mix = Avatar.Mix(2, 12, 3)
        assertEquals("2-12-3", mix.encode())
        assertEquals(mix, Avatar.parseMix(mix.encode()))
        assertEquals(Avatar.Shape.KITE, mix.shapeKind)
        assertEquals(Avatar.COLOURS[12], mix.backgroundArgb)
        assertEquals(Avatar.COLOURS[3], mix.symbolArgb)
    }

    @Test
    fun parseRejectsBad() {
        assertNull(Avatar.parseMix(null))
        assertNull(Avatar.parseMix(""))
        assertNull(Avatar.parseMix("g"))
        assertNull(Avatar.parseMix("2-12"))
        assertNull(Avatar.parseMix("2-12-12")) // same colours
        assertNull(Avatar.parseMix("12-0-1")) // shape out of range
        assertNull(Avatar.parseMix("0-14-1")) // colour out of range
        assertNull(Avatar.parseMix("a-b-c"))
    }

    @Test
    fun googlePictureHost() {
        assertTrue(Avatar.isGooglePictureUrl("https://lh3.googleusercontent.com/a/abc"))
        assertFalse(Avatar.isGooglePictureUrl("https://evil.example/lh3.googleusercontent.com/a"))
        assertFalse(Avatar.isGooglePictureUrl("https://lh3.googleusercontent.com.evil/a"))
        assertFalse(Avatar.isGooglePictureUrl("https://other.com/photo.jpg"))
        assertFalse(Avatar.isGooglePictureUrl(null))
    }

    @Test
    fun defaultMixIsStableAndValid() {
        val a = Avatar.defaultMix("user-abc")
        val b = Avatar.defaultMix("user-abc")
        assertEquals(a, b)
        assertNotEquals(a.background, a.symbol)
        assertNotEquals(a, Avatar.defaultMix("user-xyz"))
        // The relay computes the same mix for the owner's user list (relay/src/avatar.ts).
        assertEquals("0-0-12", a.encode())
        assertEquals("9-0-2", Avatar.defaultMix("user-xyz").encode())
    }

    @Test
    fun botMixVariesBySeatAndKeepsDieShape() {
        val a = Avatar.botMix(0)
        val b = Avatar.botMix(1)
        assertEquals(Avatar.Shape.DIE, a.shapeKind)
        assertEquals(Avatar.Shape.DIE, b.shapeKind)
        assertNotEquals(a.background, a.symbol)
        assertNotEquals(a, b)
        assertEquals(a, Avatar.botMix(0))
    }

    @Test
    fun resolve() {
        assertIs<Avatar.Resolved.Picture>(Avatar.resolve("2-12-3"))
        assertIs<Avatar.Resolved.Google>(
            Avatar.resolve("https://lh3.googleusercontent.com/a/x"),
        )
        assertIs<Avatar.Resolved.Google>(
            Avatar.resolve(Avatar.GOOGLE, picture = "https://lh3.googleusercontent.com/a/x"),
        )
        assertIs<Avatar.Resolved.Picture>(Avatar.resolve(null, accountId = "id1"))
        assertIs<Avatar.Resolved.Neutral>(Avatar.resolve(null, accountId = null))
    }

    @Test
    fun emojiRoundTrip() {
        val still = Avatar.Emoji(35, 13, animated = false)
        assertEquals("e35-13", still.encode())
        assertEquals(still, Avatar.parseEmoji("e35-13"))
        assertEquals("emoji-1f451", still.stillFile)
        val moving = Avatar.Emoji(11, 2, animated = true)
        assertEquals("a11-2", moving.encode())
        assertEquals(moving, Avatar.parseEmoji("a11-2"))
        assertEquals(Avatar.EMOJI.size, Avatar.EMOJI.toSet().size)
        // The relay counts them too (relay/src/avatar.ts).
        assertEquals(178, Avatar.EMOJI.size)
        assertEquals(178, AvatarMotion.DIGESTS.size)
        assertEquals(Avatar.Emoji(177, 0, true), Avatar.parseEmoji("a177-0"))
        // Each emoji is in one theme of the picker.
        assertEquals(Avatar.EMOJI.indices.toList(), Avatar.Theme.entries.flatMap { it.emoji }.sorted())
        assertEquals(Avatar.Theme.FACES, Avatar.Theme.of(0))
    }

    @Test
    fun parseEmojiRejectsBad() {
        for (bad in listOf(null, "", "g", "2-12-3", "e178-0", "e0-14", "a178-0", "e0001-0", "e0", "e-1-2", "e0-1-2", "x0-1", "E0-1", "e+1-2")) {
            assertNull(Avatar.parseEmoji(bad), "$bad")
        }
        // Versions before emoji avatars parse only mixes, so they fall back to the account's own.
        assertNull(Avatar.parseMix("e0-1"))
        assertNull(Avatar.parseMix("a0-1"))
    }

    @Test
    fun resolveEmoji() {
        assertIs<Avatar.Resolved.Picture>(Avatar.resolve("e3-1", accountId = "id1"))
        assertIs<Avatar.Resolved.Picture>(Avatar.resolve("e999-1", accountId = "id1"))
        assertIs<Avatar.Resolved.Neutral>(Avatar.resolve("e999-1"))
    }

    @Test
    fun oldShapesShowAsEmojiOnTheSameBackground() {
        val shown = (0 until Avatar.SHAPE_COUNT).map { Avatar.Mix(it, 4, 13).emoji }
        assertEquals(
            listOf("1f331", "1f3b2", "1fa81", "2b50", "1f31b", "1f31e", "1f338", "1f343", "2764", "1f451", "1f4a7", "1f30b"),
            shown.map { Avatar.EMOJI[it.emoji] },
        )
        assertTrue(shown.all { it.background == 4 && !it.animated })
        assertEquals(Avatar.Resolved.Picture(shown[3]), Avatar.resolve("3-4-13"))
        // An account that never picked keeps its default mix's background.
        assertEquals(Avatar.Resolved.Picture(Avatar.defaultMix("id1").emoji), Avatar.resolve(null, accountId = "id1"))
    }

    @Test
    fun plusMovesTheAccountsOwnAvatar() {
        assertEquals("a20-1", Avatar.withPlus("e20-1", "id1", true))
        assertEquals("e20-1", Avatar.withPlus("a20-1", "id1", false))
        // A shape stays readable for older apps, which parse the leading zero as the same number.
        assertEquals("03-4-13", Avatar.withPlus("3-4-13", "id1", true))
        assertEquals("011-4-13", Avatar.withPlus("11-4-13", "id1", true))
        assertEquals("3-4-13", Avatar.withPlus("03-4-13", "id1", false))
        assertEquals(11, "011".toIntOrNull())
        assertEquals("0" + Avatar.defaultMix("id1").encode(), Avatar.withPlus(null, "id1", true))
        assertNull(Avatar.withPlus(null, "id1", false))
        val photo = "https://lh3.googleusercontent.com/a/x"
        assertEquals(photo, Avatar.withPlus(photo, "id1", true))
        assertEquals(false, Avatar.parseMix("0-4-13")!!.moves)
        assertTrue((Avatar.resolve("00-4-13") as Avatar.Resolved.Picture).emoji.animated)
    }
}
