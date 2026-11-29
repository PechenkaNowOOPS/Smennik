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

internal object AmoledPalette {
    val Background = Color.Black
    val Surface = Color(0xFF101114)
    val Raised = Color(0xFF17191E)
    val Accent = Color(0xFF82ABFF)
    val Muted = Color(0xFFA4A8B3)
    val Border = Color(0xFF32353D)
    val Selected = Color(0xFF202D49)
    val Positive = Color(0xFF75D9AE)
}
internal val graphite = AmoledPalette.Background
internal val surface = AmoledPalette.Surface
internal val accentBlue = AmoledPalette.Accent
internal val textMuted = AmoledPalette.Muted
internal val russian = Locale("ru", "RU")
internal val dayFormatter = DateTimeFormatter.ofPattern("d MMMM, EEEE", russian)
internal val monthFormatter = DateTimeFormatter.ofPattern("LLLL yyyy", russian)

internal fun rubles(kopecks: Long): String =
    NumberFormat.getNumberInstance(russian).apply { minimumFractionDigits = 0; maximumFractionDigits = 2 }
        .format(kopecks / 100.0) + " ₽"

