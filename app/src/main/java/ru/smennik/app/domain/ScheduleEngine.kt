package ru.smennik.app.domain

import java.time.LocalDate
import java.time.YearMonth

internal enum class ScheduleDayStatus { EMPTY, REST, PLANNED, ACTIVE, COMPLETED, MISSED, UNPLANNED_ACTUAL }

internal data class ScheduleDay(
    val date: LocalDate,
    val plans: List<WorkShift>,
    val actual: List<WorkSession>,
    val status: ScheduleDayStatus
) {
    val plannedMinutes: Int = plans.filter { it.type == DayType.WORK }.sumOf { it.durationMinutes }
    val plannedCount: Int = plans.count { it.type == DayType.WORK }
    val hasActual: Boolean = actual.isNotEmpty()
    val completedCount: Int = actual.count { !it.isRunning }
}

internal fun scheduleDays(
    dates: List<LocalDate>, shifts: List<WorkShift>, sessions: List<WorkSession>,
    filterWorkplaceId: Long?, today: LocalDate
): List<ScheduleDay> {
    val plans = shifts.filter { filterWorkplaceId == null || it.workplaceId == filterWorkplaceId }.groupBy { it.date }
    val actual = sessions.filter { filterWorkplaceId == null || it.workplaceId == filterWorkplaceId }.groupBy { it.date }
    return dates.map { date ->
        val p = plans[date].orEmpty()
        val a = actual[date].orEmpty()
        val work = p.filter { it.type == DayType.WORK }
        val missing = work.any { plan -> a.none { it.workplaceId == plan.workplaceId } }
        // A past accounting date is not necessarily a missed night shift: its end
        // must be before today's midnight. Today's elapsed shifts are handled by WorkdayEngine.
        val pastUnrecorded = work.any { plan ->
            plan.endsAt.toLocalDate().isBefore(today) && a.none { it.workplaceId == plan.workplaceId }
        }
        val status = when {
            a.any { it.isRunning } -> ScheduleDayStatus.ACTIVE
            pastUnrecorded -> ScheduleDayStatus.MISSED
            a.isNotEmpty() && work.isEmpty() -> ScheduleDayStatus.UNPLANNED_ACTUAL
            a.isNotEmpty() && !missing -> ScheduleDayStatus.COMPLETED
            work.isNotEmpty() -> ScheduleDayStatus.PLANNED
            p.isNotEmpty() -> ScheduleDayStatus.REST
            else -> ScheduleDayStatus.EMPTY
        }
        ScheduleDay(date, p, a, status)
    }
}

internal fun monthGrid(month: YearMonth): List<LocalDate> {
    val first = month.atDay(1)
    val monday = first.minusDays((first.dayOfWeek.value - 1).toLong())
    val cells = ((first.dayOfWeek.value - 1 + month.lengthOfMonth() + 6) / 7) * 7
    return (0 until cells).map { monday.plusDays(it.toLong()) }
}

internal fun toggleScheduleSelection(
    selected: Set<LocalDate>, date: LocalDate, limit: Int = 93
): Set<LocalDate> = when {
    date in selected -> selected - date
    selected.size < limit -> selected + date
    else -> selected
}

internal fun selectScheduleRange(
    selected: Set<LocalDate>, dates: List<LocalDate>, limit: Int = 93
): Set<LocalDate> = selected + dates.filterNot { it in selected }.take((limit - selected.size).coerceAtLeast(0))
