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
internal fun PremiumSelector(label: String, value: String, enabled: Boolean,
    modifier: Modifier = Modifier, content: @Composable (() -> Unit) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { expanded = true }, enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
            border = BorderStroke(1.dp, AmoledPalette.Border),
            shape = RoundedCornerShape(16.dp), contentPadding = PaddingValues(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(label, color = textMuted, fontSize = 11.sp)
                Text(value, color = AmoledPalette.Foreground, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.Medium, fontSize = 13.sp)
            }
            Text("⌄", color = accentBlue, fontSize = 18.sp)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            content { expanded = false }
        }
    }
}

@Composable
internal fun PremiumNavIcon(index: Int, tint: Color) {
    Canvas(Modifier.size(24.dp)) {
        val u = size.width / 24f
        val stroke = 1.7.dp.toPx()
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(tint, Offset(x1*u,y1*u), Offset(x2*u,y2*u), stroke, StrokeCap.Round)
        fun rect(x: Float, y: Float, w: Float, h: Float, r: Float = 2f) =
            drawRoundRect(tint, Offset(x*u,y*u), Size(w*u,h*u), CornerRadius(r*u), style = Stroke(stroke))
        when(index) {
            0 -> { line(3f,11f,12f,3f); line(12f,3f,21f,11f); line(5f,10f,5f,21f)
                line(19f,10f,19f,21f); line(5f,21f,19f,21f); rect(10f,14f,4f,7f,0f) }
            1 -> { rect(3f,5f,18f,16f); line(3f,10f,21f,10f); line(8f,3f,8f,7f); line(16f,3f,16f,7f)
                for(x in listOf(8f,12f,16f)) drawCircle(tint, u, Offset(x*u,15f*u)) }
            2 -> { rect(3f,5f,18f,15f); line(4f,9f,20f,9f); rect(14f,12f,7f,5f); drawCircle(tint,u,Offset(17f*u,14.5f*u)) }
            3 -> { line(4f,20f,21f,20f); line(7f,17f,7f,11f); line(12f,17f,12f,7f); line(17f,17f,17f,3f) }
            else -> for(x in listOf(5f,12f,19f)) drawCircle(tint,1.6f*u,Offset(x*u,12f*u))
        }
    }
}

