package ru.smennik.app.domain

import org.junit.Assert.*
import org.junit.Test
import ru.smennik.app.data.ShiftBackup
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import org.json.JSONObject
import java.security.MessageDigest

class FinanceHistoryTest {
    private val date = LocalDate.of(2026, 11, 29)
    private val month = YearMonth.from(date)
    private val zone = ZoneId.of("Europe/Moscow")
    private fun at(day: LocalDate, hour: Int) = day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    private val start = at(date, 22)
    private val finish = at(date.plusDays(1), 6)
    private val job = Workplace(1L, "Test", nightBonusPercent = 20)
    private val frozen = WorkSession(1L, date, start, finish, hourlyKopecks = 10000L,
        payRules = SessionPayRules(20, 0, 480))

    @Test fun changingEmployerRulesDoesNotChangeStoredShift() {
        val before = actualMonthSummary(listOf(frozen), emptyList(), month, finish, job, zone)
        val after = actualMonthSummary(listOf(frozen), emptyList(), month, finish,
            job.copy(nightBonusPercent = 100, overtimeBonusPercent = 100, overtimeAfterMinutes = 60), zone)
        assertEquals(16000L, before.nightBonusKopecks)
        assertEquals(before, after)
    }
    @Test fun legacySessionUsesCurrentRulesUntilMigrated() {
        val legacy = frozen.copy(payRules = null)
        assertEquals(16000L, actualMonthSummary(listOf(legacy), emptyList(), month, finish, job, zone).nightBonusKopecks)
    }
    @Test fun paymentInDecemberBelongsToNovember() {
        val payment = WagePayment(1L, date.plusDays(5), 50000L, PaymentType.SALARY, accountingMonth = month)
        val november = actualMonthSummary(listOf(frozen), listOf(payment), month, finish, job, zone)
        val december = actualMonthSummary(emptyList(), listOf(payment), month.plusMonths(1), finish, job, zone)
        assertEquals(50000L, november.paidKopecks)
        assertEquals(0L, december.paidKopecks)
        assertEquals(46000L, november.outstandingKopecks)
    }
    @Test fun snapshotAndPeriodSurviveBackup() {
        val payment = WagePayment(1L, date.plusDays(5), 50000L, PaymentType.SALARY, accountingMonth = month)
        val decoded = ShiftBackup.decodeSnapshot(ShiftBackup.encode(emptyList(), listOf(frozen), listOf(payment), listOf(job)))
        assertEquals(frozen.payRules, decoded.sessions.single().payRules)
        assertEquals(month, decoded.payments.single().accountingMonth)
    }
    @Test fun versionNineBackupStillImportsWithLegacyFallback() {
        val payment = WagePayment(1L, date.plusDays(5), 50000L, PaymentType.SALARY)
        val encoded = ShiftBackup.encode(emptyList(), listOf(frozen), listOf(payment), listOf(job))
        val envelope = JSONObject(encoded.toString(Charsets.UTF_8))
        val payload = JSONObject(envelope.getString("payload")).put("version", 9)
        payload.getJSONArray("sessions").getJSONObject(0).remove("payRules")
        payload.getJSONArray("payments").getJSONObject(0).remove("accountingMonth")
        val raw = payload.toString()
        val hash = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        envelope.put("payload", raw).put("sha256", hash)
        val decoded = ShiftBackup.decodeSnapshot(envelope.toString().toByteArray(Charsets.UTF_8))
        assertNull(decoded.sessions.single().payRules)
        assertEquals(month.plusMonths(1), decoded.payments.single().period)
    }
}
