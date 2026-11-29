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
