package ru.smennik.app.ui

import ru.smennik.app.data.ShiftUiState
import ru.smennik.app.domain.*

/** Pure read projection: screen filters never mix different persons' work records. */
internal data class WorkspaceScope(
    val selectedPerson: Person,
    val personWorkplaces: List<Workplace>,
    val selectedWorkplace: Workplace,
    val selectedId: Long,
    val personShifts: List<WorkShift>,
    val personSessions: List<WorkSession>,
    val personPayments: List<WagePayment>
) {
    val shiftsOfJob = personShifts.filter { selectedId == 0L || it.workplaceId == selectedId }
    val sessionsOfJob = personSessions.filter { selectedId == 0L || it.workplaceId == selectedId }
    val paymentsOfJob = personPayments.filter { selectedId == 0L || it.workplaceId == selectedId }
}

internal fun projectWorkspace(state: ShiftUiState, requestedPerson: Long, requestedWorkplace: Long,
    route: AppRoute): WorkspaceScope {
    val person = state.persons.firstOrNull { it.id == requestedPerson }
        ?: state.persons.firstOrNull() ?: Person(1L, "Я")
    val jobs = state.workplaces.filter { it.personId == person.id }
    val jobIds = jobs.map { it.id }.toSet()
    val job = jobs.firstOrNull { it.id == requestedWorkplace }
        ?: jobs.firstOrNull() ?: Workplace(1L, "Основная работа")
    val id = resolveWorkplaceId(requestedWorkplace, job.id, route)
    return WorkspaceScope(person, jobs, job, id,
        state.shifts.filter { it.workplaceId in jobIds },
        state.sessions.filter { it.workplaceId in jobIds },
        state.payments.filter { it.workplaceId in jobIds })
}
