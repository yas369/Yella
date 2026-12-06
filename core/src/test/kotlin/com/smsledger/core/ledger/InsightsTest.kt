package com.smsledger.core.ledger

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class InsightsTest {

    private val today = LocalDate.of(2026, 10, 24)
    private val notDaily = setOf("rent")
    private var nextId = 1L

    private fun row(
        amount: Long,
        date: LocalDate = today,
        kind: EntryKind = EntryKind.Debit,
        category: String? = null,
        account: String? = null,
        excluded: Boolean = false,
    ) = LedgerEntry(nextId++, "X", amount, kind, date, category, excluded, account)

    @Test
    fun `the last seven days run oldest first and end today`() {
        val days = Insights.lastDays(listOf(row(10_000), row(5_000, today.minusDays(2))), today, 7, notDaily)
        assertEquals(7, days.size)
        assertEquals(today.minusDays(6), days.first().date)
        assertEquals(today, days.last().date)
        assertEquals(10_000L, days.last().spentPaise)
        assertEquals(5_000L, days[4].spentPaise)
        assertEquals(0L, days[0].spentPaise)
    }

    @Test
    fun `the daily chart skips not-daily categories like the limit does`() {
        val days = Insights.lastDays(listOf(row(10_000), row(1_800_000, category = "rent")), today, 7, notDaily)
        assertEquals(10_000L, days.last().spentPaise)
    }

    @Test
    fun `categories are totalled for the month, largest first, with untagged spend kept apart`() {
        val entries = listOf(
            row(30_000, category = "food"),
            row(20_000, today.minusDays(3), category = "food"),
            row(90_000, category = "rent"),
            row(7_000),
            row(99_000, LocalDate.of(2026, 9, 30), category = "food"),
        )
        val out = Insights.byCategory(entries, YearMonth.of(2026, 10))
        assertEquals(listOf("rent", "food", null), out.map { it.categoryId })
        assertEquals(listOf(90_000L, 50_000L, 7_000L), out.map { it.spentPaise })
    }

    @Test
    fun `categories and accounts ignore credits, transfers, lent and not-a-transaction rows`() {
        val entries = listOf(
            row(10_000, category = "food", account = "HDFC ••4821"),
            row(500_000, kind = EntryKind.Credit, account = "HDFC ••4821"),
            row(40_000, kind = EntryKind.Transfer, account = "HDFC ••4821"),
            row(30_000, kind = EntryKind.Lent, account = "HDFC ••4821"),
            row(20_000, excluded = true, account = "HDFC ••4821"),
        )
        val month = YearMonth.of(2026, 10)
        assertEquals(listOf(10_000L), Insights.byCategory(entries, month).map { it.spentPaise })
        assertEquals(listOf(10_000L), Insights.byAccount(entries, month).map { it.spentPaise })
    }

    @Test
    fun `accounts are totalled for the month and rows without an account count as Manual`() {
        val entries = listOf(
            row(10_000, account = "HDFC ••4821"),
            row(15_000, account = "HDFC ••4821"),
            row(8_000, account = "CUB ••1234"),
            row(3_000),
        )
        val out = Insights.byAccount(entries, YearMonth.of(2026, 10))
        assertEquals(listOf("HDFC ••4821", "CUB ••1234", "Manual"), out.map { it.account })
        assertEquals(listOf(25_000L, 8_000L, 3_000L), out.map { it.spentPaise })
    }

    @Test
    fun `month summary gives spent, received, daily average and last month's spend`() {
        val entries = listOf(
            row(240_000),
            row(100_000, kind = EntryKind.Credit),
            row(50_000, kind = EntryKind.Transfer),
            row(90_000, LocalDate.of(2026, 9, 12)),
        )
        val summary = Insights.monthSummary(entries, today)
        assertEquals(240_000L, summary.spentPaise)
        assertEquals(100_000L, summary.receivedPaise)
        assertEquals(10_000L, summary.dailyAveragePaise) // 240,000 over 24 days
        assertEquals(90_000L, summary.lastMonthSpentPaise)
    }

    @Test
    fun `an empty ledger gives zeros, not errors`() {
        val summary = Insights.monthSummary(emptyList(), today)
        assertEquals(MonthSummary(0, 0, 0, 0), summary)
        assertEquals(emptyList<CategorySpend>(), Insights.byCategory(emptyList(), YearMonth.of(2026, 10)))
    }

    @Test
    fun `the snapshot puts every part together for the current month`() {
        val snap = Insights.snapshot(listOf(row(12_000, category = "food", account = "HDFC ••4821")), today, 7, notDaily)
        assertEquals(7, snap.days.size)
        assertEquals(listOf("food"), snap.categories.map { it.categoryId })
        assertEquals(listOf("HDFC ••4821"), snap.accounts.map { it.account })
        assertEquals(12_000L, snap.month.spentPaise)
    }

    @Test
    fun `a past month is totalled for that month and averaged over all its days`() {
        val entries = listOf(
            row(90_000, LocalDate.of(2026, 9, 12)),
            row(30_000, LocalDate.of(2026, 9, 30)),
            row(5_000),
        )
        val snap = Insights.snapshot(entries, today, 7, notDaily, month = YearMonth.of(2026, 9))
        assertEquals(120_000L, snap.month.spentPaise)
        assertEquals(4_000L, snap.month.dailyAveragePaise) // 120,000 over 30 days
        assertEquals(LocalDate.of(2026, 9, 30), snap.days.last().date)
        assertEquals(30_000L, snap.days.last().spentPaise)
    }
}
