package ru.smennik.app.ui

import org.junit.Assert.*
import org.junit.Test

class AppRouteTest {
    @Test fun threePrimaryDestinations() {
        assertEquals(listOf(AppRoute.TODAY, AppRoute.SCHEDULE, AppRoute.INCOME), PrimaryRoutes)
        assertEquals(AppRoute.INCOME, AppRoute.ANALYTICS.primary)
        assertNull(AppRoute.PROFILE.primary)
    }
    @Test fun restoresByStableName() {
        AppRoute.entries.forEach { assertEquals(it, AppRoute.restore(it.name)) }
        assertEquals(AppRoute.TODAY, AppRoute.restore("unknown"))
    }
    @Test fun backReturnsToParent() {
        assertEquals(AppRoute.INCOME, backDestination(AppRoute.ANALYTICS, AppRoute.TODAY))
        assertEquals(AppRoute.ANALYTICS, backDestination(AppRoute.PROFILE, AppRoute.ANALYTICS))
        assertEquals(AppRoute.TODAY, backDestination(AppRoute.PROFILE, AppRoute.PROFILE))
        assertEquals(AppRoute.TODAY, backDestination(AppRoute.SCHEDULE, AppRoute.TODAY))
        assertEquals(AppRoute.TODAY, backDestination(AppRoute.INCOME, AppRoute.TODAY))
    }
    @Test fun aggregateScopeNeverUsedForSingleJobMutations() {
        assertEquals(0L, resolveWorkplaceId(0L, 7L, AppRoute.SCHEDULE))
        assertEquals(0L, resolveWorkplaceId(0L, 7L, AppRoute.ANALYTICS))
        for (route in listOf(AppRoute.INCOME, AppRoute.TODAY, AppRoute.PROFILE)) {
            assertEquals(7L, resolveWorkplaceId(0L, 7L, route))
        }
        AppRoute.entries.forEach { assertEquals(7L, resolveWorkplaceId(99L, 7L, it)) }
    }
}
