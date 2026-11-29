package ru.smennik.app.reminders

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import ru.smennik.app.MainActivity
import ru.smennik.app.data.ShiftStore
import ru.smennik.app.domain.plannedPayments
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Local, opt-in reminders. A planned payday never creates a payment record. */
object PaydayReminders {
    const val FIRE = "ru.smennik.app.PAYDAY_FIRE"
    const val REFRESH = "ru.smennik.app.PAYDAY_REFRESH"
    private const val PREFS = "smennik_payday_reminders"
    private const val CHANNEL = "smennik_paydays"
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun enabled(context: Context) = prefs(context).getBoolean("enabled",false)
    fun configure(context: Context, value: Boolean) {
        require(!value || ShiftReminders.notificationsAllowed(context)) { "Разрешите уведомления Android." }
        prefs(context).edit().putBoolean("enabled",value).apply()
        sync(context)
    }
    @Synchronized fun resetDeliveryHistory(context: Context) {
        prefs(context).edit().remove("sent").apply()
    }
    private fun pending(context: Context, token: String, flags: Int): PendingIntent? =
        PendingIntent.getBroadcast(context,0,Intent(context,ReminderReceiver::class.java)
            .setAction(FIRE).setData(Uri.parse("smennik://payday/$token")),flags or PendingIntent.FLAG_IMMUTABLE)

    private data class Event(val jobId: Long, val period: YearMonth, val date: LocalDate, val label: String) {
        val token: String get() = "$jobId/$period/$date/" + if (label == "Аванс") "advance" else "salary"
    }
    private fun events(context: Context, today: LocalDate): List<Event> =
        ShiftStore(context.applicationContext).use { store ->
            val month = YearMonth.from(today)
            store.workplaces().flatMap { job ->
                (-1L..2L).flatMap { offset ->
                    val period = month.plusMonths(offset)
                    plannedPayments(job,period).map { Event(job.id,period,it.date,it.label) }
                }
            }
        }
    @Synchronized fun sync(context: Context) {
        val app = context.applicationContext
        val manager = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val settings = prefs(app)
        settings.getStringSet("scheduled",emptySet()).orEmpty().forEach { token ->
            pending(app,token,PendingIntent.FLAG_NO_CREATE)?.let(manager::cancel)
        }
        val refresh = PendingIntent.getBroadcast(app,0,Intent(app,ReminderReceiver::class.java)
            .setAction(REFRESH),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.cancel(refresh)
        val tokens = linkedSetOf<String>()
        if (enabled(app) && ShiftReminders.notificationsAllowed(app)) {
            val zone = ZoneId.systemDefault()
            val now = System.currentTimeMillis()
            val today = LocalDate.now(zone)
            manager.setInexactRepeating(AlarmManager.RTC_WAKEUP,now+AlarmManager.INTERVAL_DAY,
                AlarmManager.INTERVAL_DAY,refresh)
            val sent = settings.getStringSet("sent",emptySet()).orEmpty().filter {
                runCatching { LocalDate.parse(it.split("/")[2]) >= today.minusDays(3) }.getOrDefault(false)
            }.toSet()
            settings.edit().putStringSet("sent",sent).apply()
            events(app,today).filter { it.date in today..today.plusDays(60) && it.token !in sent }
                .sortedBy { it.date }.take(120).forEach { event ->
                    val target = event.date.atTime(9,0).atZone(zone).toInstant().toEpochMilli()
                    val pi = pending(app,event.token,PendingIntent.FLAG_UPDATE_CURRENT)!!
                    manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,maxOf(target,now+1000L),pi)
                    tokens.add(event.token)
                }
        }
        settings.edit().putStringSet("scheduled",tokens).apply()
    }
    @Synchronized fun fire(context: Context, token: String?) {
        val app = context.applicationContext
        if (token == null || !enabled(app) || !ShiftReminders.notificationsAllowed(app)) return
        val settings = prefs(app)
        val sent = settings.getStringSet("sent",emptySet()).orEmpty()
        if (token in sent) return
        val today = LocalDate.now()
        val event = events(app,today).firstOrNull { it.token == token && it.date == today } ?: return
        val name = ShiftStore(app).use { store ->
            val job = store.workplaces().firstOrNull { it.id == event.jobId } ?: return@use null
            val person = store.persons().firstOrNull { it.id == job.personId }?.name ?: ""
            "$person · ${job.name}"
        } ?: return
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL,"Зарплатные дни",NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(app,0,Intent(app,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        nm.notify(token,1,Notification.Builder(app,CHANNEL).setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("Плановая выплата: ${event.label}")
            .setContentText("$name · за ${event.period}. Проверьте поступление.")
            .setContentIntent(open).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER).build())
        settings.edit().putStringSet("sent",sent+token).apply()
    }
}
