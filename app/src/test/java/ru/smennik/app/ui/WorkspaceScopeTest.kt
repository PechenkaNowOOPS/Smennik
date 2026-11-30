package ru.smennik.app.ui

import org.junit.Assert.*
import org.junit.Test
import ru.smennik.app.data.ShiftUiState
import ru.smennik.app.domain.Person
import ru.smennik.app.domain.Workplace

class WorkspaceScopeTest {
    private val state = ShiftUiState(
        persons = listOf(Person(1L, "First"), Person(2L, "Second")),
        workplaces = listOf(Workplace(10L, "A", personId = 1L),
            Workplace(11L, "B", personId = 1L), Workplace(20L, "C", personId = 2L))
    )

    @Test fun foreignWorkplaceFallsBackToOwnJob() {
        val scope = projectWorkspace(state, 1L, 20L, AppRoute.INCOME)
        assertEquals(10L, scope.selectedId)
        assertEquals(listOf(10L, 11L), scope.personWorkplaces.map { it.id })
    }

    @Test fun aggregateReadsAreScopedToPerson() {
        val scope = projectWorkspace(state, 2L, 0L, AppRoute.SCHEDULE)
        assertEquals(0L, scope.selectedId)
        assertEquals(listOf(20L), scope.personWorkplaces.map { it.id })
        assertEquals(20L, scope.selectedWorkplace.id)
    }

    @Test fun mutationRouteResolvesConcreteWorkplace() {
        assertEquals(20L, projectWorkspace(state, 2L, 0L, AppRoute.INCOME).selectedId)
    }

    @Test fun validSelectionAndMissingPersonFallback() {
        assertEquals(11L, projectWorkspace(state, 1L, 11L, AppRoute.TODAY).selectedId)
        assertEquals(1L, projectWorkspace(state, 99L, 99L, AppRoute.TODAY).selectedPerson.id)
    }
}
