package com.ardeman.krida.core.protocol

/**
 * Fixed bilingual reaction set for nearby and online play. Ids travel on the wire; each app
 * shows [glyph] plus a localized label. No free text, so no moderation.
 */
object Emotes {
    data class Item(val id: String, val glyph: String)

    /** Classic six — always in the picker. */
    val CLASSIC: List<Item> = listOf(
        Item("nice", "👍"),
        Item("lets_go", "💪"),
        Item("awesome", "🎉"),
        Item("oops", "😅"),
        Item("hmm", "🤔"),
        Item("ready", "✊"),
    )

    /** Extra pack `emotes_ramai` (cosmetics phase 3). */
    val RAMAI: List<Item> = listOf(
        Item("mantap", "🔥"),
        Item("sabar", "🙏"),
        Item("gas", "🚀"),
        Item("aduh", "😬"),
    )

    val ALL: List<Item> = CLASSIC + RAMAI

    /** Hosts drop unknown ids so older or crafted clients cannot invent free text. */
    fun valid(id: String): Boolean = ALL.any { it.id == id }

    fun glyph(id: String): String? = ALL.firstOrNull { it.id == id }?.glyph

    /** Picker rows for an equipped pack id (`emotes_default`, `emotes_ramai`, …). */
    fun forPack(packId: String): List<Item> = when (packId) {
        "emotes_ramai" -> CLASSIC + RAMAI
        else -> CLASSIC
    }

    /** Minimum gap between two emotes from the same seat (host-enforced). */
    const val COOLDOWN_MS: Long = 2_000
}
