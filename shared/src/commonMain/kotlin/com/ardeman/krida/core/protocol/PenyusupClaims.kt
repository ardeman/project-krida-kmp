package com.ardeman.krida.core.protocol

/** Preset talk chips a game offers through [Message.Claim]. There is no free text. */
interface ClaimCatalog {
    fun valid(id: String): Boolean

    /** When true the sender must pick a seat other than their own. */
    fun needsTarget(id: String): Boolean
}

/** Quick talk while voting in Penyusup. Apps map each id to text in both languages. */
object PenyusupClaims : ClaimCatalog {
    data class Item(val id: String, val needsTarget: Boolean)

    val ALL: List<Item> = listOf(
        Item("suspect", needsTarget = true),
        Item("trust", needsTarget = true),
        Item("odd_clue", needsTarget = true),
        Item("too_vague", needsTarget = true),
        Item("know_word", needsTarget = false),
    )

    override fun valid(id: String): Boolean = ALL.any { it.id == id }

    override fun needsTarget(id: String): Boolean = ALL.firstOrNull { it.id == id }?.needsTarget == true
}
