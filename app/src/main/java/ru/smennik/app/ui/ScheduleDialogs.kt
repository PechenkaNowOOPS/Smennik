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
private fun CalendarScreen(
    shifts: List<WorkShift>,
    sessions: List<WorkSession>,
    onEdit: (LocalDate) -> Unit,
    onPattern: (LocalDate) -> Unit
) {
    var month by remember { mutableStateOf(YearMonth.now()) }
    val today = LocalDate.now()
    val summary = monthlySummary(shifts, month)
    val byDay = remember(shifts) { shifts.associateBy { it.date } }
    val completedDates = remember(sessions) {
        sessions.filter { !it.isRunning }.map { it.date }.toSet()
    }
    val activeDates = remember(sessions) {
        sessions.filter { it.isRunning }.map { it.date }.toSet()
    }
    val first = month.atDay(1)
    val start = first.minusDays((first.dayOfWeek.value - 1).toLong())
    val cells = (0 until 42).map { start.plusDays(it.toLong()) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(22.dp))
        Text("Календарь смен", fontWeight = FontWeight.Bold, fontSize = 27.sp)
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { month = month.minusMonths(1) }) { Text("‹", fontSize = 28.sp, color = accentBlue) }
            Text(month.format(monthFormatter).replaceFirstChar { it.uppercase(russian) },
                modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
                fontSize = 19.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = { month = month.plusMonths(1) }) { Text("›", fontSize = 28.sp, color = accentBlue) }
        }
        Spacer(Modifier.height(12.dp))
        Row {
            listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс").forEach { name ->
                Text(name, Modifier.weight(1f), textAlign = TextAlign.Center, color = textMuted, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
        (0 until 6).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 3.dp)) {
                (0 until 7).forEach { day ->
                    val date = cells[week * 7 + day]
                    val shift = byDay[date]
                    val isThisMonth = date.month == month.month && date.year == month.year
                    val working = shift?.type == DayType.WORK
                    Column(
                        modifier = Modifier.weight(1f).height(60.dp)
                            .background(
                                if (working && isThisMonth) AmoledPalette.Selected
                                else if (date == today) AmoledPalette.Raised else surface,
                                RoundedCornerShape(11.dp)
                            ).clickable { month = YearMonth.from(date); onEdit(date) }.padding(top = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(date.dayOfMonth.toString(),
                            color = if (!isThisMonth) Color(0xFF59646F) else if (working) accentBlue else AmoledPalette.Foreground,
                            fontWeight = if (working || date == today) FontWeight.Bold else FontWeight.Normal)
                        when {
                            isThisMonth && date in activeDates -> Text("▶", color = AmoledPalette.Warning, fontSize = 11.sp)
                            isThisMonth && date in completedDates -> Text("✓", color = accentBlue, fontSize = 11.sp)
                            working -> Text("●", color = accentBlue, fontSize = 11.sp)
                            shift?.type == DayType.OFF && isThisMonth -> Text("—", color = textMuted, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("● Рабочий", color = accentBlue, fontSize = 13.sp)
            Spacer(Modifier.width(14.dp))
            Text("— Выходной", color = textMuted, fontSize = 13.sp)
            Spacer(Modifier.width(10.dp))
            Text("✓ Учтена", color = accentBlue, fontSize = 13.sp)
        }
        Spacer(Modifier.height(20.dp))
        Card(colors = CardDefaults.cardColors(containerColor = surface)) {
            Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Column { Text("СМЕН", color = textMuted, fontSize = 12.sp); Text(summary.shifts.toString(), fontSize = 25.sp) }
                Column { Text("ЧАСОВ", color = textMuted, fontSize = 12.sp); Text("${summary.hours} ч ${summary.remainderMinutes} мин", fontSize = 19.sp) }
                Column { Text("ПРОГНОЗ", color = textMuted, fontSize = 12.sp); Text(rubles(summary.projectedKopecks), fontSize = 20.sp, color = accentBlue) }
            }
        }
        Spacer(Modifier.height(14.dp))
        Button(onClick = { onEdit(today) }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = accentBlue, contentColor = AmoledPalette.OnAccent)) {
            Text("+ Добавить или изменить смену сегодня")
        }
        OutlinedButton(onClick = { onPattern(month.atDay(1)) }, modifier = Modifier.fillMaxWidth()) {
            Text("Автозаполнение графика", color = accentBlue)
        }
        Spacer(Modifier.height(24.dp))
    }
}


@Composable
internal fun EditShiftDialog(
    date: LocalDate,
    old: WorkShift?,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSave: suspend (WorkShift) -> Result<Unit>,
    onRemove: suspend () -> Result<Unit>
) {
    val scope = rememberCoroutineScope()
    var start by remember(date, old) { mutableStateOf(displayTime(old?.startMinutes ?: 480)) }
    var end by remember(date, old) { mutableStateOf(displayTime(old?.endMinutes ?: 1200)) }
    var hourlyRubles by remember(date, old) { mutableStateOf(((old?.hourlyKopecks ?: 35_000L) / 100).toString()) }
    var validation by remember(date) { mutableStateOf("") }
    var operationError by remember(date) { mutableStateOf("") }
    var saving by remember(date) { mutableStateOf(false) }
    val disabled = isBusy || saving

    fun submit(shift: WorkShift) {
        if (disabled) return
        saving = true
        operationError = ""
        scope.launch {
            onSave(shift).fold(
                onSuccess = { onDismiss() },
                onFailure = {
                    operationError = "Не удалось сохранить: ${it.message ?: "ошибка базы данных"}"
                    saving = false
                }
            )
        }
    }

    fun clearDay() {
        if (disabled) return
        saving = true
        operationError = ""
        scope.launch {
            onRemove().fold(
                onSuccess = { onDismiss() },
                onFailure = {
                    operationError = "Не удалось удалить запись: ${it.message ?: "ошибка базы данных"}"
                    saving = false
                }
            )
        }
    }

    AlertDialog(
        onDismissRequest = { if (!disabled) onDismiss() },
        title = { Text(date.format(dayFormatter).replaceFirstChar { it.uppercase(russian) }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Время работы и почасовая ставка", color = textMuted)
                ShiftTimeRangePickerField(
                    start=start,
                    end=end,
                    enabled=!disabled,
                    hourlyKopecks=hourlyRubles.toLongOrNull()?.times(100L)
                ) { begin, finish ->
                    start=begin
                    end=finish
                }
                OutlinedTextField(value = hourlyRubles, onValueChange = { hourlyRubles = it }, label = { Text("Ставка, ₽/час") }, singleLine = true)
                Text("Равное время начала и конца — смена 24 часа. Более раннее окончание — следующий день.", fontSize = 12.sp, color = textMuted)
                if (validation.isNotEmpty()) Text(validation, color = AmoledPalette.Error, fontSize = 13.sp)
                if (operationError.isNotEmpty()) Text(operationError, color = AmoledPalette.Error, fontSize = 13.sp)
                listOf(
                    DayType.OFF to "Выходной",
                    DayType.VACATION to "Отпуск",
                    DayType.SICK to "Больничный",
                    DayType.HOLIDAY to "Праздник"
                ).forEach { (kind, title) ->
                    OutlinedButton(enabled = !disabled,
                        onClick = { submit(WorkShift(date, kind)) },
                        modifier = Modifier.fillMaxWidth()) {
                        Text(title)
                    }
                }
                if (old != null) TextButton(enabled = !disabled, onClick = ::clearDay) {
                    Text("Очистить день", color = AmoledPalette.Error)
                }
            }
        },
        confirmButton = {
            Button(enabled = !disabled, onClick = {
                val from = parseTime(start)
                val to = parseTime(end)
                val rate = hourlyRubles.toLongOrNull()
                if (from == null || to == null || rate == null || rate !in 0..100_000) {
                    validation = "Проверь время (ЧЧ:ММ) и ставку (0–100000 ₽)."
                } else submit(WorkShift(date, DayType.WORK, from, to, rate * 100))
            }) { Text(if (saving) "Сохраняю…" else "Сохранить") }
        },
        dismissButton = { TextButton(enabled = !disabled, onClick = onDismiss) { Text("Отмена") } }
    )
}

private data class PatternSelection(val pattern: WorkPattern, val start: Int, val end: Int, val rate: Long)

@Composable
internal fun PatternDialog(
    anchor: LocalDate,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    defaultRate: Long,
    onSelect: suspend (WorkPattern, Int, Int, Long, Boolean) -> Result<Unit>,
    onCustomSelect: suspend (String, Int, Int, Long, Boolean) -> Result<Unit>
) {
    val scope = rememberCoroutineScope()
    var start by remember(anchor) { mutableStateOf("08:00") }
    var end by remember(anchor) { mutableStateOf("20:00") }
    var hourlyRubles by remember(anchor, defaultRate) { mutableStateOf((defaultRate / 100).toString()) }
    var customCycle by remember(anchor) { mutableStateOf("РРВВРВ") }
    var pendingCustom by remember(anchor) { mutableStateOf<Triple<String, Int, Pair<Int, Long>>?>(null) }
    var validation by remember(anchor) { mutableStateOf("") }
    var saving by remember(anchor) { mutableStateOf(false) }
    var replaceExisting by remember(anchor) { mutableStateOf(false) }
    var pending by remember(anchor) { mutableStateOf<PatternSelection?>(null) }
    val disabled = isBusy || saving

    fun selectPattern(pattern: WorkPattern, from: Int, to: Int, rate: Long, replace: Boolean) {
        if (disabled) return
        saving = true
        validation = ""
        scope.launch {
            onSelect(pattern, from, to, rate, replace).fold(
                onSuccess = { onDismiss() },
                onFailure = {
                    validation = "Не удалось создать график: ${it.message ?: "ошибка базы данных"}"
                    saving = false
                }
            )
        }
    }

    fun selectCustom(mask: String, from: Int, to: Int, rate: Long, replace: Boolean) {
        if (disabled) return
        saving = true
        validation = ""
        scope.launch {
            onCustomSelect(mask, from, to, rate, replace).fold(
                onSuccess = { onDismiss() },
                onFailure = {
                    validation = "Не удалось создать график: ${it.message ?: "ошибка базы данных"}"
                    saving = false
                }
            )
        }
    }

    AlertDialog(
        onDismissRequest = { if (!disabled) onDismiss() },
        title = { Text("Создать рабочий график") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Период: ${anchor.format(dayFormatter)} — ${anchor.plusDays(89).format(dayFormatter)}. При обычном обновлении сохраняются вручную изменённые дни.", color = textMuted)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = replaceExisting, enabled = !disabled,
                        onCheckedChange = { replaceExisting = it })
                    Text("Заменить ВСЕ дни периода, включая ручные", color = AmoledPalette.Warning, fontSize = 12.sp)
                }
                if (replaceExisting) Text("Внимание: все записи за эти 90 дней будут заменены. Сначала экспортируйте резервную копию.", color = AmoledPalette.Error, fontSize = 12.sp)
                Text("Для 5/2 рабочие дни — понедельник–пятница. Совпадающее начало и окончание = 24 ч.", color = textMuted, fontSize = 12.sp)
                ShiftTimeRangePickerField(
                    start=start,
                    end=end,
                    enabled=!disabled,
                    hourlyKopecks=hourlyRubles.toLongOrNull()?.times(100L)
                ) { begin,finish ->
                    start=begin
                    end=finish
                }
                OutlinedTextField(
                    value = hourlyRubles,
                    onValueChange = { value -> if (value.all { it.isDigit() }) hourlyRubles = value },
                    label = { Text("Ставка, ₽/час") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                if (validation.isNotEmpty()) Text(validation, color = AmoledPalette.Error, fontSize = 13.sp)
                OutlinedTextField(
                    value = customCycle,
                    onValueChange = { customCycle = it.uppercase(russian).take(60) },
                    label = { Text("Свой цикл: Р — работа, В — выходной") },
                    supportingText = { Text("Например, РРВВРВ — шесть дней, затем повторение") },
                    singleLine = true
                )
                OutlinedButton(enabled = !disabled, onClick = {
                    val from = parseTime(start)
                    val to = parseTime(end)
                    val rate = hourlyRubles.toLongOrNull()
                    val valid = runCatching { CustomCycle(customCycle) }.isSuccess
                    if (!valid || from == null || to == null || rate == null || rate !in 0..100_000) {
                        validation = "Проверь цикл (Р и В), время и ставку."
                    } else if (replaceExisting) {
                        pendingCustom = Triple(customCycle, from, to to (rate * 100))
                    } else {
                        selectCustom(customCycle, from, to, rate * 100, false)
                    }
                }, modifier = Modifier.fillMaxWidth()) {
                    Text("Создать свой цикл", color = accentBlue)
                }
                listOf(2 to 2, 3 to 3, 5 to 2, 1 to 3, 4 to 2).forEach { (on, off) ->
                    OutlinedButton(enabled = !disabled, onClick = {
                        val from = parseTime(start)
                        val to = parseTime(end)
                        val rate = hourlyRubles.toLongOrNull()
                        if (from == null || to == null || rate == null || rate !in 0..100_000) {
                            validation = "Проверь время (ЧЧ:ММ) и ставку (0–100000 ₽)."
                        } else {
                            if (replaceExisting) {
                                pending = PatternSelection(WorkPattern(on, off), from, to, rate * 100)
                            } else {
                                selectPattern(WorkPattern(on, off), from, to, rate * 100, false)
                            }
                        }
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text("График $on/$off", color = accentBlue)
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = !disabled, onClick = onDismiss) { Text("Закрыть") } }
    )
    pendingCustom?.let { request ->
        AlertDialog(
            onDismissRequest = { if (!disabled) pendingCustom = null },
            title = { Text("Заменить график на свой цикл?") },
            text = { Text("Все дни выбранных 90 дней будут перезаписаны только для текущего места работы. Ручные изменения будут потеряны.") },
            confirmButton = {
                Button(enabled = !disabled, onClick = {
                    pendingCustom = null
                    selectCustom(request.first,request.second,request.third.first,request.third.second,true)
                }) { Text("Заменить") }
            },
            dismissButton = { TextButton(onClick = { pendingCustom = null }) { Text("Отмена") } }
        )
    }
    pending?.let { request ->
        AlertDialog(
            onDismissRequest = { if (!disabled) pending = null },
            title = { Text("Удалить текущий график за 90 дней?") },
            text = { Text("Все смены и выходные в выбранном периоде будут перезаписаны, включая ручные изменения. Это нельзя отменить без резервной копии.") },
            confirmButton = {
                Button(enabled = !disabled, onClick = {
                    pending = null
                    selectPattern(request.pattern, request.start, request.end, request.rate, true)
                }) { Text("Заменить график") }
            },
            dismissButton = {
                TextButton(enabled = !disabled, onClick = { pending = null }) { Text("Отмена") }
            }
        )
    }
}
