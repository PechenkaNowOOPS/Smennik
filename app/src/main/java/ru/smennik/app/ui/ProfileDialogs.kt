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
internal fun AddWorkplaceDialog(
    busy: Boolean, onDismiss: () -> Unit,
    onAdd: suspend (String, Long) -> Result<Unit>
) {
    var name by remember { mutableStateOf("") }
    var rate by remember { mutableStateOf("350") }
    var error by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!busy && !saving) onDismiss() },
        title = { Text("Новое место работы") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { if (it.length <= 60) name = it },
                    label = { Text("Название (например, Магазин)") }, singleLine = true
                )
                OutlinedTextField(
                    value = rate, onValueChange = { if (it.all(Char::isDigit)) rate = it },
                    label = { Text("Ставка, ₽/час") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                Text("У нового места работы собственный календарь, учёт времени и выплаты.",
                    color = textMuted, fontSize = 12.sp)
                if (error.isNotBlank()) Text(error, color = AmoledPalette.Error)
            }
        },
        confirmButton = {
            Button(enabled = !busy && !saving, onClick = {
                val amount = rate.toLongOrNull()
                if (name.isBlank() || amount == null || amount !in 0..100_000) {
                    error = "Введите название и корректную ставку."
                } else {
                    saving = true
                    scope.launch {
                        onAdd(name.trim(), amount * 100).fold(
                            onSuccess = { onDismiss() },
                            onFailure = { error = it.message ?: "Ошибка сохранения"; saving = false }
                        )
                    }
                }
            }) { Text(if (saving) "Добавление…" else "Добавить") }
        },
        dismissButton = {
            TextButton(enabled = !saving && !busy, onClick = onDismiss) { Text("Отмена") }
        }
    )
}

private data class VersionNote(val name: String, val notes: String)

private val versionHistory = listOf(
    VersionNote("2.0.0-beta.1", "Исправления расчётов, календаря, перерывов и резервного копирования."),
    VersionNote("2.0.0-alpha.9", "Темы, акценты, виджет активной смены и дата экспорта."),
    VersionNote("2.0.0-alpha.8", "Профили, индивидуальный автозапуск и напоминания о выплатах."),
    VersionNote("2.0.0-alpha.7", "Оклад, комбинированная оплата, график выплат и отчёт за период."),
    VersionNote("2.0.0-alpha.6", "Тарифы по датам, фиксированная и комбинированная оплата, SQLite v10, JSON v11."),
    VersionNote("2.0.0-alpha.5.1", "Снимки доплат, расчётный месяц выплат, SQLite v9 и JSON v10."),
    VersionNote("2.0.0-alpha.5", "Сводка доходов, прогноз, калькулятор четырёх способов оплаты и суммы с копейками."),
    VersionNote("2.0.0-alpha.4", "Календарь план/факт, массовый выбор и редактирование фактических смен."),
    VersionNote("2.0.0-alpha.3", "Динамический рабочий день, обратный отсчёт, итоги и управление автозапуском."),
    VersionNote("2.0.0-alpha.2", "Разделение экранов, слой репозитория и управление операциями."),
    VersionNote("2.0.0-alpha.1", "Модульная навигация, три основных раздела, профиль и мини-панель смены."),
    VersionNote("0.11.0-alpha.2", "Premium AMOLED: чёрный интерфейс, новый таймер, сводка доходов и настройки."),
    VersionNote("0.10.1", "Автоматический старт таймера в момент начала смены по графику."),
    VersionNote("0.10.0", "Несколько человек на одном устройстве, независимые графики и учёт."),
    VersionNote("0.9.1", "Обратный отсчёт до конца смены с поддержкой ночных и суточных графиков."),
    VersionNote("0.9.0", "Таймер с секундами, действия в уведомлениях, план/факт и прогноз зарплаты."),
    VersionNote("0.8.1", "Улучшена технология подготовки установочного APK с проверкой подписи."),
    VersionNote("0.8.0", "Ручной учёт отработанных смен и точные интервалы оплачиваемых/неоплачиваемых перерывов."),
    VersionNote("0.7.1", "Фирменные барабаны выбора времени, быстрые интервалы, любимые шаблоны и прогноз длительности."),
    VersionNote("0.7.0", "Два офлайн-виджета Android, финансовая цель по каждому работодателю и прогресс в процентах."),
    VersionNote("0.6.0", "Общий календарь, недельный и дневной режимы, конфликты, массовое планирование и аналитика."),
    VersionNote("0.5.0", "Уведомления о сменах, история и исправление фактического времени, CSV-отчёты, обзор недели."),
    VersionNote("0.4.0", "Настройка ночных доплат и переработок, премии, удержания, подробный расчёт зарплаты."),
    VersionNote("0.3.0", "Несколько мест работы, индивидуальные графики и свои повторяющиеся циклы."),
    VersionNote("0.2.0", "Фактическое время смен, паузы, финансы, выплаты, статистика и резервное копирование v3."),
    VersionNote("0.1.6", "Экран «О приложении», история обновлений и проверка совместимости подписанных APK."),
    VersionNote("0.1.5", "Единая нумерация версий и отображение номера сборки."),
    VersionNote("0.1.4", "Подготовка постоянной цифровой подписи релизных APK."),
    VersionNote("0.1.3", "Фирменная иконка на рабочем столе Android."),
    VersionNote("0.1.2", "Исправлены ночные и суточные смены, график 5/2, безопасная перегенерация."),
    VersionNote("0.1.1", "JSON-резервные копии, обработка ошибок сохранения и настройки графиков."),
    VersionNote("0.1.0", "Первый Android-прототип: календарь, смены и прогноз заработка.")
)

