package ru.smennik.app.data

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ru.smennik.app.domain.ShiftMove
import ru.smennik.app.domain.BulkPlan
import ru.smennik.app.domain.CustomCycle
import ru.smennik.app.domain.Person
import ru.smennik.app.domain.Workplace
import ru.smennik.app.domain.WorkSession
import ru.smennik.app.domain.WorkBreak
import ru.smennik.app.domain.WagePayment
import ru.smennik.app.domain.TariffVersion
import ru.smennik.app.domain.PaymentType
import ru.smennik.app.domain.WorkPattern
import ru.smennik.app.domain.WorkShift
import ru.smennik.app.reminders.AutomaticShiftStartScheduler
import ru.smennik.app.reminders.ShiftReminders
import ru.smennik.app.reminders.WorkdayNotifications
import ru.smennik.app.widgets.ShiftWidgetUpdater
import java.time.YearMonth
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.LocalDate

data class ShiftUiState(
    val shifts: List<WorkShift> = emptyList(),
    val sessions: List<WorkSession> = emptyList(),
    val payments: List<WagePayment> = emptyList(),
    val workplaces: List<Workplace> = emptyList(),
    val persons: List<Person> = emptyList(),
    val isLoading: Boolean = true,
    val isBusy: Boolean = false,
    val loadingError: String? = null
)

class ShiftViewModel(application: Application) : AndroidViewModel(application) {
    private val repository: ShiftRepository = SqliteShiftRepository(application.applicationContext)
    private val resolver = application.contentResolver
    private val writeMutex = Mutex()
    // Serialize the entire operation, including state publication and platform side effects.
    private val operationMutex = Mutex()
    private val _uiState = MutableStateFlow(ShiftUiState())
    val uiState: StateFlow<ShiftUiState> = _uiState.asStateFlow()

    init { load() }

    /** Called when the foreground clock reaches the next scheduled start. */
    fun checkAutomaticStart() = load()

    fun reload() {
        _uiState.update { it.copy(isLoading = true, loadingError = null) }
        load()
    }

    private fun load() {
        viewModelScope.launch {
            operationMutex.withLock {
            try {
                val snapshot = writeMutex.withLock {
                    withContext(Dispatchers.IO) {
                        runCatching { AutomaticShiftStartScheduler.catchUp(getApplication<Application>().applicationContext) }
                        repository.snapshot()
                    }
                }
                _uiState.update {
                    it.copy(shifts = snapshot.shifts, sessions = snapshot.sessions,
                        payments = snapshot.payments, workplaces = snapshot.workplaces,
                        persons = snapshot.persons, isLoading = false, loadingError = null)
                }
                withContext(Dispatchers.IO) {
                    runCatching {
                        ShiftReminders.sync(getApplication<Application>().applicationContext, snapshot.shifts)
                        ShiftWidgetUpdater.updateAll(getApplication<Application>().applicationContext)
                        WorkdayNotifications.sync(getApplication<Application>().applicationContext)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, loadingError = "Не удалось загрузить график: ${error.message ?: "ошибка базы данных"}")
                }
            }
            }
        }
    }

    private suspend fun <T> runOperation(action: suspend () -> T): Result<T> = operationMutex.withLock {
        _uiState.update { it.copy(isBusy = true) }
        try {
            Result.success(action())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        } finally {
            _uiState.update { it.copy(isBusy = false) }
        }
    }

    private suspend fun mutate(action: () -> Unit): Result<Unit> = runOperation {

            val shifts = writeMutex.withLock {
                withContext(Dispatchers.IO) {
                    action()
                    runCatching { AutomaticShiftStartScheduler.catchUp(getApplication<Application>().applicationContext) }
                    repository.snapshot()
                }
            }
            _uiState.update { it.copy(shifts = shifts.shifts, sessions = shifts.sessions,
                payments = shifts.payments, workplaces = shifts.workplaces,
                persons = shifts.persons, loadingError = null) }
            // Do not undo an already persisted user operation if Android disallows alarms.
            withContext(Dispatchers.IO) {
                runCatching {
                    ShiftReminders.sync(getApplication<Application>().applicationContext, shifts.shifts)
                    ShiftWidgetUpdater.updateAll(getApplication<Application>().applicationContext)
                    WorkdayNotifications.sync(getApplication<Application>().applicationContext)
                }
            }
    }

