package com.mtracker.app

import kotlin.math.max

/** Pure cap maths shared by Budgets and the ledger's Safe today strip. */
object BudgetMath {
    /** Fixed daily share before any overspend is considered. */
    fun even(cap: Double, daysInMonth: Int): Double =
        if (daysInMonth > 0) cap / daysInMonth else 0.0

    /**
     * Remaining cap re-spread over the days still to come, including today.
     * Spending above the even share on an earlier day lowers every later day.
     */
    fun adjusted(cap: Double, spentBeforeToday: Double, daysLeft: Int): Double =
        if (daysLeft > 0) max(0.0, cap - spentBeforeToday) / daysLeft else 0.0
}

/**
 * The honest "safe to spend today" number.
 *
 * A head with its own daily cap uses it; otherwise the monthly cap is spread across the month
 * (Even) or across the days left after earlier spend (Adjusted). Spending is only counted for
 * heads that actually have a cap, so a big uncapped purchase cannot silently eat the allowance.
 * Monthly-only heads are excluded because they are not daily habits.
 */
data class TodayLimit(
    val allowance: Double,
    val spentToday: Double,
    val left: Double,
    /** What the current allowance covers across all remaining days, including today. */
    val leftForDays: Double,
    val monthSpent: Double,
    val monthCap: Double,
    val projected: Double,
    val daysLeft: Int,
    val daysElapsed: Int,
    val hasCap: Boolean
)

fun todayLimit(
    monthlyCaps: Map<String, Double>,
    monthlyOnly: Set<String>,
    dailyCaps: Map<String, Double>,
    beforeByHead: Map<String, Double>,
    todayByHead: Map<String, Double>,
    monthByHead: Map<String, Double>,
    daysInMonth: Int,
    dayOfMonth: Int,
    adjusted: Boolean
): TodayLimit {
    val trackedMonthly = monthlyCaps.filterKeys { it !in monthlyOnly }.filterValues { it > 0.0 }
    val trackedDaily = dailyCaps.filterKeys { it !in monthlyOnly }.filterValues { it > 0.0 }
    val capHeads = (trackedMonthly.keys + trackedDaily.keys).distinct()
    val monthCap = trackedMonthly.values.sum()
    val monthSpent = trackedMonthly.keys.sumOf { monthByHead[it] ?: 0.0 }
    val before = trackedMonthly.keys.sumOf { beforeByHead[it] ?: 0.0 }
    val daysLeft = (daysInMonth - dayOfMonth + 1).coerceAtLeast(1)
    val daysElapsed = dayOfMonth.coerceAtLeast(1)
    val allowance = capHeads.sumOf { key ->
        // A daily cap is an explicit override for this head; never add both caps together.
        trackedDaily[key] ?: trackedMonthly[key]?.let { cap ->
            if (adjusted) max(0.0, cap - (beforeByHead[key] ?: 0.0)) / daysLeft
            else cap / daysInMonth.coerceAtLeast(1)
        } ?: 0.0
    }
    val spentToday = capHeads.sumOf { todayByHead[it] ?: 0.0 }
    val projected = if (monthCap > 0.0) monthSpent / daysElapsed * daysInMonth else 0.0
    return TodayLimit(
        allowance = allowance, spentToday = spentToday, left = allowance - spentToday,
        leftForDays = allowance * daysLeft - spentToday,
        monthSpent = monthSpent, monthCap = monthCap, projected = projected,
        daysLeft = daysLeft, daysElapsed = daysElapsed, hasCap = capHeads.isNotEmpty()
    )
}
