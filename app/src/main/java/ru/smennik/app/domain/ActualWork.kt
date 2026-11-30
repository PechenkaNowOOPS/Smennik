package ru.smennik.app.domain

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.min
import kotlin.math.max
import java.time.LocalDate
import java.time.YearMonth

/** Timed break. Paid breaks do not reduce working minutes. */
data class WorkBreak(val startMs: Long, val endMs: Long, val paid: Boolean = false) {
    init { require(startMs > 0 && endMs > startMs) }
    val minutes: Long get() = (endMs-startMs)/60_000L
}

/** Validates a complete set of timed breaks before persisting a transaction. */
fun validateBreaks(startMs: Long, endMs: Long, breaks: List<WorkBreak>, allowNoWork: Boolean = false) {
    require(endMs >= startMs)
    require(allowNoWork || breaks.size <= 64) { "Слишком много перерывов (максимум 64)." }
    var previousEnd = startMs
    for (item in breaks.sortedBy { it.startMs }) {
        require(item.startMs >= startMs && item.endMs <= endMs) {
            "Перерывы должны находиться внутри смены."
        }
        require(item.startMs >= previousEnd) { "Перерывы не должны пересекаться." }
        previousEnd = item.endMs
    }
    val unpaid = breaks.filterNot { it.paid }.sumOf { it.endMs-it.startMs }
    require(if (allowNoWork) unpaid <= endMs-startMs else unpaid < endMs-startMs) { "Неоплачиваемые перерывы не могут занимать всю смену." }
}

/** Rules captured when a session is created; old in-memory records may use the legacy fallback. */
data class SessionPayRules(
    val nightBonusPercent: Int,
    val overtimeBonusPercent: Int,
    val overtimeAfterMinutes: Int,
    val hourlyEnabled: Boolean = true,
    val fixedKopecks: Long = 0L
) {
    init {
        require(nightBonusPercent in 0..200 && overtimeBonusPercent in 0..200)
        require(overtimeAfterMinutes in 60..1440)
        require(fixedKopecks in 0..10_000_000_000L)
    }
}
fun Workplace.sessionPayRules() = SessionPayRules(nightBonusPercent, overtimeBonusPercent, overtimeAfterMinutes)

enum class AutomaticStartReview { UNKNOWN, PENDING, CONFIRMED }

/** Actual work is stored independently from the planned shifts, including across midnight. */
data class WorkSession(
    val id: Long,
    val date: LocalDate,
    val startedMs: Long,
    val endedMs: Long? = null,
    val pauseStartedMs: Long? = null,
    val totalPausedMs: Long = 0,
    val hourlyKopecks: Long = 35_000L,
    val workplaceId: Long = 1,
    val breaks: List<WorkBreak> = emptyList(),
    val payRules: SessionPayRules? = null,
    val automaticStartReview: AutomaticStartReview = AutomaticStartReview.UNKNOWN
) {
    init {
        require(id >= 0 && workplaceId > 0)
        require(startedMs > 0)
        require(endedMs == null || endedMs >= startedMs)
        require(endedMs != null || automaticStartReview != AutomaticStartReview.CONFIRMED) {
            "Подтвердить можно только завершённую смену."
        }
        require(pauseStartedMs == null || (endedMs == null && pauseStartedMs >= startedMs))
        require(totalPausedMs >= 0)
        require(hourlyKopecks in 0..10_000_000L)
        if (endedMs != null) validateBreaks(startedMs, endedMs, breaks, allowNoWork = true)
    }

    val isRunning: Boolean get() = endedMs == null
    val isPaused: Boolean get() = pauseStartedMs != null

    fun workedMillis(atMs: Long): Long {
        val end = endedMs ?: maxOf(atMs, startedMs)
        val elapsed = (end - startedMs).coerceAtLeast(0)
        val openPause = pauseStartedMs?.let { (end - it).coerceAtLeast(0) } ?: 0
        return (elapsed - totalPausedMs - openPause).coerceAtLeast(0)
    }
    fun workedMinutes(atMs: Long): Long = workedMillis(atMs) / 60_000L

    val effectiveHourlyKopecks: Long get() = if (payRules?.hourlyEnabled == false) 0L else hourlyKopecks
    val fixedPayKopecks: Long get() = payRules?.fixedKopecks ?: 0L
    fun earnedKopecks(atMs: Long): Long = workedMinutes(atMs) * effectiveHourlyKopecks / 60 +
        if (isRunning || workedMillis(atMs) == 0L) 0L else fixedPayKopecks
}

enum class PaymentType { ADVANCE, SALARY, BONUS, DEDUCTION }
data class WagePayment(
    val id: Long,
    val date: LocalDate,
    val amountKopecks: Long,
    val type: PaymentType,
    val workplaceId: Long = 1,
    val accountingMonth: YearMonth? = null
) {
    init { require(id >= 0 && workplaceId > 0 && amountKopecks in 1..100_000_000_00L) }
    val period: YearMonth get() = accountingMonth ?: YearMonth.from(date)
}

/**
 * Night hours are 22:00–06:00 device-local time. Pauses from v0.2 are stored as a
 * total without individual timestamps: night minutes are therefore prorated
 * against total worked minutes. Display the bonus as an estimate, not payroll.
 */
/**
 * Exact night overlap for intervalized unpaid breaks. Older sessions without
 * interval details keep their old proportional estimation as a fallback.
 * Night interval is 22:00–06:00 in the device-local zone.
 */
