package com.smsledger.core.ledger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PayeeNamesTest {
    private val labels = setOf("SLCBNK ••2721")

    @Test
    fun `a business or person is a named payee`() {
        assertTrue(PayeeNames.isNamed("RR PG FOR GENTS", labels))
        assertTrue(PayeeNames.isNamed("swiggy@icici", labels))
    }

    @Test
    fun `account labels, phone numbers and opaque handles are not named payees`() {
        assertFalse(PayeeNames.isNamed("SLCBNK ••2721", labels))
        assertFalse(PayeeNames.isNamed("9876543210", labels))
        assertFalse(PayeeNames.isNamed("01a24b4107717680a2c58ae3bbd5ad45@slc", labels))
        assertFalse(PayeeNames.isNamed("", labels))
    }

    @Test
    fun `an opaque handle is shown as UPI payment, a normal handle is left alone`() {
        assertEquals("UPI payment", PayeeNames.display("01a22ac84ee37608872cd1724060194f@slc"))
        assertEquals("rahul.s@okaxis", PayeeNames.display("rahul.s@okaxis"))
    }
}

class PayeeNamesSenderTest {
    private val labels = setOf("SLCBNK ••2721")

    @Test
    fun `bank sender ids, account numbers and app placeholders are not people`() {
        assertFalse(PayeeNames.isNamed("AD-HDFCBK", labels))
        assertFalse(PayeeNames.isNamed("VM-SLCBNK-S", labels))
        assertFalse(PayeeNames.isNamed("XX4821", labels))
        assertFalse(PayeeNames.isNamed("A/c 4821", labels))
        assertFalse(PayeeNames.isNamed("50100123456789", labels))
        assertFalse(PayeeNames.isNamed("Cash spend", labels))
    }

    @Test
    fun `names that merely resemble those stay named`() {
        assertTrue(PayeeNames.isNamed("Ravi AB", labels))
        assertTrue(PayeeNames.isNamed("7-Eleven", labels))
    }
}