@Composable
internal fun AboutDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("О приложении", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("СМЕННИК", color = accentBlue, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text(
                    "Версия ${BuildConfig.VERSION_NAME} · сборка ${BuildConfig.VERSION_CODE}",
                    fontWeight = FontWeight.SemiBold, fontSize = 17.sp
                )
                Text(
                    "Офлайн-планировщик рабочих смен. Данные хранятся на телефоне.",
                    color = textMuted, fontSize = 13.sp
                )
                HorizontalDivider(color = AmoledPalette.Border)
                Text("История обновлений", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                versionHistory.forEach { entry ->
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("v${entry.name}", color = accentBlue, fontWeight = FontWeight.Bold)
                        Text(entry.notes, fontSize = 13.sp)
                    }
                }
                HorizontalDivider(color = AmoledPalette.Border)
                Text(
                    "Перед переустановкой приложения сохраните JSON-копию графика. " +
                        "Обновления поверх предыдущих версий требуют одинакового сертификата подписи.",
                    color = textMuted, fontSize = 12.sp
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = accentBlue, contentColor = AmoledPalette.OnAccent)
            ) { Text("Готово") }
        }
    )
}

@Composable
internal fun ReminderSettingsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(ShiftReminders.enabled(context)) }
    var lead by remember { mutableIntStateOf(ShiftReminders.leadMinutes(context)) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val permissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) error = "Android не разрешил уведомления. Включите их в настройках приложения."
        else scope.launch {
            saving = true
            runCatching { withContext(Dispatchers.IO) {
                ShiftReminders.configure(context, enabled, lead)
            } }.fold(onSuccess = { onDismiss() },
                onFailure = { error = it.message ?: "Ошибка"; saving = false })
        }
    }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("Напоминания о сменах") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = enabled, enabled = !saving, onCheckedChange = { enabled = it })
                    Text("Напоминать о работе")
                }
                Text("Предупреждать до начала смены:", color = textMuted)
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ShiftReminders.availableLeadMinutes.forEach { value ->
                        FilterChip(selected = lead == value, enabled = !saving,
                            onClick = { lead = value },
                            label = { Text(if (value < 60) "${value} мин" else "${value / 60} ч") })
                    }
                }
                Text(
                    "Работает для всех мест работы и после перезагрузки телефона. " +
                        "Android может немного задерживать уведомления для экономии батареи. " +
                        "Точное время не гарантируется.",
                    color = textMuted, fontSize = 12.sp
                )
                if (error.isNotEmpty()) Text(error, color = AmoledPalette.Error, fontSize = 12.sp)
            }
        },
        confirmButton = {
            Button(enabled = !saving, onClick = {
                if (enabled && Build.VERSION.SDK_INT >= 33 &&
                    !ShiftReminders.notificationsAllowed(context)) {
                    permissions.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    saving = true
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) {
                            ShiftReminders.configure(context, enabled, lead)
                        } }.fold(onSuccess = { onDismiss() },
                            onFailure = { error = it.message ?: "Ошибка"; saving = false })
                    }
                }
            }) { Text(if (saving) "Сохранение…" else "Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text("Отмена") } }
    )
}
