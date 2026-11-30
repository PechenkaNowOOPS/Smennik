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
internal fun TodayScreen(
    shifts: List<WorkShift>,
    sessions: List<WorkSession>,
    payments: List<WagePayment>,
    isBusy: Boolean,
    defaultRate: Long,
    workplace: Workplace,
    activeElsewhere: Boolean,
    automaticStartEnabled: Boolean,
    onConfirmAutomaticStart: suspend (Long) -> Result<Unit>,
    onEditActual: suspend (Long, Long, Long, Long, List<WorkBreak>, Int) -> Result<Unit>,
    onAddActual: suspend (Long, Long, Long, List<WorkBreak>, Int) -> Result<Unit>,
    onStartWork: (LocalDate, Long) -> Unit,
    onTogglePause: (Long) -> Unit,
    onFinishWork: (Long) -> Unit,
    onEdit: (LocalDate) -> Unit,
    onRepeatShift: (WorkShift) -> Unit,
    onCalendar: () -> Unit,
    onPattern: () -> Unit
) {
    val activeSession = sessions.firstOrNull { it.isRunning }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // The timer shows seconds while a session runs and updates the date otherwise.
    // Timestamp arithmetic uses persisted times and survives background/force-stop.
    LaunchedEffect(activeSession?.id, activeSession?.isPaused) {
        nowMs = System.currentTimeMillis()
        while (true) {
            delay(1000L)
            nowMs = System.currentTimeMillis()
        }
    }
    val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs),ZoneId.systemDefault())
    val today = now.toLocalDate()
    val todayEntry = shifts.firstOrNull { it.date == today }
    val previousWorkShift = shifts.filter { it.type == DayType.WORK && it.date.isBefore(today) }
        .maxByOrNull { it.date }
    var repeatCandidate by remember { mutableStateOf<WorkShift?>(null) }
    val active = activeShiftAt(shifts, now)
    val todayShift = todayEntry?.takeIf { it.type == DayType.WORK }
    val currentShift = active ?: todayShift
    val workday = workdaySnapshot(shifts, sessions, nowMs, ZoneId.systemDefault())
    val nextShift = workday.next
    var finishCandidate by remember { mutableStateOf<Long?>(null) }
    var editingActual by remember { mutableStateOf<Long?>(null) }
    var manualDate by remember { mutableStateOf<LocalDate?>(null) }
    val summary = tariffMonthSummary(shifts, YearMonth.from(today), listOf(workplace))
    val actualSummary = actualMonthSummary(sessions, payments, YearMonth.from(today),
        nowMs,workplace)
    val notificationContext = LocalContext.current
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            runCatching { WorkdayNotifications.sync(notificationContext) }
        }
    }
    val goal = workplace.monthlyGoalKopecks

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(10.dp))
        Text(today.format(dayFormatter).replaceFirstChar { it.uppercase(russian) }, color = textMuted, fontSize = 13.sp)
        Text("Сегодня", fontSize = 34.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1).sp)
        Spacer(Modifier.height(14.dp))

        Card(
            colors = CardDefaults.cardColors(containerColor = surface),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            border = BorderStroke(1.dp, AmoledPalette.Border)
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Рабочее время", color = textMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                if (activeSession == null) {
                    val completed = workday.completed
                    Text(when (workday.phase) {
                        WorkdayPhase.WAITING -> "До начала смены"
                        WorkdayPhase.DUE -> "Пора начинать"
                        WorkdayPhase.COMPLETED -> "Смена завершена"
                        WorkdayPhase.MISSED -> "Смена не учтена"
                        WorkdayPhase.REST -> when (todayEntry?.type) {
                            DayType.VACATION -> "Отпуск"
                            DayType.SICK -> "Больничный"
                            DayType.HOLIDAY -> "Праздничный день"
                            else -> "Сегодня выходной"
                        }
                        else -> "Смена не запланирована"
                    }, fontWeight = FontWeight.SemiBold, fontSize = 24.sp)
                    workday.secondsUntilStart?.let {
                        Text(formatClockDuration(it), color = accentBlue, fontSize = 34.sp,
                            fontFamily = FontFamily.Monospace)
                    }
                    if (workday.phase == WorkdayPhase.COMPLETED && completed != null) {
                        Text(rubles(completed.earnedKopecks(nowMs)), color = AmoledPalette.Positive,
                            fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
                        val minutes = completed.workedMinutes(nowMs)
                        Text("Отработано: ${minutes / 60} ч ${minutes % 60} мин", color = textMuted)
                        Text("Основное начисление по тарифу; доплаты и выплаты — в доходах.", color = textMuted, fontSize = 12.sp)
                        if (completed.automaticStartReview == AutomaticStartReview.PENDING) {
                            Text("Автозапуск · Проверьте фактическое время", color = AmoledPalette.Warning)
                        }
                        OutlinedButton(onClick = { editingActual = completed.id },
                            enabled = !isBusy, modifier = Modifier.fillMaxWidth()) { Text("Проверить и исправить время") }
                    } else if (workday.phase == WorkdayPhase.MISSED) {
                        Text("Плановое время прошло. Фактические часы можно добавить вручную.", color = textMuted)
                        OutlinedButton(onClick = { manualDate = workday.planned?.date ?: today },
                            enabled = !isBusy, modifier = Modifier.fillMaxWidth()) { Text("Внести фактическую смену") }
                    } else if (workday.phase == WorkdayPhase.WAITING || workday.phase == WorkdayPhase.DUE) {
                        Text(if (automaticStartEnabled) "Автозапуск включён. Android может задерживать фоновый запуск."
                            else "Автозапуск отключён. Начните смену вручную.", color = textMuted, fontSize = 13.sp)
                    }
                    nextShift?.takeIf { workday.phase != WorkdayPhase.WAITING }?.let {
                        Text("Следующая смена: ${it.date.format(dayFormatter)}, ${displayTime(it.startMinutes)}",
                            color = textMuted, fontSize = 13.sp)
                    }
                    Button(
                        enabled = !isBusy && !activeElsewhere,
                        onClick = { val plan = currentShift?.takeUnless { workday.phase == WorkdayPhase.COMPLETED || workday.phase == WorkdayPhase.MISSED }
                            onStartWork(plan?.date ?: today, plan?.hourlyKopecks ?: defaultRate) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = accentBlue, contentColor = AmoledPalette.OnAccent)
                    ) { Text(when (workday.phase) {
                        WorkdayPhase.WAITING -> "Начать раньше"
                        WorkdayPhase.COMPLETED, WorkdayPhase.REST, WorkdayPhase.MISSED -> "Начать новую смену"
                        else -> "Начать рабочую смену"
                    }) }
                    if (activeElsewhere) Text(
                        "Сначала завершите активную смену на другом месте работы.",
                        color = AmoledPalette.Warning, fontSize = 12.sp)
                    if (currentShift == null) Text(
                        "Без графика используется ставка выбранного места работы.",
                        color = textMuted, fontSize = 12.sp)
                } else {
                    Text(when (workday.phase) { WorkdayPhase.PAUSED -> "● ПЕРЕРЫВ"; WorkdayPhase.OVERTIME -> "● СВЕРХ ГРАФИКА"; else -> "● СМЕНА ИДЁТ" },
                        color = if (activeSession.isPaused) AmoledPalette.Warning else accentBlue,
                        fontWeight = FontWeight.Bold)
                    val countedMs = (nowMs - activeSession.startedMs -
                        activeSession.totalPausedMs -
                        (activeSession.pauseStartedMs?.let { nowMs - it } ?: 0L))
                        .coerceAtLeast(0L)
                    val workedSeconds = countedMs / 1000L
                    val mins = workedSeconds / 60L
                    val matchingPlan = plannedShiftForSession(shifts, activeSession)
                    val progress = matchingPlan?.let {
                        (mins.toFloat() / it.durationMinutes.coerceAtLeast(1)).coerceIn(0f, 1f)
                    }
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(208.dp), contentAlignment = Alignment.Center) {
                            if (progress != null) {
                                CircularProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier.fillMaxSize(),
                                    color = accentBlue, trackColor = AmoledPalette.Border,
                                    strokeWidth = 6.dp
                                )
                            } else {
                                val ringBorder = AmoledPalette.Border
                                Canvas(Modifier.fillMaxSize()) {
                                    drawCircle(ringBorder, radius = size.minDimension / 2 - 3.dp.toPx(),
                                        style = Stroke(width = 2.dp.toPx()))
                                }
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("%02d:%02d:%02d".format(workedSeconds / 3600L,
                                    (workedSeconds / 60L) % 60L, workedSeconds % 60L),
                                    fontSize = 30.sp, fontFamily = FontFamily.Monospace,
                                    color = AmoledPalette.Foreground, fontWeight = FontWeight.Medium)
                                Text("Отработано", color = textMuted, fontSize = 12.sp)
                            }
                        }
                    }
                    Text("Начало: ${Instant.ofEpochMilli(activeSession.startedMs)
                        .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd.MM HH:mm"))}",
                        color = textMuted, fontSize = 12.sp)
                    if (activeSession.automaticStartReview == AutomaticStartReview.PENDING) {
                        Text("Автозапуск по графику · Время можно проверить после смены",
                            color = AmoledPalette.Warning, fontSize = 12.sp)
                    }
                    Surface(color = AmoledPalette.Raised, shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Text("Заработано за смену", color = textMuted, fontSize = 12.sp)
                            Text(rubles(activeSession.earnedKopecks(nowMs)), color = AmoledPalette.Positive,
                                fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (matchingPlan != null) {
                        val countdown = shiftEndCountdown(
                            matchingPlan, nowMs, ZoneId.systemDefault()
                        )!!
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = graphite,
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    if (countdown.isFinishedBySchedule)
                                        "ВРЕМЯ СМЕНЫ ПО ГРАФИКУ ВЫШЛО"
                                    else "ДО КОНЦА СМЕНЫ",
                                    color = if (countdown.isFinishedBySchedule)
                                        AmoledPalette.Warning else textMuted,
                                    fontSize = 12.sp, fontWeight = FontWeight.Bold
                                )
                                Text(
                                    formatClockDuration(
                                        if (countdown.isFinishedBySchedule)
                                            countdown.overdueSeconds else countdown.remainingSeconds
                                    ),
                                    color = if (countdown.isFinishedBySchedule)
                                        AmoledPalette.Warning else accentBlue,
                                    fontSize = 26.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    if (countdown.isFinishedBySchedule)
                                        "Сверх времени по графику"
                                    else "До ${displayTime(matchingPlan.endMinutes)}" +
                                        if (matchingPlan.endsAt.toLocalDate() != matchingPlan.date)
                                            " следующего дня" else "",
                                    color = textMuted, fontSize = 12.sp
                                )
                                if (activeSession.isPaused) {
                                    Text(
                                        "Перерыв не сдвигает окончание смены по графику.",
                                        color = textMuted, fontSize = 12.sp
                                    )
                                }
                            }
                        }

                        val limit = matchingPlan.durationMinutes.toLong()
                        LinearProgressIndicator(
                            progress = { (mins.toFloat() / limit.coerceAtLeast(1)).coerceIn(0f,1f) },
                            modifier = Modifier.fillMaxWidth(),
                            color = accentBlue
                        )
                        val diff = mins - limit
                        Text(
                            "План: ${limit / 60} ч ${limit % 60} мин · " +
                                if (diff >= 0L) "Переработка: ${diff} мин"
                                else "Осталось по плану: ${-diff} мин",
                            color = if (diff > 0) AmoledPalette.Warning else textMuted,
                            fontSize = 12.sp
                        )
                    }
                    val breakTime = activeSession.totalPausedMs +
                        (activeSession.pauseStartedMs?.let { nowMs - it } ?: 0L)
                    Text("Неоплачиваемые перерывы: ${breakTime / 60_000} мин",
                        color = textMuted, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = !isBusy,
                            onClick = { onTogglePause(activeSession.id) },
                            modifier = Modifier.weight(1f)) {
                            Text(if (activeSession.isPaused) "Продолжить" else "Перерыв", color = accentBlue)
                        }
                        Button(enabled = !isBusy,
                            onClick = { finishCandidate = activeSession.id },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = accentBlue, contentColor = AmoledPalette.OnAccent)
                        ) { Text("Завершить") }
                    }
                    if (!WorkdayNotifications.allowed(notificationContext) &&
                        Build.VERSION.SDK_INT >= 33) {
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                notificationPermissionLauncher.launch(
                                    Manifest.permission.POST_NOTIFICATIONS
                                )
                            }
                        ) { Text("Разрешить управление через уведомления", color = accentBlue) }
                    } else Text(
                        "Пауза, продолжение и завершение доступны из уведомления Android.",
                        color = textMuted,fontSize = 12.sp
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Card(colors = CardDefaults.cardColors(containerColor = surface), shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text(
                    when {
                        active != null && active.date.isBefore(today) -> "●  ПРОДОЛЖАЕТСЯ НОЧНАЯ СМЕНА"
                        currentShift != null -> "●  СЕГОДНЯ РАБОТА"
                        todayEntry?.type == DayType.OFF -> "●  СЕГОДНЯ ВЫХОДНОЙ"
                        todayEntry?.type == DayType.VACATION -> "●  ОТПУСК"
                        todayEntry?.type == DayType.SICK -> "●  БОЛЬНИЧНЫЙ"
                        todayEntry?.type == DayType.HOLIDAY -> "●  ПРАЗДНИК"
                        else -> "●  ГРАФИК НЕ ЗАДАН"
                    },
                    color = if (currentShift != null) accentBlue else textMuted,
                    fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Text(
                    when {
                        currentShift != null -> "${displayTime(currentShift.startMinutes)} — ${displayTime(currentShift.endMinutes)}"
                        todayEntry?.type == DayType.OFF -> "Свободный день"
                        todayEntry?.type == DayType.VACATION -> "Отпуск"
                        todayEntry?.type == DayType.SICK -> "Больничный"
                        todayEntry?.type == DayType.HOLIDAY -> "Праздничный день"
                        else -> "Нет записи на сегодня"
                    },
                    fontSize = 26.sp, fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    when {
                        currentShift != null -> "${currentShift.durationMinutes / 60} ч ${currentShift.durationMinutes % 60} мин · прогноз ${rubles(currentShift.projectedWithTariff(workplace))}"
                        nextShift != null -> "Следующая смена ${nextShift.date.format(dayFormatter)}"
                        else -> "Добавь смену или создай рабочий график"
                    }, color = textMuted
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { onEdit(currentShift?.date ?: today) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (currentShift == null) "+ Добавить смену" else "Изменить смену") }
            }
        }

        if (todayEntry == null && previousWorkShift != null) {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                modifier = Modifier.fillMaxWidth(),
                enabled = !isBusy,
                onClick = { repeatCandidate = previousWorkShift }) {
                Text("↻ Повторить последнюю смену на сегодня", color = accentBlue)
            }
        }
        Spacer(Modifier.height(16.dp))
        Spacer(Modifier.height(24.dp))
        Text("Этот месяц", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = surface),
            border = BorderStroke(1.dp, AmoledPalette.Border)) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Фактически заработано", color = textMuted, fontSize = 13.sp)
                Text(rubles(actualSummary.earnedKopecks), color = AmoledPalette.Foreground,
                    fontWeight = FontWeight.SemiBold, fontSize = 34.sp)
                Text("${actualSummary.completedSessions} завершённых смен · ${actualSummary.minutes / 60} ч ${actualSummary.minutes % 60} мин",
                    color = textMuted, fontSize = 12.sp)
                HorizontalDivider(color = AmoledPalette.Border)
                Text("Прогноз по графику", color = textMuted, fontSize = 12.sp)
                Text(rubles(summary.projectedKopecks), color = accentBlue,
                    fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
                val earnedDiff = actualSummary.earnedKopecks - summary.projectedKopecks
                Text(if (earnedDiff >= 0) "Отклонение: +${rubles(earnedDiff)}"
                    else "Отклонение: −${rubles(-earnedDiff)}", color = textMuted, fontSize = 12.sp)
                Text("Без вычета выплат из прогноза", color = textMuted, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Metric("Смены по плану", summary.shifts.toString(), Modifier.weight(1f))
            Metric("Часы по плану", "${summary.hours} ч ${summary.remainderMinutes} мин", Modifier.weight(1f))
        }
        if (goal > 0L) {
            Spacer(Modifier.height(12.dp))
            Card(colors = CardDefaults.cardColors(containerColor = surface),
                modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("ЦЕЛЬ НА МЕСЯЦ", color = textMuted, fontSize = 12.sp)
                    val progress = GoalProgress(actualSummary.earnedKopecks,goal)
                    Text("${progress.progressPercent}% · осталось ${rubles(progress.remainingKopecks)}",
                        color = accentBlue, fontWeight = FontWeight.Bold)
                    LinearProgressIndicator(
                        progress = { (progress.progressPercent / 100f).coerceIn(0f,1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Text("Следующие 7 дней", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        val upcoming = shifts.filter {
            it.type == DayType.WORK && !it.date.isBefore(today) && !it.date.isAfter(today.plusDays(6))
        }.sortedBy { it.date }
        if (upcoming.isEmpty()) {
            Text("Рабочих смен на ближайшую неделю нет.", color = textMuted, fontSize = 13.sp)
        }
        upcoming.forEach { shift ->
            Card(
                modifier = Modifier.fillMaxWidth().padding(bottom = 7.dp).clickable { onEdit(shift.date) },
                colors = CardDefaults.cardColors(containerColor = surface)
            ) {
                Row(Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text(shift.date.format(DateTimeFormatter.ofPattern("EEE, d MMM", russian)),
                            fontWeight = FontWeight.SemiBold)
                        Text("${displayTime(shift.startMinutes)} — ${displayTime(shift.endMinutes)}",
                            color = textMuted, fontSize = 13.sp)
                    }
                    Text(rubles(shift.projectedWithTariff(workplace)), color = accentBlue, fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onPattern, modifier = Modifier.fillMaxWidth()) {
            Text("Создать график")
        }
        TextButton(onClick = onCalendar, modifier = Modifier.fillMaxWidth()) {
            Text("Открыть календарь")
        }
        Spacer(Modifier.height(16.dp))
    }
    finishCandidate?.let { id ->
        sessions.firstOrNull { it.id == id && it.isRunning }?.let { session ->
            val minutes = session.workedMinutes(nowMs)
            AlertDialog(onDismissRequest = { finishCandidate = null },
                title = { Text("Завершить смену?") },
                text = { Text("Отработано: ${minutes / 60} ч ${minutes % 60} мин. Основное начисление после завершения: ${rubles(session.earnedKopecks(nowMs) + if (session.workedMillis(nowMs)>0L) session.fixedPayKopecks else 0L)}. Проверьте фактическое время; после завершения его можно исправить.") },
                confirmButton = { Button(enabled = !isBusy, onClick = {
                    finishCandidate = null
                    onFinishWork(id)
                }) { Text("Подтвердить") } },
                dismissButton = { TextButton(onClick = { finishCandidate = null }) { Text("Продолжить работу") } })
        }
    }
    manualDate?.let { date ->
        HistoricalWorkDialog(existing = null, workplace = workplace, initialDate = date,
            onDismiss = { manualDate = null },
            onSave = { _, start, end, rate, breaks, legacy -> onAddActual(start, end, rate, breaks, legacy) })
    }
    editingActual?.let { id ->
        sessions.firstOrNull { it.id == id && !it.isRunning }?.let { item ->
            HistoricalWorkDialog(existing = item, workplace = workplace, initialDate = item.date,
                onDismiss = { editingActual = null },
                onConfirmAutomaticStart = onConfirmAutomaticStart,
                onSave = { _, start, end, rate, breaks, legacy ->
                    onEditActual(id, start, end, rate, breaks, legacy)
                })
        }
    }
    repeatCandidate?.let { source ->
        AlertDialog(
            onDismissRequest = { repeatCandidate = null },
            title = { Text("Повторить смену?") },
            text = {
                Text("Добавить рабочий день на ${today.format(dayFormatter)} " +
                    "с ${displayTime(source.startMinutes)} до ${displayTime(source.endMinutes)} " +
                    "по ставке ${rubles(source.hourlyKopecks)} в час?")
            },
            confirmButton = {
                Button(onClick = {
                    onRepeatShift(source.copy(date = today, origin = ShiftOrigin.MANUAL))
                    repeatCandidate = null
                }) { Text("Добавить") }
            },
            dismissButton = {
                TextButton(onClick = { repeatCandidate = null }) { Text("Отмена") }
            }
        )
    }
}

