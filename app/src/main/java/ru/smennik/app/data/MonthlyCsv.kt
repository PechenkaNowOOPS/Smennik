package ru.smennik.app.data

import ru.smennik.app.domain.*
import java.time.Instant
import java.time.ZoneId
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** A self-contained, UTF-8 semicolon-separated report, suitable for Excel and LibreOffice. */
object MonthlyCsv {
    private fun cell(value: String): String {
        val sanitized = if (value.startsWith("=") || value.startsWith("+") ||
            value.startsWith("-") || value.startsWith("@")) "'$value" else value
        return "\"" + sanitized.replace("\"", "\"\"") + "\""
    }
    private fun row(vararg values: String): String = values.joinToString(";") { value ->
        if (Regex("-?[0-9]+,[0-9]{2}").matches(value)) "\"$value\"" else cell(value)
    } + "\r\n"
    private val dateTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun generate(
        workplace: Workplace, month: YearMonth,
        sessions: List<WorkSession>, payments: List<WagePayment>, nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): String {
        val actual = actualMonthSummary(sessions, payments, month, nowMs, workplace, zone)
        val result = StringBuilder()
        result.append(row("СМЕННИК — ОТЧЁТ", workplace.name, month.toString()))
        result.append(row("Показатель","Сумма, ₽"))
        fun money(value: Long) = java.math.BigDecimal.valueOf(value,2).toPlainString().replace('.',',')
        result.append(row("Основное начисление",money(actual.baseKopecks)))
        result.append(row("В том числе оклад (оценка)",money(actual.salaryKopecks)))
        result.append(row("Ночная надбавка",money(actual.nightBonusKopecks)))
        result.append(row("Переработка",money(actual.overtimeBonusKopecks)))
        result.append(row("Премии",money(actual.manualBonusesKopecks)))
        result.append(row("Удержания",money(actual.deductionsKopecks)))
        result.append(row("Всего начислено",money(actual.earnedKopecks)))
        result.append(row("Выплачено",money(actual.paidKopecks)))
        result.append(row("Остаток",money(actual.outstandingKopecks)))
        result.append(row(""))
        result.append(row("СМЕНЫ"))
        result.append(row("Дата","Начало","Окончание","Перерыв (мин)","Отработано (мин)","Ставка, ₽/ч","Фиксированная часть, ₽","Основное начисление, ₽"))
        sessions.asSequence().filter { it.workplaceId == workplace.id && YearMonth.from(it.date) == month }
            .sortedBy { it.startedMs }.forEach { s ->
                val finish = s.endedMs?.let { Instant.ofEpochMilli(it).atZone(zone).format(dateTime) }
                    ?: "В процессе"
                result.append(row(
                    s.date.toString(),
                    Instant.ofEpochMilli(s.startedMs).atZone(zone).format(dateTime),
                    finish,
                    (s.totalPausedMs / 60_000).toString(),
                    s.workedMinutes(nowMs).toString(),
                    money(s.effectiveHourlyKopecks),
                    money(s.fixedPayKopecks),
                    money(s.earnedKopecks(nowMs))
                ))
            }
        result.append(row(""))
        result.append(row("ИНТЕРВАЛЫ ПЕРЕРЫВОВ"))
        result.append(row("Дата смены","Начало перерыва","Конец перерыва","Оплачиваемый"))
        sessions.asSequence().filter { it.workplaceId == workplace.id && YearMonth.from(it.date) == month }
            .sortedBy { it.startedMs }.forEach { s ->
                s.breaks.forEach { pause ->
                    result.append(row(s.date.toString(),
                        Instant.ofEpochMilli(pause.startMs).atZone(zone).format(dateTime),
                        Instant.ofEpochMilli(pause.endMs).atZone(zone).format(dateTime),
                        if(pause.paid) "Да" else "Нет"))
                }
            }
        result.append(row(""))
        result.append(row("ОПЕРАЦИИ"))
        result.append(row("Дата операции","Расчётный месяц","Тип","Сумма, ₽"))
        payments.asSequence().filter { it.workplaceId == workplace.id && it.period == month }
            .sortedBy { it.date }.forEach { p ->
                result.append(row(p.date.toString(),p.period.toString(),p.type.name,money(p.amountKopecks)))
            }
        return result.toString()
    }
}
