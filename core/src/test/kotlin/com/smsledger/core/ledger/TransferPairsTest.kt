package com.smsledger.core.ledger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class TransferPairsTest {
    private fun t(minute: Int) = LocalDateTime.of(2026, 12, 3, 13, minute)
    private fun leg(id: Long, minute: Int, amount: Long, credit: Boolean, account: String) = TransferLeg(id, t(minute), amount, credit, account)

    @Test fun `a debit and a credit on two accounts become one transfer`() {
        val pairs = TransferPairs.pair(listOf(leg(1, 0, 500_000, false, "HDFC|1111"), leg(2, 1, 500_000, true, "SBI|2222")))
        assertEquals(1, pairs.size)
        assertEquals(1L, pairs[0].out.id)
        assertEquals(2L, pairs[0].into.id)
        assertEquals(500_000L, pairs[0].movedPaise)
        assertEquals(setOf(2L), TransferPairs.hiddenLegIds(pairs))
    }

    @Test fun `a small fee is allowed and reported`() {
        val pairs = TransferPairs.pair(listOf(leg(1, 0, 500_000, false, "A"), leg(2, 2, 499_500, true, "B")))
        assertEquals(500L, pairs.single().feePaise)
    }

    @Test fun `same account, too far apart or too different never pair`() {
        assertTrue(TransferPairs.pair(listOf(leg(1, 0, 100, false, "A"), leg(2, 1, 100, true, "A"))).isEmpty())
        assertTrue(TransferPairs.pair(listOf(leg(1, 0, 100_000, false, "A"), leg(2, 45, 100_000, true, "B"))).isEmpty())
        assertTrue(TransferPairs.pair(listOf(leg(1, 0, 100_000, false, "A"), leg(2, 1, 50_000, true, "B"))).isEmpty())
    }

    @Test fun `each leg is used once and the closest credit wins`() {
        val pairs = TransferPairs.pair(
            listOf(
                leg(1, 0, 100_000, false, "A"),
                leg(2, 20, 100_000, true, "B"),
                leg(3, 2, 100_000, true, "C"),
            ),
        )
        assertEquals(1, pairs.size)
        assertEquals(3L, pairs[0].into.id)
    }

    @Test fun `a lone leg stays unpaired`() {
        assertTrue(TransferPairs.pair(listOf(leg(1, 0, 100_000, false, "A"))).isEmpty())
    }
}
