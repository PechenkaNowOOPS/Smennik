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
internal fun FinanceScreen(
    shifts: List<WorkShift>,
    sessions: List<WorkSession>,
    payments: List<WagePayment>,
    workplace: Workplace,
    isBusy: Boolean,
    onPayment: (LocalDate, Long, PaymentType, YearMonth?) -> Unit,
    onRemovePayment: (Long) -> Unit,
    onUpdateRules: suspend (Int, Int, Int) -> Result<Unit>,
    onAddTariff: suspend (TariffVersion) -> Result<Unit>,
    onUpdateGoal: suspend (Long) -> Result<Unit>
) {
    var month by remember { mutableStateOf(YearMonth.now()) }
    var addDialog by remember { mutableStateOf(false) }
    var rulesDialog by remember { mutableStateOf(false) }
    var goalDialog by remember { mutableStateOf(false) }
    var scenarioDialog by remember { mutableStateOf(false) }
    var tariffDialog by remember { mutableStateOf(false) }
    var rangeDialog by remember { mutableStateOf(false) }
    var removeDialog by remember { mutableStateOf<WagePayment?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(sessions) { while (true) { now = System.currentTimeMillis(); delay(60_000L) } }
    val planned = tariffMonthSummary(shifts, month, listOf(workplace))
    val projection = projectIncome(shifts, sessions, payments, workplace, month, now)
    val actual = projection.actual
    val monthPayments = payments.filter { it.period == month }
    val cashReceived = payments.filter { YearMonth.from(it.date) == month && (it.type == PaymentType.ADVANCE || it.type == PaymentType.SALARY) }.sumOf { it.amountKopecks }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        Text("Доходы", fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
        MonthSelector(month, onPrev = { month = month.minusMonths(1) },
            onNext = { month = month.plusMonths(1) })
        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = surface),
            shape = RoundedCornerShape(24.dp), border = BorderStroke(1.dp, AmoledPalette.Border)) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Начислено за месяц", color = textMuted, fontSize = 13.sp)
                Text(rubles(actual.earnedKopecks), fontSize = 32.sp, fontWeight = FontWeight.SemiBold)
                HorizontalDivider(color = AmoledPalette.Border)
                Text("Выплаты за расчётный месяц", color = textMuted, fontSize = 13.sp)
                Text(rubles(actual.paidKopecks), color = AmoledPalette.Positive, fontSize = 23.sp)
                val balance = projection.remainingToReceiveKopecks
                Text(if (balance < 0L) "Выплаты превышают начисления" else "Расчётный остаток",
                    color = textMuted, fontSize = 13.sp)
                Text(rubles(if (balance < 0L) -balance else balance), color = accentBlue, fontSize = 23.sp)
                Text("Начисления и отнесённые к месяцу выплаты. Фактические поступления в этом календарном месяце: ${rubles(cashReceived)}.",
                    color = textMuted, fontSize = 11.sp)
            }
        }
        MoneyCard("Плановый доход", rubles(planned.projectedKopecks))
        MoneyCard("Прогноз до конца месяца", rubles(projection.forecastKopecks), highlighted = true,
            hint = "Начислено + ${projection.futureShifts} будущих смен (${rubles(projection.futureBaseKopecks)}) + остаток текущей смены (${rubles(projection.activeRemainingKopecks)}) + остаток оклада (${rubles(projection.futureSalaryKopecks)}). Будущие доплаты и перерывы не прогнозируются.")
        if (projection.missedShifts + projection.dueShifts > 0) Text(
            "Не включены неучтённые смены: прошедшие ${projection.missedShifts}, текущие ${projection.dueShifts}. Внесите факт в графике.",
            color = AmoledPalette.Warning, fontSize = 12.sp)
        OutlinedButton(onClick = { rangeDialog = true }, modifier = Modifier.fillMaxWidth()) { Text("Отчёт за произвольный период") }
        TariffSummary(workplace, month, isBusy) { tariffDialog = true }
        OutlinedButton(onClick = { scenarioDialog = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Калькулятор зарплаты")
        }
        val goal = GoalProgress(actual.earnedKopecks,workplace.monthlyGoalKopecks)
        if (goal.hasGoal) {
            Card(colors = CardDefaults.cardColors(containerColor = surface),
                modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("ЦЕЛЬ НА МЕСЯЦ",color = textMuted,fontSize = 12.sp)
                    Text(rubles(goal.goalKopecks),fontWeight = FontWeight.Bold,fontSize = 23.sp)
                    LinearProgressIndicator(
                        progress = { (goal.progressPercent / 100f).coerceIn(0f,1f) },
                        modifier = Modifier.fillMaxWidth())
                    Text("${goal.progressPercent}% выполнено · осталось ${rubles(goal.remainingKopecks)}",
                        color=accentBlue,fontSize=13.sp)
                }
            }
        }
        OutlinedButton(onClick = { goalDialog = true },enabled = !isBusy,
            modifier = Modifier.fillMaxWidth()) {
            Text(if (goal.hasGoal) "Изменить цель по заработку" else "＋ Задать цель по заработку",
                color = accentBlue)
        }
        Text("Из чего складывается доход", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        MoneyCard("Почасовая и за смены", rubles(actual.baseKopecks - actual.salaryKopecks))
        if (actual.salaryKopecks > 0L || workplace.tariffs.any { it.salaryKopecks > 0L })
            MoneyCard("Оклад за прошедшие дни", rubles(actual.salaryKopecks), hint = "Оценка по календарным дням действия тарифа.")
        MoneyCard("Ночные часы (22:00–06:00)", rubles(actual.nightBonusKopecks),
            hint = "${actual.nightMinutes} мин · правила каждой смены")
        MoneyCard("Переработка", rubles(actual.overtimeBonusKopecks),
            hint = "${actual.overtimeMinutes} мин · порог и процент каждой смены")
        MoneyCard("Премии", rubles(actual.manualBonusesKopecks))
        MoneyCard("Удержания", rubles(actual.deductionsKopecks))
        Text("Оценка без налогов. Ночные доплаты по старым перерывам без интервалов приблизительны. Правила доплат сохраняются при создании фактической смены; изменение настроек действует на новые записи.",
            color = textMuted, fontSize = 12.sp)
        OutlinedButton(
            onClick = { rulesDialog = true }, enabled = !isBusy,
            modifier = Modifier.fillMaxWidth()
        ) { Text("⚙ Настроить доплаты", color = accentBlue) }
        Button(
            onClick = { addDialog = true }, enabled = !isBusy, modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = accentBlue, contentColor = AmoledPalette.OnAccent)
        ) { Text("+ Выплата или корректировка") }
        Text("Операции за месяц", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text("Аванс и зарплата — полученные деньги. Премия и удержание — изменения начислений.", color = textMuted, fontSize = 12.sp)
        if (monthPayments.isEmpty()) Text("Выплат пока нет", color = textMuted)
        monthPayments.forEach { entry ->
            Card(colors = CardDefaults.cardColors(containerColor = surface)) {
                Row(Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(when(entry.type) {
                            PaymentType.ADVANCE -> "Аванс"
                            PaymentType.SALARY -> "Зарплата"
                            PaymentType.BONUS -> "Премия"
                            PaymentType.DEDUCTION -> "Удержание"
                        }, fontWeight = FontWeight.Bold)
                        Text(entry.date.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")), color = textMuted)
                    }
                    Text(rubles(entry.amountKopecks), color = accentBlue)
                    TextButton(enabled = !isBusy, onClick = { removeDialog = entry }) {
                        Text("×", color = AmoledPalette.Error, fontSize = 22.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
    if (rangeDialog) RangeIncomeDialog(workplace, sessions, payments, month) { rangeDialog = false }
    if (tariffDialog) TariffEditor(workplace, onAddTariff) { tariffDialog = false }
    if (scenarioDialog) PayScenarioDialog(workplace, month, planned.hours.toLong() * 60L + planned.remainderMinutes, planned.shifts) { scenarioDialog = false }
    if (goalDialog) {
        MonthlyGoalDialog(
            currentGoal = workplace.monthlyGoalKopecks,
            isBusy = isBusy,
            onDismiss = { goalDialog = false },
            onSave = onUpdateGoal
        )
    }
    if (rulesDialog) {
        PayRulesDialog(
            workplace = workplace,
            isBusy = isBusy,
            onDismiss = { rulesDialog = false },
            onSave = onUpdateRules
        )
    }
    if (addDialog) {
        var rublesInput by remember { mutableStateOf("") }
        var type by remember { mutableStateOf(PaymentType.ADVANCE) }
        var dateText by remember { mutableStateOf(LocalDate.now().toString()) }
        var periodText by remember { mutableStateOf(month.toString()) }
        var error by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { addDialog = false },
            title = { Text("Новая операция") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = rublesInput,
                        onValueChange = { if (it.length <= 12 && it.all { c -> c.isDigit() || c == ',' || c == '.' }) rublesInput = it },
                        label = { Text("Сумма, ₽") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(value = dateText, onValueChange = { dateText = it },
                        label = { Text("Дата операции ГГГГ-ММ-ДД") }, singleLine = true)
                    OutlinedTextField(value = periodText, onValueChange = { periodText = it.take(7) },
                        label = { Text("Расчётный месяц ГГГГ-ММ") }, singleLine = true)
                    Text("Например, зарплата за ноябрь может поступить в декабре.", color = textMuted, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = type == PaymentType.ADVANCE,
                            onClick = { type = PaymentType.ADVANCE }, label = { Text("Аванс") })
                        FilterChip(selected = type == PaymentType.SALARY,
                            onClick = { type = PaymentType.SALARY }, label = { Text("Зарплата") })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = type == PaymentType.BONUS,
                            onClick = { type = PaymentType.BONUS }, label = { Text("Премия") })
                        FilterChip(selected = type == PaymentType.DEDUCTION,
                            onClick = { type = PaymentType.DEDUCTION }, label = { Text("Удержание") })
                    }
                    if (error.isNotEmpty()) Text(error, color = AmoledPalette.Error)
                }
            },
            confirmButton = {
                Button(enabled = !isBusy, onClick = {
                    val amount = parseMoneyKopecks(rublesInput)
                    val date = runCatching { LocalDate.parse(dateText) }.getOrNull()
                    val period = runCatching { YearMonth.parse(periodText) }.getOrNull()
                    if (amount == null || amount <= 0L || date == null || period == null) {
                        error = "Проверьте сумму, дату и расчётный месяц."
                    } else {
                        onPayment(date, amount, type, period)
                        addDialog = false
                    }
                }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { addDialog = false }) { Text("Отмена") } }
        )
    }
    removeDialog?.let { entry ->
        AlertDialog(
            onDismissRequest = { removeDialog = null },
            title = { Text("Удалить выплату?") },
            text = { Text("Сведения о выплате ${rubles(entry.amountKopecks)} будут удалены.") },
            confirmButton = {
                Button(enabled = !isBusy, onClick = {
                    onRemovePayment(entry.id)
                    removeDialog = null
                }) { Text("Удалить") }
            },
            dismissButton = {
                TextButton(onClick = { removeDialog = null }) { Text("Отмена") }
            }
        )
    }
}

@Composable
internal fun StatisticsScreen(
    shifts: List<WorkShift>, sessions: List<WorkSession>,
    payments: List<WagePayment>, workplace: Workplace,
    onEditCompleted: suspend (Long, Long, Long, Int) -> Result<Unit>,
    onAddHistorical: suspend (Long, Long, Long, List<WorkBreak>, Int) -> Result<Unit>,
    onConfirmAutomaticStart: suspend (Long) -> Result<Unit>,
    onEditDetailed: suspend (Long, Long, Long, Long, List<WorkBreak>, Int) -> Result<Unit>,
    onDeleteCompleted: (Long) -> Unit,
    onExportCsv: suspend (Uri, YearMonth) -> Result<Unit>
) {
    var month by remember { mutableStateOf(YearMonth.now()) }
    var editingSession by remember { mutableStateOf<WorkSession?>(null) }
    var showManualEntry by remember { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<WorkSession?>(null) }
    val context = LocalContext.current
    val exportScope = rememberCoroutineScope()
    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) exportScope.launch {
            onExportCsv(uri, month).fold(
                onSuccess = { Toast.makeText(context,"CSV-отчёт сохранён",Toast.LENGTH_SHORT).show() },
                onFailure = { Toast.makeText(context,"Ошибка CSV: ${it.message}",Toast.LENGTH_LONG).show() }
            )
        }
    }
    val plan = tariffMonthSummary(shifts, month, listOf(workplace))
    val actual = actualMonthSummary(sessions, payments, month, System.currentTimeMillis(), workplace)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Spacer(Modifier.height(8.dp))
        Text("Статистика", fontSize = 27.sp, fontWeight = FontWeight.Bold)
        MonthSelector(month, { month = month.minusMonths(1) }, { month = month.plusMonths(1) })
        Text("Рабочее время", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        MoneyCard("По графику", "${plan.hours} ч ${plan.remainderMinutes} мин")
        MoneyCard("Фактически", "${actual.minutes / 60} ч ${actual.minutes % 60} мин", highlighted = true)
        Text("Смены", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        MoneyCard("Запланировано", "${plan.shifts}")
        MoneyCard("Завершено", "${actual.completedSessions}")
        if (actual.activeSessions > 0) MoneyCard("Идёт сейчас", "${actual.activeSessions}")
        Text("Заработок", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        MoneyCard("План", rubles(plan.projectedKopecks))
        MoneyCard("Почасовая и за смены", rubles(actual.baseKopecks - actual.salaryKopecks))
        if (actual.salaryKopecks > 0L) MoneyCard("Оклад", rubles(actual.salaryKopecks))
        MoneyCard("Ночные доплаты", rubles(actual.nightBonusKopecks))
        MoneyCard("Переработки", rubles(actual.overtimeBonusKopecks))
        MoneyCard("Премии", rubles(actual.manualBonusesKopecks))
        MoneyCard("Удержания", rubles(actual.deductionsKopecks))
        MoneyCard("Итого начислено", rubles(actual.earnedKopecks), highlighted = true)
        val paidHours = actual.minutes / 60.0
        if (paidHours > 0) MoneyCard(
            "Средний доход за час",
            rubles((actual.earnedKopecks / paidHours).toLong()),
            hint = "Все начисления с учётом надбавок и премий."
        )
        val projection = projectIncome(shifts, sessions, payments, workplace, month, System.currentTimeMillis())
        MoneyCard("Прогноз на конец месяца", rubles(projection.forecastKopecks),
            hint = "Начислено, будущие смены и остаток активной смены без повторного учёта. Налоги и будущие доплаты не прогнозируются.")
        Text(
            "Фактическое время считается по запускам и завершениям таймера; перерывы исключаются. " +
                "Ночные смены учитываются по дате их начала.",
            color = textMuted, fontSize = 12.sp
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { csvLauncher.launch("smennik-${workplace.id}-${month}.csv") },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = accentBlue, contentColor = AmoledPalette.OnAccent)
        ) { Text("↓ Экспортировать месяц в CSV") }
        Text("История отработанных смен", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Button(
            onClick = { showManualEntry = true },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = accentBlue, contentColor = AmoledPalette.OnAccent)
        ) { Text("＋ Добавить пропущенную смену") }
        val completed = sessions.filter {
            !it.isRunning && YearMonth.from(it.date) == month
        }.sortedByDescending { it.startedMs }
        if (completed.isEmpty()) Text("Завершённых смен пока нет", color = textMuted)
        completed.forEach { shift ->
            val timeFormatter = DateTimeFormatter.ofPattern("dd.MM HH:mm")
            Card(modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = surface)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        Instant.ofEpochMilli(shift.startedMs).atZone(ZoneId.systemDefault())
                            .format(timeFormatter) + " — " +
                        Instant.ofEpochMilli(shift.endedMs!!).atZone(ZoneId.systemDefault())
                            .format(timeFormatter), fontWeight = FontWeight.SemiBold
                    )
                    Text("${shift.workedMinutes(System.currentTimeMillis())} мин · " +
                        rubles(shift.earnedKopecks(System.currentTimeMillis())),
                        color = textMuted, fontSize = 12.sp)
                    if (shift.automaticStartReview == AutomaticStartReview.PENDING) {
                        Text("Автозапуск · Проверьте фактическое время", color = AmoledPalette.Warning)
                    }
                    val oldMinutes = (shift.totalPausedMs -
                        shift.breaks.filterNot { it.paid }.sumOf { it.endMs-it.startMs })
                        .coerceAtLeast(0L) / 60_000L
                    if(shift.breaks.isNotEmpty() || oldMinutes>0)
                        Text("Перерывы: ${shift.breaks.size} интервалов · без времени ${oldMinutes} мин",
                            color=textMuted,fontSize=12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { editingSession = shift }) {
                            Text("Исправить", color = accentBlue)
                        }
                        TextButton(onClick = { deleteCandidate = shift }) {
                            Text("Удалить", color = AmoledPalette.Error)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
    }
    val initialDay = if (month == YearMonth.now()) LocalDate.now() else month.atDay(1)
    if (showManualEntry) {
        HistoricalWorkDialog(
            existing = null,workplace = workplace,initialDate=initialDay,
            onDismiss = { showManualEntry = false },
            onSave = { _,start,end,rate,breaks,legacy ->
                onAddHistorical(start,end,rate,breaks,legacy)
            }
        )
    }
    editingSession?.let { item ->
        HistoricalWorkDialog(
            existing=item,workplace=workplace,initialDate=item.date,
            onDismiss={editingSession=null},
            onConfirmAutomaticStart = onConfirmAutomaticStart,
            onSave={ session,start,end,rate,breaks,legacy ->
                onEditDetailed(session!!.id,start,end,rate,breaks,legacy)
            }
        )
    }
    deleteCandidate?.let { item ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("Удалить учтённую смену?") },
            text = { Text("Это удалит только фактический учёт времени, не план в календаре.") },
            confirmButton = {
                Button(onClick = {
                    onDeleteCompleted(item.id)
                    deleteCandidate = null
                }) { Text("Удалить") }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) { Text("Отмена") }
            }
        )
    }
}


