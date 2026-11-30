package ru.smennik.app.domain

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ProfileAutomationTest {
    private val date = LocalDate.of(2026,11,29)
    private val jobs = listOf(Workplace(1,"A",personId=1),Workplace(2,"B",personId=1),Workplace(3,"C",personId=2))
    private val shifts = (1L..4L).map { WorkShift(date,DayType.WORK,workplaceId=it) }
    @Test fun legacyGlobalDefaultIsInherited() {
        assertEquals(listOf(1L,2L,3L),eligibleAutomaticShifts(shifts,jobs,true,emptyMap()).map { it.workplaceId })
        assertTrue(eligibleAutomaticShifts(shifts,jobs,false,emptyMap()).isEmpty())
    }
    @Test fun disablingPersonDoesNotDisableOtherPeople() {
        assertEquals(listOf(3L),eligibleAutomaticShifts(shifts,jobs,true,mapOf(1L to false)).map { it.workplaceId })
    }
    @Test fun enablingPersonOverridesDisabledDefault() {
        assertEquals(listOf(1L,2L),eligibleAutomaticShifts(shifts,jobs,false,mapOf(1L to true)).map { it.workplaceId })
    }
    @Test fun unknownWorkplaceNeverStarts() {
        assertTrue(eligibleAutomaticShifts(listOf(shifts.last()),jobs,true,mapOf(4L to true)).isEmpty())
    }
}
