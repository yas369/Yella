package com.smsledger.core.ledger

import java.time.LocalDate
import java.time.YearMonth

/** Spend on one day, counted the way the daily limit counts it. */
data class DaySpend(val date: LocalDate, val spentPaise: Long)

/** Spend in one category over a month. [categoryId] is null for debits not tagged yet. */
data class CategorySpend(val categoryId: String?, val spentPaise: Long)

/** Spend out of one account over a month. */
data class AccountSpend(val account: String, val spentPaise: Long)

/**
 * The month at a glance. [receivedPaise] is every credit of the month; self-transfers and lent money are not credits.
 * [dailyAveragePaise] divides by the days of the month so far, today included.
 */
data class MonthSummary(
    val spentPaise: Long,
    val receivedPaise: Long,
    val dailyAveragePaise: Long,
    val lastMonthSpentPaise: Long,
)

/** Everything the Insights screen draws, computed in one pass over the ledger. */
data class InsightsSnapshot(
    val days: List<DaySpend>,
    val categories: List<CategorySpend>,
    val accounts: List<AccountSpend>,
    val month: MonthSummary,
)

/** Totals for the Insights screen. Pure functions over [LedgerEntry]; the screen only draws them. */
object Insights {

    /** The [days] days ending on [endDay], oldest first. Each day is counted as the daily limit counts it. */
    fun lastDays(entries: List<LedgerEntry>, endDay: LocalDate, days: Int, notDailyCategories: Set<String>): List<DaySpend> =
        (days - 1 downTo 0).map { back ->
            val day = endDay.minusDays(back.toLong())
            DaySpend(day, LedgerMath.spentOn(entries, day, notDailyCategories))
        }

    private fun monthDebits(entries: List<LedgerEntry>, month: YearMonth) =
        entries.filter { !it.excluded && it.kind == EntryKind.Debit && YearMonth.from(it.date) == month }

    /** Debits of [month] by category, largest first. Every debit category is included, as in the month total. */
    fun byCategory(entries: List<LedgerEntry>, month: YearMonth): List<CategorySpend> =
        monthDebits(entries, month)
            .groupBy { it.categoryId }
            .map { (category, rows) -> CategorySpend(category, rows.sumOf { it.amountPaise }) }
            .sortedWith(compareByDescending<CategorySpend> { it.spentPaise }.thenBy { it.categoryId ?: "" })

    /** Debits of [month] by the account they left, largest first. Rows with no account count as [unknownLabel]. */
    fun byAccount(entries: List<LedgerEntry>, month: YearMonth, unknownLabel: String = "Manual"): List<AccountSpend> =
        monthDebits(entries, month)
            .groupBy { it.account ?: unknownLabel }
            .map { (account, rows) -> AccountSpend(account, rows.sumOf { it.amountPaise }) }
            .sortedWith(compareByDescending<AccountSpend> { it.spentPaise }.thenBy { it.account })

    /** [month] defaults to the month of [today]. A past month averages over all its days; this month over the days so far. */
    fun monthSummary(entries: List<LedgerEntry>, today: LocalDate, month: YearMonth = YearMonth.from(today)): MonthSummary {
        val spent = LedgerMath.spentInMonth(entries, month)
        val received = entries
            .filter { !it.excluded && it.kind == EntryKind.Credit && YearMonth.from(it.date) == month }
            .sumOf { it.amountPaise }
        return MonthSummary(
            spentPaise = spent,
            receivedPaise = received,
            dailyAveragePaise = spent / daysCounted(month, today),
            lastMonthSpentPaise = LedgerMath.spentInMonth(entries, month.minusMonths(1)),
        )
    }

    private fun daysCounted(month: YearMonth, today: LocalDate): Int =
        if (month == YearMonth.from(today)) today.dayOfMonth else month.lengthOfMonth()

    /**
     * Everything for [month] (default: this month). The day chart ends today for this month and on
     * the last day of the month for a past one.
     */
    fun snapshot(
        entries: List<LedgerEntry>,
        today: LocalDate,
        days: Int,
        notDailyCategories: Set<String>,
        unknownAccountLabel: String = "Manual",
        month: YearMonth = YearMonth.from(today),
    ): InsightsSnapshot {
        val endDay = if (month == YearMonth.from(today)) today else month.atEndOfMonth()
        return InsightsSnapshot(
            days = lastDays(entries, endDay, days, notDailyCategories),
            categories = byCategory(entries, month),
            accounts = byAccount(entries, month, unknownAccountLabel),
            month = monthSummary(entries, today, month),
        )
    }
}
