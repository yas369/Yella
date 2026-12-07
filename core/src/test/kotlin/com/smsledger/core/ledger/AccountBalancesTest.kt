package com.smsledger.core.ledger

import java.time.LocalDateTime
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class AccountBalancesTest {
    private fun at(day: Int, hour: Int = 10) = LocalDateTime.of(2026, 12, day, hour, 0)

    private fun move(id: Long, day: Int, amount: Long, credit: Boolean, balance: Long? = null, key: String? = null, ignored: Boolean = false, hour: Int = 10) =
        BalanceMovement(id, at(day, hour), amount, credit, balance, ignored, key)

    @Test fun noAnchorMeansUnavailable() {
        val b = AccountBalances.compute(listOf(move(1, 1, 5_000, false), move(2, 2, 2_000, true)))
        assertEquals(BalanceBasis.Unavailable, b.basis)
        assertNull(b.paise)
        assertNull(b.asOf)
    }

    @Test fun emptyAccountIsUnavailable() = assertEquals(BalanceBasis.Unavailable, AccountBalances.compute(emptyList()).basis)

    @Test fun balanceInTheSameSmsIsNotAppliedAgain() {
        // Debit of 500 whose SMS says "Avl bal 9,500": the 500 is already inside 9,500.
        val b = AccountBalances.compute(listOf(move(1, 1, 50_000, false, balance = 950_000)))
        assertEquals(BalanceBasis.BankReported, b.basis)
        assertEquals(950_000L, b.paise)
        assertEquals(0, b.appliedAfterAnchor)
    }

    @Test fun laterCreditIsCountedOnce_andDuplicateAlertIsIgnored() {
        val b = AccountBalances.compute(
            listOf(
                move(1, 1, 50_000, false, balance = 950_000),
                move(2, 2, 20_000, true, key = "upi-1"),
                move(3, 2, 20_000, true, key = "upi-1", hour = 11),
            ),
        )
        assertEquals(BalanceBasis.Estimated, b.basis)
        assertEquals(970_000L, b.paise)
        assertEquals(1, b.appliedAfterAnchor)
        assertEquals(at(2), b.asOf)
        assertEquals(at(1), b.anchorAt)
    }

    @Test fun laterDebitReducesTheEstimate() {
        val b = AccountBalances.compute(listOf(move(1, 1, 1_000, true, balance = 100_000), move(2, 2, 30_000, false)))
        assertEquals(70_000L, b.paise)
    }

    @Test fun newerReportedBalanceReplacesTheEstimate() {
        val b = AccountBalances.compute(
            listOf(
                move(1, 1, 1_000, true, balance = 100_000),
                move(2, 2, 30_000, false),
                move(3, 3, 5_000, true, balance = 80_000),
            ),
        )
        assertEquals(BalanceBasis.BankReported, b.basis)
        assertEquals(80_000L, b.paise)
    }

    @Test fun olderSmsArrivingLateDoesNotMoveTheNewerBalance() {
        // The day-5 balance is imported first; the day-2 message is imported afterwards (higher id, older time).
        val b = AccountBalances.compute(
            listOf(
                move(1, 5, 5_000, true, balance = 200_000),
                move(2, 2, 40_000, false, balance = 150_000),
            ),
        )
        assertEquals(BalanceBasis.BankReported, b.basis)
        assertEquals(200_000L, b.paise)
        assertEquals(at(5), b.asOf)
    }

    @Test fun olderMovementWithoutBalanceIsAlreadyInsideTheAnchor() {
        val b = AccountBalances.compute(listOf(move(1, 5, 5_000, true, balance = 200_000), move(2, 3, 99_000, false)))
        assertEquals(200_000L, b.paise)
        assertEquals(0, b.appliedAfterAnchor)
    }

    @Test fun excludedMovementsMoveNothingAndAnchorNothing() {
        val b = AccountBalances.compute(
            listOf(
                move(1, 1, 1_000, true, balance = 100_000),
                move(2, 2, 30_000, false, ignored = true),
                move(3, 3, 7_000, true, balance = 5, ignored = true),
            ),
        )
        assertEquals(BalanceBasis.BankReported, b.basis)
        assertEquals(100_000L, b.paise)
    }

    @Test fun recomputingAfterACorrectionUsesTheCorrectedAmount() {
        val before = AccountBalances.compute(listOf(move(1, 1, 1_000, true, balance = 100_000), move(2, 2, 30_000, false)))
        val after = AccountBalances.compute(listOf(move(1, 1, 1_000, true, balance = 100_000), move(2, 2, 3_000, false)))
        assertEquals(70_000L, before.paise)
        assertEquals(97_000L, after.paise)
    }

    @Test fun sameTimestampFallsBackToImportOrder() {
        val b = AccountBalances.compute(listOf(move(1, 1, 10_000, false, balance = 90_000), move(2, 1, 5_000, true)))
        assertEquals(95_000L, b.paise)
    }

    @Test fun labelsReadInWords() {
        assertEquals("Bank balance", AccountBalances.basisLabel(AccountBalance(BalanceBasis.BankReported, 1, null)))
        assertEquals("Estimated", AccountBalances.basisLabel(AccountBalance(BalanceBasis.Estimated, 1, null)))
        assertEquals("Balance unavailable", AccountBalances.basisLabel(AccountBalance.Unavailable))
    }

    @Test fun readsBalancesFromTypicalAlerts() {
        assertEquals(1_234_567L, AccountBalances.reportedIn("Rs.500.00 debited from A/c XX4821. Avl Bal Rs.12,345.67"))
        assertEquals(1_234_500L, AccountBalances.reportedIn("INR 200 credited. Available Balance is INR 12,345.00"))
        assertEquals(99_900L, AccountBalances.reportedIn("Sent Rs.1 to X. Bal: ₹999.00"))
        assertEquals(0L, AccountBalances.reportedIn("Debited. Avl bal Rs.0.00"))
    }

    @Test fun ignoresMessagesWithoutABalance() {
        assertNull(AccountBalances.reportedIn("Rs.500 debited from A/c XX4821 to RR PG FOR GENTS"))
        assertNull(AccountBalances.reportedIn(null))
        // A card limit is not an account balance.
        assertNull(AccountBalances.reportedIn("Rs.500 spent on card XX1111. Avl Lmt Rs.50,000"))
    }
}