@Composable
private fun CompletedSessionDialog(
    session: WorkSession,
    onDismiss: () -> Unit,
    onSave: suspend (Long, Long, Long, Int) -> Result<Unit>
) {
    val zone = ZoneId.systemDefault()
    val format = remember { DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm") }
    var start by remember(session.id) {
        mutableStateOf(Instant.ofEpochMilli(session.startedMs).atZone(zone).format(format))
    }
    var end by remember(session.id) {
        mutableStateOf(Instant.ofEpochMilli(session.endedMs!!).atZone(zone).format(format))
    }
    var pause by remember(session.id) { mutableStateOf((session.totalPausedMs / 60_000).toString()) }
    var error by remember(session.id) { mutableStateOf("") }
    var saving by remember(session.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("Исправить отработанную смену") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ShiftDateTimePickerField("Начало смены", start, !saving) { start = it }
                ShiftDateTimePickerField("Завершение смены", end, !saving) { end = it }
                OutlinedTextField(value = pause,
                    onValueChange = { if (it.all(Char::isDigit)) pause = it.take(4) },
                    label = { Text("Неоплачиваемые перерывы, мин") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text("Сохраняется фактическая история, график не меняется.",
                    fontSize = 12.sp, color = textMuted)
                if (error.isNotEmpty()) Text(error, color = AmoledPalette.Error)
            }
        },
        confirmButton = {
            Button(enabled = !saving, onClick = {
                val first = runCatching {
                    LocalDateTime.parse(start, format).atZone(zone).toInstant().toEpochMilli()
                }.getOrNull()
                val last = runCatching {
                    LocalDateTime.parse(end, format).atZone(zone).toInstant().toEpochMilli()
                }.getOrNull()
                val breaks = pause.toIntOrNull()
                if (first == null || last == null || breaks == null ||
                    first <= 0 || last <= first || last - first > 48L * 60 * 60 * 1000 ||
                    breaks < 0 || breaks.toLong() * 60_000 >= last - first) {
                    error = "Проверьте даты, длительность (до 48 ч) и перерывы."
                } else {
                    saving = true
                    scope.launch {
                        onSave(session.id,first,last,breaks).fold(
                            onSuccess = { onDismiss() },
                            onFailure = {
                                error = it.message ?: "Ошибка сохранения"
                                saving = false
                            }
                        )
                    }
                }
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text("Отмена") } }
    )
}

@Composable
private fun MonthSelector(month: YearMonth, onPrev: () -> Unit, onNext: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onPrev) { Text("‹", color = accentBlue, fontSize = 28.sp) }
        Text(month.format(monthFormatter).replaceFirstChar { it.uppercase(russian) },
            Modifier.weight(1f), textAlign = TextAlign.Center,
            fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        TextButton(onClick = onNext) { Text("›", color = accentBlue, fontSize = 28.sp) }
    }
}



@Composable
private fun MonthlyGoalDialog(
    currentGoal: Long,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSave: suspend (Long) -> Result<Unit>
) {
    var rublesInput by remember(currentGoal) { mutableStateOf((currentGoal / 100L).toString()) }
    var error by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("Финансовая цель") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Укажи, сколько планируешь заработать в месяц на этой работе. " +
                    "Цель сохраняется в базе и резервной копии.", color = textMuted)
                OutlinedTextField(
                    value = rublesInput,
                    onValueChange = { if (it.length <= 9 && it.all(Char::isDigit)) rublesInput = it },
                    label = { Text("Цель за месяц, ₽") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                Text("Значение 0 отключает отслеживание цели.",
                    color = textMuted,fontSize = 12.sp)
                if (error.isNotEmpty()) Text(error,color = AmoledPalette.Error)
            }
        },
        confirmButton = {
            Button(enabled = !isBusy && !saving, onClick = {
                val value = rublesInput.toLongOrNull()
                if (value == null || value !in 0L..100_000_000L) {
                    error = "Укажи число от 0 до 100 000 000."
                } else {
                    saving = true
                    scope.launch {
                        onSave(value * 100L).fold(
                            onSuccess = { onDismiss() },
                            onFailure = { error = it.message ?: "Ошибка сохранения"; saving = false }
                        )
                    }
                }
            }) { Text(if (saving) "Сохранение…" else "Сохранить") }
        },
        dismissButton = {
            TextButton(enabled = !saving,onClick = onDismiss) { Text("Отмена") }
        }
    )
}

