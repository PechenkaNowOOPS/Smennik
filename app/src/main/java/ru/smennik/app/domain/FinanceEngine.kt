package ru.smennik.app.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

internal enum class PayScenarioMode { HOURLY, PER_SHIFT, SALARY, COMBINED }

/** A what-if calculation; never writes to the actual wage ledger. */
internal fun calculatePayScenario(mode: PayScenarioMode, minutes: Long, shifts: Int,
    hourlyKopecks: Long, perShiftKopecks: Long, salaryKopecks: Long,
    bonusesKopecks: Long = 0, deductionsKopecks: Long = 0): Long {
    require(minutes in 0..100_000L && shifts in 0..1000)
    require(listOf(hourlyKopecks, perShiftKopecks, salaryKopecks, bonusesKopecks, deductionsKopecks)
        .all { it in 0..10_000_000_000L })
    val hourly = minutes * hourlyKopecks / 60L
    val fixed = shifts * perShiftKopecks
    val base = when (mode) {
        PayScenarioMode.HOURLY -> hourly
        PayScenarioMode.PER_SHIFT -> fixed
        PayScenarioMode.SALARY -> salaryKopecks
        PayScenarioMode.COMBINED -> hourly + fixed + salaryKopecks
    }
    return base + bonusesKopecks - deductionsKopecks
}

internal fun parseMoneyKopecks(input: String): Long? {
    val normalized = input.trim().replace(',', '.')
    if (!Regex("[0-9]{1,9}(\\.[0-9]{1,2})?").matches(normalized)) return null
    return runCatching { BigDecimal(normalized).movePointRight(2)
        .setScale(0, RoundingMode.UNNECESSARY).longValueExact() }
        .getOrNull()?.takeIf { it in 0..10_000_000_000L }
}

internal data class IncomeProjection(
    val actual: ActualMonthSummary,
    val futureBaseKopecks: Long,
    val futureShifts: Int,
    val activeRemainingKopecks: Long,
    val missedShifts: Int,
    val dueShifts: Int,
    val futureSalaryKopecks: Long = 0L
) {
    val forecastKopecks: Long get() = actual.earnedKopecks + futureBaseKopecks + activeRemainingKopecks + futureSalaryKopecks
    val remainingToReceiveKopecks: Long get() = actual.outstandingKopecks
}

/** Forecast includes actual ledger exactly once. Completed and active plans
 * are excluded from future plans, active remainder is estimated separately.
 * All reporting stays attributed to the accounting date of a shift.
 */
internal fun projectIncome(shifts: List<WorkShift>, sessions: List<WorkSession>,
    payments: List<WagePayment>, workplace: Workplace, month: YearMonth,
    nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): IncomeProjection {
    val ownSessions = sessions.filter { it.workplaceId == workplace.id }
    val ownPayments = payments.filter { it.workplaceId == workplace.id }
    val plans = shifts.filter { it.workplaceId == workplace.id && it.type == DayType.WORK &&
        YearMonth.from(it.date) == month }
    val ledger = actualMonthSummary(ownSessions, ownPayments, month, nowMs, workplace, zone)
    val byDate = ownSessions.groupBy { it.date }
    val future = plans.filter { byDate[it.date].isNullOrEmpty() &&
        it.startsAt.atZone(zone).toInstant().toEpochMilli() > nowMs }
    val missed = plans.count { byDate[it.date].isNullOrEmpty() &&
        it.endsAt.atZone(zone).toInstant().toEpochMilli() <= nowMs }
    val due = plans.count { byDate[it.date].isNullOrEmpty() &&
        it.startsAt.atZone(zone).toInstant().toEpochMilli() <= nowMs &&
        it.endsAt.atZone(zone).toInstant().toEpochMilli() > nowMs }
    val activeRemainder = ownSessions.filter { it.isRunning && YearMonth.from(it.date) == month }
        .sumOf { session ->
            val plan = plans.firstOrNull { it.date == session.date }
            if (plan == null) session.fixedPayKopecks else {
                val end = plan.endsAt.atZone(zone).toInstant().toEpochMilli()
                val remaining = ((end - nowMs).coerceAtLeast(0L)) / 60_000L
                remaining * session.effectiveHourlyKopecks / 60L + session.fixedPayKopecks
            }
        }
    return IncomeProjection(ledger, future.sumOf { it.projectedWithTariff(workplace) }, future.size,
        activeRemainder, missed, due, (salaryForMonth(workplace, month) - ledger.salaryKopecks).coerceAtLeast(0L))
}

/** A date range for planning upcoming payments; not an allocation of past cash. */
internal fun plannedPayDate(month: YearMonth, day: Int): LocalDate {
    require(day in 1..31)
    return month.atDay(day.coerceAtMost(month.lengthOfMonth()))
}

/** Arbitrary date-range report. Payments use cash dates; period allocations
 * remain monthly and are deliberately not mixed into this report's earnings.
 */
internal data class RangeIncome(
    val workedMinutes: Long,
    val shiftKopecks: Long,
    val salaryKopecks: Long,
    val cashReceivedKopecks: Long,
    val cashOperations: Int
) {
    val estimatedEarnedKopecks: Long get() = shiftKopecks + salaryKopecks
}

internal fun incomeForRange(sessions: List<WorkSession>, payments: List<WagePayment>, job: Workplace,
    from: LocalDate, through: LocalDate, nowMs: Long,
    zone: ZoneId = ZoneId.systemDefault()): RangeIncome {
    require(!through.isBefore(from) && java.time.temporal.ChronoUnit.DAYS.between(from,through) <= 366L)
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    val records = sessions.filter { it.workplaceId == job.id && it.date in from..through }
    val total = records.groupBy { YearMonth.from(it.date) }.values.sumOf { group ->
        actualMonthSummary(group, emptyList(), YearMonth.from(group.first().date), nowMs, job,
            zone, includeSalary = false).earnedKopecks
    }
    val cash = payments.filter { it.workplaceId == job.id && it.date in from..through &&
        (it.type == PaymentType.ADVANCE || it.type == PaymentType.SALARY) }
    return RangeIncome(records.sumOf { it.workedMinutes(nowMs) }, total,
        salaryForPeriod(job, from, minOf(through,today.minusDays(1))),
        cash.sumOf { it.amountKopecks }, cash.size)
}
