package com.nuvio.app.features.streams

import com.nuvio.app.features.downloads.DownloadPreferredResolution
import kotlin.test.Test
import kotlin.test.assertEquals

class StreamSourcePrefillSelectorTest {
    private val device = SmartDeviceProfile(
        screen = SmartScreenInfo(
            longSidePx = 1920,
            shortSidePx = 1080,
            hdrFormats = emptySet(),
            hevcHardware = true,
            av1Hardware = false,
            decodes4k = false,
            externalDisplay = false,
            isTablet = false,
        ),
        onWifi = true,
        memoryMb = 8_000,
    )

    private fun stream(name: String, size: Long? = null) = StreamItem(
        name = name,
        url = "https://example.test/${name.replace(' ', '-')}.mkv",
        addonName = "Test",
        addonId = "test",
        behaviorHints = StreamBehaviorHints(videoSize = size),
    )

    @Test fun `chooses smallest at or above preferred resolution`() {
        val streams = listOf(stream("2160p", 80_000_000), stream("1080p", 30_000_000), stream("720p", 15_000_000))
        assertEquals(
            "1080p",
            StreamSourcePrefillSelector.selectForBatch(
                streams,
                DownloadPreferredResolution.P1080,
                smartSettings = null,
                device = device,
            )?.stream?.name,
        )
    }

    @Test fun `falls back to highest lower resolution`() {
        val streams = listOf(stream("720p", 30_000_000), stream("1080p", 60_000_000))
        assertEquals(
            "1080p",
            StreamSourcePrefillSelector.selectForBatch(
                streams,
                DownloadPreferredResolution.P2160,
                smartSettings = null,
                device = device,
            )?.stream?.name,
        )
    }

    @Test fun `unknown resolution falls back to smallest stream`() {
        val streams = listOf(stream("WEB-DL", 35_000_000), stream("BluRay", 20_000_000))
        assertEquals(
            "BluRay",
            StreamSourcePrefillSelector.selectForBatch(streams, smartSettings = null, device = device)?.stream?.name,
        )
    }

    @Test fun `known size beats unknown size`() {
        val streams = listOf(stream("720p", null), stream("720p", 25_000_000))
        assertEquals(
            25_000_000L,
            StreamSourcePrefillSelector.selectForBatch(streams, smartSettings = null, device = device)?.sizeBytes,
        )
    }

    @Test fun `skips a smaller torrent when debrid cannot resolve it`() {
        // No debrid is configured in tests, so the torrent has no way to become a download.
        val torrent = StreamItem(
            name = "1080p torrent",
            infoHash = "0123456789abcdef0123456789abcdef01234567",
            addonName = "Test",
            addonId = "addon:test",
            behaviorHints = StreamBehaviorHints(videoSize = 20_000_000),
        )
        val streams = listOf(torrent, stream("1080p direct", 40_000_000))
        assertEquals(
            "1080p direct",
            StreamSourcePrefillSelector.selectForBatch(
                streams,
                DownloadPreferredResolution.P1080,
                smartSettings = null,
                device = device,
            )?.stream?.name,
        )
    }

    @Test fun `smart ranking picks the best match instead of the smallest file`() {
        val streams = listOf(stream("1080p H264", 14_000_000), stream("1080p HEVC", 60_000_000))

        assertEquals(
            "1080p HEVC",
            StreamSourcePrefillSelector.selectForBatch(
                streams = streams,
                preferredResolution = DownloadPreferredResolution.P1080,
                smartSettings = SmartStreamSettings(),
                device = device,
            )?.stream?.name,
        )
    }

    @Test fun `smart ranking keeps the preferred download resolution as a floor`() {
        // The 720p stream ranks higher (AV1 without hardware decoding scores low), but the
        // download preference asks for 1080p, so the 1080p stream is picked instead.
        val streams = listOf(stream("720p H264", 20_000_000), stream("1080p AV1", 30_000_000))

        assertEquals(
            "1080p AV1",
            StreamSourcePrefillSelector.selectForBatch(
                streams = streams,
                preferredResolution = DownloadPreferredResolution.P1080,
                smartSettings = SmartStreamSettings(),
                device = device,
            )?.stream?.name,
        )
    }

    @Test fun `hides SHAHID cut releases so the original Turkish episode is picked`() {
        val shahidCut = stream("1080p SHAHID WEB-DL", 20_000_000)
        val original = stream("1080p GAIN Web-DL", 90_000_000)

        assertEquals(
            "1080p GAIN Web-DL",
            StreamSourcePrefillSelector.selectForBatch(
                streams = listOf(shahidCut, original),
                preferredResolution = DownloadPreferredResolution.P1080,
                smartSettings = SmartStreamSettings(),
                device = device,
            )?.stream?.name,
        )
    }

    @Test fun `detects SHAHID tagged releases from name title or description`() {
        val named = stream("1080p SHAHID WEB-DL", 20_000_000)
        val titled = StreamItem(
            name = "1080p WEB-DL",
            title = "The.Pit.S01E022.1080p.SHAHID.WEB-DL.DUAL.AAC2.0.H.264-47SOUL.mkv",
            url = "https://example.test/episode.mkv",
            addonName = "Test",
            addonId = "test",
        )
        val original = stream("1080p GAIN Web-DL", 90_000_000)

        assertEquals(true, named.isShahidCutRelease())
        assertEquals(true, titled.isShahidCutRelease())
        assertEquals(false, original.isShahidCutRelease())
    }

    @Test fun `batch download skips wrong-show and Russian releases for a Turkish title`() {
        val wrongShow = StreamItem(
            name = "1080p WEB-DL",
            title = "The.Pitt.S01E01.1080p.WEB-DL.mkv",
            url = "https://example.test/the-pitt.mkv",
            addonName = "Test",
            addonId = "test",
            behaviorHints = StreamBehaviorHints(
                filename = "The.Pitt.S01E01.1080p.WEB-DL.mkv",
                videoSize = 3_000_000_000L,
            ),
        )
        val russian = StreamItem(
            name = "1080p WEBRip",
            title = "Cukur.S01E01.1080p.rus.profes.WEB-DLRip.mkv",
            url = "https://example.test/cukur-rus.mkv",
            addonName = "Test",
            addonId = "test",
            behaviorHints = StreamBehaviorHints(
                filename = "Cukur.S01E01.1080p.rus.profes.WEB-DLRip.mkv",
                videoSize = 2_900_000_000L,
            ),
        )
        val original = StreamItem(
            name = "1080p GAIN Web-DL",
            title = "Cukur S01E01 1080p GAIN Web-DL AAC H.264 - TURG.mkv",
            url = "https://example.test/cukur-turg.mkv",
            addonName = "Test",
            addonId = "test",
            behaviorHints = StreamBehaviorHints(
                filename = "Cukur S01E01 1080p GAIN Web-DL AAC H.264 - TURG.mkv",
                videoSize = 3_100_000_000L,
            ),
        )
        val context = StreamReleaseContext(
            title = "الحفرة",
            originalTitle = "Çukur",
            originalLanguage = "tr",
            country = "Turkey",
            seasonNumber = 1,
            episodeNumber = 1,
        )

        assertEquals(
            "1080p GAIN Web-DL",
            StreamSourcePrefillSelector.selectForBatch(
                streams = listOf(wrongShow, russian, original),
                preferredResolution = DownloadPreferredResolution.P1080,
                smartSettings = SmartStreamSettings(),
                device = device,
                releaseContext = context,
            )?.stream?.name,
        )
    }
}
