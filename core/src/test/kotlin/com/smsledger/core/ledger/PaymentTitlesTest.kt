package com.smsledger.core.ledger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaymentTitlesTest {
    private val labels = setOf("SLCBNK ••2721")

    @Test fun `a debit to a merchant reads Paid and the merchant`() =
        assertEquals("Paid RR PG FOR GENTS", PaymentTitles.title(TitleKind.Paid, "RR PG FOR GENTS", labels))

    @Test fun `an incoming payment names its sender`() =
        assertEquals("Received from Rahul S", PaymentTitles.title(TitleKind.Received, "Rahul S", labels))

    @Test fun `unknown identity falls back to a plain word and never to a sender id or account`() {
        assertEquals("UPI payment", PaymentTitles.title(TitleKind.Paid, "01a22ac84ee37608872cd1724060194f@slc", labels))
        assertEquals("UPI payment", PaymentTitles.title(TitleKind.Paid, "AD-HDFCBK", labels))
        assertEquals("UPI payment", PaymentTitles.title(TitleKind.Paid, "SLCBNK ••2721", labels))
        assertEquals("Payment received", PaymentTitles.title(TitleKind.Received, "50100123456789", labels))
        assertEquals("Payment received", PaymentTitles.title(TitleKind.Received, "Received", labels))
        assertEquals("Payment received", PaymentTitles.title(TitleKind.Received, "", labels))
    }

    @Test fun `manual cash spend reads as a cash payment`() =
        assertEquals("Cash payment", PaymentTitles.title(TitleKind.Paid, "Cash spend", labels))

    @Test fun `lent and transfer rows have their own wording`() {
        assertEquals("Lent to Anu", PaymentTitles.title(TitleKind.Lent, "Anu", labels))
        assertEquals("Money lent", PaymentTitles.title(TitleKind.Lent, "9876543210", labels))
        assertEquals("Transfer between your accounts", PaymentTitles.title(TitleKind.Transfer, "anything", labels))
    }

    @Test fun `initial comes from the first letter or digit of a real payee only`() {
        assertEquals('R', PaymentTitles.initial("rr pg for gents", labels))
        assertEquals('7', PaymentTitles.initial("7-Eleven", labels))
        assertNull(PaymentTitles.initial("AD-HDFCBK", labels))
        assertNull(PaymentTitles.initial("", labels))
    }
}
