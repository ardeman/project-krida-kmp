package com.ardeman.krida.core.account

/**
 * Where a player without an account must agree before the app makes the random id of
 * `POST /v1/install` and sends it (docs/signed-out-data.md): the EU, the rest of the EEA, the
 * United Kingdom and Switzerland, with the places outside Europe that follow their rules.
 */
object UsageConsent {
    private val COUNTRIES = setOf(
        "AT", "BE", "BG", "HR", "CY", "CZ", "DK", "EE", "FI", "FR", "DE", "GR", "HU", "IE", "IT", "LV",
        "LT", "LU", "MT", "NL", "PL", "PT", "RO", "SK", "SI", "ES", "SE",
        "IS", "LI", "NO", "GB", "UK", "CH",
        "GF", "GP", "MQ", "RE", "YT", "MF", "AX", "GI", "GG", "JE", "IM",
    )

    /** Time zones of those places outside `Europe/`. */
    private val ZONES = setOf(
        "Atlantic/Canary", "Atlantic/Madeira", "Atlantic/Azores", "Atlantic/Reykjavik", "Iceland",
        "Asia/Nicosia", "Asia/Famagusta", "Africa/Ceuta", "Arctic/Longyearbyen",
        "America/Cayenne", "America/Guadeloupe", "America/Martinique", "America/Marigot",
        "Indian/Reunion", "Indian/Mayotte",
        "GB", "Eire", "Portugal", "Poland", "CET", "MET", "EET", "WET",
    )

    /**
     * True when any sign points there, or when the phone names no country at all: asking someone
     * who need not be asked costs less than sending without asking. [countries] holds two-letter
     * codes from the region setting and the mobile network, blank when unknown.
     */
    fun needed(countries: List<String>, timeZone: String): Boolean {
        val known = countries.map { it.trim().uppercase() }.filter { it.isNotEmpty() }
        return known.isEmpty() || known.any { it in COUNTRIES } || timeZone.startsWith("Europe/") || timeZone in ZONES
    }
}