@Composable
internal fun PremiumSettingsScreen(isBusy: Boolean, automaticStartEnabled: Boolean,
    appearance: Appearance, onAppearanceChange: (Appearance) -> Unit, lastExport: Long,
    paydayEnabled: Boolean, onPaydayChange: (Boolean) -> Unit,
    person: Person, jobs: List<Workplace>, onAddPerson: () -> Unit, onRenamePerson: () -> Unit,
    onAddJob: () -> Unit, onOpenJob: (Long) -> Unit,
    onAutomaticStartChange: (Boolean) -> Unit, onReminders: () -> Unit, onExport: () -> Unit,
    onImport: () -> Unit, onAbout: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(person.name, fontSize = 34.sp, fontWeight = FontWeight.SemiBold)
        Text("Профиль · ${jobs.size} мест работы", color = textMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onRenamePerson, enabled = !isBusy, modifier = Modifier.weight(1f)) { Text("Имя") }
            OutlinedButton(onClick = onAddPerson, enabled = !isBusy, modifier = Modifier.weight(1f)) { Text("+ Профиль") }
        }
        Text("Мои работы", color = textMuted, fontSize = 13.sp)
        jobs.forEach { job ->
            Card(onClick = { onOpenJob(job.id) }, enabled = !isBusy, colors = CardDefaults.cardColors(containerColor = surface)) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(job.name, fontSize = 18.sp)
                    Text("Тарифы, начисления и выплаты →", color = accentBlue, fontSize = 13.sp)
                }
            }
        }
        OutlinedButton(onClick = onAddJob, enabled = !isBusy, modifier = Modifier.fillMaxWidth()) { Text("+ Добавить работу") }
        Text("Оформление", color = textMuted, fontSize = 13.sp)
        Card(colors = CardDefaults.cardColors(containerColor = surface)) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                AppearanceMode.entries.forEach { mode ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = appearance.mode == mode, onClick = { onAppearanceChange(appearance.copy(mode = mode)) })
                        Text(when(mode) { AppearanceMode.AMOLED -> "Premium AMOLED"; AppearanceMode.DARK -> "Тёмная"; AppearanceMode.LIGHT -> "Светлая" })
                    }
                }
                Text("Акцент", color = textMuted)
                AccentChoice.entries.forEach { choice ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = appearance.accent == choice, onClick = { onAppearanceChange(appearance.copy(accent = choice)) })
                        Text(when(choice) { AccentChoice.BLUE -> "Синий"; AccentChoice.MINT -> "Мятный"; AccentChoice.PURPLE -> "Фиолетовый"; AccentChoice.AMBER -> "Янтарный" },
                            color = appearanceColors(appearance.copy(accent=choice)).accent)
                    }
                }
            }
        }
        Text("Автоматизация", color = textMuted, fontSize = 13.sp)
        Card(colors = CardDefaults.cardColors(containerColor = surface)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Автозапуск смен", modifier = Modifier.weight(1f), fontSize = 18.sp)
                    Switch(checked = automaticStartEnabled, onCheckedChange = onAutomaticStartChange, enabled = !isBusy)
                }
                Text("Для выбранного профиля и всех его работ. Отключение не завершает уже начатые смены. Настройка хранится на устройстве, вне JSON.", color = textMuted, fontSize = 13.sp)
            }
        }
        Text("Уведомления", color = textMuted, fontSize = 13.sp)
        Card(colors = CardDefaults.cardColors(containerColor = surface)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Напоминания о сменах", fontSize = 18.sp)
                Text("Виджеты ближайшей и активной смены, а также заработка доступны в меню рабочего стола Android. Они используют выбранный профиль и оформление Premium AMOLED.", color = textMuted)
                OutlinedButton(onClick = onReminders, modifier = Modifier.fillMaxWidth()) { Text("Настроить") }
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = surface)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Зарплатные дни", modifier = Modifier.weight(1f), fontSize = 18.sp)
                    Switch(checked = paydayEnabled, onCheckedChange = onPaydayChange, enabled = !isBusy)
                }
                Text("Для всех профилей: напоминания об авансе и зарплате около 09:00 по местному времени. Android может задерживать уведомления. Выплаты записываются вручную.", color = textMuted, fontSize = 13.sp)
            }
        }
        Text("Хранилище", color = textMuted, fontSize = 13.sp)
        Card(colors = CardDefaults.cardColors(containerColor = surface)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Резервная копия", fontSize = 18.sp)
                Text("Графики, фактические смены, тарифы и выплаты хранятся на устройстве. При восстановлении все профили заменяются. Индивидуальные настройки автозапуска сбрасываются к прежней общей настройке.", color = textMuted)
                Text(if (lastExport > 0L) "Последний успешный экспорт: " + DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").format(Instant.ofEpochMilli(lastExport).atZone(ZoneId.systemDefault())) else "Успешный экспорт на этом устройстве пока не зарегистрирован.", color = textMuted, fontSize = 12.sp)
                Button(onClick = onExport, enabled = !isBusy, modifier = Modifier.fillMaxWidth()) { Text("Экспорт JSON") }
                OutlinedButton(onClick = onImport, enabled = !isBusy, modifier = Modifier.fillMaxWidth()) { Text("Восстановить из JSON") }
            }
        }
        TextButton(onClick = onAbout, modifier = Modifier.fillMaxWidth()) { Text("О приложении · История версий") }
        Text("Сменник ${BuildConfig.VERSION_NAME} · ${BuildConfig.VERSION_CODE}", color = textMuted,
            fontSize = 12.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
    }
}


@Composable
internal fun WorkspaceTopBar(route: AppRoute, onProfile: () -> Unit, onBack: () -> Unit, onReminders: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (route == AppRoute.PROFILE) TextButton(onClick = onBack) { Text("‹ Назад") }
        Text(if (route == AppRoute.PROFILE) "Профиль" else "Сменник",
            modifier = Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        TextButton(onClick = onReminders) { Text("Напоминания", fontSize = 12.sp) }
        if (route != AppRoute.PROFILE) TextButton(onClick = onProfile) { Text("Профиль", fontSize = 12.sp) }
    }
}

@Composable
internal fun IncomeNavigation(route: AppRoute, onNavigate: (AppRoute) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(AppRoute.INCOME to "Начисления", AppRoute.ANALYTICS to "Аналитика").forEach { (item, label) ->
            FilterChip(selected = route == item, onClick = { onNavigate(item) },
                label = { Text(label) }, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
internal fun ActiveShiftStrip(session: WorkSession, jobName: String, onOpen: () -> Unit) {
    var nowMs by remember(session.id) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(session.id) {
        while (true) { nowMs = System.currentTimeMillis(); delay(1000L) }
    }
    val seconds = ((nowMs - session.startedMs - session.totalPausedMs -
        (session.pauseStartedMs?.let { nowMs - it } ?: 0L)).coerceAtLeast(0L)) / 1000L
    Surface(color = AmoledPalette.Surface, shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clickable(onClick = onOpen)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (session.isPaused) "Перерыв" else "Активная смена", color = accentBlue, fontSize = 13.sp)
                Text(jobName, color = textMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text("%02d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60),
                fontFamily = FontFamily.Monospace, color = AmoledPalette.Foreground, fontSize = 17.sp)
        }
    }
}
