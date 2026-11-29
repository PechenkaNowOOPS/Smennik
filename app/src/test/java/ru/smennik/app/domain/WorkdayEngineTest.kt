package ru.smennik.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class WorkdayEngineTest {
    private fun phase(now: Long, running: Boolean = false, paused: Boolean = false,
        completed: Boolean = false, start: Long? = 100L, end: Long? = 200L, rest: Boolean = false) =
        classifyWorkday(running, paused, completed, start, end, now, rest)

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
