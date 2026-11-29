package ru.smennik.app.domain

import java.time.LocalDate
import java.time.YearMonth

/** Effective-dated base pay. Explicit tariffs override plan rates for newly recorded work only. */
data class TariffVersion(
    val effectiveDate: LocalDate,
    val hourlyEnabled: Boolean,
    val hourlyKopecks: Long,
    val fixedKopecks: Long,
    val payday: Int = 0
) {
    init {
        require(hourlyKopecks in 0..10_000_000L)
        require(fixedKopecks in 0..10_000_000_000L)
        require(hourlyEnabled || (hourlyKopecks == 0L && fixedKopecks > 0L))
        require(payday in 0..31)
    }
}
fun Workplace.tariffOn(date: LocalDate): TariffVersion? =
    tariffs.filter { !it.effectiveDate.isAfter(date) }.maxByOrNull { it.effectiveDate }

fun WorkShift.projectedWithTariff(job: Workplace?): Long {
    if (type != DayType.WORK) return 0L
    val tariff = job?.tariffOn(date) ?: return projectedKopecks
    return (if (tariff.hourlyEnabled) durationMinutes * tariff.hourlyKopecks / 60L else 0L) + tariff.fixedKopecks
}

fun tariffMonthSummary(shifts: List<WorkShift>, month: YearMonth, jobs: List<Workplace>): MonthSummary {
    val index = jobs.associateBy { it.id }
    val legacy = monthlySummary(shifts, month)
    return legacy.copy(projectedKopecks = shifts.filter { YearMonth.from(it.date) == month }
        .sumOf { it.projectedWithTariff(index[it.workplaceId]) })
}
