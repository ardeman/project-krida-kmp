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

    @Test
    fun statusParseAndBenefits() {
        assertEquals(Plus.Status.ACTIVE, Plus.Status.parse("active"))
        assertEquals(Plus.Status.GRACE, Plus.Status.parse("grace"))
        assertEquals(Plus.Status.NONE, Plus.Status.parse(null))
        assertEquals(true, Plus.Status.ACTIVE.benefits)
        assertEquals(true, Plus.Status.GRACE.benefits)
        assertEquals(false, Plus.Status.EXPIRED.benefits)
    }
}
