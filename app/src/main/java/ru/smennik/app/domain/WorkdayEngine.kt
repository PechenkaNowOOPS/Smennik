package ru.smennik.app.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal enum class WorkdayPhase {
    WAITING, DUE, RUNNING, PAUSED, OVERTIME, COMPLETED, MISSED, REST, UNPLANNED
}

internal fun classifyWorkday(
    running: Boolean, paused: Boolean, completed: Boolean,
    startMs: Long?, endMs: Long?, nowMs: Long, rest: Boolean
): WorkdayPhase = when {
    running && paused -> WorkdayPhase.PAUSED
    running && endMs != null && nowMs >= endMs -> WorkdayPhase.OVERTIME
    running -> WorkdayPhase.RUNNING
    completed -> WorkdayPhase.COMPLETED
    startMs != null && nowMs < startMs -> WorkdayPhase.WAITING
    endMs != null && nowMs >= endMs -> WorkdayPhase.MISSED
    startMs != null -> WorkdayPhase.DUE
    rest -> WorkdayPhase.REST
    else -> WorkdayPhase.UNPLANNED
}

internal data class WorkdaySnapshot(
    val phase: WorkdayPhase,
    val planned: WorkShift?,
    val running: WorkSession?,
    val completed: WorkSession?,
    val next: WorkShift?,
    val secondsUntilStart: Long?
)

internal fun workdaySnapshot(
    shifts: List<WorkShift>, sessions: List<WorkSession>, nowMs: Long, zone: ZoneId
): WorkdaySnapshot {
    val now = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDateTime()
    val today = now.toLocalDate()
    val running = sessions.firstOrNull { it.isRunning }
    val todayEntry = shifts.firstOrNull { it.date == today }
    val currentPlan = activeShiftAt(shifts, now) ?: todayEntry?.takeIf { it.type == DayType.WORK }
    val planned = if (running != null) plannedShiftForSession(shifts, running) else currentPlan
    // Include a night shift completed this morning, even if its accounting date was yesterday.
    val completed = sessions.filter { session ->
        !session.isRunning && (session.date == today ||
            session.endedMs?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() == today } == true)
    }.maxByOrNull { it.endedMs ?: Long.MIN_VALUE }
    val relevantCompletion = completed?.takeIf { planned == null || it.date == planned.date }
    val start = planned?.startsAt?.atZone(zone)?.toInstant()?.toEpochMilli()
    val end = planned?.endsAt?.atZone(zone)?.toInstant()?.toEpochMilli()
    val recorded = sessions.map { it.workplaceId to it.date }.toSet()
    val next = shifts.asSequence().filter { it.type == DayType.WORK &&
        (it.workplaceId to it.date) !in recorded &&
        it.startsAt.atZone(zone).toInstant().toEpochMilli() > nowMs }
        .minByOrNull { it.startsAt }
    val phase = classifyWorkday(running != null, running?.isPaused == true,
        relevantCompletion != null, start, end, nowMs,
        todayEntry != null && todayEntry.type != DayType.WORK)
    return WorkdaySnapshot(phase, planned, running, relevantCompletion, next,
        start?.takeIf { it > nowMs }?.let { (it - nowMs + 999L) / 1000L })
}
