package com.ardeman.krida.core

import com.ardeman.krida.core.games.CounterGame
import com.ardeman.krida.core.protocol.Codec
import com.ardeman.krida.core.protocol.Message
import com.ardeman.krida.core.protocol.Platform
import com.ardeman.krida.core.session.AvatarFiles
import com.ardeman.krida.core.session.GuestSession
import com.ardeman.krida.core.session.HostSession
import com.ardeman.krida.core.transport.LoopbackNetwork
import com.ardeman.krida.core.transport.Transport
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AvatarShareTest {
    private class Files(vararg own: Pair<Int, ByteArray>, val valid: Boolean = true) : AvatarFiles {
        val kept = mutableMapOf(*own)
        override fun has(emoji: Int) = emoji in kept
        override fun read(emoji: Int) = kept[emoji]
        override fun save(emoji: Int, data: ByteArray) { if (valid) kept[emoji] = data }
    }

    private var now = 0L
    private val net = LoopbackNetwork()
    private var largest = 0
    private var artMessages = 0

    private fun counted(t: Transport) = object : Transport by t {
        override fun send(peer: String?, data: ByteArray) {
            if (Codec.decode(data).let { it is Message.Art || it is Message.ArtWant }) {
                artMessages++
                largest = maxOf(largest, data.size)
            }
            t.send(peer, data)
        }
    }

    private val host = HostSession(CounterGame, counted(net.host), roomCode = "ABCD", random = Random(1), clock = { now }, maxSeats = 4)

    private fun guest(id: String, avatar: String?): GuestSession<*, *> {
        val g = GuestSession(CounterGame, counted(net.guest(id)), id, Platform.IOS, avatar = avatar, clock = { now })
        net.connect(id)
        return g
    }

    private fun run(seconds: Int, vararg guests: GuestSession<*, *>) = repeat(seconds) {
        now += 1_000
        host.tickAvatars()
        guests.forEach { it.tickAvatars() }
    }

    private val picture = Random(7).nextBytes(55_000)

    @Test
    fun aGuestsMovingAvatarReachesEveryone() {
        val hostFiles = Files(); val ayuFiles = Files(150 to picture); val budiFiles = Files()
        host.addLocalPlayer("Host", Platform.ANDROID, "e3-1")
        host.shareAvatars(hostFiles)
        val ayu = guest("ayu", "a150-2").apply { shareAvatars(ayuFiles) }
        val budi = guest("budi", "3-4-13").apply { shareAvatars(budiFiles) }
        run(60, ayu, budi)
        assertContentEquals(picture, hostFiles.kept[150])
        assertContentEquals(picture, budiFiles.kept[150])
        assertEquals(setOf(150), budiFiles.kept.keys) // nothing for still avatars
        assertTrue(largest < 850, "$largest")
        val before = artMessages
        run(60, ayu, budi)
        assertEquals(before, artMessages) // everyone has it
    }

    @Test
    fun stillAvatarsSendNothing() {
        host.addLocalPlayer("Host", Platform.ANDROID, "e3-1")
        host.shareAvatars(Files(3 to picture))
        val ayu = guest("ayu", "https://lh3.googleusercontent.com/a/x").apply { shareAvatars(Files()) }
        run(60, ayu)
        assertEquals(0, artMessages)
    }

    @Test
    fun onlyAvatarsInTheRoomAreGivenOut() {
        host.addLocalPlayer("Host", Platform.ANDROID, "a3-1")
        host.shareAvatars(Files(3 to picture, 4 to picture))
        val ayu = guest("ayu", null)
        net.guest("ayu").send(null, Codec.encode(Message.ArtWant(4, 0)))
        net.guest("ayu").send(null, Codec.encode(Message.ArtWant(3, -1)))
        net.guest("ayu").send(null, Codec.encode(Message.ArtWant(3, 55_000)))
        run(1, ayu)
        assertEquals(0, artMessages)
    }

    @Test
    fun anOlderPeerOrAWrongPictureDoesNotLoop() {
        host.addLocalPlayer("Host", Platform.ANDROID, "a3-1") // an older host never answers
        val ayu = guest("ayu", null).apply { shareAvatars(Files()) }
        run(60, ayu)
        assertTrue(artMessages in 3..9, "$artMessages")

        artMessages = 0
        host.shareAvatars(Files(3 to ByteArray(100)))
        val budi = guest("budi", null).apply { shareAvatars(Files(valid = false)) }
        run(60, budi)
        assertTrue(artMessages in 2..8, "$artMessages")
    }
}
