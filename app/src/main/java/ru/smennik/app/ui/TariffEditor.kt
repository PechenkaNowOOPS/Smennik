package ru.smennik.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ru.smennik.app.domain.*
import java.time.LocalDate
import java.time.YearMonth

private fun tariffLabel(t: TariffVersion): String = when {
    t.salaryKopecks > 0L && (t.hourlyEnabled || t.fixedKopecks > 0L) -> "Оклад + дополнительная оплата"
    t.salaryKopecks > 0L -> "Оклад"
    !t.hourlyEnabled -> "За смену"
    t.fixedKopecks > 0L -> "Почасовая + за смену"
    else -> "Почасовая"
}

@Composable
internal fun TariffSummary(job: Workplace, month: YearMonth, busy: Boolean, onAdd: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = surface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Тарифы и история", fontSize = 20.sp)
            val active = job.tariffOn(LocalDate.now())
            Text(active?.let { tariffLabel(it) } ?: "Ставка из графика / ручного ввода", color = accentBlue)
            plannedPayments(job,month).forEach { payment ->
                Text("${payment.label}: ${payment.date} (ориентир)", color = textMuted, fontSize = 13.sp)
            }
            job.tariffs.sortedByDescending { it.effectiveDate }.forEach { t ->
                HorizontalDivider(color = AmoledPalette.Border)
                Text("${t.effectiveDate} · ${tariffLabel(t)}" +
                    if (t.effectiveDate.isAfter(LocalDate.now())) " (будущий)" else "", fontSize = 13.sp)
                Text(listOfNotNull(if (t.hourlyEnabled) "${rubles(t.hourlyKopecks)}/ч" else null,
                    if (t.fixedKopecks > 0L) "${rubles(t.fixedKopecks)}/смена" else null,
                    if (t.salaryKopecks > 0L) "${rubles(t.salaryKopecks)}/месяц" else null).joinToString(" + "), color = accentBlue)
            }
            OutlinedButton(onClick = onAdd, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Добавить тариф") }
            Text("Новый тариф применяется к новым фактическим записям по дате смены. Старые записи не пересчитываются.", color = textMuted, fontSize = 12.sp)
        }
    }
}

@Composable
internal fun TariffEditor(job: Workplace, onSave: suspend (TariffVersion) -> Result<Unit>, onDismiss: () -> Unit) {
    var mode by remember { mutableStateOf(PayScenarioMode.HOURLY) }
    var date by remember { mutableStateOf(LocalDate.now().toString()) }
    var rate by remember { mutableStateOf(java.math.BigDecimal.valueOf(job.hourlyKopecks,2).toPlainString()) }
    var fixed by remember { mutableStateOf("0") }
    var payday by remember { mutableStateOf("0") }
    var advanceDay by remember { mutableStateOf("0") }
    var nextMonth by remember { mutableStateOf(false) }
    var salary by remember { mutableStateOf("0") }
    var error by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val hourly = mode == PayScenarioMode.HOURLY || mode == PayScenarioMode.COMBINED
    val hasFixed = mode == PayScenarioMode.PER_SHIFT || mode == PayScenarioMode.COMBINED
    val hasSalary = mode == PayScenarioMode.SALARY || mode == PayScenarioMode.COMBINED
    AlertDialog(onDismissRequest = { if (!saving) onDismiss() }, title = { Text("Новый тариф") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(PayScenarioMode.HOURLY to "Почасовая", PayScenarioMode.PER_SHIFT to "За смену",
                PayScenarioMode.SALARY to "Месячный оклад", PayScenarioMode.COMBINED to "Комбинированная").forEach { (m,label) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = m == mode, onClick = { mode = m }, enabled = !saving)
                    Text(label)
                }
            }
            OutlinedTextField(date, { date = it.take(10) }, label = { Text("Действует с (ГГГГ-ММ-ДД)") }, singleLine = true, enabled = !saving)
            if (hourly) OutlinedTextField(rate, { rate = it.take(12) }, label = { Text("Ставка, ₽/ч") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, enabled = !saving)
            if (hasFixed) OutlinedTextField(fixed, { fixed = it.take(12) }, label = { Text("За завершённую смену, ₽") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, enabled = !saving)
            if (hasSalary) OutlinedTextField(salary, { salary = it.take(12) }, label = { Text("Оклад за месяц, ₽") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, enabled = !saving)
            OutlinedTextField(advanceDay, { advanceDay = it.take(2) }, label = { Text("День аванса (0 — не задан)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, enabled = !saving)
            OutlinedTextField(payday, { payday = it.take(2) }, label = { Text("День зарплаты (0 — не задан)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, enabled = !saving)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = nextMonth, onCheckedChange = { nextMonth = it }, enabled = !saving)
                Text("Зарплата в следующем месяце")
            }
            Text("Оклад — оценка пропорционально прошедшим календарным дням действия тарифа; не зависит от числа смен. Фиксированная часть начисляется после завершения. Процентные доплаты — от почасовой части. Даты выплат ориентировочные.", color = textMuted, fontSize = 12.sp)
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        } },
        confirmButton = { Button(enabled = !saving, onClick = {
            val result = runCatching { TariffVersion(LocalDate.parse(date), hourly,
                if (hourly) requireNotNull(parseMoneyKopecks(rate)) else 0L,
                if (hasFixed) requireNotNull(parseMoneyKopecks(fixed)) else 0L, payday.toInt(),
                if (hasSalary) requireNotNull(parseMoneyKopecks(salary)) else 0L, advanceDay.toInt(), nextMonth) }
            val tariff = result.getOrNull()
            if (tariff == null || tariff.effectiveDate.isBefore(LocalDate.now())) error = "Проверьте дату и суммы."
            else {
                saving = true
                scope.launch { onSave(tariff).fold(onSuccess = { onDismiss() }, onFailure = {
                    error = it.message ?: "Не удалось сохранить"; saving = false
                }) }
            }
        }) { Text("Сохранить") } },
        dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text("Отмена") } })
}
