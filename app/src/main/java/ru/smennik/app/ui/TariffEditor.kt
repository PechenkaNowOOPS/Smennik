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
            active?.takeIf { it.payday > 0 }?.let {
                Text("Плановая дата выплаты: ${plannedPayDate(month,it.payday)}", color = textMuted, fontSize = 12.sp)
            }
            job.tariffs.sortedByDescending { it.effectiveDate }.forEach { t ->
                HorizontalDivider(color = AmoledPalette.Border)
                Text("${t.effectiveDate} · ${tariffLabel(t)}" +
                    if (t.effectiveDate.isAfter(LocalDate.now())) " (будущий)" else "", fontSize = 13.sp)
                Text(listOfNotNull(if (t.hourlyEnabled) "${rubles(t.hourlyKopecks)}/ч" else null,
                    if (t.fixedKopecks > 0L) "${rubles(t.fixedKopecks)}/смена" else null).joinToString(" + "), color = accentBlue)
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
    var error by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val hourly = mode != PayScenarioMode.PER_SHIFT
    val hasFixed = mode != PayScenarioMode.HOURLY
    AlertDialog(onDismissRequest = { if (!saving) onDismiss() }, title = { Text("Новый тариф") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(PayScenarioMode.HOURLY to "Почасовая", PayScenarioMode.PER_SHIFT to "За смену",
                PayScenarioMode.COMBINED to "Почасовая + за смену").forEach { (m,label) ->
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
            OutlinedTextField(payday, { payday = it.take(2) }, label = { Text("День выплаты (0 — не задан)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, enabled = !saving)
            Text("Фиксированная часть начисляется только после завершения смены. Процентные доплаты считаются от почасовой части. Дата выплаты — ориентир в выбранном месяце.", color = textMuted, fontSize = 12.sp)
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        } },
        confirmButton = { Button(enabled = !saving, onClick = {
            val result = runCatching { TariffVersion(LocalDate.parse(date), hourly,
                if (hourly) requireNotNull(parseMoneyKopecks(rate)) else 0L,
                if (hasFixed) requireNotNull(parseMoneyKopecks(fixed)) else 0L, payday.toInt()) }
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
