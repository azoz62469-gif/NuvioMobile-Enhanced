package com.nuvio.app.features.calendar

internal const val HOME_UPCOMING_EPISODE_DAYS = 7L
internal const val HOME_UPCOMING_EPISODE_LIMIT = 40

/** Upcoming episodes from today through the end of this week, including already-aired episodes today. */
internal fun CalendarUiState.homeUpcomingEntries(
    windowDays: Long = HOME_UPCOMING_EPISODE_DAYS,
    limit: Int = HOME_UPCOMING_EPISODE_LIMIT,
): List<CalendarEntry> {
    val endDay = today + windowDays.coerceAtLeast(0L)
    return this.days
        .asSequence()
        .filter { day -> day.epochDay in today..endDay }
        .flatMap { day -> day.entries.asSequence() }
        .sortedWith(
            compareBy<CalendarEntry> { it.releasedAt }
                .thenBy { it.name.lowercase() }
                .thenBy { it.episode.season }
                .thenBy { it.episode.episode },
        )
        .take(limit)
        .toList()
}
