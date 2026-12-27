package com.ardeman.krida.core.games

/**
 * The rules a quick match is played with, whatever the matched host saved for its own games:
 * strangers should not land in a game with house rules nobody showed them. Custom rules stay
 * in rooms someone creates (private or public). Congklak keeps the Indonesian tembak rule,
 * the extra turn when the last seed lands in your store, and a random first player, so the
 * host isn't always first.
 */
object StandardRules {
    val congklak: CongklakRules get() = CongklakRules(true, CongklakStarter.RANDOM)
    val ularTangga: UlarTanggaRules get() = UlarTanggaRules(UlarTanggaOptions())
    val ludo: LudoRules get() = LudoRules(LudoOptions(blocksStopPassing = true))
    /** Perang kapal with the classic alternate-shot rule (a hit does not play again). */
    val perangKapal: PerangKapalRules get() = PerangKapalRules(PerangKapalOptions())
    /** Gaple without partners: matchmaking never pairs strangers into teams in v1. Match to 250 is on. */
    val gaple: GapleRules get() = GapleRules(GapleOptions(match = true))
    /** Werewolf has no host options in v1. */
    val werewolf: WerewolfGame get() = WerewolfGame
    /** Penyusup with clue chips; spoken clues are only for one phone. */
    val penyusup: PenyusupRules get() = PenyusupRules()
    /** Kata berantai with words of both languages, since strangers may not share one. */
    val kataBerantai: KataRules get() = KataRules(KataOptions(KataLang.BOTH))
    /** Urut angka with twelve cards. */
    val urutAngka: UrutRules get() = UrutRules()
    /** Balok with the turn passing after every placement, line clears included. */
    val balok: BalokRules get() = BalokRules(BalokOptions())
}
