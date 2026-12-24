package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StreamReleaseFilterTest {
    private val turkishEpisodeOne = StreamReleaseContext(
        title = "الحفرة",
        originalTitle = "Çukur",
        originalLanguage = "tr",
        country = "Turkey",
        seasonNumber = 1,
        episodeNumber = 1,
    )

    private fun stream(
        name: String,
        filename: String? = null,
        description: String? = null,
    ) = StreamItem(
        name = name,
        title = filename,
        description = description,
        url = "https://example.test/${name.hashCode()}.mkv",
        addonName = "Test",
        addonId = "test",
        behaviorHints = StreamBehaviorHints(filename = filename),
    )

    @Test
    fun `hides The Pitt and other wrong-title releases for Turkish titles`() {
        val wrongShow = stream(
            name = "1080p WEB-DL",
            filename = "The.Pitt.S01E01.1080p.MAX.WEB-DL.DDP5.1.H.264-FLUX.mkv",
        )

        assertTrue(wrongShow.isHiddenByOriginalAudioFilter(turkishEpisodeOne, enabled = true))
    }

    @Test
    fun `hides Russian-only dubs even when they carry the right show name`() {
        val russian = stream(
            name = "720p WEBRip",
            filename = "Cukur.022.ser.01.sez.rus.profes..WEB-DLRip720p.mp4",
        )
        val russianDual = stream(
            name = "1080p WEB-DL",
            filename = "Cukur.S01E22.1080p.WEB-DL.Rus.Eng.x264.mkv",
        )

        assertTrue(russian.isHiddenByOriginalAudioFilter(turkishEpisodeOne, enabled = true))
        assertTrue(russianDual.isHiddenByOriginalAudioFilter(turkishEpisodeOne, enabled = true))
    }

    @Test
    fun `keeps a Turkish original release and a release that explicitly includes Turkish audio`() {
        val original = stream(
            name = "1080p GAIN Web-DL",
            filename = "Cukur S01E22 1080p GAIN Web-DL AAC H.264 - TURG.mkv",
        )
        val cdB2 = stream(
            name = "1080p WEB-DL",
            filename = "Çukur.S01E22.Sah.Mat.1080p.WEB-DL.x264.AAC-CDB2.mkv",
        )
        val dualWithTurkish = stream(
            name = "1080p WEB-DL",
            filename = "Cukur.S01E22.1080p.WEB-DL.TR.Rus.AAC.mkv",
        )

        assertFalse(original.isHiddenByOriginalAudioFilter(turkishEpisodeOne, enabled = true))
        assertFalse(cdB2.isHiddenByOriginalAudioFilter(turkishEpisodeOne, enabled = true))
        assertFalse(dualWithTurkish.isHiddenByOriginalAudioFilter(turkishEpisodeOne, enabled = true))
    }

    @Test
    fun `hides SHAHID offset numbering when episode one is requested`() {
        val offset = stream(
            name = "720p WEB-DLRip",
            filename = "Cukur.s01.e101.WEB-DLRip720p.mkv",
        )
        val matchingEpisode = turkishEpisodeOne.copy(episodeNumber = 101)

        assertTrue(offset.isHiddenByOriginalAudioFilter(turkishEpisodeOne, enabled = true))
        assertFalse(offset.isHiddenByOriginalAudioFilter(matchingEpisode, enabled = true))
    }

    @Test
    fun `hides Yama as a different release title when the original title is known`() {
        val yama = stream(
            name = "720p WEBRip",
            filename = "Yama.s01.e01.2017.L1.WEBRip720p.mp4",
        )

        assertTrue(yama.isHiddenByOriginalAudioFilter(turkishEpisodeOne, enabled = true))
    }

    @Test
    fun `without an original title only the near-identical wrong title is hidden`() {
        val context = StreamReleaseContext(
            title = "The Pit",
            country = "Turkey",
            seasonNumber = 1,
            episodeNumber = 1,
        )
        val wrongShow = stream(
            name = "1080p WEB-DL",
            filename = "The.Pitt.S01E01.1080p.AMZN.WEB-DL.H.264.mkv",
        )
        val alternateTitle = stream(
            name = "720p WEB-DL",
            filename = "Cukur.s01.e001.WEB-DLRip720p.mkv",
        )

        assertTrue(wrongShow.isHiddenByOriginalAudioFilter(context, enabled = true))
        assertFalse(alternateTitle.isHiddenByOriginalAudioFilter(context, enabled = true))
    }

    @Test
    fun `leaves non-Turkish titles and Turkish movies untouched`() {
        val englishContext = StreamReleaseContext(
            title = "The Pitt",
            originalTitle = "The Pitt",
            originalLanguage = "en",
            country = "United States",
            seasonNumber = 1,
            episodeNumber = 1,
        )
        val turkishMovie = StreamReleaseContext(
            title = "A Turkish Movie",
            originalTitle = "Bir Film",
            originalLanguage = "tr",
            country = "Turkey",
            isSeries = false,
        )
        val thePitt = stream(
            name = "1080p WEB-DL",
            filename = "The.Pitt.S01E01.1080p.AMZN.WEB-DL.H.264.mkv",
        )
        val shahid = stream(
            name = "1080p WEB-DL",
            filename = "The.Pitt.S01E01.1080p.SHAHID.WEB-DL.mkv",
        )

        assertFalse(thePitt.isHiddenByOriginalAudioFilter(englishContext, enabled = true))
        assertFalse(shahid.isHiddenByOriginalAudioFilter(englishContext, enabled = true))
        assertFalse(shahid.isHiddenByOriginalAudioFilter(turkishMovie, enabled = true))
        assertFalse(thePitt.isHiddenByOriginalAudioFilter(turkishEpisodeOne, enabled = false))
        assertFalse(shahid.isHiddenByOriginalAudioFilter(englishContext, enabled = false))
    }

    @Test
    fun `automation is allowed only for Turkish series`() {
        val nonTurkishSeries = StreamReleaseContext(
            title = "The Pitt",
            originalLanguage = "en",
            country = "United States",
            isSeries = true,
        )
        val turkishMovie = StreamReleaseContext(
            title = "A Turkish Movie",
            originalLanguage = "tr",
            country = "Turkey",
            isSeries = false,
        )

        assertTrue(turkishEpisodeOne.allowsTurkishSeriesAutomation())
        assertFalse(nonTurkishSeries.allowsTurkishSeriesAutomation())
        assertFalse(turkishMovie.allowsTurkishSeriesAutomation())
        assertFalse((null as StreamReleaseContext?).allowsTurkishSeriesAutomation())
    }
}
