package com.ardeman.krida.core.protocol

/** Protocol constants shared by Android, iOS and docs/protocol.md. Change them together. */
object Krida {
    const val PROTOCOL_VERSION: Int = 1
    /** Global seat ceiling (Werewolf uses up to 8). Each game still caps via its own maxPlayers. */
    const val MAX_PLAYERS: Int = 8

    // BLE GATT layout. "6b726964" is "krid" in hex.
    const val BLE_SERVICE_UUID: String = "6b72a1d0-4b1e-4c8a-9b8e-6b7269646101"
    /** Guest -> host. Guests WRITE frames here. */
    const val BLE_TO_HOST_UUID: String = "6b72a1d0-4b1e-4c8a-9b8e-6b7269646102"
    /** Host -> guest. Host NOTIFIES frames here. */
    const val BLE_TO_GUEST_UUID: String = "6b72a1d0-4b1e-4c8a-9b8e-6b7269646103"
    /**
     * Host room code (UTF-8, readable). Guests use this when the advertisement has the
     * service UUID but the local name was dropped (common on iOS: name + 128-bit UUID
     * exceeds the 31-byte ADV limit).
     */
    const val BLE_ROOM_UUID: String = "6b72a1d0-4b1e-4c8a-9b8e-6b7269646104"
    /** Standard Client Characteristic Configuration Descriptor (enables notify). */
    const val BLE_CCCD_UUID: String = "00002902-0000-1000-8000-00805f9b34fb"
    /** Advertised local name is "Krida-<ROOM>". */
    const val BLE_NAME_PREFIX: String = "Krida-"
    /** MTU we ask for. The platform may grant less; iOS typically ~185. */
    const val BLE_PREFERRED_MTU: Int = 512

    const val BONJOUR_SERVICE_TYPE: String = "_krida._tcp"
    const val JOIN_URL_PREFIX: String = "krida://join?room="

    /** Nearby rooms (BLE / LAN). */
    const val ROOM_CODE_LENGTH: Int = 4
    /** Online rooms: longer, so strangers can't guess a code on the public relay. */
    const val ONLINE_ROOM_CODE_LENGTH: Int = 6
    /** Share link and QR for online rooms: "https://krida.ardeman.com/r/ABC234". */
    const val SHARE_URL_PREFIX: String = "https://krida.ardeman.com/r/"

    /** The online relay (`relay/`); rooms are at `$RELAY_URL/v1/rooms/<CODE>`. */
    /** Share link for a friend code: "https://krida.ardeman.com/f/K7M2XQ4D". */
    const val FRIEND_URL_PREFIX: String = "https://krida.ardeman.com/f/"

    /** Friend codes use the room-code alphabet. */
    const val FRIEND_CODE_LENGTH: Int = 8

    /** Marketing site and privacy pages (footer on the site; opened from the app menu). */
    const val SITE_URL: String = "https://krida.ardeman.com"
    const val PRIVACY_URL_ID: String = "$SITE_URL/privasi/"
    const val PRIVACY_URL_EN: String = "$SITE_URL/en/privacy/"
    /** Terms linked from the Krida Plus card. */
    const val TERMS_URL_ID: String = "$SITE_URL/ketentuan/"
    const val TERMS_URL_EN: String = "$SITE_URL/en/terms/"
    /** Cup / tournament rules linked from Cups detail. */
    const val CUP_RULES_URL_ID: String = "$SITE_URL/aturan-piala/"
    const val CUP_RULES_URL_EN: String = "$SITE_URL/en/cup-rules/"

    /** Store listings opened by "Check for update" (menu). */
    const val PLAY_STORE_URL: String = "https://play.google.com/store/apps/details?id=com.ardeman.krida"
    /** App Store numeric id (App Store Connect). Public as of 2026-11-16. */
    const val APP_STORE_ID: String = "6832093929"
    const val APP_STORE_URL: String = "https://apps.apple.com/app/id$APP_STORE_ID"

    const val RELAY_URL: String = "wss://krida-relay.ardeman.com"

    /** How long a transport keeps reopening a dropped link (online socket) before giving up. */
    const val RECONNECT_GRACE_MS: Long = 60_000L
    /** How long a game waits for a dropped player before the computer plays the seat. */
    const val HANDOFF_WAIT_MS: Long = 15_000L
    /**
     * How long a local player has to throw the die before the phone rolls for them.
     * Holding the die pauses the countdown.
     */
    const val ROLL_TURN_MS: Long = 15_000L
    /**
     * How long a local player has to play a tile (gaple), pick a pit (congklak) or pick a token
     * after a roll (ludo) before the phone plays [com.ardeman.krida.core.games.GapleGame.timeoutMove],
     * [com.ardeman.krida.core.games.CongklakGame.timeoutMove] or
     * [com.ardeman.krida.core.games.LudoGame.timeoutMove] for them (perang kapal: fire,
     * [com.ardeman.krida.core.games.PerangKapalGame.timeoutMove]). A gaple hand ends the game,
     * so this is not a wait before another deal.
     */
    const val PLAY_TURN_MS: Long = 15_000L
    /**
     * How long a local player has to place their perang kapal fleet before the phone places
     * the rest ([com.ardeman.krida.core.games.PerangKapalGame.timeoutFleet]) and taps Ready.
     */
    const val PLACE_FLEET_MS: Long = 60_000L
    /** Werewolf night actions before the host resolves. */
    const val WEREWOLF_NIGHT_MS: Long = 45_000L
    /** Werewolf day discussion (claim chips + emotes) before the lynch vote opens. */
    const val WEREWOLF_DISCUSS_MS: Long = 60_000L
    /**
     * Werewolf sheriff election, lynch vote, hunter shot, and sheriff successor pick.
     */
    const val WEREWOLF_VOTE_MS: Long = 20_000L
    /** Penyusup: look at your word, and read a round's result, before the host moves on. */
    const val PENYUSUP_LOOK_MS: Long = 15_000L
    const val PENYUSUP_CLUE_MS: Long = 20_000L
    /** Penyusup discussion and first vote share one timer. */
    const val PENYUSUP_VOTE_MS: Long = 45_000L
    /** Penyusup second vote after a tie, and the caught impostor's guess. */
    const val PENYUSUP_SHORT_MS: Long = 15_000L
    /** Kata berantai: a player's time to enter a word. */
    const val KATA_TURN_MS: Long = 15_000L
    /** Kata berantai: the new category and how the last round ended, before the first turn. */
    const val KATA_INTRO_MS: Long = 5_000L
    /** Extra time the host leaves another phone before ending its turn, for a slow link. */
    const val KATA_LATE_MS: Long = 2_000L
    /** Urut angka: a player's time to open each card. */
    const val URUT_CARD_MS: Long = 10_000L
    /** Urut angka: how long everyone sees a wrong card, or a hint, before it closes. */
    const val URUT_SHOW_MS: Long = 1_500L
    /**
     * Once a player on this phone lets a turn timer run out, the phone plays their later turns
     * (rolls, picks, moves) after this short pause instead of a full countdown, until that
     * player acts again themselves.
     */
    const val AUTO_PLAY_MS: Long = 800L

    /**
     * Least time between two interstitials, counted from when the last one closed. A finish
     * inside the gap goes straight on with no ad (owner, 2026-11-22).
     */
    const val INTERSTITIAL_GAP_MS: Long = 180_000L
}
