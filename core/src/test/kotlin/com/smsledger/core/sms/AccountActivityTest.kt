package com.smsledger.core.sms

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AccountActivityTest {
    private val today = LocalDate.of(2026, 12, 6)

    @Test
    fun `an account with a recent transaction is active`() {
        assertFalse(AccountActivity.isInactive(LocalDate.of(2026, 11, 20), today))
    }

    @Test
    fun `exactly six months of silence is still active, one day more is inactive`() {
        assertFalse(AccountActivity.isInactive(LocalDate.of(2026, 6, 6), today))
        assertTrue(AccountActivity.isInactive(LocalDate.of(2026, 6, 5), today))
    }

    @Test
    fun `an account with no transactions is never inactive`() {
        assertFalse(AccountActivity.isInactive(null, today))
    }
}
