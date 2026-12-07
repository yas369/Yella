package com.smsledger.core.ledger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PeriodInsightsTest {
    // Thursday 3 December 2026.
    private val today = LocalDate.of(2026, 12, 3)
    private var id = 0L
    private fun entry(day: String, paise: Long, kind: EntryKind = EntryKind.Debit, category: String? = null, account: String? = "HDFC ••1", excluded: Boolean = false) =
        LedgerEntry(++id, "P", paise, kind, LocalDate.parse(day), category, excluded, account)

    @Test fun `week is Monday to Sunday and the previous week sits just before it`() {
        val week = PeriodInsights.period(PeriodKind.Week, today)
        assertEquals(LocalDate.of(2026, 11, 30), week.start)
        assertEquals(LocalDate.of(2026, 12, 6), week.end)
        val last = PeriodInsights.period(PeriodKind.Week, today, back = 1)
        assertEquals(LocalDate.of(2026, 11, 23), last.start)
        assertEquals(LocalDate.of(2026, 11, 29), last.end)
    }

    @Test fun `month spans the calendar month, including across a year boundary`() {
        val month = PeriodInsights.period(PeriodKind.Month, today)
        assertEquals(LocalDate.of(2026, 12, 1), month.start)
        assertEquals(LocalDate.of(2026, 12, 31), month.end)
        val jan = PeriodInsights.period(PeriodKind.Month, LocalDate.of(2027, 1, 15), back = 1)
        assertEquals(LocalDate.of(2026, 12, 1), jan.start)
        assertEquals(LocalDate.of(2026, 12, 31), jan.end)
    }

    @Test fun `total, day bars, categories and accounts all reconcile`() {
        val entries = listOf(
            entry("2026-12-01", 25_000, category = "food"),
            entry("2026-12-01", 5_000, account = "SBI ••2"),
            entry("2026-12-03", 100_000, category = "rent"),
            entry("2026-12-02", 99_900, EntryKind.Transfer),
            entry("2026-12-02", 77_700, EntryKind.Lent),
            entry("2026-12-02", 11_100, excluded = true),
            entry("2026-12-02", 40_000, EntryKind.Credit),
        )
        val s = PeriodInsights.summarize(entries, PeriodInsights.period(PeriodKind.Month, today), today)
        assertEquals(130_000L, s.spentPaise)
        assertEquals(s.spentPaise, s.days.sumOf { it.spentPaise })
        assertEquals(s.spentPaise, s.categories.sumOf { it.spentPaise })
        assertEquals(s.spentPaise, s.accounts.sumOf { it.spentPaise })
        assertEquals(40_000L, s.receivedPaise)
        assertEquals(31, s.days.size)
    }

    @Test fun `the average says what it divides by`() {
        val entries = listOf(entry("2026-12-01", 30_000))
        val s = PeriodInsights.summarize(entries, PeriodInsights.period(PeriodKind.Month, today), today)
        assertEquals(3, s.daysCounted)
        assertEquals(10_000L, s.dailyAveragePaise)
        val finished = PeriodInsights.summarize(entries, PeriodInsights.period(PeriodKind.Month, today, 1), today)
        assertEquals(30, finished.daysCounted)
    }

    @Test fun `previous period carries its own dates and total`() {
        val entries = listOf(entry("2026-11-24", 70_000), entry("2026-12-01", 10_000))
        val s = PeriodInsights.summarize(entries, PeriodInsights.period(PeriodKind.Week, today), today)
        assertEquals(LocalDate.of(2026, 11, 23), s.previous.start)
        assertEquals(LocalDate.of(2026, 11, 29), s.previous.end)
        assertEquals(70_000L, s.previous.spentPaise)
        assertEquals(10_000L, s.spentPaise)
    }

    @Test fun `a month boundary belongs to the right month`() {
        val entries = listOf(entry("2026-11-30", 1_000), entry("2026-12-01", 2_000), entry("2026-12-31", 4_000), entry("2027-01-01", 8_000))
        val dec = PeriodInsights.summarize(entries, PeriodInsights.period(PeriodKind.Month, today), today)
        assertEquals(6_000L, dec.spentPaise)
        assertEquals(1_000L, dec.previous.spentPaise)
    }

    @Test fun `no spending is handled`() {
        val s = PeriodInsights.summarize(emptyList(), PeriodInsights.period(PeriodKind.Week, today), today)
        assertEquals(0L, s.spentPaise)
        assertEquals(0L, s.dailyAveragePaise)
        assertFalse(s.allUncategorised)
        assertNull(s.busiestDay)
        assertTrue(s.days.all { it.spentPaise == 0L })
    }

    @Test fun `all spending uncategorised is flagged, and goes away once one payment is tagged`() {
        val untagged = listOf(entry("2026-12-01", 1_000), entry("2026-12-02", 2_000))
        assertTrue(PeriodInsights.summarize(untagged, PeriodInsights.period(PeriodKind.Week, today), today).allUncategorised)
        val tagged = untagged + entry("2026-12-02", 500, category = "food")
        assertFalse(PeriodInsights.summarize(tagged, PeriodInsights.period(PeriodKind.Week, today), today).allUncategorised)
    }

    @Test fun `one huge payment leaves small days still present and the busiest day identified`() {
        val entries = listOf(entry("2026-12-01", 5_000_000), entry("2026-12-02", 500))
        val s = PeriodInsights.summarize(entries, PeriodInsights.period(PeriodKind.Week, today), today)
        assertEquals(LocalDate.of(2026, 12, 1), s.busiestDay?.date)
        assertEquals(500L, s.days.first { it.date == LocalDate.of(2026, 12, 2) }.spentPaise)
    }
}
