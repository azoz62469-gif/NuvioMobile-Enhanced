package com.nuvio.app.features.downloads

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import kotlin.test.Test
import kotlin.test.assertEquals

class BatchDownloadSelectionTest {
    private val meta = MetaDetails(
        id = "show",
        type = "series",
        name = "Show",
    )

    private fun plan(selected: Set<String> = emptySet()) = BatchDownloadPlan(
        meta = meta,
        availableSeasons = listOf(1, 2),
        episodesBySeason = mapOf(
            1 to listOf(
                MetaVideo(id = "s1e1", title = "One", season = 1, episode = 1),
                MetaVideo(id = "s1e2", title = "Two", season = 1, episode = 2),
                MetaVideo(id = "s1e3", title = "Three", season = 1, episode = 3),
            ),
            2 to listOf(
                MetaVideo(id = "s2e1", title = "Two One", season = 2, episode = 1),
            ),
        ),
        selectedEpisodeKeys = selected,
    )

    @Test
    fun `whole season selects every episode and drops selections from other seasons`() {
        val updated = plan(selected = setOf("2_1")).withWholeSeasonSelection(season = 1)

        assertEquals(setOf("1_1", "1_2", "1_3"), updated.selectedEpisodeKeys)
    }

    @Test
    fun `whole season skips episodes that already have a download`() {
        val updated = plan().withWholeSeasonSelection(
            season = 1,
            unavailableKeys = setOf("1_2"),
        )

        assertEquals(setOf("1_1", "1_3"), updated.selectedEpisodeKeys)
    }

    @Test
    fun `whole season ignores videos without an episode number`() {
        val specialPlan = plan().copy(
            episodesBySeason = mapOf(
                1 to listOf(
                    MetaVideo(id = "featurette", title = "Featurette", season = 1),
                    MetaVideo(id = "s1e1", title = "One", season = 1, episode = 1),
                ),
            ),
        )

        val updated = specialPlan.withWholeSeasonSelection(season = 1)

        assertEquals(setOf("1_1"), updated.selectedEpisodeKeys)
    }
}