    suspend fun startWork(date: LocalDate, hourlyKopecks: Long, workplaceId: Long = 1): Result<Unit> =
        mutate { repository.startSession(date, hourlyKopecks, System.currentTimeMillis(), workplaceId) }

    suspend fun togglePause(id: Long): Result<Unit> =
        mutate { repository.togglePause(id, System.currentTimeMillis()) }

    suspend fun finishWork(id: Long): Result<Unit> =
        mutate { repository.finishSession(id, System.currentTimeMillis()) }

    suspend fun confirmAutomaticStart(id: Long): Result<Unit> =
        mutate { repository.confirmAutomaticStart(id) }

    suspend fun addPayment(date: LocalDate, amount: Long, type: PaymentType, workplaceId: Long = 1, accountingMonth: YearMonth? = null): Result<Unit> =
        mutate { repository.addPayment(date, amount, type, workplaceId, accountingMonth) }

    suspend fun removePayment(id: Long): Result<Unit> =
        mutate { repository.removePayment(id) }

    suspend fun editFinishedSession(
        id: Long, startMs: Long, endMs: Long, breakMinutes: Int
    ): Result<Unit> = mutate {
        repository.editFinishedSession(id, startMs, endMs, breakMinutes)
    }

    suspend fun addHistoricalSession(
        workplaceId: Long, startedMs: Long, endedMs: Long,
        hourlyKopecks: Long, breaks: List<WorkBreak>, legacyMinutes: Int
    ): Result<Unit> = mutate {
        repository.addManualSession(workplaceId,startedMs,endedMs,hourlyKopecks,breaks,legacyMinutes)
    }

    suspend fun editDetailedSession(
        id: Long, startedMs: Long, endedMs: Long, hourlyKopecks: Long,
        breaks: List<WorkBreak>, legacyMinutes: Int
    ): Result<Unit> = mutate {
        repository.editFinishedSessionDetailed(id,startedMs,endedMs,hourlyKopecks,breaks,legacyMinutes)
    }

    suspend fun deleteFinishedSession(id: Long): Result<Unit> =
        mutate { repository.deleteFinishedSession(id) }

    suspend fun addPerson(name: String): Result<Unit> = mutate { repository.addPerson(name) }

    suspend fun renamePerson(personId: Long, name: String): Result<Unit> =
        mutate { repository.renamePerson(personId,name) }

    suspend fun addWorkplace(name: String, hourlyKopecks: Long, personId: Long): Result<Unit> =
        mutate { repository.addWorkplace(name, hourlyKopecks,personId) }

    suspend fun addTariff(id: Long, tariff: TariffVersion): Result<Unit> = mutate { repository.addTariff(id, tariff) }

    suspend fun updatePayRules(id: Long, nightPercent: Int, overtimePercent: Int,
                               overtimeAfterMinutes: Int): Result<Unit> =
        mutate { repository.updatePayRules(id, nightPercent, overtimePercent, overtimeAfterMinutes) }

    suspend fun updateMonthlyGoal(id: Long, goalKopecks: Long): Result<Unit> =
        mutate { repository.updateMonthlyGoal(id, goalKopecks) }

    suspend fun applyBulkPlan(plan: BulkPlan): Result<Unit> =
        mutate { repository.applyBulkPlan(plan) }

    suspend fun movePlannedShifts(move: ShiftMove): Result<Unit> =
        mutate { repository.movePlannedShifts(move) }

    suspend fun save(shift: WorkShift): Result<Unit> = mutate { repository.save(shift) }
    suspend fun remove(date: LocalDate, workplaceId: Long = 1): Result<Unit> =
        mutate { repository.remove(date, workplaceId) }

