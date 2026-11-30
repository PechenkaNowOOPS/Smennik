package ru.smennik.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ru.smennik.app.domain.*
import java.time.LocalDate
import kotlinx.coroutines.delay
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

private val bg: Color @Composable get() = AmoledPalette.Background
private val card: Color @Composable get() = AmoledPalette.Surface
private val accent: Color @Composable get() = AmoledPalette.Accent
private val muted: Color @Composable get() = AmoledPalette.Muted
private val softRed: Color @Composable get() = AmoledPalette.Error
private val amber: Color @Composable get() = AmoledPalette.Warning
private val blue: Color @Composable get() = AmoledPalette.Positive
private val violet: Color @Composable get() = AmoledPalette.Violet
private val ru = Locale("ru", "RU")
private val monthTitle = DateTimeFormatter.ofPattern("LLLL yyyy", ru)
private val dayTitle = DateTimeFormatter.ofPattern("EEE, d MMMM", ru)

@Composable
private fun dayColor(type: DayType?): Color = when(type) {
    DayType.WORK -> accent
    DayType.OFF -> blue
    DayType.VACATION -> amber
    DayType.SICK -> softRed
    DayType.HOLIDAY -> violet
    null -> muted
}
private fun dayLabel(type: DayType?): String = when(type) {
    DayType.WORK -> "Рабочая смена"
    DayType.OFF -> "Выходной"
    DayType.VACATION -> "Отпуск"
    DayType.SICK -> "Больничный"
    DayType.HOLIDAY -> "Праздник"
    null -> "Без записи"
}
private fun moneyLabel(kopecks: Long): String =
    "%,.2f ₽".format(ru, kopecks / 100.0)

private enum class CalendarMode { MONTH, WEEK, DAY }

