package ru.smennik.app.domain

/** A missing override inherits the old device-wide preference. Unknown jobs
 * are never eligible for an automatic start. */
internal fun eligibleAutomaticShifts(shifts: List<WorkShift>, workplaces: List<Workplace>,
    defaultEnabled: Boolean, overrides: Map<Long, Boolean>): List<WorkShift> {
    val owners = workplaces.associate { it.id to it.personId }
    return shifts.filter { shift ->
        val person = owners[shift.workplaceId]
        person != null && (overrides[person] ?: defaultEnabled)
    }
}
