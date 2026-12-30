package com.ardeman.krida.core

import com.ardeman.krida.core.account.UsageConsent
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UsageConsentTest {
    @Test
    fun askedInTheEuEeaUkAndSwitzerland() {
        for (country in listOf("DE", "fr", "IE", "NO", "IS", "GB", "CH", "RE")) {
            assertTrue(UsageConsent.needed(listOf(country), "Asia/Jakarta"), country)
        }
    }

    @Test
    fun notAskedElsewhere() {
        assertFalse(UsageConsent.needed(listOf("ID", "id", ""), "Asia/Jakarta"))
        assertFalse(UsageConsent.needed(listOf("US"), "America/New_York"))
    }

    @Test
    fun oneSignIsEnough() {
        // An Indonesian phone on a German network, and one that only shows it by its clock.
        assertTrue(UsageConsent.needed(listOf("ID", "de"), "Asia/Jakarta"))
        assertTrue(UsageConsent.needed(listOf("ID"), "Europe/Berlin"))
        assertTrue(UsageConsent.needed(listOf("US"), "Atlantic/Canary"))
    }

    @Test
    fun askedWhenThePhoneNamesNoCountry() {
        assertTrue(UsageConsent.needed(listOf("", " "), "UTC"))
        assertTrue(UsageConsent.needed(emptyList(), "Asia/Jakarta"))
    }
}