@Composable
private fun PayRulesDialog(
    workplace: Workplace,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSave: suspend (Int, Int, Int) -> Result<Unit>
) {
    var night by remember(workplace.id) { mutableStateOf(workplace.nightBonusPercent.toString()) }
    var overtime by remember(workplace.id) { mutableStateOf(workplace.overtimeBonusPercent.toString()) }
    var afterHours by remember(workplace.id) {
        mutableStateOf(workplace.overtimeAfterMinutes.div(60).toString())
    }
    var error by remember(workplace.id) { mutableStateOf("") }
    var saving by remember(workplace.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!saving && !isBusy) onDismiss() },
        title = { Text("Правила начислений") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Место работы: ${workplace.name}", fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = night,
                    onValueChange = { if (it.all(Char::isDigit)) night = it.take(3) },
                    label = { Text("Ночная надбавка, %") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                OutlinedTextField(
                    value = overtime,
                    onValueChange = { if (it.all(Char::isDigit)) overtime = it.take(3) },
                    label = { Text("Надбавка за переработку, %") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                OutlinedTextField(
                    value = afterHours,
                    onValueChange = { if (it.all(Char::isDigit)) afterHours = it.take(2) },
                    label = { Text("Переработка после, часов за смену") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                Text(
                    "Ночь: с 22:00 до 06:00. Надбавки суммируются. Паузы в ночное время " +
                        "оцениваются пропорционально общей длительности перерывов. " +
                        "Новые правила применяются только к новым фактическим сменам. При ручном внесении старой смены используются текущие настройки. Проверьте правила вашего договора.",
                    color = textMuted, fontSize = 12.sp
                )
                if (error.isNotEmpty()) Text(error, color = AmoledPalette.Error, fontSize = 12.sp)
            }
        },
        confirmButton = {
            Button(enabled = !saving && !isBusy, onClick = {
                val n = night.toIntOrNull()
                val o = overtime.toIntOrNull()
                val h = afterHours.toIntOrNull()
                if (n == null || o == null || h == null ||
                    n !in 0..200 || o !in 0..200 || h !in 1..24) {
                    error = "Доплаты должны быть от 0 до 200%, а порог — от 1 до 24 часов."
                } else {
                    saving = true
                    scope.launch {
                        onSave(n, o, h * 60).fold(
                            onSuccess = { onDismiss() },
                            onFailure = {
                                error = "Не удалось сохранить: ${it.message ?: "ошибка базы данных"}"
                                saving = false
                            }
                        )
                    }
                }
            }) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(enabled = !saving && !isBusy, onClick = onDismiss) { Text("Отмена") }
        }
    )
}

@Composable
private fun MoneyCard(label: String, value: String, highlighted: Boolean = false, hint: String? = null) {
    Card(colors = CardDefaults.cardColors(containerColor = surface), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(label, color = textMuted, fontSize = 13.sp)
            Text(value, color = if (highlighted) accentBlue else AmoledPalette.Foreground,
                fontWeight = FontWeight.Bold, fontSize = 25.sp)
            if (hint != null) Text(hint, color = textMuted, fontSize = 12.sp)
        }
    }
}
