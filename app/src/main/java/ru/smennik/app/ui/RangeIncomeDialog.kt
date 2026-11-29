package ru.smennik.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.smennik.app.domain.*
import java.time.LocalDate
import java.time.YearMonth

@Composable
internal fun RangeIncomeDialog(job: Workplace, sessions: List<WorkSession>, payments: List<WagePayment>,
    month: YearMonth, onDismiss: () -> Unit) {
    var from by remember { mutableStateOf(month.atDay(1).toString()) }
    var through by remember { mutableStateOf(month.atEndOfMonth().toString()) }
    val result = runCatching { incomeForRange(sessions, payments, job,
        LocalDate.parse(from), LocalDate.parse(through), System.currentTimeMillis()) }.getOrNull()
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Отчёт за период") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(from, { from = it.take(10) }, label = { Text("С (ГГГГ-ММ-ДД)") }, singleLine = true)
            OutlinedTextField(through, { through = it.take(10) }, label = { Text("По (ГГГГ-ММ-ДД)") }, singleLine = true)
            if (result == null) Text("Проверьте даты. Период до 367 календарных дней.", color = MaterialTheme.colorScheme.error)
            else {
                Text("Начислено без ручных корректировок", color = textMuted, fontSize = 12.sp)
                Text(rubles(result.estimatedEarnedKopecks), fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
                Text("Рабочее время: ${result.workedMinutes / 60} ч ${result.workedMinutes % 60} мин")
                Text("Смены и надбавки: ${rubles(result.shiftKopecks)}")
                Text("Оклад (оценка): ${rubles(result.salaryKopecks)}")
                HorizontalDivider(color = AmoledPalette.Border)
                Text("Получено по датам операций: ${rubles(result.cashReceivedKopecks)}")
                Text("Количество выплат: ${result.cashOperations}")
                Text("Премии и удержания, привязанные к расчётным месяцам, здесь не распределяются. Отчёт не изменяет записи и не рассчитывает задолженность.", color = textMuted, fontSize = 12.sp)
            }
        } },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Готово") } })
}
