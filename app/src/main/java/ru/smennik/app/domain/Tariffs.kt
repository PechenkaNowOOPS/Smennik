package ru.smennik.app.domain

import java.time.LocalDate
import java.time.YearMonth

/** Effective-dated base pay. Explicit tariffs override plan rates for newly recorded work only. */
data class TariffVersion(
    val effectiveDate: LocalDate,
    val hourlyEnabled: Boolean,
    val hourlyKopecks: Long,
    val fixedKopecks: Long,
    val payday: Int = 0,
    val salaryKopecks: Long = 0L,
    val advanceDay: Int = 0,
    val paydayNextMonth: Boolean = false
) {
    init {
        require(hourlyKopecks in 0..10_000_000L)
        require(fixedKopecks in 0..10_000_000_000L)
        require(salaryKopecks in 0..10_000_000_000L)
        require(hourlyEnabled || (hourlyKopecks == 0L && (fixedKopecks > 0L || salaryKopecks > 0L)))
        require(payday in 0..31 && advanceDay in 0..31)
    }
}
fun Workplace.tariffOn(date: LocalDate): TariffVersion? =
    tariffs.filter { !it.effectiveDate.isAfter(date) }.maxByOrNull { it.effectiveDate }

fun WorkShift.projectedWithTariff(job: Workplace?): Long {
    if (type != DayType.WORK) return 0L
    val tariff = job?.tariffOn(date) ?: return projectedKopecks
    return (if (tariff.hourlyEnabled) durationMinutes * tariff.hourlyKopecks / 60L else 0L) + tariff.fixedKopecks
}

/**
 * Calendar-day estimate: daily shares are rounded cumulatively, so a full
 * unchanged month sums exactly to its monthly salary. Today accrues only
 * after midnight. This does not claim statutory payroll or attendance proration.
 */
fun salaryForPeriod(job: Workplace, from: LocalDate, through: LocalDate): Long {
    if (through.isBefore(from)) return 0L
    require(java.time.temporal.ChronoUnit.DAYS.between(from, through) <= 366L)
    val ordered = job.tariffs.sortedBy { it.effectiveDate }
    var day = from
    var total = 0L
    while (!day.isAfter(through)) {
        val salary = ordered.lastOrNull { !it.effectiveDate.isAfter(day) }?.salaryKopecks ?: 0L
        val length = day.lengthOfMonth()
        total += salary * day.dayOfMonth / length - salary * (day.dayOfMonth - 1) / length
        day = day.plusDays(1)
    }
    return total
}

fun salaryForMonth(job: Workplace, month: YearMonth): Long =
    salaryForPeriod(job, month.atDay(1), month.atEndOfMonth())

fun accruedSalary(job: Workplace, month: YearMonth, today: LocalDate): Long =
    salaryForPeriod(job, month.atDay(1), minOf(month.atEndOfMonth(), today.minusDays(1)))

data class PlannedPayment(val label: String, val date: LocalDate)

fun plannedPayments(job: Workplace, month: YearMonth): List<PlannedPayment> {
    val rule = job.tariffOn(month.atEndOfMonth()) ?: return emptyList()
    val result = mutableListOf<PlannedPayment>()
    if (rule.advanceDay > 0) result += PlannedPayment("Аванс", plannedPayDate(month, rule.advanceDay))
    if (rule.payday > 0) result += PlannedPayment("Зарплата",
        plannedPayDate(if (rule.paydayNextMonth) month.plusMonths(1) else month, rule.payday))
    return result.sortedBy { it.date }
}

fun tariffMonthSummary(shifts: List<WorkShift>, month: YearMonth, jobs: List<Workplace>): MonthSummary {
    val index = jobs.associateBy { it.id }
    val own = shifts.filter { it.workplaceId in index }
    val legacy = monthlySummary(own, month)
    return legacy.copy(projectedKopecks = own.filter { YearMonth.from(it.date) == month }
        .sumOf { it.projectedWithTariff(index[it.workplaceId]) } + jobs.distinctBy { it.id }.sumOf { salaryForMonth(it,month) })
}
