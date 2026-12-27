package com.ardeman.krida.core.session

import com.ardeman.krida.core.account.Avatar
import com.ardeman.krida.core.protocol.Message
import com.ardeman.krida.core.protocol.PlayerInfo
import kotlin.io.encoding.Base64

/** The moving avatar pictures this phone keeps. Implemented by the apps, called on the session's thread. */
interface AvatarFiles {
    fun has(emoji: Int): Boolean
    fun read(emoji: Int): ByteArray?

    /** Keeps [data] only when it matches [Avatar.motionDigest]; another phone sent it. */
    fun save(emoji: Int, data: ByteArray)
}

/**
 * Passes moving avatar pictures between the phones of a nearby room, so they also move without
 * internet. Only the emoji players here have on right now, only when it moves, and only to a
 * phone that lacks it. The phone that lacks one asks for a slice at a time, so a move never
 * waits behind more than one slice on Bluetooth. A guest asks the host; the host asks the guest
 * whose avatar it is, and can then pass it on.
 */
internal class AvatarShare(
    private val files: AvatarFiles,
    private val clock: () -> Long,
    private val send: (peer: String, message: Message) -> Unit,
) {
    private class Download(val emoji: Int, val peer: String) {
        var data = ByteArray(0)
        var size = -1
        var askedAt = 0L
        var misses = 0
    }

    private var current: Download? = null
    private val firstSeen = mutableMapOf<Int, Long>()
    private val restUntil = mutableMapOf<Int, Long>()

    /** Call about once a second. [holders]: each moving emoji in the room and who to ask for it. */
    fun tick(holders: Map<Int, String>) {
        val now = clock()
        current?.let { d ->
            if (holders[d.emoji] != d.peer || files.has(d.emoji)) {
                current = null
            } else if (now - d.askedAt >= ANSWER_MS) {
                if (++d.misses >= MAX_MISSES) rest(d) else ask(d)
            }
        }
        if (current != null) return
        for ((emoji, peer) in holders) {
            if (files.has(emoji)) continue
            // The phone's own download goes first when it has internet.
            if (now - firstSeen.getOrPut(emoji) { now } < START_MS || now < (restUntil[emoji] ?: 0)) continue
            val next = Download(emoji, peer)
            current = next
            ask(next)
            return
        }
    }

    /** [allowed]: the emoji [peer] may ask for. */
    fun onWant(peer: String, want: Message.ArtWant, allowed: Set<Int>) {
        if (want.emoji !in allowed || !files.has(want.emoji)) return
        val file = files.read(want.emoji) ?: return
        if (want.at !in file.indices) return
        val slice = Base64.encode(file, want.at, minOf(want.at + SLICE_BYTES, file.size))
        send(peer, Message.Art(want.emoji, want.at, file.size, slice))
    }

    fun onArt(peer: String, art: Message.Art) {
        val d = current ?: return
        if (peer != d.peer || art.emoji != d.emoji || art.at != d.data.size) return
        val slice = try {
            Base64.decode(art.data)
        } catch (_: IllegalArgumentException) {
            return rest(d)
        }
        if (d.size < 0) d.size = art.size
        if (slice.isEmpty() || art.size != d.size || d.size > Avatar.MOTION_MAX_BYTES || d.data.size + slice.size > d.size) return rest(d)
        d.data += slice
        d.misses = 0
        if (d.data.size < d.size) return ask(d)
        files.save(d.emoji, d.data)
        // Not the right picture: don't ask again at once.
        rest(d)
    }

    private fun ask(d: Download) {
        d.askedAt = clock()
        send(d.peer, Message.ArtWant(d.emoji, d.data.size))
    }

    private fun rest(d: Download) {
        restUntil[d.emoji] = clock() + REST_MS
        current = null
    }

    companion object {
        /** About 800 bytes as a message: five frames on an iPhone's Bluetooth link. */
        const val SLICE_BYTES = 540
        const val START_MS = 4_000L
        const val ANSWER_MS = 4_000L
        const val MAX_MISSES = 3
        const val REST_MS = 20_000L

        /** The emoji of a wire [avatar] that moves, or null. */
        fun moving(avatar: String?): Int? =
            (Avatar.resolve(avatar) as? Avatar.Resolved.Picture)?.emoji?.takeIf { it.animated }?.emoji

        fun moving(players: List<PlayerInfo>): Set<Int> = players.mapNotNull { moving(it.avatar) }.toSet()
    }
}
