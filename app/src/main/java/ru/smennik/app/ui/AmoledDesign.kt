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

internal enum class AppearanceMode { AMOLED, DARK, LIGHT }
internal enum class AccentChoice { BLUE, MINT, PURPLE, AMBER }
internal data class Appearance(val mode: AppearanceMode = AppearanceMode.AMOLED, val accent: AccentChoice = AccentChoice.BLUE) {
    val light get() = mode == AppearanceMode.LIGHT
}
internal fun readAppearance(context: android.content.Context): Appearance {
    val p = context.getSharedPreferences("smennik_appearance",0)
    return Appearance(
        AppearanceMode.entries.firstOrNull { it.name == p.getString("mode",null) } ?: AppearanceMode.AMOLED,
        AccentChoice.entries.firstOrNull { it.name == p.getString("accent",null) } ?: AccentChoice.BLUE)
}
internal fun saveAppearance(context: android.content.Context, value: Appearance) {
    context.getSharedPreferences("smennik_appearance",0).edit().putString("mode",value.mode.name)
        .putString("accent",value.accent.name).apply()
}
internal data class AppColors(val background: Color,val surface: Color,val raised: Color,val accent: Color,
    val muted: Color,val border: Color,val selected: Color,val positive: Color,val foreground: Color,
    val onAccent: Color,val error: Color,val warning: Color,val violet: Color)
internal fun appearanceColors(a: Appearance): AppColors {
    val accent = when(a.accent) {
        AccentChoice.BLUE -> if(a.light) Color(0xFF2458A7) else Color(0xFF82ABFF)
        AccentChoice.MINT -> if(a.light) Color(0xFF087451) else Color(0xFF75D9AE)
        AccentChoice.PURPLE -> if(a.light) Color(0xFF7040AC) else Color(0xFFC39DF4)
        AccentChoice.AMBER -> if(a.light) Color(0xFF925100) else Color(0xFFFFBF69)
    }
    return AppColors(
        if(a.light) Color(0xFFF3F5F9) else if(a.mode == AppearanceMode.AMOLED) Color.Black else Color(0xFF14171C),
        if(a.light) Color.White else if(a.mode == AppearanceMode.AMOLED) Color(0xFF101114) else Color(0xFF20252D),
        if(a.light) Color(0xFFE7EBF3) else Color(0xFF292E38),accent,
        if(a.light) Color(0xFF505A6D) else Color(0xFFA4A8B3),
        if(a.light) Color(0xFFBAC2D0) else Color(0xFF32353D),
        if(a.light) Color(0xFFDCE6F7) else Color(0xFF202D49),
        if(a.light) Color(0xFF087451) else Color(0xFF75D9AE),
        if(a.light) Color(0xFF172031) else Color.White,
        if(a.light) Color.White else Color.Black,
        if(a.light) Color(0xFFB3261E) else Color(0xFFFF8585),
        if(a.light) Color(0xFF925100) else Color(0xFFFFBF69),
        if(a.light) Color(0xFF7040AC) else Color(0xFFC39DF4))
}
internal val LocalAppColors = staticCompositionLocalOf { appearanceColors(Appearance()) }
internal object AmoledPalette {
    val Background: Color @Composable get() = LocalAppColors.current.background
    val Surface: Color @Composable get() = LocalAppColors.current.surface
    val Raised: Color @Composable get() = LocalAppColors.current.raised
    val Accent: Color @Composable get() = LocalAppColors.current.accent
    val Muted: Color @Composable get() = LocalAppColors.current.muted
    val Border: Color @Composable get() = LocalAppColors.current.border
    val Selected: Color @Composable get() = LocalAppColors.current.selected
    val Positive: Color @Composable get() = LocalAppColors.current.positive
    val Foreground: Color @Composable get() = LocalAppColors.current.foreground
    val OnAccent: Color @Composable get() = LocalAppColors.current.onAccent
    val Error: Color @Composable get() = LocalAppColors.current.error
    val Warning: Color @Composable get() = LocalAppColors.current.warning
    val Violet: Color @Composable get() = LocalAppColors.current.violet
}
internal val graphite: Color @Composable get() = AmoledPalette.Background
internal val surface: Color @Composable get() = AmoledPalette.Surface
internal val accentBlue: Color @Composable get() = AmoledPalette.Accent
internal val textMuted: Color @Composable get() = AmoledPalette.Muted
internal val russian = Locale("ru", "RU")
internal val dayFormatter = DateTimeFormatter.ofPattern("d MMMM, EEEE", russian)
internal val monthFormatter = DateTimeFormatter.ofPattern("LLLL yyyy", russian)

internal fun rubles(kopecks: Long): String =
    NumberFormat.getNumberInstance(russian).apply { minimumFractionDigits = 0; maximumFractionDigits = 2 }
        .format(kopecks / 100.0) + " ₽"

