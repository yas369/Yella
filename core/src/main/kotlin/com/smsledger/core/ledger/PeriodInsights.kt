package com.smsledger.core.ledger

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** Insights looks at a calendar week (Monday to Sunday) or a calendar month; never a rolling window. */
enum class PeriodKind { Week, Month }

/** An inclusive range of dates with the calendar unit it came from. */
data class InsightPeriod(val kind: PeriodKind, val start: LocalDate, val end: LocalDate)

/** What the previous period of the same kind spent, with its own dates so the comparison can be labelled. */
data class PreviousPeriod(val start: LocalDate, val end: LocalDate, val spentPaise: Long)

/**
 * Everything Insights shows for one period. [spentPaise], the day bars, the category rows and the
 * account rows all come from the same set of debits, so a total always reconciles with its rows.
 */
data class PeriodSummary(
    val period: InsightPeriod,
    /** Every date of the period, oldest first; dates after today have zero spend. */
    val days: List<DaySpend>,
    val spentPaise: Long,
    val receivedPaise: Long,
    /** Days from the start of the period to today (or to its end, for a finished one): the average's denominator. */
    val daysCounted: Int,
    val dailyAveragePaise: Long,
    val categories: List<CategorySpend>,
    val accounts: List<AccountSpend>,
    val previous: PreviousPeriod,
    /** Spending exists and none of it has a category yet. */
    val allUncategorised: Boolean,
    /** The day with the most spend, or null when nothing was spent. */
    val busiestDay: DaySpend?,
)

object PeriodInsights {

    /** The period [back] steps before the current one ([back] = 0 is the one containing [today]). */
    fun period(kind: PeriodKind, today: LocalDate, back: Int = 0): InsightPeriod = when (kind) {
        PeriodKind.Week -> {
            val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(back.toLong())
            InsightPeriod(kind, monday, monday.plusDays(6))
        }
        PeriodKind.Month -> {
            val month = YearMonth.from(today).minusMonths(back.toLong())
            InsightPeriod(kind, month.atDay(1), month.atEndOfMonth())
        }
    }

    private fun previousOf(period: InsightPeriod): InsightPeriod = when (period.kind) {
        PeriodKind.Week -> InsightPeriod(period.kind, period.start.minusWeeks(1), period.end.minusWeeks(1))
        PeriodKind.Month -> {
            val month = YearMonth.from(period.start).minusMonths(1)
            InsightPeriod(period.kind, month.atDay(1), month.atEndOfMonth())
        }
    }

    private fun debits(entries: List<LedgerEntry>, period: InsightPeriod) =
        entries.filter { !it.excluded && it.kind == EntryKind.Debit && it.date in period.start..period.end }

    fun summarize(entries: List<LedgerEntry>, period: InsightPeriod, today: LocalDate, unknownAccountLabel: String = "Manual"): PeriodSummary {
        val spent = debits(entries, period)
        val dates = generateSequence(period.start) { it.plusDays(1) }.takeWhile { !it.isAfter(period.end) }.toList()
        val byDay = spent.groupBy { it.date }
        val days = dates.map { DaySpend(it, byDay[it]?.sumOf { e -> e.amountPaise } ?: 0L) }
        val spentTotal = spent.sumOf { it.amountPaise }
        val received = entries
            .filter { !it.excluded && it.kind == EntryKind.Credit && it.date in period.start..period.end }
            .sumOf { it.amountPaise }
        val lastCounted = if (today.isBefore(period.end)) today else period.end
        val counted = if (lastCounted.isBefore(period.start)) 1 else (ChronoUnit.DAYS.between(period.start, lastCounted) + 1).toInt()
        val previous = previousOf(period)
        return PeriodSummary(
            period = period,
            days = days,
            spentPaise = spentTotal,
            receivedPaise = received,
            daysCounted = counted,
            dailyAveragePaise = spentTotal / counted,
            categories = spent.groupBy { it.categoryId }
                .map { (id, rows) -> CategorySpend(id, rows.sumOf { it.amountPaise }) }
                .sortedWith(compareByDescending<CategorySpend> { it.spentPaise }.thenBy { it.categoryId ?: "" }),
            accounts = spent.groupBy { it.account ?: unknownAccountLabel }
                .map { (account, rows) -> AccountSpend(account, rows.sumOf { it.amountPaise }) }
                .sortedWith(compareByDescending<AccountSpend> { it.spentPaise }.thenBy { it.account }),
            previous = PreviousPeriod(previous.start, previous.end, debits(entries, previous).sumOf { it.amountPaise }),
            allUncategorised = spent.isNotEmpty() && spent.all { it.categoryId == null },
            busiestDay = days.filter { it.spentPaise > 0 }.maxByOrNull { it.spentPaise },
        )
    }
}
