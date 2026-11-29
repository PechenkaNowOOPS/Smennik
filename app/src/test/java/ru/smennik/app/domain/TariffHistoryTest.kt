package ru.smennik.app.domain

import org.junit.Assert.*
import org.junit.Test
import ru.smennik.app.data.ShiftBackup
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class TariffHistoryTest {
    private val date = LocalDate.of(2026,11,29)
    private val zone = ZoneId.of("Europe/Moscow")
    private val start = date.atTime(8,0).atZone(zone).toInstant().toEpochMilli()
    private val end = start + 8*60*60*1000L
    private val fixed = TariffVersion(date, false, 0, 650000, 15)
    private val next = TariffVersion(date.plusDays(2), true, 34300, 100000, 31)
    private val job = Workplace(1L,"Test",tariffs=listOf(fixed,next))
    private val session = WorkSession(1L,date,start,end,hourlyKopecks=0L,
        payRules=SessionPayRules(20,50,480,false,650000))
    @Test fun resolvesEffectiveDate() {
        assertNull(job.tariffOn(date.minusDays(1)))
        assertEquals(fixed,job.tariffOn(date.plusDays(1)))
        assertEquals(next,job.tariffOn(date.plusDays(2)))
    }
    @Test fun fixedPayOnlyAfterFinish() {
        assertEquals(650000L,session.earnedKopecks(end))
        assertEquals(0L,session.copy(endedMs=null).earnedKopecks(end))
        assertEquals(0L,session.copy(hourlyKopecks=34300).effectiveHourlyKopecks)
    }
    @Test fun combinedBasePayAndForecast() {
        val plan = WorkShift(date.plusDays(2),DayType.WORK,480,960)
        assertEquals(374400L,plan.projectedWithTariff(job))
        val combined = session.copy(hourlyKopecks=34300,payRules=SessionPayRules(0,0,480,true,100000))
        assertEquals(374400L,combined.earnedKopecks(end))
        val active = session.copy(endedMs=null)
        val projection = projectIncome(listOf(WorkShift(date,DayType.WORK,480,960)),listOf(active),emptyList(),job,YearMonth.from(date),start,zone)
        assertEquals(650000L,projection.forecastKopecks)
    }
    @Test fun backupPreservesTariffsAndSnapshot() {
        val decoded = ShiftBackup.decodeSnapshot(ShiftBackup.encode(emptyList(),listOf(session),emptyList(),listOf(job)))
        assertEquals(job.tariffs,decoded.workplaces.single().tariffs)
        assertEquals(session.payRules,decoded.sessions.single().payRules)
    }
    @Test fun existingSessionDoesNotUseNewTariff() {
        val legacy = session.copy(hourlyKopecks=34300,payRules=SessionPayRules(0,0,480))
        assertEquals(274400L,actualMonthSummary(listOf(legacy),emptyList(),YearMonth.from(date),end,job,zone).baseKopecks)
    }
}
