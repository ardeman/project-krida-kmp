package com.ardeman.krida.core.account

/**
 * Avatars for signed-in players: an emoji on a colour, or the Google profile picture. The wire
 * form is `e{emoji}-{bg}` (zero-based indices), `a{emoji}-{bg}` when it moves, or `g` for
 * Google. Players only pick the emoji: it moves while the account has Krida Plus ([withPlus],
 * and the relay for everyone else).
 * Versions up to 1.0.24 picked a drawn shape, `{shape}-{bg}-{fg}`; those values stay as they
 * are, so older apps keep drawing the shape, and show here as the matching emoji on the same
 * background ([Mix.emoji]). See docs/protocol.md.
 */
object Avatar {
    const val SHAPE_COUNT = 12
    const val COLOUR_COUNT = 14
    const val GOOGLE = "g"

    /** Hosts a client may load a Google picture from; anything else is treated as neutral. */
    const val GOOGLE_PICTURE_HOST = "lh3.googleusercontent.com"

    /**
     * Palette shared by background and symbol: the twelve shape colours, then dark brown and
     * white. ARGB ints so both platforms draw the same colours.
     */
    val COLOURS: IntArray = intArrayOf(
        0xFFC9783A.toInt(), // seed
        0xFFD9534F.toInt(), // die
        0xFF3B8FD9.toInt(), // kite
        0xFFE0A82E.toInt(), // star
        0xFF5B6BD6.toInt(), // moon
        0xFFE8833A.toInt(), // sun
        0xFFD65BA6.toInt(), // flower
        0xFF6DAA3C.toInt(), // leaf
        0xFFC8475B.toInt(), // heart
        0xFF9A5BD0.toInt(), // crown
        0xFF2E9E8F.toInt(), // drop
        0xFF5F7480.toInt(), // hill
        0xFF2B1D14.toInt(), // dark
        0xFFFFFFFF.toInt(), // white
    )

    /**
     * Emoji by code point; the index is the wire value, so only ever append. The pictures are
     * `emoji-{code}.webp` and `emoji-{code}-anim.webp`, so an emoji needs both
     * (scripts/build-emoji-avatars.sh). Same list in relay/src/avatar.ts (count) and the site.
     * A published moving picture never changes: phones check it against [motionDigest].
     */
    val EMOJI: List<String> = listOf(
        "1f602", "1f60e", "1f929", "1f973", "1f61c", "1f60d", "1f438", "1f984", "1f47b", "1f916", "1f525", "1f680",
        "1f600", "1f607", "1f913", "1f634", "1f920", "1f63a", "1f405", "1f981", "1f43c", "1f43b", "1f98a", "1f407",
        "1f412", "1f427", "1f989", "1f422", "1f419", "1f98b", "1f335", "1f349", "1f35c", "26bd", "1f3b2", "1f451",
        "1f331", "1fa81", "2b50", "1f31b", "1f31e", "1f338", "1f343", "2764", "1f4a7", "1f30b", "1f970", "1f917",
        "1f914", "1f60c", "1f622", "1f62d", "1f631", "1f621", "1f912", "1f44b", "1f44d", "1f44e", "1f44c", "270c",
        "1f91e", "1faf6", "1f44f", "1f64c", "1f91d", "1f64f", "270a", "1f4aa", "1f9e0", "1f441", "1f431", "1f410",
        "1f426", "1f41f", "1f41d", "1f43e", "1f33f", "1f340", "1f341", "1f339", "1f337", "1f490", "2728", "1f308",
        "2601", "1f327", "26a1", "2744", "1f30a", "1f30d", "1f34e", "1f34a", "1f34d", "1f347", "1f353", "1f96d",
        "1f951", "1f955", "1f966", "1f96c", "1f957", "1f373", "1f357", "1f362", "1f35e", "1f354", "1f355", "1f366",
        "1f369", "1f36a", "1f382", "2615", "1f375", "1f9cb", "1f37d", "1f3c0", "1f3be", "1f3f8", "1f3af", "1f3a3",
        "1f3b8", "1f3ac", "1f389", "1f381", "1f388", "1f383", "1f386", "1f3c6", "1f947", "1f48e", "2708", "1f697",
        "1f695", "1f68c", "1f3cd", "1f6b2", "26fd", "1f3e0", "1f4bb", "1f4f7", "1f4fa", "1f50b", "1f4a1", "1f4da",
        "270f", "2702", "1f393", "1f4e6", "1f512", "1f514", "23f0", "23f3", "1f45f", "1f48d", "1f37c", "1fa99",
        "1f4b8", "1f6d2", "1f9f9", "1f5d1", "2699", "1f321", "1fa7a", "1fa78", "1f499", "1f49a", "1f49c", "1f494",
        "1f4af", "1f4ac", "2705", "274c", "2753", "2757", "26a0", "1f4c8", "1f4c9", "1f4ca",
    )

