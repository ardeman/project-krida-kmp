package com.ardeman.krida.core

import com.ardeman.krida.core.progress.Plus
import kotlin.test.Test
import kotlin.test.assertEquals

class PlusTest {
    @Test
    fun monthlyProductMatchesTheApprovedPaywall() {
        assertEquals("krida_plus_monthly", Plus.PRODUCT_ID)
        assertEquals(40, Plus.MONTHLY_STARS)
    }
}