fun estimatedNightMinutes(session: WorkSession, nowMs: Long, zone: ZoneId): Long {
    val end = session.endedMs ?: maxOf(nowMs, session.startedMs)
    if (end <= session.startedMs) return 0L
    fun nightOverlap(startMs: Long, finishMs: Long): Long {
        if (finishMs <= startMs) return 0L
        val firstDate = Instant.ofEpochMilli(startMs).atZone(zone).toLocalDate().minusDays(1)
        val lastDate = Instant.ofEpochMilli(finishMs).atZone(zone).toLocalDate()
        var day = firstDate
        var total = 0L
        while (!day.isAfter(lastDate)) {
            val nightStart = day.atTime(22, 0).atZone(zone).toInstant().toEpochMilli()
            val nightEnd = day.plusDays(1).atTime(6, 0).atZone(zone).toInstant().toEpochMilli()
            total += (min(finishMs, nightEnd)-max(startMs, nightStart)).coerceAtLeast(0)
            day = day.plusDays(1)
        }
        return total
    }
    val elapsed = end-session.startedMs
    val rawNight = nightOverlap(session.startedMs,end)
    val knownUnpaid = session.breaks.filterNot { it.paid }
    val knownUnpaidMs = knownUnpaid.sumOf { it.endMs-it.startMs }
    val openPauseMs = session.pauseStartedMs?.let { (end-it).coerceAtLeast(0) } ?: 0L
    val exactNightPause = knownUnpaid.sumOf { nightOverlap(it.startMs,it.endMs) } +
        (session.pauseStartedMs?.let { nightOverlap(it,end) } ?: 0L)
    val unitemizedPause = (session.totalPausedMs-knownUnpaidMs).coerceAtLeast(0)
    val freeNight = (rawNight-exactNightPause).coerceAtLeast(0)
    val freeElapsed = (elapsed-knownUnpaidMs-openPauseMs).coerceAtLeast(1)
    val remainingNight = (freeNight-
        freeNight*unitemizedPause.coerceAtMost(freeElapsed)/freeElapsed).coerceAtLeast(0)
    return min(session.workedMinutes(nowMs),remainingNight/60_000L)
}

data class ActualMonthSummary(
    val completedSessions: Int,
    val minutes: Long,
    val earnedKopecks: Long,
    val paidKopecks: Long,
    val activeSessions: Int,
    val baseKopecks: Long = earnedKopecks,
    val nightBonusKopecks: Long = 0,
    val overtimeBonusKopecks: Long = 0,
    val manualBonusesKopecks: Long = 0,
    val deductionsKopecks: Long = 0,
    val nightMinutes: Long = 0,
    val overtimeMinutes: Long = 0,
    val salaryKopecks: Long = 0L
) {
    val outstandingKopecks: Long get() = earnedKopecks - paidKopecks
}

/** Earnings and payments are attributed to their shift/payment date, not split at midnight. */
fun actualMonthSummary(
    sessions: List<WorkSession>,
    payments: List<WagePayment>,
    month: YearMonth,
    nowMs: Long,
    workplace: Workplace? = null,
    zone: ZoneId = ZoneId.systemDefault(),
    includeSalary: Boolean = true
): ActualMonthSummary {
    val selected = sessions.filter { YearMonth.from(it.date) == month && (workplace == null || it.workplaceId == workplace.id) }
    val received = payments.filter { it.period == month && (workplace == null || it.workplaceId == workplace.id) }
    val salary = if (includeSalary && workplace != null) accruedSalary(workplace,month,
        Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()) else 0L
    val base = selected.sumOf { it.earnedKopecks(nowMs) } + salary
    fun rules(s: WorkSession): SessionPayRules? = s.payRules ?: workplace?.sessionPayRules()
    val nightMins = selected.sumOf { s ->
        if ((rules(s)?.nightBonusPercent ?: 0) > 0) estimatedNightMinutes(s, nowMs, zone) else 0L
    }
    val nightExtra = selected.sumOf { s ->
        val rule = rules(s)
        if (rule == null) 0L else estimatedNightMinutes(s, nowMs, zone) * s.effectiveHourlyKopecks *
            rule.nightBonusPercent / 6000L
    }
    val overtimeMins = selected.sumOf { s ->
        val rule = rules(s)
        if (rule == null || rule.overtimeBonusPercent == 0) 0L
        else (s.workedMinutes(nowMs) - rule.overtimeAfterMinutes).coerceAtLeast(0L)
    }
    val overtimeExtra = selected.sumOf { s ->
        val rule = rules(s)
        if (rule == null) 0L else
            (s.workedMinutes(nowMs) - rule.overtimeAfterMinutes).coerceAtLeast(0L) *
                s.effectiveHourlyKopecks * rule.overtimeBonusPercent / 6000L
    }
    val bonuses = received.filter { it.type == PaymentType.BONUS }.sumOf { it.amountKopecks }
    val deductions = received.filter { it.type == PaymentType.DEDUCTION }.sumOf { it.amountKopecks }
    val paid = received.filter { it.type == PaymentType.ADVANCE || it.type == PaymentType.SALARY }
        .sumOf { it.amountKopecks }
    return ActualMonthSummary(
        completedSessions = selected.count { !it.isRunning },
        minutes = selected.sumOf { it.workedMinutes(nowMs) },
        earnedKopecks = base + nightExtra + overtimeExtra + bonuses - deductions,
        paidKopecks = paid,
        activeSessions = selected.count { it.isRunning },
        baseKopecks = base, nightBonusKopecks = nightExtra,
        overtimeBonusKopecks = overtimeExtra, manualBonusesKopecks = bonuses,
        deductionsKopecks = deductions, nightMinutes = nightMins,
        overtimeMinutes = overtimeMins, salaryKopecks = salary
    )
}
