package ru.smennik.app.domain

import org.junit.Assert.*
import org.junit.Test
import ru.smennik.app.data.ShiftBackup
import ru.smennik.app.data.MonthlyCsv
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class BetaRegressionTest {
    private val date = LocalDate.of(2026,11,30)
    private val month = YearMonth.from(date)
    private val zone = ZoneId.of("Europe/Moscow")
    private fun at(day: LocalDate, hour: Int) = day.atTime(hour,0).atZone(zone).toInstant().toEpochMilli()
    private val start = at(date,20)
    private val end = at(date.plusDays(1),4)
    private val job = Workplace(1,"First")
    @Test fun openNightPauseUsesExactInterval() {
        val active = WorkSession(1,date,start,pauseStartedMs=at(date,23))
        assertEquals(60L,estimatedNightMinutes(active,end,zone))
        assertEquals(180L,active.workedMinutes(end))
    }
    @Test fun openDaytimePauseDoesNotSubtractNightHours() {
        val active = WorkSession(1,date,start,pauseStartedMs=at(date.plusDays(1),6))
        assertEquals(480L,estimatedNightMinutes(active,at(date.plusDays(1),8),zone))
    }
    @Test fun zeroDurationAndEntirelyPausedRecordsCanBeReadAndBackedUp() {
        val rules = SessionPayRules(0,0,480,false,650000)
        val zero = WorkSession(1,date,start,start,payRules=rules)
        val paused = WorkSession(2,date,start,end,totalPausedMs=end-start,
            breaks=listOf(WorkBreak(start,end)),payRules=rules)
        assertEquals(0L,zero.earnedKopecks(end))
        assertEquals(0L,paused.earnedKopecks(end))
        val restored=ShiftBackup.decodeSnapshot(ShiftBackup.encode(emptyList(),listOf(zero,paused),emptyList()))
        assertEquals(2,restored.sessions.size)
        assertTrue(restored.sessions.all { it.workedMillis(end)==0L })
    }
    @Test fun financialSummaryNeverIncludesForeignRecords() {
        val other=WorkSession(1,date,start,end,workplaceId=2)
        val payment=WagePayment(1,date,100000,PaymentType.SALARY,workplaceId=2)
        val summary=actualMonthSummary(listOf(other),listOf(payment),month,end,job,zone)
        assertEquals(0L,summary.earnedKopecks)
        assertEquals(0L,summary.paidKopecks)
    }
    @Test fun filteredPlanNeverIncludesForeignShift() {
        val other=WorkShift(date,DayType.WORK,480,960,workplaceId=2)
        val summary=tariffMonthSummary(listOf(other),month,listOf(job))
        assertEquals(0,summary.shifts)
        assertEquals(0L,summary.projectedKopecks)
    }
    @Test fun calendarMarksOvernightOnlyAfterEnd() {
        val plan = WorkShift(date,DayType.WORK,1200,480)
        val morning = date.plusDays(1)
        assertEquals(ScheduleDayStatus.PLANNED,scheduleDays(listOf(date),listOf(plan),emptyList(),null,morning,morning.atTime(7,59)).single().status)
        assertEquals(ScheduleDayStatus.MISSED,scheduleDays(listOf(date),listOf(plan),emptyList(),null,morning,morning.atTime(8,0)).single().status)
    }
    @Test fun csvRetainsNegativeCentsAndFiltersOtherJobs() {
        val paid=WagePayment(1,date,50,PaymentType.SALARY)
        val other=WagePayment(2,date,99999,PaymentType.SALARY,workplaceId=2)
        val csv=MonthlyCsv.generate(job,month,emptyList(),listOf(paid,other),end,zone)
        assertTrue(csv.contains("\"Остаток\";\"-0,50\""))
        assertFalse(csv.contains("999,99"))
    }
}
