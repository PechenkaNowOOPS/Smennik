package ru.smennik.app.ui

/** Stable names for saved navigation state; never use enum ordinals as persistent IDs. */
internal enum class AppRoute(val label: String, val iconIndex: Int, val allowsAllWorkplaces: Boolean = false) {
    TODAY("Сегодня", 0), SCHEDULE("График", 1, true), INCOME("Доходы", 2),
    ANALYTICS("Аналитика", 3, true), PROFILE("Профиль", 4);

    val primary: AppRoute?
        get() = when (this) { ANALYTICS -> INCOME; PROFILE -> null; else -> this }

    companion object {
        fun restore(name: String): AppRoute = entries.firstOrNull { it.name == name } ?: TODAY
    }
}
internal val PrimaryRoutes = listOf(AppRoute.TODAY, AppRoute.SCHEDULE, AppRoute.INCOME)

internal fun backDestination(route: AppRoute, profileReturn: AppRoute): AppRoute = when (route) {
    AppRoute.PROFILE -> if (profileReturn == AppRoute.PROFILE) AppRoute.TODAY else profileReturn
    AppRoute.ANALYTICS -> AppRoute.INCOME
    else -> AppRoute.TODAY
}

/** Aggregate reads are only allowed in calendar/analytics; mutation screens require a real workplace. */
internal fun resolveWorkplaceId(requested: Long, fallback: Long, route: AppRoute): Long =
    if (requested == 0L && route.allowsAllWorkplaces) 0L else fallback