    /** The picker's themes, in the order shown. Every emoji is in exactly one. */
    enum class Theme(codes: String) {
        FACES(
            "1f600 1f602 1f970 1f60d 1f60e 1f929 1f61c 1f973 1f607 1f917 1f914 1f913 1f920 1f60c " +
            "1f634 1f622 1f62d 1f631 1f621 1f912 1f47b 1f916",
        ),
        GESTURES(
            "1f44b 1f44d 1f44e 1f44c 270c 1f91e 1faf6 1f44f 1f64c 1f91d 1f64f 270a 1f4aa 1f9e0 " +
            "1f441",
        ),
        ANIMALS(
            "1f431 1f63a 1f43c 1f43b 1f98a 1f981 1f405 1f412 1f407 1f438 1f984 1f410 1f427 1f426 " +
            "1f989 1f422 1f41f 1f419 1f98b 1f41d 1f43e",
        ),
        NATURE(
            "1f331 1f33f 1f343 1f340 1f341 1f335 1f338 1f339 1f337 1f490 2b50 2728 1f31b 1f31e " +
            "1f308 2601 1f327 26a1 2744 1f525 1f4a7 1f30a 1f30b 1f30d",
        ),
        FOOD(
            "1f34e 1f34a 1f34d 1f349 1f347 1f353 1f96d 1f951 1f955 1f966 1f96c 1f957 1f35c 1f373 " +
            "1f357 1f362 1f35e 1f354 1f355 1f366 1f369 1f36a 1f382 2615 1f375 1f9cb 1f37d",
        ),
        PLAY(
            "26bd 1f3c0 1f3be 1f3f8 1f3b2 1f3af 1f3a3 1f3b8 1f3ac 1fa81 1f389 1f381 1f388 1f383 " +
            "1f386 1f3c6 1f947 1f451 1f48e",
        ),
        TRAVEL(
            "1f680 2708 1f697 1f695 1f68c 1f3cd 1f6b2 26fd 1f3e0",
        ),
        THINGS(
            "1f4bb 1f4f7 1f4fa 1f50b 1f4a1 1f4da 270f 2702 1f393 1f4e6 1f512 1f514 23f0 23f3 " +
            "1f45f 1f48d 1f37c 1fa99 1f4b8 1f6d2 1f9f9 1f5d1 2699 1f321 1fa7a 1fa78",
        ),
        SYMBOLS(
            "2764 1f499 1f49a 1f49c 1f494 1f4af 1f4ac 2705 274c 2753 2757 26a0 1f4c8 1f4c9 " +
            "1f4ca",
        ),
        ;

        /** Indices into [EMOJI]. */
        val emoji: List<Int> = codes.split(' ').map { EMOJI.indexOf(it) }

        companion object {
            /** The theme that holds emoji index [emoji]. */
            fun of(emoji: Int): Theme = entries.first { emoji in it.emoji }
        }
    }

    /** Where the moving pictures are (web/public/emoji); the apps carry only the still ones. */
    const val MOTION_URL = "https://krida.ardeman.com/emoji/"

    /** No moving picture is larger, so nothing bigger is taken from a site or another phone. */
    const val MOTION_MAX_BYTES = 200_000

    /** Start of the SHA-256 (16 hex digits) the moving picture of index [emoji] must have. */
    fun motionDigest(emoji: Int): String = AvatarMotion.DIGESTS[emoji]

    enum class Shape {
        SEED, DIE, KITE, STAR, MOON, SUN, FLOWER, LEAF, HEART, CROWN, DROP, HILL;

        companion object {
            fun of(index: Int): Shape = entries[index]
        }
    }

    /** The emoji each [Shape] became, by code point. */
    private val SHAPE_EMOJI = listOf(
        "1f331", "1f3b2", "1fa81", "2b50", "1f31b", "1f31e", "1f338", "1f343", "2764", "1f451", "1f4a7", "1f30b",
    )

    /**
     * A valid mix: shape 0..11, colours 0..13, background ≠ symbol. [moves] is written as a zero
     * before the shape (`03-4-13`), which older apps read as the same shape.
     */
    data class Mix(val shape: Int, val background: Int, val symbol: Int, val moves: Boolean = false) {
        init {
            require(shape in 0 until SHAPE_COUNT) { "shape $shape" }
            require(background in 0 until COLOUR_COUNT) { "background $background" }
            require(symbol in 0 until COLOUR_COUNT) { "symbol $symbol" }
            require(background != symbol) { "background equals symbol" }
        }

        fun encode(): String = "${if (moves) "0" else ""}$shape-$background-$symbol"

        val shapeKind: Shape get() = Shape.of(shape)
        val backgroundArgb: Int get() = COLOURS[background]
        val symbolArgb: Int get() = COLOURS[symbol]

        /** How this mix is shown now that avatars are emoji. */
        val emoji: Emoji get() = Emoji(EMOJI.indexOf(SHAPE_EMOJI[shape]), background, animated = moves)
    }

    /** An emoji on one of the avatar colours. [animated] is the moving version. */
    data class Emoji(val emoji: Int, val background: Int, val animated: Boolean) {
        init {
            require(emoji in EMOJI.indices) { "emoji $emoji" }
            require(background in 0 until COLOUR_COUNT) { "background $background" }
        }

