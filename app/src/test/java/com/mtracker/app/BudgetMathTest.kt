package com.mtracker.app

import kotlin.test.Test
import kotlin.test.assertEquals

class BudgetMathTest {
    private fun close(expected: Double, actual: Double) = assertEquals(expected, actual, 0.001)

    @Test
    fun evenShareSplitsTheCapAcrossTheWholeMonth() {
        close(40.0, BudgetMath.even(1_200.0, 30))
    }

    @Test
    fun overspendBeforeTodayLowersEveryRemainingDay() {
        // 300 cap, 120 already spent, 19 days left incl. today -> 9.47 a day.
        close(9.4736842105, BudgetMath.adjusted(300.0, 120.0, 19))
    }

    @Test
    fun noDaysLeftMeansNoFutureDailyShare() {
        close(0.0, BudgetMath.adjusted(300.0, 120.0, 0))
    }

    @Test
    fun invalidDayCountsNeverDivideByZero() {
        close(0.0, BudgetMath.even(300.0, 0))
        close(0.0, BudgetMath.adjusted(300.0, 0.0, -1))
    }

    @Test
    fun overspentCapNeverProducesANegativeDailyShare() {
        close(0.0, BudgetMath.adjusted(300.0, 500.0, 10))
    }
}