    suspend fun generate(
        anchor: LocalDate,
        pattern: WorkPattern,
        startMinutes: Int,
        endMinutes: Int,
        hourlyKopecks: Long,
        replaceExisting: Boolean, workplaceId: Long = 1
    ): Result<Unit> = mutate {
        repository.fillPattern(anchor, pattern, startMinutes, endMinutes, hourlyKopecks, replaceExisting, workplaceId)
    }

    suspend fun generateCustom(
        anchor: LocalDate, mask: String, startMinutes: Int, endMinutes: Int,
        hourlyKopecks: Long, replaceExisting: Boolean, workplaceId: Long
    ): Result<Unit> = mutate {
        repository.fillCustomPattern(anchor, CustomCycle(mask), startMinutes, endMinutes,
            hourlyKopecks, replaceExisting, workplaceId)
    }

    suspend fun exportMonthlyCsv(
        uri: Uri, workplaceId: Long, month: YearMonth
    ): Result<Unit> = runOperation {
            writeMutex.withLock {
                withContext(Dispatchers.IO) {
                    val workplace = repository.workplaces().firstOrNull { it.id == workplaceId }
                        ?: error("Место работы не найдено.")
                    val csv = MonthlyCsv.generate(
                        workplace,
                        month,
                        repository.allSessions().filter { it.workplaceId == workplaceId },
                        repository.allPayments().filter { it.workplaceId == workplaceId },
                        System.currentTimeMillis()
                    )
                    val output = resolver.openOutputStream(uri, "w")
                        ?: throw IOException("Не удалось открыть CSV-файл.")
                    output.use { it.write(byteArrayOf(0xEF.toByte(),0xBB.toByte(),0xBF.toByte()))
                        it.write(csv.toByteArray(Charsets.UTF_8)) }
                }
            }
    }

    suspend fun exportBackup(uri: Uri): Result<Unit> = runOperation {
            writeMutex.withLock {
                withContext(Dispatchers.IO) {
                    val snapshot = repository.snapshot()
                    val bytes = ShiftBackup.encode(snapshot.shifts, snapshot.sessions, snapshot.payments,
                        snapshot.workplaces,snapshot.persons)
                    val output = resolver.openOutputStream(uri, "w")
                        ?: throw IOException("Не удалось открыть выбранный файл для записи.")
                    output.use { it.write(bytes) }
                }
            }
    }

    suspend fun importBackup(uri: Uri): Result<Int> = runOperation {
            val restored = withContext(Dispatchers.IO) {
                val input = resolver.openInputStream(uri)
                    ?: throw IOException("Не удалось открыть выбранный файл.")
                input.use { stream ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > ShiftBackup.MAX_BYTES) {
                            throw IOException("Файл больше 5 МБ и не может быть импортирован.")
                        }
                        output.write(buffer, 0, count)
                    }
                    ShiftBackup.decodeSnapshot(output.toByteArray())
                }
            }
            val updated = writeMutex.withLock {
                withContext(Dispatchers.IO) {
                    repository.replaceAllSnapshot(restored)
                    AutomaticShiftStartScheduler.resetPersonOverrides(getApplication<Application>().applicationContext)
                    ru.smennik.app.reminders.PaydayReminders.resetDeliveryHistory(getApplication<Application>().applicationContext)
                    repository.snapshot()
                }
            }
            _uiState.update { it.copy(shifts = updated.shifts, sessions = updated.sessions,
                payments = updated.payments, workplaces = updated.workplaces,
                persons = updated.persons, loadingError = null) }
            withContext(Dispatchers.IO) {
                runCatching {
                    ShiftReminders.sync(getApplication<Application>().applicationContext, updated.shifts)
                    ShiftWidgetUpdater.updateAll(getApplication<Application>().applicationContext)
                    WorkdayNotifications.sync(getApplication<Application>().applicationContext)
                }
            }
            restored.shifts.size + restored.sessions.size + restored.payments.size
    }

    override fun onCleared() {
        repository.close()
        super.onCleared()
    }
}