        fun encode(): String = "${if (animated) "a" else "e"}$emoji-$background"

        val backgroundArgb: Int get() = COLOURS[background]
        val stillFile: String get() = "emoji-${EMOJI[emoji]}"
    }

    /** What to show for a player: an emoji, a Google picture URL, or the neutral figure. */
    sealed class Resolved {
        data class Picture(val emoji: Emoji) : Resolved()
        data class Google(val url: String) : Resolved()
        data object Neutral : Resolved()
    }

    /** Parses a stored or wire mix string; null when it is not a valid mix. */
    fun parseMix(value: String?): Mix? {
        if (value.isNullOrEmpty()) return null
        val parts = value.split('-')
        if (parts.size != 3) return null
        val shape = parts[0].toIntOrNull() ?: return null
        val background = parts[1].toIntOrNull() ?: return null
        val symbol = parts[2].toIntOrNull() ?: return null
        return try {
            Mix(shape, background, symbol, moves = parts[0].length > 1 && parts[0][0] == '0')
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private val EMOJI_WIRE = Regex("([ea])(\\d{1,3})-(\\d{1,2})")

    /** Parses a wire emoji avatar; null when it is not one this version knows. */
    fun parseEmoji(value: String?): Emoji? {
        val (kind, emoji, background) = EMOJI_WIRE.matchEntire(value ?: return null)?.destructured ?: return null
        return try {
            Emoji(emoji.toInt(), background.toInt(), kind == "a")
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /**
     * This account's own avatar while it has Krida Plus ([plus]) or not: with Plus every emoji
     * moves, also one from an older app's shape or the account's default. A Google picture stays.
     */
    fun withPlus(avatar: String?, accountId: String, plus: Boolean): String? {
        parseEmoji(avatar)?.let { return it.copy(animated = plus).encode() }
        parseMix(avatar)?.let { return it.copy(moves = plus).encode() }
        return if (plus && avatar.isNullOrEmpty()) defaultMix(accountId).copy(moves = true).encode() else avatar
    }

    /** True when [value] is a URL this app may load as a Google profile picture. */
    fun isGooglePictureUrl(value: String?): Boolean {
        if (value.isNullOrEmpty()) return false
        return try {
            val host = hostOf(value) ?: return false
            host == GOOGLE_PICTURE_HOST && (value.startsWith("https://") || value.startsWith("http://"))
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Stable mix for an account that never picked one, derived from [accountId] so every
     * phone shows the same avatar for that player.
     */
    fun defaultMix(accountId: String): Mix {
        var h = 0
        for (c in accountId) h = h * 31 + c.code
        if (h < 0) h = -h
        val shape = h % SHAPE_COUNT
        val background = (h / SHAPE_COUNT) % COLOUR_COUNT
        var symbol = (h / (SHAPE_COUNT * COLOUR_COUNT)) % COLOUR_COUNT
        if (symbol == background) symbol = (symbol + 1) % COLOUR_COUNT
        return Mix(shape, background, symbol)
    }

    /**
     * Drawn face for a computer seat: die shape (platforms may still overlay a computer
     * icon) with background and symbol colours derived from [seat] so bots look distinct.
     */
    fun botMix(seat: Int): Mix {
        val s = seat.coerceAtLeast(0)
        val background = (s * 5 + 3) % COLOUR_COUNT
        var symbol = (s * 7 + 1) % COLOUR_COUNT
        if (symbol == background) symbol = (symbol + 1) % COLOUR_COUNT
        return Mix(Shape.DIE.ordinal, background, symbol)
    }

    /**
     * Resolves a wire [avatar] (mix, emoji, Google URL, `g`, or empty) for display. [picture] is the
     * Google picture URL when the player chose `g` but the API still carries the stored form.
     * [accountId] picks the default mix when nothing was chosen; null yields [Resolved.Neutral].
     */
    fun resolve(avatar: String?, accountId: String? = null, picture: String? = null): Resolved {
        if (avatar == GOOGLE) {
            if (isGooglePictureUrl(picture)) return Resolved.Google(picture!!)
        } else if (isGooglePictureUrl(avatar)) {
            return Resolved.Google(avatar!!)
        } else {
            parseMix(avatar)?.let { return Resolved.Picture(it.emoji) }
            parseEmoji(avatar)?.let { return Resolved.Picture(it) }
        }
        if (!accountId.isNullOrEmpty()) return Resolved.Picture(defaultMix(accountId).emoji)
        return Resolved.Neutral
    }

    /** Display value for the account screen: emoji, Google URL, or the default mix for [accountId]. */
    fun display(avatar: String?, accountId: String, picture: String? = null): Resolved =
        resolve(avatar, accountId, picture)

    private fun hostOf(url: String): String? {
        val afterScheme = url.substringAfter("://", missingDelimiterValue = "")
        if (afterScheme.isEmpty()) return null
        return afterScheme.substringBefore('/').substringBefore(':').lowercase()
    }
}