/**
 * One calendar can show a chosen workplace or every workplace; every edit
 * carries an explicit workplace id, so there is no ambiguous cross-job write.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun ProfessionalCalendarScreen(
    shifts: List<WorkShift>,
    workplaces: List<Workplace>,
    sessions: List<WorkSession>,
    filterWorkplaceId: Long?,
    onEdit: (LocalDate, Long) -> Unit,
    onPattern: (LocalDate) -> Unit,
    onAddActual: suspend (Long, Long, Long, Long, List<WorkBreak>, Int) -> Result<Unit>,
    onConfirmAutomaticStart: suspend (Long) -> Result<Unit>,
    onEditActual: suspend (Long, Long, Long, Long, List<WorkBreak>, Int) -> Result<Unit>,
    onBulk: suspend (BulkPlan) -> Result<Unit>,
    onMove: suspend (ShiftMove) -> Result<Unit>
) {
    var focusEpoch by rememberSaveable { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    val focus = LocalDate.ofEpochDay(focusEpoch)
    fun setFocus(date: LocalDate) { focusEpoch = date.toEpochDay() }
    var mode by rememberSaveable { mutableStateOf(CalendarMode.MONTH) }
    var batchMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<LocalDate>()) }
    var showBulk by remember { mutableStateOf(false) }
    var actualJob by remember { mutableStateOf<Long?>(null) }
    var actualSession by remember { mutableStateOf<WorkSession?>(null) }
    var actualDate by remember { mutableStateOf<LocalDate?>(null) }
    var chooseJob by remember { mutableStateOf(false) }
    var chooseActual by remember { mutableStateOf(false) }
    val visible = if (filterWorkplaceId == null) shifts
        else shifts.filter { it.workplaceId == filterWorkplaceId }
    val allConflicts = remember(shifts) { findShiftConflicts(shifts) }
    val byDate = remember(visible) { visible.groupBy { it.date } }
    val currentMonth = YearMonth.from(focus)
    val monthSummary = tariffMonthSummary(visible, currentMonth, workplaces.filter { filterWorkplaceId == null || it.id == filterWorkplaceId })
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while(true) { nowMs = System.currentTimeMillis(); delay(60_000L) } }
    val monthActual = workplaces.filter { filterWorkplaceId == null || it.id == filterWorkplaceId }.map { job ->
        actualMonthSummary(sessions.filter { it.workplaceId == job.id }, emptyList(), currentMonth, nowMs, job)
    }
    val actualMinutes = monthActual.sumOf { it.minutes }
    val actualEarnings = monthActual.sumOf { it.earnedKopecks }
    val dates: List<LocalDate> = when (mode) {
        CalendarMode.MONTH -> monthGrid(currentMonth)
        CalendarMode.WEEK -> {
            val monday = focus.minusDays((focus.dayOfWeek.value - 1).toLong())
            (0 until 7).map { monday.plusDays(it.toLong()) }
        }
        CalendarMode.DAY -> listOf(focus)
    }
    val dateSet = dates.toSet()
    val conflicts = allConflicts.filter { conflict ->
        (filterWorkplaceId == null ||
            conflict.first.workplaceId == filterWorkplaceId ||
            conflict.second.workplaceId == filterWorkplaceId) &&
        (conflict.first.date in dateSet || conflict.second.date in dateSet ||
            conflict.from.toLocalDate() in dateSet)
    }
    val conflictingDays = conflicts.flatMap {
        listOf(it.first.date,it.second.date,it.from.toLocalDate())
    }.toSet()
    val nowLocal = java.time.Instant.ofEpochMilli(nowMs).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
    val today = nowLocal.toLocalDate()
    val dayIndex = remember(dates, shifts, sessions, filterWorkplaceId, nowLocal) {
        scheduleDays(dates, shifts, sessions, filterWorkplaceId, today, nowLocal).associateBy { it.date }
    }
    LaunchedEffect(filterWorkplaceId, mode) {
        selected = emptySet()
        batchMode = false
    }
    fun step(direction: Long) {
        setFocus(when (mode) {
            CalendarMode.MONTH -> focus.plusMonths(direction)
            CalendarMode.WEEK -> focus.plusWeeks(direction)
            CalendarMode.DAY -> focus.plusDays(direction)
        })
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        Spacer(Modifier.height(5.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("График", fontSize = 30.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            TextButton(onClick = { setFocus(LocalDate.now()) }) { Text("Сегодня") }
        }
        Text(if (filterWorkplaceId == null) "Общий график всех мест работы"
            else workplaces.firstOrNull { it.id == filterWorkplaceId }?.name.orEmpty(),
            color = muted, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                CalendarMode.MONTH to "Месяц",
                CalendarMode.WEEK to "Неделя",
                CalendarMode.DAY to "День"
            ).forEach { (item, text) ->
                FilterChip(
                    selected = mode == item,
                    onClick = { mode = item },
                    label = { Text(text) }
                )
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { step(-1) }) { Text("‹", color = accent, fontSize = 28.sp) }
            Text(
                if (mode == CalendarMode.MONTH) currentMonth.format(monthTitle)
                    .replaceFirstChar { it.uppercase(ru) }
                else if (mode == CalendarMode.WEEK) "Неделя · ${focus.format(dayTitle)}"
                else focus.format(dayTitle),
                Modifier.weight(1f), textAlign = TextAlign.Center,
                fontWeight = FontWeight.SemiBold, fontSize = 16.sp
            )
            TextButton(onClick = { step(1) }) { Text("›", color = accent, fontSize = 28.sp) }
        }
        if (mode != CalendarMode.DAY) {
            Row {
                listOf("Пн","Вт","Ср","Чт","Пт","Сб","Вс").forEach {
                    Text(it, Modifier.weight(1f), textAlign = TextAlign.Center,
                        color = muted, fontSize = 12.sp)
                }
            }
            dates.chunked(7).forEach { week ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    week.forEach { day ->
                        val info = dayIndex.getValue(day)
                        val entries = info.plans
                        val active = info.plannedCount
                        val baseColor = if (day in selected || day == focus) AmoledPalette.Selected else
                            if (day == today) AmoledPalette.Raised else card
                        val highlighted = day in conflictingDays
                        Column(
                            Modifier.weight(1f).height(72.dp)
                                .background(baseColor, RoundedCornerShape(10.dp))
                                .combinedClickable(
                                    onClick = {
                                        if (batchMode) selected = toggleScheduleSelection(selected, day)
                                        else setFocus(day)
                                    },
                                    onLongClick = {
                                        batchMode = true
                                        if (day !in selected) selected = toggleScheduleSelection(selected, day)
                                    }
                                ).padding(top = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(day.dayOfMonth.toString(),
                                color = if (YearMonth.from(day) != currentMonth &&
                                    mode == CalendarMode.MONTH) muted else AmoledPalette.Foreground,
                                fontWeight = if (day == LocalDate.now()) FontWeight.Bold
                                    else FontWeight.Normal)
                            if (active > 0) Text("${info.plannedMinutes / 60}ч", color = accent, fontSize = 10.sp, maxLines = 1)
                            else if (entries.isNotEmpty()) Text("●", color = dayColor(entries.first().type), fontSize = 10.sp)
                            val marker = when (info.status) {
                                ScheduleDayStatus.ACTIVE -> "▶" to amber
                                ScheduleDayStatus.COMPLETED -> "✓" to AmoledPalette.Positive
                                ScheduleDayStatus.UNPLANNED_ACTUAL -> "+" to AmoledPalette.Positive
                                ScheduleDayStatus.MISSED -> "!" to softRed
                                else -> null
                            }
                            if (highlighted) Text("!", color = softRed, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            else if (marker != null) Text(marker.first, color = marker.second, fontSize = 11.sp)
                            else if (info.hasActual) Text("✓", color = AmoledPalette.Positive, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("8ч План", color = accent, fontSize = 11.sp)
            Text("✓ Факт", color = AmoledPalette.Positive, fontSize = 11.sp)
            Text("▶ Активна", color = amber, fontSize = 11.sp)
            Text("! Пропуск / конфликт", color = softRed, fontSize = 11.sp)
            listOf(DayType.OFF to "Выходной", DayType.VACATION to "Отпуск",
                DayType.SICK to "Больничный", DayType.HOLIDAY to "Праздник").forEach { (kind, title) ->
                Text("● $title", color = dayColor(kind), fontSize = 10.sp)
            }
        }
        if (conflicts.isNotEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = AmoledPalette.Raised)) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text("⚠ Найдено пересечений: ${conflicts.size}",
                        color = softRed, fontWeight = FontWeight.Bold)
                    conflicts.take(3).forEach { conflict ->
                        val left = workplaces.find { it.id == conflict.first.workplaceId }?.name
                            ?: "Работа ${conflict.first.workplaceId}"
                        val right = workplaces.find { it.id == conflict.second.workplaceId }?.name
                            ?: "Работа ${conflict.second.workplaceId}"
                        Text("${conflict.from.format(DateTimeFormatter.ofPattern("dd.MM HH:mm"))}: " +
                            "$left / $right · ${conflict.overlapMinutes} мин",
                            color = AmoledPalette.Foreground, fontSize = 12.sp)
                    }
                }
            }
        }
        if (!batchMode) {
            OutlinedButton(onClick = { batchMode = true }, modifier = Modifier.fillMaxWidth()) {
                Text("▣ Выбрать несколько дней", color = accent)
            }
        } else {
            Text("Выбрано дней: ${selected.size} / 93", color = muted, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = {
                    selected = selectScheduleRange(selected, (1..currentMonth.lengthOfMonth()).map { currentMonth.atDay(it) })
                }) { Text("Весь месяц") }
                TextButton(onClick = { selected = emptySet() }) { Text("Снять выбор") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Button(enabled = selected.isNotEmpty() && selected.size <= 93,
                    onClick = { showBulk = true },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = bg)) {
                    Text("Изменить (${selected.size})")
                }
                OutlinedButton(onClick = { batchMode = false; selected = emptySet() }) {
                    Text("Отмена")
                }
            }
        }
        val selectedDay = focus
        Card(colors = CardDefaults.cardColors(containerColor = card)) {
            Column(Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(selectedDay.format(dayTitle).replaceFirstChar { it.uppercase(ru) },
                    fontWeight = FontWeight.Bold, fontSize = 19.sp)
                val items = byDate[selectedDay].orEmpty().sortedBy { it.workplaceId }
                Text("План", color = muted, fontSize = 12.sp)
                if (items.isEmpty()) Text("Плановых записей нет", color = muted)
                items.forEach { entry ->
                    val name = workplaces.firstOrNull { it.id == entry.workplaceId }?.name
                        ?: "Работа ${entry.workplaceId}"
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(name, fontWeight = FontWeight.SemiBold, color = dayColor(entry.type))
                            Text(
                                if (entry.type == DayType.WORK)
                                    "${displayTime(entry.startMinutes)}–${displayTime(entry.endMinutes)} · " +
                                        moneyLabel(entry.projectedWithTariff(workplaces.firstOrNull { it.id == entry.workplaceId }))
                                else dayLabel(entry.type),
                                color = muted, fontSize = 12.sp
                            )
                        }
                        TextButton(onClick = { onEdit(selectedDay, entry.workplaceId) }) {
                            Text("Править", color = accent)
                        }
                    }
                }
                val actualDay = sessions.filter {
                    it.date == selectedDay &&
                    (filterWorkplaceId == null || it.workplaceId == filterWorkplaceId)
                }.sortedBy { it.startedMs }
                if (actualDay.isNotEmpty()) {
                    HorizontalDivider(color=AmoledPalette.Border)
                    Text("ФАКТИЧЕСКИ ОТРАБОТАНО",color=accent,
                        fontSize=12.sp,fontWeight=FontWeight.Bold)
                    actualDay.forEach { recorded ->
                        val job = workplaces.firstOrNull { it.id == recorded.workplaceId }
                        val nowMs = System.currentTimeMillis()
                        val breakdown = actualMonthSummary(
                            listOf(recorded),emptyList(),
                            YearMonth.from(recorded.date),nowMs,job,includeSalary = false)
                        val intervalCount = recorded.breaks.size
                        val unpaid = recorded.totalPausedMs/60_000
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(job?.name ?: "Работа",fontWeight=FontWeight.SemiBold)
                            Text(
                                "${recorded.workedMinutes(nowMs)/60} ч " +
                                "${recorded.workedMinutes(nowMs)%60} мин · " +
                                moneyLabel(breakdown.earnedKopecks),
                                color=accent,fontWeight=FontWeight.SemiBold)
                            Text("Ночные: ${breakdown.nightMinutes} мин · " +
                                "Перерывы: ${intervalCount} интервалов, " +
                                "неоплачиваемые ${unpaid} мин",
                                color=muted,fontSize=12.sp)
                            if (recorded.isRunning)
                                Text("Смена ещё идёт",color=amber,fontSize=12.sp)
                            else if (job != null) TextButton(onClick = {
                                actualJob = job.id
                                actualDate = recorded.date
                                actualSession = recorded
                            }) { Text("Исправить факт") }
                        }
                    }
                }
                if (workplaces.isNotEmpty()) {
                    Button(onClick = {
                        if (filterWorkplaceId != null) onEdit(selectedDay, filterWorkplaceId)
                        else { chooseActual = false; chooseJob = true }
                    }, modifier = Modifier.fillMaxWidth()) { Text("Добавить / изменить план") }
                    OutlinedButton(onClick = {
                        if (filterWorkplaceId != null) {
                            actualJob = filterWorkplaceId; actualDate = selectedDay; actualSession = null
                        } else { chooseActual = true; chooseJob = true }
                    }, modifier = Modifier.fillMaxWidth()) { Text("Внести фактическую смену") }
                }
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = card)) {
            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                Text("План и факт за месяц", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                Text("План: ${monthSummary.shifts} смен · ${monthSummary.hours} ч " +
                    "${monthSummary.remainderMinutes} мин", fontSize = 13.sp, color = muted)
                Text(moneyLabel(monthSummary.projectedKopecks), fontSize = 20.sp, color = accent)
                HorizontalDivider(color = AmoledPalette.Border, modifier = Modifier.padding(vertical = 8.dp))
                Text("Факт: ${monthActual.sumOf { it.completedSessions }} завершено · ${actualMinutes / 60} ч ${actualMinutes % 60} мин",
                    fontSize = 13.sp, color = muted)
                Text(moneyLabel(actualEarnings), color = AmoledPalette.Positive, fontSize = 20.sp)
                Text("Начисления оценочные, выплаты учитываются в доходах.", color = muted, fontSize = 11.sp)
            }
        }
        if (filterWorkplaceId != null) OutlinedButton(
            onClick = { onPattern(currentMonth.atDay(1)) },
            modifier = Modifier.fillMaxWidth()
        ) { Text("⚡ Автозаполнение графика", color = accent) }
        Spacer(Modifier.height(22.dp))
    }
    if (chooseJob) AlertDialog(
        onDismissRequest = { chooseJob = false },
        title = { Text("Выберите место работы") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            workplaces.forEach { job ->
                TextButton(onClick = {
                    chooseJob = false
                    if (chooseActual) { actualJob = job.id; actualDate = focus; actualSession = null }
                    else onEdit(focus, job.id)
                }, modifier = Modifier.fillMaxWidth()) { Text(job.name) }
            }
        } },
        confirmButton = { TextButton(onClick = { chooseJob = false }) { Text("Отмена") } }
    )
    val editingJob = workplaces.firstOrNull { it.id == actualJob }
    val editingDate = actualDate
    if (editingJob != null && editingDate != null) {
        HistoricalWorkDialog(existing = actualSession, workplace = editingJob, initialDate = editingDate,
            onDismiss = { actualJob = null; actualDate = null; actualSession = null },
            onConfirmAutomaticStart = onConfirmAutomaticStart,
            onSave = { session, start, end, rate, breaks, legacy ->
                if (session != null) onEditActual(session.id, start, end, rate, breaks, legacy)
                else onAddActual(editingJob.id, start, end, rate, breaks, legacy)
            })
    }
    if (showBulk && selected.isNotEmpty()) {
        BulkEditDialog(
            dates = selected.sorted(), workplaces = workplaces, existing = shifts,
            defaultJob = filterWorkplaceId ?: workplaces.firstOrNull()?.id ?: 1L,
            onDismiss = { showBulk = false },
            onApply = { plan ->
                val result = onBulk(plan)
                if (result.isSuccess) {
                    selected = emptySet()
                    batchMode = false
                    showBulk = false
                }
                result
            },
            onMove = { move ->
                val result = onMove(move)
                if (result.isSuccess) {
                    selected = emptySet()
                    batchMode = false
                    showBulk = false
                }
                result
            }
        )
    }
}

@Composable
private fun BulkEditDialog(
    dates: List<LocalDate>,
    workplaces: List<Workplace>,
    defaultJob: Long,
    existing: List<WorkShift>,
    onDismiss: () -> Unit,
    onApply: suspend (BulkPlan) -> Result<Unit>,
    onMove: suspend (ShiftMove) -> Result<Unit>
) {
    var employer by remember { mutableLongStateOf(defaultJob) }
    var kind by remember { mutableStateOf<DayType?>(DayType.WORK) }
    var start by remember { mutableStateOf("08:00") }
    var finish by remember { mutableStateOf("20:00") }
    var pay by remember(employer) {
        mutableStateOf(((workplaces.firstOrNull { it.id == employer }?.hourlyKopecks
            ?: 35_000L) / 100).toString())
    }
    var moveMode by remember { mutableStateOf(false) }
    var offsetText by remember { mutableStateOf("1") }
    var overwrite by remember { mutableStateOf(false) }
    var confirmed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("Массовое редактирование") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(7.dp)) {
                val existingDates = existing.filter { it.workplaceId == employer }.map { it.date }.toSet()
                val occupied = dates.count { it in existingDates }
                Text("Выбрано: ${dates.size}. Уже заполнено: $occupied. Свободно: ${dates.size - occupied}.",
                    color = muted, fontSize = 12.sp)
                Text("Изменяется только план выбранного работодателя; фактическое время сохраняется.", color = muted, fontSize = 12.sp)
                workplaces.forEach { workplace ->
                    FilterChip(
                        selected = employer == workplace.id,
                        onClick = { employer = workplace.id },
                        label = { Text(workplace.name) }
                    )
                }
                FilterChip(
                    selected = moveMode,
                    onClick = { moveMode = !moveMode },
                    label = { Text("↪ Перенести выбранные записи на другие даты") }
                )
                if (moveMode) OutlinedTextField(
                    value = offsetText,
                    onValueChange = { value ->
                        if (value.length <= 3 && value.all { it.isDigit() || it == '-' })
                            offsetText = value
                    },
                    label = { Text("На сколько дней перенести (−31 … +31)") },
                    supportingText = { Text("Положительное число — вперёд, отрицательное — назад") },
                    singleLine = true
                )
                if (moveMode) {
                    val offset = offsetText.toLongOrNull()?.takeIf { it in -31L..31L && it != 0L }
                    if (offset != null) {
                        val sources = dates.toSet()
                        val blocked = dates.count { val dest = it.plusDays(offset); dest !in sources && dest in existingDates }
                        Text("Нет исходных записей: ${dates.size - occupied}. Занятые даты назначения: $blocked.", color = if (blocked > 0) amber else muted, fontSize = 12.sp)
                    }
                }
                if (!moveMode) listOf(
                    DayType.WORK to "Рабочие смены",
                    DayType.OFF to "Выходные",
                    DayType.VACATION to "Отпуск",
                    DayType.SICK to "Больничный",
                    DayType.HOLIDAY to "Праздник",
                    null to "Удалить записи"
                ).forEach { (value, title) ->
                    FilterChip(selected = kind == value, onClick = { kind = value },
                        label = { Text(title) })
                }
                if (!moveMode && kind == DayType.WORK) {
                    ShiftTimeRangePickerField(
                        start=start,
                        end=finish,
                        enabled=!saving,
                        hourlyKopecks=pay.toLongOrNull()?.times(100L)
                    ) { begin,final ->
                        start=begin
                        finish=final
                    }
                    OutlinedTextField(value = pay,
                        onValueChange = { if (it.all(Char::isDigit)) pay = it.take(6) },
                        label = { Text("Ставка, ₽/ч") }, singleLine = true)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = overwrite, onCheckedChange = {
                        overwrite = it; confirmed = false
                    })
                    Text("Перезаписать существующие дни", fontSize = 12.sp)
                }
                if (overwrite) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = confirmed, onCheckedChange = { confirmed = it })
                        Text("Подтверждаю замену записей. Сделал(а) резервную копию.",
                            color = softRed, fontSize = 12.sp)
                    }
                } else Text(if (moveMode) "Все выбранные дни должны содержать записи. " +
                    "Занятые даты назначения не будут заменены без подтверждения."
                    else "Уже заполненные дни будут пропущены. " +
                        "Для удаления записей включи перезапись.",
                    color = muted, fontSize = 12.sp)
                if (error.isNotEmpty()) Text(error, color = softRed, fontSize = 12.sp)
            }
        },
        confirmButton = {
            Button(enabled = !saving && (!overwrite || confirmed) && workplaces.isNotEmpty(),
                onClick = {
                    if (moveMode) {
                        val offset = offsetText.toIntOrNull()
                        if (offset == null || offset == 0 || offset !in -31..31) {
                            error = "Укажи смещение от −31 до 31 дней, кроме нуля."
                        } else {
                            saving = true
                            scope.launch {
                                onMove(ShiftMove(employer,dates,offset,overwrite)).fold(
                                    onSuccess = { onDismiss() },
                                    onFailure = {
                                        error = it.message ?: "Не удалось перенести записи"
                                        saving = false
                                    }
                                )
                            }
                        }
                    } else {
                        val from = if (kind == DayType.WORK) parseTime(start) else 480
                        val until = if (kind == DayType.WORK) parseTime(finish) else 1200
                        val rubles = if (kind == DayType.WORK) pay.toLongOrNull() else 0L
                        if (from == null || until == null || rubles == null ||
                            rubles !in 0..100_000) {
                            error = "Проверь время и ставку."
                        } else {
                            saving = true
                            scope.launch {
                                onApply(BulkPlan(employer,dates,kind,from,until,rubles * 100,overwrite))
                                    .fold(
                                        onSuccess = { onDismiss() },
                                        onFailure = {
                                            error = it.message ?: "Не удалось изменить дни"
                                            saving = false
                                        }
                                    )
                            }
                        }
                    }
                }) {
                Text(if (saving) "Сохранение…" else "Применить")
            }
        },
        dismissButton = {
            TextButton(enabled = !saving, onClick = onDismiss) { Text("Отмена") }
        }
    )
}

/** Cross-employer overview with lightweight per-job and six-month bar summaries. */
@Composable
fun AllWorkStatisticsScreen(
    shifts: List<WorkShift>,
    sessions: List<WorkSession>,
    payments: List<WagePayment>,
    workplaces: List<Workplace>
) {
    var month by remember { mutableStateOf(YearMonth.now()) }
    val now = System.currentTimeMillis()
    val allTotals = workplaces.map { job ->
        job to actualMonthSummary(
            sessions.filter { it.workplaceId == job.id },
            payments.filter { it.workplaceId == job.id }, month, now, job
        )
    }
    val totalPay = allTotals.sumOf { it.second.earnedKopecks }
    val totalPaid = allTotals.sumOf { it.second.paidKopecks }
    val totalMinutes = allTotals.sumOf { it.second.minutes }
    val monthlyValues = (5 downTo 0).map { ago ->
        val period = month.minusMonths(ago.toLong())
        period to workplaces.sumOf { job ->
            actualMonthSummary(
                sessions.filter { it.workplaceId == job.id },
                payments.filter { it.workplaceId == job.id }, period, now, job
            ).earnedKopecks
        }
    }
    val maxValue = max(1L,monthlyValues.maxOfOrNull { it.second.coerceAtLeast(0) } ?: 1L)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(Modifier.height(6.dp))
        Text("Все места работы", fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { month = month.minusMonths(1) }) { Text("‹",color=accent,fontSize=27.sp) }
            Text(month.format(monthTitle).replaceFirstChar { it.uppercase(ru) },
                Modifier.weight(1f), textAlign=TextAlign.Center, fontWeight=FontWeight.Bold)
            TextButton(onClick = { month = month.plusMonths(1) }) { Text("›",color=accent,fontSize=27.sp) }
        }
        InsightCard("Всего начислено",moneyLabel(totalPay), accent)
        InsightCard("Фактически отработано","${totalMinutes / 60} ч ${totalMinutes % 60} мин")
        InsightCard("Выплачено",moneyLabel(totalPaid))
        InsightCard("Расчётный остаток",moneyLabel(totalPay-totalPaid))
        Text("По работодателям",fontSize=19.sp,fontWeight=FontWeight.SemiBold)
        allTotals.forEach { (job, sum) ->
            Card(colors=CardDefaults.cardColors(containerColor=card),
                modifier=Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    Text(job.name,fontWeight=FontWeight.Bold)
                    Text("${sum.completedSessions} смен · ${sum.minutes/60} ч ${sum.minutes%60} мин",
                        color=muted,fontSize=12.sp)
                    Text(moneyLabel(sum.earnedKopecks),color=accent,fontSize=21.sp,
                        fontWeight=FontWeight.Bold)
                }
            }
        }
        Text("Динамика начислений — 6 месяцев",fontSize=19.sp,fontWeight=FontWeight.SemiBold)
        Card(colors=CardDefaults.cardColors(containerColor=card)) {
            Column(Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement=Arrangement.spacedBy(11.dp)) {
                monthlyValues.forEach { (period, value) ->
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(period.format(DateTimeFormatter.ofPattern("MMM yy",ru)),
                            Modifier.width(64.dp),fontSize=12.sp,color=muted)
                        Box(Modifier.weight(1f).height(13.dp)
                            .background(AmoledPalette.Selected,RoundedCornerShape(5.dp))) {
                            if (value > 0) Box(
                                Modifier.fillMaxWidth((value.toFloat()/maxValue).coerceIn(0f,1f))
                                    .fillMaxHeight()
                                    .background(accent,RoundedCornerShape(5.dp)))
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(moneyLabel(value),fontSize=11.sp,
                            modifier=Modifier.width(96.dp),textAlign=TextAlign.End)
                    }
                }
            }
        }
        Text("Итоги суммируются по всем работодателям. Начисления остаются оценочными.",
            color=muted,fontSize=12.sp)
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun InsightCard(title: String, number: String, tint: Color = AmoledPalette.Foreground) {
    Card(modifier=Modifier.fillMaxWidth(),
        colors=CardDefaults.cardColors(containerColor=card)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(title,color=muted,fontSize=13.sp)
            Spacer(Modifier.height(6.dp))
            Text(number,color=tint,fontWeight=FontWeight.Bold,fontSize=25.sp)
        }
    }
}
