package ru.smennik.app.domain

import org.junit.Assert.*
import org.junit.Test
import ru.smennik.app.data.ShiftBackup
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class SalaryEngineTest {
    private val month = YearMonth.of(2026,12)
    private val start = month.atDay(1)
    private val zone = ZoneId.of("Europe/Moscow")
    private val salary = TariffVersion(start,false,0,0,5,6200000,20,true)
    private val job = Workplace(1L,"Test",tariffs=listOf(salary))
    private fun at(day: LocalDate, hour: Int = 0) = day.atTime(hour,0).atZone(zone).toInstant().toEpochMilli()

    @Test fun fullMonthAndPartialCalendarDays() {
        assertEquals(6200000L,salaryForMonth(job,month))
        assertEquals(2000000L,accruedSalary(job,month,start.plusDays(10)))
        assertEquals(0L,accruedSalary(job,month,start))
    }
    @Test fun changeMidMonthAndLeapMonthRounding() {
        val changed = job.copy(tariffs=listOf(salary,salary.copy(effectiveDate=start.plusDays(15),salaryKopecks=3100000)))
        assertEquals(4600000L,salaryForMonth(changed,month))
        val feb = YearMonth.of(2028,2)
        val leap = job.copy(tariffs=listOf(salary.copy(effectiveDate=feb.atDay(1),salaryKopecks=1234567)))
        assertEquals(1234567L,salaryForMonth(leap,feb))
    }
    @Test fun salaryDoesNotDuplicatePerSession() {
        val day=start.plusDays(1)
        val sessions = listOf(WorkSession(1,day,at(day,8),at(day,16),hourlyKopecks=10000,
            payRules=SessionPayRules(0,0,480,true,10000)))
        val now = at(start.plusDays(10))
        val summary = actualMonthSummary(sessions,emptyList(),month,now,job,zone)
        assertEquals(2000000L,summary.salaryKopecks)
        assertEquals(2090000L,summary.earnedKopecks)
        assertEquals(90000L,actualMonthSummary(sessions,emptyList(),month,now,job,zone,false).earnedKopecks)
        val forecast=projectIncome(emptyList(),sessions,emptyList(),job,month,now,zone)
        assertEquals(6290000L,forecast.forecastKopecks)
        assertEquals(6200000L,tariffMonthSummary(emptyList(),month,listOf(job)).projectedKopecks)
    }
    @Test fun paymentScheduleAndBackup() {
        assertEquals(listOf(PlannedPayment("Аванс",month.atDay(20)),PlannedPayment("Зарплата",month.plusMonths(1).atDay(5))),plannedPayments(job,month))
        val restored=ShiftBackup.decodeSnapshot(ShiftBackup.encode(emptyList(),emptyList(),emptyList(),listOf(job)))
        assertEquals(job.tariffs,restored.workplaces.single().tariffs)
    }
    @Test fun dateRangeKeepsCashSeparate() {
        val cash=WagePayment(1,start.plusDays(4),100000,PaymentType.SALARY,accountingMonth=month.minusMonths(1))
        val result=incomeForRange(emptyList(),listOf(cash),job,start,start.plusDays(4),at(start.plusDays(10)),zone)
        assertEquals(1000000L,result.salaryKopecks)
        assertEquals(100000L,result.cashReceivedKopecks)
        assertEquals(1000000L,result.estimatedEarnedKopecks)
    }
}
