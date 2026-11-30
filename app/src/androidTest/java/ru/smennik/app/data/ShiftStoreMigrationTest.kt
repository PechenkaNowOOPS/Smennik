package ru.smennik.app.data

import android.database.sqlite.SQLiteConstraintException
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import ru.smennik.app.domain.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ShiftStoreMigrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "smennik-migration-test-${UUID.randomUUID()}.db"
    private val day = LocalDate.of(2026, 11, 30)
    private val start = day.atTime(8, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private val accountingMonth = YearMonth.of(2026, 10)
    private val pauses = listOf(WorkBreak(start + 600_000, start + 1_200_000, false))

    @After fun removeTestDatabase() {
        context.deleteDatabase(name)
    }

    @Test fun migrateV8AndFreezeLegacyPayRules() = verifyMigration(8, false)

    @Test fun repairEarlyV9WithoutLosingPayRules() = verifyMigration(9, false)

    @Test fun migrateLateV9AndPreserveAccountingMonth() = verifyMigration(9, true)

    @Test fun repairV10UpgradedFromEarlyV9() = verifyMigration(10, false)

    @Test fun migrateCompleteV10AndPreserveAccountingMonth() = verifyMigration(10, true)

    @Test fun reviewSurvivesReopenAndBackup() {
        val planned = WorkShift(day, DayType.WORK, startMinutes = 480, endMinutes = 960)
        val pending = ShiftStore(context, name).use { store ->
            store.save(planned)
            assertTrue(store.startScheduledSessionIfDue(planned, start + 60_000, ZoneOffset.UTC))
            assertFalse(store.startScheduledSessionIfDue(planned, start + 90_000, ZoneOffset.UTC))
            val active = store.allSessions().single()
            assertEquals(AutomaticStartReview.PENDING, active.automaticStartReview)
            assertThrows(IllegalStateException::class.java) { store.confirmAutomaticStart(active.id) }
            store.finishSession(active.id, start + 3_600_221)
            store.allSessions().single()
        }
        assertEquals(AutomaticStartReview.PENDING, pending.automaticStartReview)
        ShiftStore(context, name).use { store ->
            assertEquals(pending, store.allSessions().single())
            store.confirmAutomaticStart(pending.id)
            val confirmed = pending.copy(automaticStartReview = AutomaticStartReview.CONFIRMED)
            assertEquals(confirmed, store.allSessions().single())
            val bytes = ShiftBackup.encode(listOf(planned), listOf(confirmed), emptyList())
            repeat(2) {
                store.replaceAllSnapshot(ShiftBackup.decodeSnapshot(bytes))
                val restored = store.allSessions().single()
                assertEquals(confirmed.copy(id = restored.id), restored)
            }
        }
    }

    @Test fun failedRestoreLeavesEveryTableUnchanged() {
        ShiftStore(context, name).use { store ->
            val planned = WorkShift(day, DayType.WORK)
            store.save(planned)
            store.addManualSession(1, start, start + 3_600_000, 34_350, pauses)
            store.addPayment(day, 50, PaymentType.ADVANCE, 1, accountingMonth)
            val original = store.consistentSnapshot()

            val invalid = ShiftBackup.Snapshot(
                shifts = listOf(planned, planned), sessions = emptyList(), payments = emptyList()
            )
            assertThrows(SQLiteConstraintException::class.java) { store.replaceAllSnapshot(invalid) }
            assertEquals(original, store.consistentSnapshot())
        }
    }

    @Test fun exportSnapshotIsConsistentDuringAutomaticStart() {
        val planned = WorkShift(day, DayType.WORK, startMinutes = 480, endMinutes = 960)
        val workers = Executors.newFixedThreadPool(2)
        val startTogether = CountDownLatch(1)
        try {
            ShiftStore(context, name).use { store ->
                store.save(planned)
                val writer = workers.submit<Boolean> {
                    check(startTogether.await(10, TimeUnit.SECONDS))
                    ShiftStore(context, name).use {
                        it.startScheduledSessionIfDue(planned, start + 60_000, ZoneOffset.UTC)
                    }
                }
                val reader = workers.submit<ShiftBackup.Snapshot> {
                    check(startTogether.await(10, TimeUnit.SECONDS))
                    val data = store.consistentSnapshot()
                    ShiftBackup.decodeSnapshot(
                        ShiftBackup.encode(data.shifts, data.sessions, data.payments, data.workplaces, data.persons)
                    )
                }
                startTogether.countDown()
                assertTrue(writer.get(20, TimeUnit.SECONDS))
                val exported = reader.get(20, TimeUnit.SECONDS)
                assertEquals(listOf(planned), exported.shifts)
                assertTrue(exported.sessions.size <= 1)
                exported.sessions.forEach {
                    assertEquals(AutomaticStartReview.PENDING, it.automaticStartReview)
                    assertEquals(start, it.startedMs)
                    assertEquals(planned.workplaceId, it.workplaceId)
                }
                assertEquals(AutomaticStartReview.PENDING, store.allSessions().single().automaticStartReview)
            }
        } finally {
            workers.shutdownNow()
        }
    }

    private fun verifyMigration(version: Int, hasAccountingMonth: Boolean) {
        val workplaceId = ShiftStore(context, name).use { store ->
            val personId = store.addPerson("Испытатель")
            val workplaceId = store.workplaces().single { it.personId == personId }.id
            store.updatePayRules(workplaceId, 20, 30, 480)
            store.save(WorkShift(day, DayType.WORK, workplaceId = workplaceId))
            store.addManualSession(workplaceId, start, start + 3_600_000, 34_350, pauses)
            store.updatePayRules(workplaceId, 40, 50, 540)
            store.addPayment(day, 12_345, PaymentType.SALARY, workplaceId, accountingMonth)

            // Materialize each historical schema from its shared tables and columns.
            val db = store.writableDatabase
            db.execSQL("ALTER TABLE work_sessions DROP COLUMN auto_start_review")
            if (version < 10) {
                db.execSQL("ALTER TABLE work_sessions DROP COLUMN snap_hourly")
                db.execSQL("ALTER TABLE work_sessions DROP COLUMN snap_fixed")
                db.execSQL("ALTER TABLE workplaces DROP COLUMN tariff_history")
            }
            if (version < 9) {
                db.execSQL("ALTER TABLE work_sessions DROP COLUMN snap_night")
                db.execSQL("ALTER TABLE work_sessions DROP COLUMN snap_overtime")
                db.execSQL("ALTER TABLE work_sessions DROP COLUMN snap_after")
            }
            if (!hasAccountingMonth) db.execSQL("ALTER TABLE wage_payments DROP COLUMN accounting_month")
            db.version = version
            workplaceId
        }
        repeat(2) {
            ShiftStore(context, name).use { store ->
                assertEquals(11, store.readableDatabase.version)
                assertEquals(2, store.persons().size)
                assertEquals(workplaceId, store.all().single().workplaceId)
                val session = store.allSessions().single()
                assertEquals(workplaceId, session.workplaceId)
                assertEquals(34_350L, session.hourlyKopecks)
                assertEquals(pauses, session.breaks)
                assertEquals(AutomaticStartReview.UNKNOWN, session.automaticStartReview)
                val expectedRules = if (version == 8) SessionPayRules(40, 50, 540) else SessionPayRules(20, 30, 480)
                assertEquals(expectedRules, session.payRules)
                val payment = store.allPayments().single()
                assertEquals(workplaceId, payment.workplaceId)
                assertEquals(12_345L, payment.amountKopecks)
                assertEquals(if (hasAccountingMonth) accountingMonth else null, payment.accountingMonth)
            }
        }
    }
}
