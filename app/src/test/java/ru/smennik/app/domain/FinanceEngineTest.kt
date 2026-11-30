package ru.smennik.app.domain

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class FinanceEngineTest {
    private val date = LocalDate.of(2026, 11, 29)
    private val zone = ZoneId.of("Europe/Moscow")
    private fun at(day: LocalDate, hour: Int) = day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    private val job = Workplace(1L, "Test")

    @Test fun allScenarioModes() {
        assertEquals(274400L, calculatePayScenario(PayScenarioMode.HOURLY, 480, 1, 34300, 0, 0))
        assertEquals(650000L, calculatePayScenario(PayScenarioMode.PER_SHIFT, 480, 1, 0, 650000, 0))
        assertEquals(6000000L, calculatePayScenario(PayScenarioMode.SALARY, 0, 0, 0, 0, 6000000))
        assertEquals(42500L, calculatePayScenario(PayScenarioMode.COMBINED, 60, 1, 10000, 20000, 10000, 5000, 2500))
    }
    @Test fun preciseMoneyInput() {
        assertEquals(34350L, parseMoneyKopecks("343,50"))
        assertEquals(100L, parseMoneyKopecks("1"))
        assertNull(parseMoneyKopecks("1.234"))
        assertNull(parseMoneyKopecks("-1"))
        assertNull(parseMoneyKopecks("100000001"))
    }
    @Test fun completedPlanNotCountedTwiceAndFutureTodayIncluded() {
        val old = date.minusDays(1)
        val plans = listOf(WorkShift(old, DayType.WORK, 480, 960, 34300L),
            WorkShift(date, DayType.WORK, 480, 960, 34300L))
        val session = WorkSession(1, old, at(old,8), at(old,16), hourlyKopecks=34300L)
        val result = projectIncome(plans, listOf(session), emptyList(), job, YearMonth.from(date), at(date,7), zone)
        assertEquals(1, result.futureShifts)
        assertEquals(274400L, result.futureBaseKopecks)
        assertEquals(result.actual.earnedKopecks + 274400L, result.forecastKopecks)
    }
    @Test fun runningShiftOnlyAddsRemainingTime() {
        val plan = WorkShift(date, DayType.WORK, 480, 960, 34300L)
        val session = WorkSession(1, date, at(date,8), hourlyKopecks=34300L)
        val result = projectIncome(listOf(plan), listOf(session), emptyList(), job, YearMonth.from(date), at(date,12), zone)
        assertEquals(0, result.futureShifts)
        assertEquals(137200L, result.activeRemainingKopecks)
        assertEquals(result.actual.earnedKopecks + 137200L, result.forecastKopecks)
    }
    @Test fun unrecordedPastAndForeignWorkAreNotForecast() {
        val missed = WorkShift(date.minusDays(1), DayType.WORK, 480, 960)
        val foreign = WorkShift(date, DayType.WORK, 480, 960, workplaceId=2L)
        val result = projectIncome(listOf(missed, foreign), emptyList(), emptyList(), job, YearMonth.from(date), at(date,7), zone)
        assertEquals(1, result.missedShifts)
        assertEquals(0L, result.forecastKopecks)
    }
    @Test fun cashIsNotAccrualAndPayDateClamps() {
        val payment = WagePayment(1, date, 50000, PaymentType.ADVANCE)
        val result = projectIncome(emptyList(), emptyList(), listOf(payment), job, YearMonth.from(date), at(date,7), zone)
        assertEquals(0L, result.forecastKopecks)
        assertEquals(-50000L, result.remainingToReceiveKopecks)
        assertEquals(LocalDate.of(2027,2,28), plannedPayDate(YearMonth.of(2027,2),31))
    }
}
