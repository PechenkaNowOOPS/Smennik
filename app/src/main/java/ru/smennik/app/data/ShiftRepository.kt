package ru.smennik.app.data

import android.content.Context
import ru.smennik.app.domain.*
import java.time.LocalDate
import java.time.YearMonth
import java.io.Closeable

/**
 * Persistence boundary for the ViewModel. Calls are synchronous; callers must
 * dispatch to IO and serialize mutations. SQLite remains the source of truth.
 * Backup DTO belongs to the existing data layer, not the domain.
 */
internal interface ShiftRepository : Closeable {
    fun all(): List<WorkShift>
    fun allSessions(): List<WorkSession>
    fun allPayments(): List<WagePayment>
    fun workplaces(): List<Workplace>
    fun persons(): List<Person>
    fun snapshot(): RepositorySnapshot
    fun startSession(date: LocalDate, rate: Long, nowMs: Long, workplaceId: Long): Unit
    fun togglePause(id: Long, nowMs: Long): Unit
    fun finishSession(id: Long, nowMs: Long): Unit
    fun confirmAutomaticStart(id: Long)
    fun addPayment(date: LocalDate, amount: Long, type: PaymentType, workplaceId: Long, accountingMonth: YearMonth?): Unit
    fun removePayment(id: Long): Unit
    fun editFinishedSession(id: Long, startMs: Long, endMs: Long, breakMinutes: Int): Unit
    fun addManualSession(workplaceId: Long, startedMs: Long, endedMs: Long, hourlyKopecks: Long, breaks: List<WorkBreak>, legacyMinutes: Int): Unit
    fun editFinishedSessionDetailed(id: Long, startedMs: Long, endedMs: Long, hourlyKopecks: Long, breaks: List<WorkBreak>, legacyMinutes: Int): Unit
    fun deleteFinishedSession(id: Long): Unit
    fun addPerson(name: String): Unit
    fun renamePerson(id: Long, name: String): Unit
    fun addWorkplace(name: String, rate: Long, personId: Long): Unit
    fun addTariff(id: Long, tariff: TariffVersion)
    fun updatePayRules(id: Long, nightPercent: Int, overtimePercent: Int, afterMinutes: Int): Unit
    fun updateMonthlyGoal(id: Long, goalKopecks: Long): Unit
    fun applyBulkPlan(plan: BulkPlan): Unit
    fun movePlannedShifts(move: ShiftMove): Unit
    fun save(shift: WorkShift): Unit
    fun remove(date: LocalDate, workplaceId: Long): Unit
    fun fillPattern(anchor: LocalDate, pattern: WorkPattern, startMinutes: Int, endMinutes: Int, hourlyKopecks: Long, replaceExisting: Boolean, workplaceId: Long): Unit
    fun fillCustomPattern(anchor: LocalDate, cycle: CustomCycle, startMinutes: Int, endMinutes: Int, hourlyKopecks: Long, replaceExisting: Boolean, workplaceId: Long): Unit
    fun replaceAllSnapshot(snapshot: ShiftBackup.Snapshot): Unit
    override fun close(): Unit
}

internal data class RepositorySnapshot(
    val shifts: List<WorkShift>,
    val sessions: List<WorkSession>,
    val payments: List<WagePayment>,
    val workplaces: List<Workplace>,
    val persons: List<Person>
)

/** Adapter preserves all existing validation, migration and SQL transactions. */
internal class SqliteShiftRepository(context: Context) : ShiftRepository {
    private val store = ShiftStore(context.applicationContext)
    override fun all(): List<WorkShift> = store.all()
    override fun allSessions(): List<WorkSession> = store.allSessions()
    override fun allPayments(): List<WagePayment> = store.allPayments()
    override fun workplaces(): List<Workplace> = store.workplaces()
    override fun persons(): List<Person> = store.persons()
    override fun snapshot(): RepositorySnapshot = store.consistentSnapshot()
    override fun startSession(date: LocalDate, rate: Long, nowMs: Long, workplaceId: Long): Unit { store.startSession(date, rate, nowMs, workplaceId) }
    override fun confirmAutomaticStart(id: Long) = store.confirmAutomaticStart(id)
    override fun togglePause(id: Long, nowMs: Long): Unit { store.togglePause(id, nowMs) }
    override fun finishSession(id: Long, nowMs: Long): Unit { store.finishSession(id, nowMs) }
    override fun addPayment(date: LocalDate, amount: Long, type: PaymentType, workplaceId: Long, accountingMonth: YearMonth?): Unit { store.addPayment(date, amount, type, workplaceId, accountingMonth) }
    override fun removePayment(id: Long): Unit { store.removePayment(id) }
    override fun editFinishedSession(id: Long, startMs: Long, endMs: Long, breakMinutes: Int): Unit { store.editFinishedSession(id, startMs, endMs, breakMinutes) }
    override fun addManualSession(workplaceId: Long, startedMs: Long, endedMs: Long, hourlyKopecks: Long, breaks: List<WorkBreak>, legacyMinutes: Int): Unit { store.addManualSession(workplaceId, startedMs, endedMs, hourlyKopecks, breaks, legacyMinutes) }
    override fun editFinishedSessionDetailed(id: Long, startedMs: Long, endedMs: Long, hourlyKopecks: Long, breaks: List<WorkBreak>, legacyMinutes: Int): Unit { store.editFinishedSessionDetailed(id, startedMs, endedMs, hourlyKopecks, breaks, legacyMinutes) }
    override fun deleteFinishedSession(id: Long): Unit { store.deleteFinishedSession(id) }
    override fun addPerson(name: String): Unit { store.addPerson(name) }
    override fun renamePerson(id: Long, name: String): Unit { store.renamePerson(id, name) }
    override fun addWorkplace(name: String, rate: Long, personId: Long): Unit { store.addWorkplace(name, rate, personId) }
    override fun addTariff(id: Long, tariff: TariffVersion) { store.addTariff(id, tariff) }
    override fun updatePayRules(id: Long, nightPercent: Int, overtimePercent: Int, afterMinutes: Int): Unit { store.updatePayRules(id, nightPercent, overtimePercent, afterMinutes) }
    override fun updateMonthlyGoal(id: Long, goalKopecks: Long): Unit { store.updateMonthlyGoal(id, goalKopecks) }
    override fun applyBulkPlan(plan: BulkPlan): Unit { store.applyBulkPlan(plan) }
    override fun movePlannedShifts(move: ShiftMove): Unit { store.movePlannedShifts(move) }
    override fun save(shift: WorkShift): Unit { store.save(shift) }
    override fun remove(date: LocalDate, workplaceId: Long): Unit { store.remove(date, workplaceId) }
    override fun fillPattern(anchor: LocalDate, pattern: WorkPattern, startMinutes: Int, endMinutes: Int, hourlyKopecks: Long, replaceExisting: Boolean, workplaceId: Long): Unit { store.fillPattern(anchor, pattern, startMinutes, endMinutes, hourlyKopecks, replaceExisting, workplaceId) }
    override fun fillCustomPattern(anchor: LocalDate, cycle: CustomCycle, startMinutes: Int, endMinutes: Int, hourlyKopecks: Long, replaceExisting: Boolean, workplaceId: Long): Unit { store.fillCustomPattern(anchor, cycle, startMinutes, endMinutes, hourlyKopecks, replaceExisting, workplaceId) }
    override fun replaceAllSnapshot(snapshot: ShiftBackup.Snapshot): Unit { store.replaceAllSnapshot(snapshot) }
    override fun close(): Unit { store.close() }
}
