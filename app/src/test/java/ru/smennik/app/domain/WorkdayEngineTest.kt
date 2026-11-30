package ru.smennik.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class WorkdayEngineTest {
    private fun phase(now: Long, running: Boolean = false, paused: Boolean = false,
        completed: Boolean = false, start: Long? = 100L, end: Long? = 200L, rest: Boolean = false) =
        classifyWorkday(running, paused, completed, start, end, now, rest)

    private val zone = ZoneId.of("Europe/Moscow")
    private val day = LocalDate.of(2026, 11, 29)
    private fun at(date: LocalDate, hour: Int): Long = date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    @Test fun snapshotCountdownAndCompletion() {
        val plan = WorkShift(day, DayType.WORK, 8 * 60, 16 * 60)
        val before = workdaySnapshot(listOf(plan), emptyList(), at(day, 7), zone)
        assertEquals(WorkdayPhase.WAITING, before.phase)
        assertEquals(3600L, before.secondsUntilStart)
        val finished = WorkSession(1, day, at(day, 8), at(day, 15))
        val after = workdaySnapshot(listOf(plan), listOf(finished), at(day, 17), zone)
        assertEquals(WorkdayPhase.COMPLETED, after.phase)
        assertEquals(null, after.next)
    }
    @Test fun overnightSessionAndMorningCompletion() {
        val plan = WorkShift(day, DayType.WORK, 20 * 60, 8 * 60)
        val morning = day.plusDays(1)
        val active = WorkSession(1, day, at(day, 20))
        val running = workdaySnapshot(listOf(plan), listOf(active), at(morning, 7), zone)
        assertEquals(WorkdayPhase.RUNNING, running.phase)
        val finished = WorkSession(1, day, at(day, 20), at(morning, 8))
        assertEquals(WorkdayPhase.COMPLETED,
            workdaySnapshot(listOf(plan), listOf(finished), at(morning, 9), zone).phase)
    }
    @Test fun plannedBoundaries() {
        assertEquals(WorkdayPhase.WAITING, phase(99))
        assertEquals(WorkdayPhase.DUE, phase(100))
        assertEquals(WorkdayPhase.DUE, phase(199))
        assertEquals(WorkdayPhase.MISSED, phase(200))
    }
    @Test fun runningAndPauseTakePriority() {
        assertEquals(WorkdayPhase.RUNNING, phase(150, running = true))
        assertEquals(WorkdayPhase.OVERTIME, phase(200, running = true))
        assertEquals(WorkdayPhase.PAUSED, phase(250, running = true, paused = true))
    }
    @Test fun completedNeverBecomesMissed() {
        assertEquals(WorkdayPhase.COMPLETED, phase(300, completed = true))
    }
    @Test fun noPlanDoesNotInventOvertime() {
        assertEquals(WorkdayPhase.RUNNING, phase(300, running = true, start = null, end = null))
        assertEquals(WorkdayPhase.REST, phase(300, start = null, end = null, rest = true))
        assertEquals(WorkdayPhase.UNPLANNED, phase(300, start = null, end = null))
    }
}
