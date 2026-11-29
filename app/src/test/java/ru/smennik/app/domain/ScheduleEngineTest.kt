package ru.smennik.app.domain

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class ScheduleEngineTest {
    private val date = LocalDate.of(2026, 11, 29)
    private val zone = ZoneId.of("Europe/Moscow")
    private fun at(hour: Int) = date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    @Test fun monthGridUsesOnlyRequiredWeeks() {
        assertEquals(28, monthGrid(YearMonth.of(2027, 2)).size)
        assertEquals(35, monthGrid(YearMonth.of(2026, 12)).size)
        assertEquals(42, monthGrid(YearMonth.of(2026, 11)).size)
        assertEquals(1, monthGrid(YearMonth.of(2026, 11)).first().dayOfWeek.value)
    }

    @Test fun workplaceFilterAppliesToActualAndPlan() {
        val plan = WorkShift(date, DayType.WORK, workplaceId = 2L)
        val actual = WorkSession(1, date, at(8), at(16), workplaceId = 1L)
        val own = scheduleDays(listOf(date), listOf(plan), listOf(actual), 2L, date).single()
        assertFalse(own.hasActual)
        assertEquals(ScheduleDayStatus.PLANNED, own.status)
        val other = scheduleDays(listOf(date), listOf(plan), listOf(actual), 1L, date).single()
        assertEquals(ScheduleDayStatus.UNPLANNED_ACTUAL, other.status)
    }

    @Test fun completedAndActiveAreDistinct() {
        val plan = WorkShift(date, DayType.WORK)
        val completed = WorkSession(1, date, at(8), at(16))
        val active = WorkSession(1, date, at(8))
        assertEquals(ScheduleDayStatus.COMPLETED,
            scheduleDays(listOf(date), listOf(plan), listOf(completed), null, date).single().status)
        assertEquals(ScheduleDayStatus.ACTIVE,
            scheduleDays(listOf(date), listOf(plan), listOf(active), null, date).single().status)
    }

    @Test fun pastDayMissedButOvernightNotPrematurelyMissed() {
        val day = WorkShift(date, DayType.WORK, 480, 960)
        val night = WorkShift(date, DayType.WORK, 1200, 480)
        assertEquals(ScheduleDayStatus.MISSED,
            scheduleDays(listOf(date), listOf(day), emptyList(), null, date.plusDays(1)).single().status)
        assertEquals(ScheduleDayStatus.PLANNED,
            scheduleDays(listOf(date), listOf(night), emptyList(), null, date.plusDays(1)).single().status)
    }

    @Test fun selectionLimitAndRemoval() {
        val dates = (0L..100L).map { date.plusDays(it) }
        val selected = selectScheduleRange(emptySet(), dates)
        assertEquals(93, selected.size)
        assertEquals(selected, toggleScheduleSelection(selected, dates.last()))
        assertEquals(92, toggleScheduleSelection(selected, dates.first()).size)
    }
}
