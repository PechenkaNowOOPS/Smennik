package ru.smennik.app.ui

import android.net.Uri
import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.smennik.app.reminders.ShiftReminders
import ru.smennik.app.reminders.AutomaticShiftStartScheduler
import ru.smennik.app.reminders.PaydayReminders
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
import androidx.compose.ui.graphics.toArgb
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
fun SmennikApp(
    state: ShiftUiState,
    onRetryLoad: () -> Unit,
    onAutomaticStart: () -> Unit,
    onSave: suspend (WorkShift) -> Result<Unit>,
    onRemove: suspend (LocalDate, Long) -> Result<Unit>,
    onPattern: suspend (LocalDate, WorkPattern, Int, Int, Long, Boolean, Long) -> Result<Unit>,
    onCustomPattern: suspend (LocalDate, String, Int, Int, Long, Boolean, Long) -> Result<Unit>,
    onBulkPlan: suspend (BulkPlan) -> Result<Unit>,
    onBulkMove: suspend (ShiftMove) -> Result<Unit>,
    onAddWorkplace: suspend (String, Long, Long) -> Result<Unit>,
    onAddPerson: suspend (String) -> Result<Unit>,
    onRenamePerson: suspend (Long, String) -> Result<Unit>,
    onUpdatePayRules: suspend (Long, Int, Int, Int) -> Result<Unit>,
    onAddTariff: suspend (Long, TariffVersion) -> Result<Unit>,
    onUpdateMonthlyGoal: suspend (Long, Long) -> Result<Unit>,
    onExportBackup: suspend (Uri) -> Result<Unit>,
    onImportBackup: suspend (Uri) -> Result<Int>,
    onStartWork: suspend (LocalDate, Long, Long) -> Result<Unit>,
    onTogglePause: suspend (Long) -> Result<Unit>,
    onFinishWork: suspend (Long) -> Result<Unit>,
    onPayment: suspend (LocalDate, Long, PaymentType, Long, YearMonth?) -> Result<Unit>,
    onRemovePayment: suspend (Long) -> Result<Unit>,
    onEditFinishedSession: suspend (Long, Long, Long, Int) -> Result<Unit>,
    onAddHistoricalSession: suspend (Long, Long, Long, Long, List<WorkBreak>, Int) -> Result<Unit>,
    onConfirmAutomaticStart: suspend (Long) -> Result<Unit>,
    onEditDetailedSession: suspend (Long, Long, Long, Long, List<WorkBreak>, Int) -> Result<Unit>,
    onDeleteFinishedSession: suspend (Long) -> Result<Unit>,
    onExportCsv: suspend (Uri, Long, YearMonth) -> Result<Unit>
) {
    var routeName by rememberSaveable { mutableStateOf(AppRoute.TODAY.name) }
    var profileReturnName by rememberSaveable { mutableStateOf(AppRoute.TODAY.name) }
    val route = AppRoute.restore(routeName)
    fun navigate(target: AppRoute) { routeName = target.name }
    fun openProfile() {
        if (route != AppRoute.PROFILE) { profileReturnName = route.name; navigate(AppRoute.PROFILE) }
    }
    androidx.activity.compose.BackHandler(enabled = route != AppRoute.TODAY) {
        navigate(backDestination(route, AppRoute.restore(profileReturnName)))
    }
    var editing by remember { mutableStateOf<LocalDate?>(null) }
    var showPatterns by remember { mutableStateOf(false) }
    var patternAnchor by remember { mutableStateOf(LocalDate.now()) }
    var restoreUri by remember { mutableStateOf<Uri?>(null) }
    var restoreError by remember { mutableStateOf<String?>(null) }
    var showAbout by remember { mutableStateOf(false) }
    var showReminders by remember { mutableStateOf(false) }
    var showAddWorkplace by remember { mutableStateOf(false) }
    var showAddPerson by remember { mutableStateOf(false) }
    var showRenamePerson by remember { mutableStateOf(false) }
    val localContext = LocalContext.current
    var appearance by remember { mutableStateOf(readAppearance(localContext)) }
    val colors = appearanceColors(appearance)
    val backupPrefs = localContext.getSharedPreferences("smennik_backup_status",0)
    var lastExport by remember { mutableLongStateOf(backupPrefs.getLong("last_export",0L)) }
    SideEffect {
        (localContext as? android.app.Activity)?.window?.let { window ->
            androidx.core.view.WindowCompat.getInsetsController(window,window.decorView).apply {
                isAppearanceLightStatusBars = appearance.light
                isAppearanceLightNavigationBars = appearance.light
            }
            window.statusBarColor = colors.background.toArgb()
            window.navigationBarColor = colors.background.toArgb()
        }
    }
    var automationRevision by remember { mutableIntStateOf(0) }
    var automaticStartSaving by remember { mutableStateOf(false) }
    val personPrefs = localContext.getSharedPreferences("smennik_selected_person",0)
    var selectedPersonId by remember {
        mutableLongStateOf(personPrefs.getLong("person_id",1L))
    }
    var selectedWorkplaceId by rememberSaveable { mutableLongStateOf(1L) }
    var editingWorkplaceId by remember { mutableLongStateOf(1L) }
    val workspace = remember(state, selectedPersonId, selectedWorkplaceId, route) {
        projectWorkspace(state, selectedPersonId, selectedWorkplaceId, route)
    }
    val selectedPerson = workspace.selectedPerson
    val automaticStartEnabled = remember(selectedPerson.id, automationRevision) { AutomaticShiftStartScheduler.enabledForPerson(localContext,selectedPerson.id) }
    val personWorkplaces = workspace.personWorkplaces
    val selectedWorkplace = workspace.selectedWorkplace
    val selectedId = workspace.selectedId
    val personShifts = workspace.personShifts
    val personSessions = workspace.personSessions
    val personPayments = workspace.personPayments
    val shiftsOfJob = workspace.shiftsOfJob
    val sessionsOfJob = workspace.sessionsOfJob
    val paymentsOfJob = workspace.paymentsOfJob
    // If the application stays open across the scheduled start time, refresh
    // the persisted timer immediately instead of relying on a background alarm.
    LaunchedEffect(state.shifts, state.sessions, state.isLoading, state.loadingError, state.workplaces, automationRevision) {
        if (!state.isLoading && state.loadingError == null) {
            val untilStart = millisUntilNextAutomaticStart(
                AutomaticShiftStartScheduler.eligible(localContext,state.shifts,state.workplaces), state.sessions, System.currentTimeMillis(), ZoneId.systemDefault()
            )
            if (untilStart != null) {
                delay(untilStart)
                onAutomaticStart()
            }
        }
    }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var paydayEnabled by remember { mutableStateOf(PaydayReminders.enabled(localContext)) }
    var paydaySaving by remember { mutableStateOf(false) }
    fun configurePayday(value: Boolean) {
        paydaySaving = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { PaydayReminders.configure(localContext,value) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { snackbarHostState.showSnackbar("Не удалось настроить выплаты: ${e.message ?: "ошибка"}") }
            finally {
                paydayEnabled = PaydayReminders.enabled(localContext)
                paydaySaving = false
            }
        }
    }
    val paydayPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) configurePayday(true)
        else scope.launch { snackbarHostState.showSnackbar("Уведомления не разрешены Android.") }
    }
    fun launchOperation(action: suspend () -> Result<Unit>) {
        scope.launch {
            action().fold(
                onSuccess = { snackbarHostState.showSnackbar("Изменения сохранены.") },
                onFailure = { snackbarHostState.showSnackbar("Не удалось сохранить: ${it.message ?: "ошибка"}") }
            )
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) scope.launch {
            onExportBackup(uri).fold(
                onSuccess = {
                    lastExport = System.currentTimeMillis()
                    backupPrefs.edit().putLong("last_export",lastExport).apply()
                    snackbarHostState.showSnackbar("Резервная копия сохранена.")
                },
                onFailure = { snackbarHostState.showSnackbar("Не удалось сохранить копию: ${it.message ?: "ошибка файла"}") }
            )
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            restoreUri = uri
            restoreError = null
        }
    }

    val baseScheme = if (appearance.light) lightColorScheme() else darkColorScheme()
    val scheme = baseScheme.copy(primary = colors.accent, onPrimary = colors.onAccent,
        background = colors.background, onBackground = colors.foreground,
        surface = colors.surface, onSurface = colors.foreground,
        surfaceVariant = colors.raised, onSurfaceVariant = colors.muted,
        primaryContainer = colors.selected, onPrimaryContainer = colors.foreground,
        secondaryContainer = colors.selected, onSecondaryContainer = colors.foreground,
        outline = colors.border, outlineVariant = colors.border, error = colors.error)
    CompositionLocalProvider(LocalAppColors provides colors) {
    MaterialTheme(colorScheme = scheme, shapes = Shapes(
        extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(10.dp),
        medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(22.dp),
        extraLarge = RoundedCornerShape(28.dp)
    )) {
        Scaffold(
            containerColor = graphite,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                Column {
                    val activeSession = personSessions.firstOrNull { it.isRunning }
                    if (route != AppRoute.TODAY && activeSession != null && !state.isLoading && state.loadingError == null) {
                        ActiveShiftStrip(activeSession, personWorkplaces.firstOrNull { it.id == activeSession.workplaceId }?.name ?: "Рабочая смена") {
                            selectedWorkplaceId = activeSession.workplaceId
                            navigate(AppRoute.TODAY)
                        }
                    }
                NavigationBar(containerColor = graphite, tonalElevation = 0.dp) {
                    PrimaryRoutes.forEach { destination ->
                        val selected = route.primary == destination
                        NavigationBarItem(
                            selected = selected,
                            onClick = { navigate(destination) },
                            icon = { PremiumNavIcon(destination.iconIndex, if (selected) accentBlue else textMuted) },
                            label = { Text(destination.label, fontSize = 12.sp, maxLines = 1) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = accentBlue, selectedTextColor = accentBlue,
                                indicatorColor = AmoledPalette.Selected,
                                unselectedIconColor = textMuted, unselectedTextColor = textMuted
                            )
                        )
                    }
                }
                }
            }
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize()) {
                if (!state.isLoading && state.loadingError == null) {
                    WorkspaceTopBar(route, onProfile = { openProfile() },
                        onBack = { navigate(backDestination(route, AppRoute.restore(profileReturnName))) },
                        onReminders = { showReminders = true })
                    if (route == AppRoute.PROFILE || state.persons.size > 1 || personWorkplaces.size > 1) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PremiumSelector("Профиль", selectedPerson.name,
                                !state.isBusy, Modifier.weight(1f)) { close ->
                                state.persons.forEach { person ->
                                    DropdownMenuItem(
                                        text = { Text(person.name, color = if (selectedPerson.id == person.id) accentBlue else AmoledPalette.Foreground) },
                                        onClick = {
                                            close()
                                            selectedPersonId = person.id
                                            personPrefs.edit().putLong("person_id", person.id).apply()
                                            scope.launch { withContext(Dispatchers.IO) { ShiftWidgetUpdater.updateAll(localContext) } }
                                            selectedWorkplaceId = state.workplaces.firstOrNull { it.personId == person.id }?.id ?: 1L
                                            editing = null
                                            showPatterns = false
                                        }
                                    )
                                }
                                HorizontalDivider(color = AmoledPalette.Border)
                                DropdownMenuItem(text = { Text("Добавить человека") },
                                    onClick = { close(); showAddPerson = true })
                                DropdownMenuItem(text = { Text("Переименовать профиль") },
                                    onClick = { close(); showRenamePerson = true })
                            }
                            PremiumSelector("Место работы", if (selectedId == 0L) "Все работы" else selectedWorkplace.name,
                                !state.isBusy, Modifier.weight(1f)) { close ->
                                if (route.allowsAllWorkplaces) {
                                    DropdownMenuItem(text = { Text("Все работы", color = if (selectedId == 0L) accentBlue else AmoledPalette.Foreground) },
                                        onClick = { close(); selectedWorkplaceId = 0L })
                                }
                                personWorkplaces.forEach { job ->
                                    DropdownMenuItem(text = { Text(job.name, color = if (selectedId == job.id) accentBlue else AmoledPalette.Foreground) },
                                        onClick = { close(); selectedWorkplaceId = job.id })
                                }
                                HorizontalDivider(color = AmoledPalette.Border)
                                DropdownMenuItem(text = { Text("Добавить работу") },
                                    onClick = { close(); showAddWorkplace = true })
                            }
                        }
                    }
                }
                if (!state.isLoading && state.loadingError == null && (route == AppRoute.INCOME || route == AppRoute.ANALYTICS)) {
                    IncomeNavigation(route, onNavigate = { navigate(it) })
                }
                when {
                    state.isLoading -> LoadingScreen()
                    state.loadingError != null -> LoadErrorScreen(state.loadingError, onRetryLoad)
                    route == AppRoute.TODAY -> TodayScreen(
                        shifts = shiftsOfJob,
                        sessions = sessionsOfJob,
                        payments = paymentsOfJob,
                        isBusy = state.isBusy,
                        defaultRate = selectedWorkplace.hourlyKopecks,
                        workplace = selectedWorkplace,
                        automaticStartEnabled = automaticStartEnabled,
                        onConfirmAutomaticStart = onConfirmAutomaticStart,
                        onEditActual = onEditDetailedSession,
                        onAddActual = { start, end, rate, breaks, legacy ->
                            onAddHistoricalSession(selectedId, start, end, rate, breaks, legacy)
                        },
                        activeElsewhere = personSessions.any { it.isRunning && it.workplaceId != selectedId },
                        onStartWork = { date, rate ->
                            launchOperation { onStartWork(date, rate, selectedId) }
                        },
                        onTogglePause = { id -> launchOperation { onTogglePause(id) } },
                        onFinishWork = { id -> launchOperation { onFinishWork(id) } },
                        onEdit = { editingWorkplaceId = selectedId; editing = it },
                        onRepeatShift = { copy -> launchOperation { onSave(copy) } },
                        onCalendar = { navigate(AppRoute.SCHEDULE) },
                        onPattern = { patternAnchor = LocalDate.now(); showPatterns = true }
                    )
                    route == AppRoute.SCHEDULE -> ProfessionalCalendarScreen(
                        shifts = personShifts,
                        workplaces = personWorkplaces,
                        sessions = personSessions,
                        filterWorkplaceId = selectedId.takeIf { it != 0L },
                        onEdit = { day, job -> editingWorkplaceId = job; editing = day },
                        onPattern = { day -> patternAnchor = day; showPatterns = true },
                        onAddActual = onAddHistoricalSession,
                        onConfirmAutomaticStart = onConfirmAutomaticStart,
                        onEditActual = onEditDetailedSession,
                        onBulk = onBulkPlan,
                        onMove = onBulkMove
                    )
                    route == AppRoute.INCOME -> FinanceScreen(
                        shifts = shiftsOfJob,
                        sessions = sessionsOfJob,
                        payments = paymentsOfJob,
                        workplace = selectedWorkplace,
                        isBusy = state.isBusy,
                        onPayment = { day, amount, kind, period ->
                            launchOperation { onPayment(day, amount, kind, selectedId, period) }
                        },
                        onRemovePayment = { id -> launchOperation { onRemovePayment(id) } },
                        onAddTariff = { tariff -> onAddTariff(selectedId, tariff) },
                        onUpdateRules = { night, extra, limit ->
                            onUpdatePayRules(selectedId, night, extra, limit)
                        },
                        onUpdateGoal = { amount -> onUpdateMonthlyGoal(selectedId,amount) }
                    )
                    route == AppRoute.PROFILE -> PremiumSettingsScreen(
                        isBusy = state.isBusy || automaticStartSaving || paydaySaving,
                        lastExport = lastExport,
                        appearance = appearance,
                        onAppearanceChange = { value -> appearance = value; saveAppearance(localContext,value) },
                        paydayEnabled = paydayEnabled,
                        onPaydayChange = { value ->
                            if (value && android.os.Build.VERSION.SDK_INT >= 33 && !ShiftReminders.notificationsAllowed(localContext))
                                paydayPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                            else configurePayday(value)
                        },
                        automaticStartEnabled = automaticStartEnabled,
                        person = selectedPerson, jobs = personWorkplaces,
                        onAddPerson = { showAddPerson = true }, onRenamePerson = { showRenamePerson = true },
                        onAddJob = { showAddWorkplace = true },
                        onOpenJob = { id -> selectedWorkplaceId = id; navigate(AppRoute.INCOME) },
                        onAutomaticStartChange = { enabled ->
                            automaticStartSaving = true
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { AutomaticShiftStartScheduler.configurePerson(localContext, selectedPerson.id, enabled) }
                                    onRetryLoad()
                                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                catch (e: Exception) { snackbarHostState.showSnackbar("Не удалось обновить автозапуск: ${e.message ?: "ошибка"}") }
                                finally {
                                    automationRevision++
                                    automaticStartSaving = false
                                }
                            }
                        },
                        onReminders = { showReminders = true },
                        onExport = { exportLauncher.launch("smennik-backup-${LocalDate.now()}.json") },
                        onImport = { importLauncher.launch(arrayOf("application/json", "text/*")) },
                        onAbout = { showAbout = true }
                    )
                    else -> if (selectedId == 0L) AllWorkStatisticsScreen(
                        shifts = personShifts,
                        sessions = personSessions,
                        payments = personPayments,
                        workplaces = personWorkplaces
                    ) else StatisticsScreen(
                        shifts = shiftsOfJob,
                        sessions = sessionsOfJob,
                        payments = paymentsOfJob,
                        workplace = selectedWorkplace,
                        onAddHistorical = { begin,end,rate,breaks,legacy ->
                            onAddHistoricalSession(selectedId,begin,end,rate,breaks,legacy)
                        },
                        onConfirmAutomaticStart = onConfirmAutomaticStart,
                        onEditDetailed = onEditDetailedSession,
                        onEditCompleted = onEditFinishedSession,
                        onDeleteCompleted = { id -> launchOperation { onDeleteFinishedSession(id) } },
                        onExportCsv = { uri, month -> onExportCsv(uri, selectedId, month) }
                    )
                }
            }
        }
        editing?.let { date ->
            EditShiftDialog(
                date, state.shifts.firstOrNull { it.date == date && it.workplaceId == editingWorkplaceId },
                state.isBusy,
                onDismiss = { editing = null },
                onSave = { entry -> onSave(entry.copy(workplaceId = editingWorkplaceId)) },
                onRemove = { onRemove(date, editingWorkplaceId) }
            )
        }
        if (showPatterns) PatternDialog(
            anchor = patternAnchor,
            isBusy = state.isBusy,
            onDismiss = { showPatterns = false },
            defaultRate = selectedWorkplace.hourlyKopecks,
            onSelect = { pattern, start, end, rate, replace ->
                onPattern(patternAnchor, pattern, start, end, rate, replace, selectedWorkplace.id)
            },
            onCustomSelect = { mask, start, end, rate, replace ->
                onCustomPattern(patternAnchor, mask, start, end, rate, replace, selectedWorkplace.id)
            }
        )
        if (showAddWorkplace) {
            AddWorkplaceDialog(
                busy = state.isBusy,
                onDismiss = { showAddWorkplace = false },
                onAdd = { name, rate ->
                    val result = onAddWorkplace(name, rate, selectedPerson.id)
                    if (result.isSuccess) {
                        showAddWorkplace = false
                        snackbarHostState.showSnackbar("Место работы добавлено.")
                    }
                    result
                }
            )
        }
        if (showAddPerson) {
            PersonNameDialog(
                title="Добавить человека",initialName="",busy=state.isBusy,
                onDismiss={showAddPerson=false},
                onSave={ name ->
                    val result=onAddPerson(name)
                    if(result.isSuccess) {
                        showAddPerson=false
                        snackbarHostState.showSnackbar("Человек добавлен. Выберите профиль сверху.")
                    }
                    result
                }
            )
        }
        if (showRenamePerson) {
            PersonNameDialog(
                title="Имя человека",initialName=selectedPerson.name,busy=state.isBusy,
                onDismiss={showRenamePerson=false},
                onSave={name ->
                    val result=onRenamePerson(selectedPerson.id,name)
                    if(result.isSuccess) showRenamePerson=false
                    result
                }
            )
        }
        if (showReminders) {
            ReminderSettingsDialog(onDismiss = { showReminders = false })
        }
        if (showAbout) {
            AboutDialog(onDismiss = { showAbout = false })
        }
        restoreUri?.let { uri ->
            AlertDialog(
                onDismissRequest = { if (!state.isBusy) restoreUri = null },
                title = { Text("Восстановить график?") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Импорт заменит текущие записи графика данными из резервной копии.")
                        Text("Файл будет проверен перед изменением данных. Это действие нельзя отменить.", color = textMuted)
                        restoreError?.let { Text(it, color = AmoledPalette.Error) }
                    }
                },
                confirmButton = {
                    Button(enabled = !state.isBusy, onClick = {
                        scope.launch {
                            onImportBackup(uri).fold(
                                onSuccess = { count ->
                                    restoreUri = null
                                    automationRevision++
                                    snackbarHostState.showSnackbar("График восстановлен. Записей: $count.")
                                },
                                onFailure = { restoreError = "Не удалось восстановить копию: ${it.message ?: "ошибка файла"}" }
                            )
                        }
                    }) { Text(if (state.isBusy) "Восстановление…" else "Восстановить") }
                },
                dismissButton = {
                    TextButton(enabled = !state.isBusy, onClick = { restoreUri = null }) { Text("Отмена") }
                }
            )
        }
    }
}
}
