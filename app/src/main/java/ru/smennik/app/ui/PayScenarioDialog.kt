package ru.smennik.app.ui

import android.net.Uri
import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.smennik.app.reminders.ShiftReminders
import ru.smennik.app.reminders.WorkdayNotifications
import ru.smennik.app.widgets.ShiftWidgetUpdater
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ru.smennik.app.BuildConfig
import ru.smennik.app.data.ShiftUiState
import ru.smennik.app.domain.*
import java.time.Instant
import java.time.ZoneId
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.delay
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun PayScenarioDialog(workplace: Workplace, month: YearMonth, initialMinutes: Long,
    initialShifts: Int, onDismiss: () -> Unit) {
    var mode by rememberSaveable { mutableStateOf(PayScenarioMode.HOURLY.name) }
    var minutes by rememberSaveable { mutableStateOf(initialMinutes.coerceIn(0L,100_000L).toString()) }
    var shifts by rememberSaveable { mutableStateOf(initialShifts.coerceIn(0,1000).toString()) }
    var hourly by rememberSaveable { mutableStateOf(java.math.BigDecimal.valueOf(workplace.hourlyKopecks, 2).toPlainString()) }
    var perShift by rememberSaveable { mutableStateOf("0") }
    var salary by rememberSaveable { mutableStateOf("0") }
    var bonus by rememberSaveable { mutableStateOf("0") }
    var deduction by rememberSaveable { mutableStateOf("0") }
    var payday by rememberSaveable { mutableStateOf("15") }
    val selected = PayScenarioMode.valueOf(mode)
    val useHour = selected == PayScenarioMode.HOURLY || selected == PayScenarioMode.COMBINED
    val useShift = selected == PayScenarioMode.PER_SHIFT || selected == PayScenarioMode.COMBINED
    val useSalary = selected == PayScenarioMode.SALARY || selected == PayScenarioMode.COMBINED
    val value = runCatching {
        calculatePayScenario(selected,
            if (useHour) minutes.toLong() else 0L, if (useShift) shifts.toInt() else 0,
            if (useHour) requireNotNull(parseMoneyKopecks(hourly)) else 0L,
            if (useShift) requireNotNull(parseMoneyKopecks(perShift)) else 0L,
            if (useSalary) requireNotNull(parseMoneyKopecks(salary)) else 0L,
            requireNotNull(parseMoneyKopecks(bonus)), requireNotNull(parseMoneyKopecks(deduction)))
    }.getOrNull()
    val payDate = payday.toIntOrNull()?.takeIf { it in 1..31 }?.let { plannedPayDate(month,it) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Калькулятор зарплаты") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Что если… · ${month.format(monthFormatter)}. Расчёт не меняет записи и тарифы.", color = textMuted, fontSize = 12.sp)
                PayScenarioMode.entries.forEach { item ->
                    val label = when(item) {
                        PayScenarioMode.HOURLY -> "Почасовая"
                        PayScenarioMode.PER_SHIFT -> "За смену"
                        PayScenarioMode.SALARY -> "Оклад за месяц"
                        PayScenarioMode.COMBINED -> "Комбинированная"
                    }
                    Row(Modifier.fillMaxWidth().clickable { mode = item.name }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = item == selected, onClick = { mode = item.name })
                        Text(label)
                    }
                }
                if (useHour) {
                    OutlinedTextField(value = minutes, onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) minutes = it },
                        label = { Text("Минут работы") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                    ScenarioMoneyField("Ставка, ₽/ч", hourly) { hourly = it }
                }
                if (useShift) {
                    OutlinedTextField(value = shifts, onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) shifts = it },
                        label = { Text("Количество смен") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                    ScenarioMoneyField("Оплата за смену, ₽", perShift) { perShift = it }
                }
                if (useSalary) ScenarioMoneyField("Оклад за месяц, ₽", salary) { salary = it }
                if (selected == PayScenarioMode.COMBINED) Text("Оклад + почасовая часть + оплата за смены.", color = textMuted, fontSize = 12.sp)
                ScenarioMoneyField("Доплаты и премии, ₽", bonus) { bonus = it }
                ScenarioMoneyField("Удержания, ₽", deduction) { deduction = it }
                OutlinedTextField(value = payday, onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) payday = it },
                    label = { Text("Планируемый день выплаты (1–31)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                Text(payDate?.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))?.let { "Ожидаемая дата: $it" } ?: "Укажите день от 1 до 31", color = textMuted, fontSize = 12.sp)
                HorizontalDivider(color = AmoledPalette.Border)
                Text("Расчётный доход", color = textMuted)
                Text(value?.let { rubles(it) } ?: "Проверьте значения", color = accentBlue, fontSize = 27.sp, fontWeight = FontWeight.SemiBold)
                Text("Без автоматического расчёта налогов, отпусков и пропорционального оклада. Дата выплаты — только предварительный расчёт.", color = textMuted, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Готово") } })
}

@Composable
private fun ScenarioMoneyField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = { if (it.length <= 12 && it.all { c -> c.isDigit() || c == ',' || c == '.' }) onChange(it) },
        label = { Text(label) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
}
