package com.nuvio.app.features.calendar

import com.nuvio.app.features.home.MetaPreview
import kotlin.test.Test
import kotlin.test.assertEquals

class CalendarHomeUpcomingTest {
    private fun entry(
        key: String,
        title: String,
        releasedAt: Long,
        season: Int = 1,
        episode: Int = 1,
    ) = CalendarEntry(
        key = key,
        contentId = "show-$key",
        contentType = "series",
        name = title,
        poster = null,
        background = null,
        episode = CalendarEpisode(
            videoId = "video-$key",
            season = season,
            episode = episode,
            title = "Episode $episode",
            released = "2026-12-22T20:00:00Z",
        ),
        releasedAt = releasedAt,
    )

    @Test
    fun `home upcoming keeps today through the next seven days in air order`() {
        val state = CalendarUiState(
            today = 100L,
            days = listOf(
                CalendarDay(99L, listOf(entry("yesterday", "Yesterday", 1L))),
                CalendarDay(100L, listOf(entry("today", "Today", 5L))),
                CalendarDay(101L, listOf(entry("tomorrow", "Tomorrow", 7L))),
                CalendarDay(107L, listOf(entry("week", "This Week", 9L))),
                CalendarDay(108L, listOf(entry("late", "Too Late", 11L))),
            ),
        )

        assertEquals(
            listOf("Today", "Tomorrow", "This Week"),
            state.homeUpcomingEntries().map(CalendarEntry::name),
        )
    }

    @Test
    fun `home upcoming sorts same-day episodes by series then season and episode`() {
        val state = CalendarUiState(
            today = 100L,
            days = listOf(
                CalendarDay(
                    100L,
                    listOf(
                        entry("b", "Beta", 10L, season = 2, episode = 1),
                        entry("a2", "Alpha", 10L, season = 1, episode = 2),
                        entry("a1", "Alpha", 10L, season = 1, episode = 1),
                    ),
                ),
            ),
        )

        assertEquals(
            listOf("a1", "a2", "b"),
            state.homeUpcomingEntries().map(CalendarEntry::key),
        )
    }

    @Test
    fun `discovery targets keep distinct series from home catalogs`() {
        val targets = calendarDiscoveryTargets(
            items = listOf(
                MetaPreview(id = "tt1", type = "series", name = "One"),
                MetaPreview(id = "tt1", type = "series", name = "One duplicate"),
                MetaPreview(id = "tt2", type = "movie", name = "Movie"),
                MetaPreview(id = "tt3", type = "series", name = "Three"),
            ),
            limit = 10,
        )

        assertEquals(listOf("tt1", "tt3"), targets.map(CalendarTarget::contentId))
    }
}
