package ru.smennik.app.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import ru.smennik.app.domain.*
import java.security.MessageDigest
import java.time.LocalDate

class AutomaticStartBackupTest {
    private val date = LocalDate.of(2026, 11, 30)
    private val session = WorkSession(
        id = 1L, date = date, startedMs = 1_796_000_000_000L,
        endedMs = 1_796_003_600_000L, hourlyKopecks = 34_350L,
        payRules = SessionPayRules(20, 30, 480, fixedKopecks = 10_000L),
        automaticStartReview = AutomaticStartReview.PENDING
    )

    @Test fun reviewStatesSurviveBackup() {
        for (review in AutomaticStartReview.entries) {
            val original = session.copy(automaticStartReview = review)
            val encoded = ShiftBackup.encode(emptyList(), listOf(original), emptyList())
            val restored = ShiftBackup.decodeSnapshot(encoded).sessions.single()
            assertEquals(original, restored)
        }
    }

    @Test fun olderCopiesDoNotInventReviewState() {
        for (version in 1..12) {
            val restored = ShiftBackup.decodeSnapshot(legacyBackup(version))
            assertEquals(date, restored.shifts.single().date)
            if (version < 3) {
                assertTrue(restored.sessions.isEmpty())
            } else {
                val actual = restored.sessions.single()
                assertEquals(34_350L, actual.hourlyKopecks)
                assertEquals(AutomaticStartReview.UNKNOWN, actual.automaticStartReview)
                assertEquals(if (version >= 11) 10_000L else 0L, actual.payRules?.fixedKopecks ?: 0L)
            }
        }
    }

    @Test fun rejectsConfirmedReviewOnActiveSession() {
        val encoded = ShiftBackup.encode(emptyList(), listOf(session), emptyList())
        val envelope = JSONObject(encoded.decodeToString())
        val payload = JSONObject(envelope.getString("payload"))
        payload.getJSONArray("sessions").getJSONObject(0)
            .put("endedMs", JSONObject.NULL)
            .put("automaticStartReview", AutomaticStartReview.CONFIRMED.name)
        assertThrows(IllegalArgumentException::class.java) {
            ShiftBackup.decodeSnapshot(withChecksum(envelope, payload))
        }
    }

    private fun legacyBackup(version: Int): ByteArray {
        val encoded = ShiftBackup.encode(listOf(WorkShift(date, DayType.WORK)), listOf(session), emptyList())
        val envelope = JSONObject(encoded.decodeToString())
        val payload = JSONObject(envelope.getString("payload")).put("version", version)
        val shift = payload.getJSONArray("shifts").getJSONObject(0)
        val actual = payload.getJSONArray("sessions").getJSONObject(0)
        val workplace = payload.getJSONArray("workplaces").getJSONObject(0)
        val rules = actual.getJSONObject("payRules")

        actual.remove("automaticStartReview")
        if (version < 11) {
            workplace.remove("tariffs")
            rules.remove("hourlyEnabled")
            rules.remove("fixedKopecks")
        }
        if (version < 10) actual.remove("payRules")
        if (version < 9) {
            payload.remove("persons")
            workplace.remove("personId")
        }
        if (version < 8) actual.remove("breaks")
        if (version < 7) workplace.remove("monthlyGoalKopecks")
        if (version < 5) {
            workplace.remove("nightBonusPercent")
            workplace.remove("overtimeBonusPercent")
            workplace.remove("overtimeAfterMinutes")
        }
        if (version < 4) {
            payload.remove("workplaces")
            shift.remove("workplaceId")
            actual.remove("workplaceId")
        }
        if (version < 3) {
            payload.remove("sessions")
            payload.remove("payments")
        }
        if (version < 2) shift.remove("origin")
        return withChecksum(envelope, payload)
    }

    private fun withChecksum(envelope: JSONObject, payload: JSONObject): ByteArray {
        val text = payload.toString()
        val checksum = MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray())
            .joinToString("") { "%02x".format(it) }
        return envelope.put("payload", text).put("sha256", checksum).toString().encodeToByteArray()
    }
}
